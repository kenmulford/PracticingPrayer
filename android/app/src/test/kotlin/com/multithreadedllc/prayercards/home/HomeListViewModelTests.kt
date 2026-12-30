package com.multithreadedllc.prayercards.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.OverduePrayer
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import java.io.File
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private val NOW = LocalDateTime.of(2026, 12, 29, 9, 30)

private fun prayer(id: Long, cardId: Long = 1, cardTitle: String = "Card $cardId"): PrayerListItem {
    val sample = samplePrayer(id, "Prayer $id", cardTitle)
    return sample.copy(record = sample.record.copy(prayerCardId = cardId))
}

private fun box(id: Long, name: String, mode: CardProtectionMode = CardProtectionMode.Unprotected) =
    CardBoxRecord(
        id = id,
        name = name,
        isSystem = false,
        systemKey = null,
        sortOrder = 0,
        protectAllCards = mode != CardProtectionMode.Unprotected,
        cardProtectionMode = mode,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    )

private fun card(id: Long) = CardListItem(
    card = PrayerCardRecord(
        id = id,
        title = "Card $id",
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        isFavorite = false,
        isSystem = false,
        isImported = false,
        protectionMode = null,
        boxId = null,
        preArchiveBoxId = null,
        systemKey = null,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    activePrayerCount = 1,
    previewTitles = emptyList(),
    hasAnsweredPrayers = false,
    isMasked = false,
)

private fun cardList(vararg sections: CardSection) = CardList(sections.toList(), totalMatchCount = 0)

private fun section(box: CardBoxRecord?, vararg cardIds: Long) =
    CardSection(box?.id ?: 0, box, cardIds.map(::card))

private data class Read(val segment: PrayerSegment, val isSessionUnlocked: Boolean, val includesArchived: Boolean)

private fun read(segment: PrayerSegment = PrayerSegment.Active, isSessionUnlocked: Boolean = false) =
    Read(segment, isSessionUnlocked, includesArchived = false)

/** Stands for every store call of the list, and records each. */
private class FakeStores {
    var items = listOf(prayer(1), prayer(2))
    var overdue = emptyList<OverduePrayer>()
    var answeredOnThisDay = emptyList<PrayerRequestRecord>()
    var cards = cardList()
    var days = 30
    val reads = mutableListOf<Read>()

    /** The session flag of every read other than the prayers'. */
    val sessionFlags = mutableListOf<Boolean>()
    val overdueReads = mutableListOf<Pair<LocalDateTime, Int>>()
    val writes = mutableListOf<String>()
    var readFailure: Exception? = null
    var writeFailure: Exception? = null
    var rebuilds = 0

    /** Runs inside a write, before it returns. */
    var duringWrite: () -> Unit = {}

    /** Runs inside a read, before it returns. */
    var duringRead: () -> Unit = {}

    fun read(segment: PrayerSegment, isSessionUnlocked: Boolean, includesArchived: Boolean): List<PrayerListItem> {
        reads += Read(segment, isSessionUnlocked, includesArchived)
        val result = items
        duringRead()
        readFailure?.let { throw it }
        return result
    }

    fun readOverdue(now: LocalDateTime, days: Int, isSessionUnlocked: Boolean): List<OverduePrayer> {
        overdueReads += now to days
        sessionFlags += isSessionUnlocked
        return overdue
    }

    fun readAnswered(now: LocalDateTime, isSessionUnlocked: Boolean): List<PrayerRequestRecord> {
        sessionFlags += isSessionUnlocked
        return answeredOnThisDay
    }

    fun readCards(isSessionUnlocked: Boolean): CardList {
        sessionFlags += isSessionUnlocked
        return cards
    }

    fun write(call: String) {
        writeFailure?.let { throw it }
        writes += call
        duringWrite()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeListViewModelTests {
    private val main = StandardTestDispatcher()

    // A second dispatcher on the same clock, so that a move to it is a real dispatch.
    private val io = StandardTestDispatcher(main.scheduler)
    private val store = FakeStores()

    /** The prayers that a locked session hides. */
    private val hiddenPrayers = mutableSetOf<Long>()
    private val session = ConfidentialSession(
        authenticator = { DeviceOwnerAuthOutcome.Success },
        scope = CoroutineScope(main),
        announce = {},
    )

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    /** The cards whose prayers may not be shared. */
    private val protectedCards = mutableSetOf<Long>()

    // Only text shares are made here, so nothing is written.
    private val shareLauncher = ShareLauncher(
        readPrayers = { store.items },
        readCard = { null },
        readCardPrayers = { emptyList() },
        isShareable = { it !in protectedCards },
        directory = File("unwritten"),
        dispatcher = io,
    )

    private fun model(scope: HomeListScope, savedState: SavedStateHandle = SavedStateHandle()) = HomeListViewModel(
        scope = scope,
        savedState = savedState,
        session = session,
        hidesPrayer = { it in hiddenPrayers },
        readPrayers = store::read,
        readOverdue = store::readOverdue,
        readAnsweredOnThisDay = store::readAnswered,
        readCardList = store::readCards,
        markAnswered = { id, now -> store.write("answered $id $now") },
        markActive = { id, now -> store.write("active $id $now") },
        delete = { id -> store.write("delete $id") },
        reconcileReminders = { store.rebuilds++ },
        overdueDayThreshold = { store.days },
        shareLauncher = shareLauncher,
        dispatcher = io,
        now = { NOW },
    )

    @Test
    fun theRowsOfferShareByTheirCardAndATapHoldsTheShare() = runTest(main) {
        val protected = prayer(2).let { it.copy(record = it.record.copy(prayerCardId = 2)) }
        store.items = listOf(prayer(1), protected)
        protectedCards += 2L
        val model = model(HomeListScope.Unanswered)
        advanceUntilIdle()

        assertEquals(setOf(1L), model.state.value.shareableCardIds)
        model.share(1)
        advanceUntilIdle()
        assertEquals("Prayer 1", model.state.value.share.pending?.title)
        model.shareOpened()
        assertNull(model.state.value.share.pending)
    }

    @Test
    fun aTapOnShareWithNothingToSendReadsTheListAgain() = runTest(main) {
        val model = model(HomeListScope.Unanswered)
        advanceUntilIdle()
        store.items = emptyList()

        model.share(1)
        advanceUntilIdle()

        assertNull(model.state.value.share.pending)
        assertEquals(emptyList<PrayerListItem>(), (model.state.value.rows as HomeListRows.Loaded).sections.flatMap { it.items })
    }

    private fun TestScope.unlock() {
        session.toggle()
        advanceUntilIdle()
    }

    private fun TestScope.loaded(
        scope: HomeListScope = HomeListScope.Unanswered,
        savedState: SavedStateHandle = SavedStateHandle(),
    ): HomeListViewModel {
        val model = model(scope, savedState)
        advanceUntilIdle()
        return model
    }

    private fun HomeListViewModel.rows() = state.value.rows as HomeListRows.Loaded

    private fun HomeListViewModel.ids() = rows().sections.map { section -> section.items.map { it.record.id } }

    private fun overdue(id: Long, daysAgo: Long = 40) =
        OverduePrayer(store.items.first { it.record.id == id }.record, NOW.minusDays(daysAgo))

    @Test
    fun unansweredHoldsEveryActivePrayerInTheOrderRead() = runTest(main) {
        store.items = listOf(prayer(3, cardId = 2), prayer(1), prayer(2, cardId = 2))

        val model = loaded(HomeListScope.Unanswered)

        assertEquals(listOf(listOf(3L, 1L, 2L)), model.ids())
        assertNull(model.rows().sections.single().title)
        assertNull(model.rows().overdue)
        assertEquals(listOf(read()), store.reads)
    }

    @Test
    fun activeCardsGroupsByCardInTheOrderEachFirstAppears() = runTest(main) {
        // Two cards of one name, whose prayers the read's title order interleaves.
        store.items = listOf(
            prayer(1, cardId = 7, cardTitle = "Ann"),
            prayer(2, cardId = 8, cardTitle = "Ann"),
            prayer(3, cardId = 7, cardTitle = "Ann"),
            prayer(4, cardId = 2, cardTitle = "Bo"),
        )

        val model = loaded(HomeListScope.ActiveCards)

        assertEquals(listOf("Ann", "Ann", "Bo"), model.rows().sections.map { it.title })
        assertEquals(listOf(listOf(1L, 3L), listOf(2L), listOf(4L)), model.ids())
        assertEquals(listOf(7L, 8L, 2L), model.rows().sections.map { it.id })
        assertTrue(model.rows().sections.all { it.collection == null })
    }

    @Test
    fun answeredOnThisDayKeepsTheOrderOfThatRead() = runTest(main) {
        store.items = listOf(prayer(3), prayer(1), prayer(2))
        store.answeredOnThisDay = listOf(prayer(1).record, prayer(3).record)

        val model = loaded(HomeListScope.AnsweredOnThisDay)

        assertEquals(listOf(listOf(1L, 3L)), model.ids())
        assertEquals(listOf(read(PrayerSegment.Answered)), store.reads)
        assertEquals(listOf(false), store.sessionFlags)
    }

    @Test
    fun beenAWhileGroupsByCollectionThenCardLongestWaitFirst() = runTest(main) {
        store.items = listOf(
            prayer(1, cardId = 1),
            prayer(2, cardId = 2),
            prayer(3, cardId = 3),
            prayer(4, cardId = 1),
            prayer(5, cardId = 4),
        )
        store.cards = cardList(section(null, 4), section(box(10, "Church"), 1, 3), section(box(11, "Family"), 2))
        store.overdue = listOf(overdue(2, 90), overdue(3, 80), overdue(5, 70), overdue(4, 60), overdue(1, 50))

        val model = loaded(HomeListScope.Overdue)

        val sections = model.rows().sections
        assertEquals(listOf("Card 2", "Card 3", "Card 1", "Card 4"), sections.map { it.title })
        assertEquals(listOf(listOf(2L), listOf(3L), listOf(4L, 1L), listOf(5L)), model.ids())
        assertEquals(
            listOf(
                HomeListCollection.Listed(11, "Family"),
                HomeListCollection.Listed(10, "Church"),
                null,
                HomeListCollection.LooseCards,
            ),
            sections.map { it.collection },
        )
    }

    @Test
    fun aHiddenOrLockedCollectionIsNeverNamedAsOpen() = runTest(main) {
        store.cards = cardList(section(box(10, "Secret", CardProtectionMode.Hidden), 1))
        store.overdue = listOf(overdue(1))

        val model = loaded(HomeListScope.Overdue)

        assertNull(model.rows().sections.single().collection)
    }

    @Test
    fun beenAWhileReadsTheDaySettingAtEachLoadAndKeepsWhenEachWasPrayed() = runTest(main) {
        store.days = 0
        store.overdue = listOf(overdue(1, 40))

        val model = loaded(HomeListScope.Overdue)

        assertEquals(
            OverdueDetails(1, NOW, mapOf(1L to NOW.minusDays(40))),
            model.rows().overdue,
        )
        store.days = 45
        model.reload()
        advanceUntilIdle()

        assertEquals(45, model.rows().overdue?.days)
        assertEquals(listOf(NOW to 1, NOW to 45), store.overdueReads)
        // The overdue and the card list reads of both loads.
        assertEquals(List(4) { false }, store.sessionFlags)
        assertEquals(List(2) { read() }, store.reads)
    }

    @Test
    fun aListWithNothingToShowIsEmpty() = runTest(main) {
        store.items = emptyList()

        HomeListScope.entries.forEach { assertTrue(loaded(it).rows().isEmpty) }
    }

    @Test
    fun aMarkWritesReadsAgainAndReportsItsResultOnce() = runTest(main) {
        val model = loaded()

        store.items = listOf(prayer(2))
        model.setAnswered(1, answered = true)
        advanceUntilIdle()

        assertEquals(listOf("answered 1 $NOW"), store.writes)
        assertEquals(listOf(listOf(2L)), model.ids())
        assertEquals(R.string.prayer_marked_answered, model.state.value.result)
        assertEquals(1, store.rebuilds)
        model.resultShown()
        assertNull(model.state.value.result)

        model.setAnswered(2, answered = false)
        advanceUntilIdle()

        assertEquals("active 2 $NOW", store.writes.last())
        assertEquals(R.string.prayer_marked_active, model.state.value.result)
        assertEquals(2, store.rebuilds)
    }

    @Test
    fun aListThatClosesDuringTheWriteStillAsksForTheRebuild() = runTest(main) {
        val model = loaded()
        store.duringWrite = { model.viewModelScope.cancel() }

        model.setAnswered(1, answered = true)
        advanceUntilIdle()

        assertEquals(1, store.rebuilds)
    }

    @Test
    fun aDeleteAsksFirstAndWritesOnlyWhenConfirmed() = runTest(main) {
        val model = loaded()

        model.requestDelete(1)
        assertEquals("Prayer 1", model.state.value.deleting?.record?.title)
        model.dismissDelete()
        model.confirmDelete()
        advanceUntilIdle()
        assertEquals(emptyList<String>(), store.writes)
        assertEquals(0, store.rebuilds)

        model.requestDelete(1)
        store.items = listOf(prayer(2))
        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(listOf("delete 1"), store.writes)
        assertEquals(1, store.rebuilds)
        assertNull(model.state.value.deletingId)
        assertEquals(listOf(listOf(2L)), model.ids())
        assertEquals(R.string.prayer_deleted, model.state.value.result)
    }

    @Test
    fun theDeleteQuestionIsSavedAndGoesWithAPrayerNoLongerRead() = runTest(main) {
        val savedState = SavedStateHandle()
        loaded(savedState = savedState).requestDelete(1)

        val restored = loaded(savedState = savedState)
        assertEquals(1L, restored.state.value.deleting?.record?.id)

        store.items = listOf(prayer(2))
        restored.reload()
        advanceUntilIdle()

        assertNull(restored.state.value.deletingId)
        assertNull(loaded(savedState = savedState).state.value.deletingId)
    }

    @Test
    fun aFailedChangeReportsNoResultAndReadsAgain() = runTest(main) {
        val model = loaded()
        store.writeFailure = IllegalStateException("The disk is full")

        model.setAnswered(1, answered = true)
        advanceUntilIdle()

        assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
        assertNull(model.state.value.result)
        assertEquals(2, store.reads.size)
        model.failureShown()
        assertNull(model.state.value.failure)

        store.writeFailure = IllegalStateException()
        model.requestDelete(1)
        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(ChangeFailure(null), model.state.value.failure)
        assertNull(model.state.value.result)
        assertEquals(3, store.reads.size)
        assertEquals(0, store.rebuilds)
    }

    @Test
    fun aCancelledChangeIsNotReportedAsAFailure() = runTest(main) {
        val model = loaded()
        store.writeFailure = CancellationException()

        model.setAnswered(1, answered = true)
        advanceUntilIdle()

        assertNull(model.state.value.failure)
        assertNull(model.state.value.result)
    }

    @Test
    fun itsBeenAWhilePraysItsPrayersInTheOrderListed() = runTest(main) {
        store.items = listOf(prayer(1, cardId = 1), prayer(2, cardId = 2))
        store.overdue = listOf(overdue(2, daysAgo = 90), overdue(1))

        val model = loaded(HomeListScope.Overdue)

        assertEquals(PrayerTimeScope.Overdue(listOf(2, 1)), model.state.value.prayScope)
    }

    @Test
    fun noListOffersAScopeBeforeAReadAfterAFailedOneOrWithNothingToPray() = runTest(main) {
        assertNull(HomeListUiState().prayScope)
        assertNull(loaded(HomeListScope.Overdue).state.value.prayScope)

        store.overdue = listOf(overdue(1))
        for (scope in HomeListScope.entries - HomeListScope.Overdue) {
            assertNull(loaded(scope).state.value.prayScope)
        }

        store.readFailure = IllegalStateException("Broken")
        assertNull(loaded(HomeListScope.Overdue).state.value.prayScope)
    }

    @Test
    fun aFailedReadShowsUntilARetryReads() = runTest(main) {
        store.readFailure = IllegalStateException("Broken")

        val model = loaded()

        assertEquals(HomeListRows.Failed, model.state.value.rows)
        store.readFailure = null
        model.reload()
        advanceUntilIdle()

        assertEquals(listOf(listOf(1L, 2L)), model.ids())
    }

    @Test
    fun aNewerReadReplacesAnOlderOne() = runTest(main) {
        val model = model(HomeListScope.Unanswered)
        val shown = mutableListOf<HomeListRows>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            model.state.collect { shown += it.rows }
        }
        store.duringRead = {
            store.duringRead = {}
            store.items = listOf(prayer(9))
            model.reload()
        }

        advanceUntilIdle()

        assertEquals(2, store.reads.size)
        assertEquals(listOf(listOf(9L)), model.ids())
        // The older read's rows were never shown.
        assertEquals(
            emptyList<Long>(),
            shown.filterIsInstance<HomeListRows.Loaded>()
                .flatMap { rows -> rows.sections.flatMap { it.items } }
                .map { it.record.id }
                .filter { it != 9L },
        )
    }

    @Test
    fun anUnlockReadsEveryListAgainWithTheSessionUnlocked() = runTest(main) {
        store.overdue = listOf(overdue(1))
        for (scope in HomeListScope.entries) {
            session.relock()
            val model = loaded(scope)
            store.reads.clear()
            store.sessionFlags.clear()

            unlock()

            val segment =
                if (scope == HomeListScope.AnsweredOnThisDay) PrayerSegment.Answered else PrayerSegment.Active
            assertEquals("$scope", listOf(read(segment, isSessionUnlocked = true)), store.reads)
            assertTrue("$scope ${store.sessionFlags}", store.sessionFlags.all { it })
            assertTrue("$scope", model.rows().isSessionUnlocked)
            model.viewModelScope.cancel()
        }
    }

    @Test
    fun anUnlockedSessionNamesAProtectedCollection() = runTest(main) {
        store.cards = cardList(section(box(10, "Secret", CardProtectionMode.Hidden), 1))
        store.overdue = listOf(overdue(1))
        val model = loaded(HomeListScope.Overdue)

        unlock()

        assertEquals(HomeListCollection.Listed(10, "Secret"), model.rows().sections.single().collection)
    }

    @Test
    fun aLockDropsTheUnlockedRowsBeforeTheLockedReadReturns() = runTest(main) {
        val model = loaded()
        unlock()
        model.requestDelete(1)
        var duringLockedRead: HomeListUiState? = null
        store.duringRead = { duringLockedRead = model.state.value }
        store.items = listOf(prayer(2))

        session.relock()
        advanceUntilIdle()

        assertEquals(HomeListRows.Loading, duringLockedRead?.rows)
        assertEquals(1L, duringLockedRead?.deletingId)
        assertEquals(listOf(listOf(2L)), model.ids())
        assertNull(model.state.value.deletingId)
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDropped() = runTest(main) {
        val model = loaded()
        val shown = mutableListOf<HomeListRows>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            model.state.collect { shown += it.rows }
        }
        store.duringRead = { if (store.reads.last().isSessionUnlocked) session.relock() }

        unlock()

        assertTrue("$shown", shown.none { (it as? HomeListRows.Loaded)?.isSessionUnlocked == true })
        assertEquals(false, model.rows().isSessionUnlocked)
    }

    @Test
    fun aFailedReadAfterALockShowsFailedAndNoUnlockedRow() = runTest(main) {
        val model = loaded()
        unlock()
        store.readFailure = IllegalStateException("Broken")

        session.relock()
        advanceUntilIdle()

        assertEquals(HomeListRows.Failed, model.state.value.rows)
    }

    @Test
    fun aLockClosesTheDeleteQuestionOfAProtectedPrayer() = runTest(main) {
        val model = loaded(HomeListScope.Unanswered)
        model.requestDelete(1)
        hiddenPrayers += 1L

        session.relock()
        advanceUntilIdle()
        model.confirmDelete()
        advanceUntilIdle()

        assertNull(model.state.value.deletingId)
        assertEquals(emptyList<String>(), store.writes)
    }

    @Test
    fun aLockKeepsTheDeleteQuestionOfAnUnprotectedPrayer() = runTest(main) {
        val model = loaded(HomeListScope.Unanswered)
        model.requestDelete(1)

        session.relock()
        advanceUntilIdle()

        assertEquals(1L, model.state.value.deletingId)
    }
}
