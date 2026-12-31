package com.multithreadedllc.prayercards.prayers

import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import com.multithreadedllc.prayercards.sharing.textShareLauncher
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private val NOW = LocalDateTime.of(2026, 12, 29, 9, 30)

private data class Read(
    val segment: PrayerSegment,
    val search: String,
    val isSessionUnlocked: Boolean,
    val includesArchived: Boolean,
    val tagIds: Set<Long> = emptySet(),
)

private fun read(
    segment: PrayerSegment,
    search: String = "",
    tagIds: Set<Long> = emptySet(),
    isSessionUnlocked: Boolean = false,
) = Read(segment, search, isSessionUnlocked, includesArchived = false, tagIds = tagIds)

private fun tag(id: Long) =
    PrayerTagRecord(id, "Tag $id", color = null, isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)

private fun prayer(id: Long, title: String = "Prayer $id") = samplePrayer(id, title, "Card")

/** Stands for the store, and records each call into it. */
private class FakePrayers {
    val reads = mutableListOf<Read>()
    val writes = mutableListOf<String>()
    var items = listOf(prayer(1), prayer(2))
    var readFailure: Exception? = null
    var writeFailure: Exception? = null
    var rebuilds = 0

    /** The session of each tag read. */
    val tagReads = mutableListOf<Boolean>()
    var tags = emptyList<PrayerTagRecord>()
    var tagFailure: Exception? = null

    fun readTags(isSessionUnlocked: Boolean): List<PrayerTagRecord> {
        tagReads += isSessionUnlocked
        tagFailure?.let { throw it }
        return tags
    }

    /** Runs inside a read, before it returns. */
    var duringRead: (Read) -> Unit = {}

    fun read(
        segment: PrayerSegment,
        search: String,
        tagIds: Set<Long>,
        isSessionUnlocked: Boolean,
        includesArchived: Boolean,
    ): List<PrayerListItem> {
        val read = Read(segment, search, isSessionUnlocked, includesArchived, tagIds)
        reads += read
        val result = items
        duringRead(read)
        readFailure?.let { throw it }
        return result
    }

    fun write(call: String) {
        writeFailure?.let { throw it }
        writes += call
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PrayersViewModelTests {
    private val main = StandardTestDispatcher()

    // A second dispatcher on the same clock, so that a move to it is a real dispatch.
    private val io = StandardTestDispatcher(main.scheduler)
    private val store = FakePrayers()

    /** The prayers that a locked session hides. */
    private val hiddenPrayers = mutableSetOf<Long>()

    /** What the next unlock prompt answers. */
    private var owner = DeviceOwnerAuthOutcome.Success
    private val session = ConfidentialSession(
        authenticator = { owner },
        scope = CoroutineScope(main),
        announce = {},
    )

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    /** The cards whose prayers may not be shared. */
    private val protectedCards = mutableSetOf<Long>()

    private val shareLauncher = textShareLauncher({ store.items }, protectedCards, io)

    private fun model(savedState: SavedStateHandle = SavedStateHandle()) = PrayersViewModel(
        savedState = savedState,
        session = session,
        hidesPrayer = { it in hiddenPrayers },
        readPrayers = store::read,
        readTags = store::readTags,
        markAnswered = { id, now -> store.write("answered $id $now") },
        markActive = { id, now -> store.write("active $id $now") },
        delete = { id -> store.write("delete $id") },
        reconcileReminders = { store.rebuilds++ },
        shareLauncher = shareLauncher,
        dispatcher = io,
        now = { NOW },
    )

    @Test
    fun theRowsOfferShareByTheirCardAndATapHoldsTheShare() = runTest(main) {
        val protected = prayer(2).let { it.copy(record = it.record.copy(prayerCardId = 2)) }
        store.items = listOf(prayer(1), protected)
        protectedCards += 2L
        val model = model()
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
        val model = model()
        advanceUntilIdle()
        store.items = emptyList()

        model.share(1)
        advanceUntilIdle()

        assertNull(model.state.value.share.pending)
        assertEquals(emptyList<PrayerListItem>(), (model.state.value.rows as PrayerRows.Loaded).items)
    }

    @Test
    fun aReadThatNoLongerFindsTheOpenPrayerSaysThatItIsGone() = runTest(main) {
        val model = loaded()
        model.openPrayerId = 1

        model.reload()
        advanceUntilIdle()
        assertNull(model.state.value.goneId)
        assertTrue(Read(PrayerSegment.All, "", isSessionUnlocked = false, includesArchived = true) in store.reads)

        store.items = listOf(prayer(2))
        model.reload()
        advanceUntilIdle()

        assertEquals(1L, model.state.value.goneId)
    }

    private fun TestScope.unlock() {
        session.toggle()
        advanceUntilIdle()
    }

    private fun TestScope.loaded(savedState: SavedStateHandle = SavedStateHandle()): PrayersViewModel {
        val model = model(savedState)
        advanceUntilIdle()
        store.reads.clear()
        return model
    }

    private val PrayersViewModel.items: List<PrayerListItem>
        get() = (state.value.rows as PrayerRows.Loaded).items

    @Test
    fun theFirstReadIsActiveWithNoSearchAndTheSessionLocked() = runTest(main) {
        val model = model()
        assertEquals(PrayerRows.Loading, model.state.value.rows)

        advanceUntilIdle()

        assertEquals(PrayerSegment.Active, model.state.value.segment)
        assertEquals(listOf(read(PrayerSegment.Active)), store.reads)
        assertEquals(store.items, model.items)
    }

    @Test
    fun eachSegmentAndSearchTextReadsItsOwnQueryWithTheSessionLocked() = runTest(main) {
        val model = loaded()

        model.select(PrayerSegment.Answered)
        advanceUntilIdle()
        model.select(PrayerSegment.All)
        advanceUntilIdle()
        model.search("peace")
        advanceUntilIdle()

        assertEquals("peace", model.searchText)
        assertEquals(
            listOf(
                read(PrayerSegment.Answered),
                read(PrayerSegment.All),
                read(PrayerSegment.All, "peace"),
            ),
            store.reads,
        )
        assertEquals(
            PrayerRows.Loaded(store.items, PrayerSegment.All, "peace"),
            model.state.value.rows,
        )
    }

    @Test
    fun anOlderReadNeverReplacesTheRowsOfANewerQuery() = runTest(main) {
        val model = loaded()
        val seen = mutableListOf<PrayersUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(seen) }
        // The person types while the read of the new segment is still running.
        store.duringRead = { read -> if (read.search.isEmpty()) model.search("x") }

        model.select(PrayerSegment.Answered)
        advanceUntilIdle()

        val readFor = seen.mapNotNull { it.rows as? PrayerRows.Loaded }.map { it.segment to it.searchText }
        assertTrue("$readFor", PrayerSegment.Answered to "" !in readFor)
        assertEquals(PrayerSegment.Answered to "x", readFor.last())
    }

    @Test
    fun theShownRowsStayUntilTheNextReadReturns() = runTest(main) {
        val model = loaded()
        val shown = model.state.value.rows

        model.select(PrayerSegment.All)

        assertEquals(shown, model.state.value.rows)
    }

    @Test
    fun aMarkWritesAtThisTimeReadsAgainAndReportsItsResult() = runTest(main) {
        val model = loaded()

        model.setAnswered(1, answered = true)
        advanceUntilIdle()

        assertEquals(listOf("answered 1 $NOW"), store.writes)
        assertEquals(R.string.prayer_marked_answered, model.state.value.result)
        assertEquals(1, store.reads.size)
        model.resultShown()
        assertNull(model.state.value.result)

        model.setAnswered(2, answered = false)
        advanceUntilIdle()

        assertEquals("active 2 $NOW", store.writes.last())
        assertEquals(R.string.prayer_marked_active, model.state.value.result)
        assertEquals(2, store.rebuilds)
    }

    @Test
    fun aDeleteAsksFirstAndThenDeletesAndReadsAgain() = runTest(main) {
        val model = loaded()

        model.requestDelete(2)
        assertEquals(prayer(2), model.state.value.deleting)
        model.dismissDelete()
        advanceUntilIdle()
        assertNull(model.state.value.deleting)
        assertEquals(emptyList<String>(), store.writes)
        assertEquals(0, store.rebuilds)

        model.requestDelete(2)
        store.items = listOf(prayer(1))
        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(listOf("delete 2"), store.writes)
        assertEquals(1, store.rebuilds)
        assertNull(model.state.value.deletingId)
        assertEquals(listOf(prayer(1)), model.items)
        assertEquals(R.string.prayer_deleted, model.state.value.result)
    }

    @Test
    fun aConfirmWithNoQuestionOpenDeletesNothing() = runTest(main) {
        val model = loaded()

        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(emptyList<String>(), store.writes)
    }

    @Test
    fun aFailedChangeReportsItsMessageWithNoResultAndReadsAgain() = runTest(main) {
        val model = loaded()
        store.writeFailure = IllegalStateException("The disk is full")

        model.setAnswered(1, answered = true)
        advanceUntilIdle()

        assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
        assertNull(model.state.value.result)
        assertEquals(1, store.reads.size)
        assertEquals(store.items, model.items)
        model.failureShown()
        assertNull(model.state.value.failure)

        store.writeFailure = IllegalStateException()
        model.requestDelete(1)
        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(ChangeFailure(null), model.state.value.failure)
        assertNull(model.state.value.result)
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
    fun prayerTimeTakesTheActivePrayersTheListShows() = runTest(main) {
        val answered = samplePrayer(3, "Prayer 3", "Card", answeredOn = LocalDate.of(2026, 12, 1))
        store.items = listOf(prayer(2), answered, prayer(1))

        val model = loaded()

        assertEquals(PrayerTimeScope.Prayers(listOf(2, 1)), model.state.value.prayScope)
    }

    @Test
    fun prayerTimeTakesNothingBeforeAReadAfterAFailedOneOrWithNoActivePrayer() {
        val answered = samplePrayer(3, "Prayer 3", "Card", answeredOn = LocalDate.of(2026, 12, 1))

        assertNull(PrayersUiState().prayScope)
        assertNull(PrayersUiState(rows = PrayerRows.Failed).prayScope)
        assertNull(PrayersUiState(rows = PrayerRows.Loaded(emptyList())).prayScope)
        assertNull(PrayersUiState(rows = PrayerRows.Loaded(listOf(answered))).prayScope)
    }

    @Test
    fun aFailedReadShowsItAndARetryReadsAgain() = runTest(main) {
        store.readFailure = IllegalStateException()
        val model = model()
        advanceUntilIdle()
        assertEquals(PrayerRows.Failed, model.state.value.rows)

        store.readFailure = null
        model.reload()
        advanceUntilIdle()

        assertEquals(store.items, model.items)
        assertEquals(listOf(read(PrayerSegment.Active), read(PrayerSegment.Active)), store.reads)
    }

    @Test
    fun theSegmentTheSearchTextAndTheDeleteQuestionSurviveInSavedState() = runTest(main) {
        val savedState = SavedStateHandle()
        val first = loaded(savedState)
        first.select(PrayerSegment.All)
        first.search("eli")
        first.requestDelete(1)
        advanceUntilIdle()
        store.reads.clear()

        val restored = model(savedState)
        assertEquals("eli", restored.searchText)
        assertEquals(PrayerSegment.All, restored.state.value.segment)
        advanceUntilIdle()

        assertEquals(prayer(1), restored.state.value.deleting)
        assertTrue(read(PrayerSegment.All, "eli") in store.reads)
    }

    @Test
    fun theDeleteQuestionGoesWithAPrayerThatIsNoLongerListed() = runTest(main) {
        val model = loaded()
        model.requestDelete(2)

        store.items = listOf(prayer(1))
        model.reload()
        advanceUntilIdle()

        assertNull(model.state.value.deletingId)
    }

    @Test
    fun theChosenTagIdsArePassedToEachReadWithTheSegmentAndSearchText() = runTest(main) {
        store.tags = listOf(tag(1), tag(2))
        val model = loaded()

        model.selectTags(setOf(1))
        advanceUntilIdle()
        model.search("peace")
        advanceUntilIdle()
        model.select(PrayerSegment.All)
        advanceUntilIdle()
        model.selectTags(setOf(1, 2))
        advanceUntilIdle()

        assertEquals(
            listOf(
                read(PrayerSegment.Active, tagIds = setOf(1)),
                read(PrayerSegment.Active, "peace", setOf(1)),
                read(PrayerSegment.All, "peace", setOf(1)),
                read(PrayerSegment.All, "peace", setOf(1, 2)),
            ),
            store.reads,
        )
        assertEquals(
            PrayerRows.Loaded(store.items, PrayerSegment.All, "peace", setOf(1, 2)),
            model.state.value.rows,
        )
        assertEquals(setOf(1L, 2L), model.state.value.selectedTagIds)
    }

    @Test
    fun clearingTheFilterReadsWithNoTagId() = runTest(main) {
        store.tags = listOf(tag(1))
        val model = loaded()
        model.selectTags(setOf(1))
        advanceUntilIdle()
        store.reads.clear()

        model.selectTags(emptySet())
        advanceUntilIdle()

        assertEquals(listOf(read(PrayerSegment.Active)), store.reads)
        assertEquals(emptySet<Long>(), model.state.value.selectedTagIds)
    }

    @Test
    fun eachReloadReadsTheTagsLockedAndDropsADeletedOne() = runTest(main) {
        store.tags = listOf(tag(1), tag(2))
        val model = loaded()
        assertEquals(store.tags, model.state.value.tags)
        model.selectTags(setOf(1, 2))
        advanceUntilIdle()

        store.tags = listOf(tag(2))
        model.reload()
        advanceUntilIdle()

        assertEquals(listOf(false, false), store.tagReads)
        assertEquals(store.tags, model.state.value.tags)
        assertEquals(setOf(2L), model.state.value.selectedTagIds)
        assertEquals(read(PrayerSegment.Active, tagIds = setOf(2)), store.reads.last())

        store.tags = emptyList()
        model.reload()
        advanceUntilIdle()

        assertEquals(emptySet<Long>(), model.state.value.selectedTagIds)
        assertEquals(read(PrayerSegment.Active), store.reads.last())
    }

    @Test
    fun restoredChoicesStayAndReadTheListBeforeTheFirstTagReadReturns() = runTest(main) {
        store.tags = listOf(tag(1), tag(2))
        val savedState = SavedStateHandle()
        loaded(savedState).selectTags(setOf(2))
        advanceUntilIdle()
        store.reads.clear()

        val restored = model(savedState)
        assertEquals(setOf(2L), restored.state.value.selectedTagIds)
        assertEquals(emptyList<PrayerTagRecord>(), restored.state.value.tags)
        advanceUntilIdle()

        assertEquals(listOf(read(PrayerSegment.Active, tagIds = setOf(2))), store.reads)
        assertEquals(setOf(2L), restored.state.value.selectedTagIds)
    }

    @Test
    fun aFailedTagReadDropsEveryChoiceAndReadsTheWholeList() = runTest(main) {
        store.tags = listOf(tag(1))
        val model = loaded()
        model.selectTags(setOf(1))
        advanceUntilIdle()

        store.tagFailure = IllegalStateException()
        model.reload()
        advanceUntilIdle()

        assertEquals(emptyList<PrayerTagRecord>(), model.state.value.tags)
        assertEquals(emptySet<Long>(), model.state.value.selectedTagIds)
        assertEquals(read(PrayerSegment.Active), store.reads.last())
    }

    @Test
    fun aRetryOfAFailedFilteredReadUsesTheSameTags() = runTest(main) {
        store.tags = listOf(tag(1))
        val model = loaded()
        store.readFailure = IllegalStateException()
        model.selectTags(setOf(1))
        advanceUntilIdle()
        assertEquals(PrayerRows.Failed, model.state.value.rows)
        store.reads.clear()

        store.readFailure = null
        model.reload()
        advanceUntilIdle()

        assertEquals(listOf(read(PrayerSegment.Active, tagIds = setOf(1))), store.reads)
        assertEquals(setOf(1L), (model.state.value.rows as PrayerRows.Loaded).tagIds)
    }

    @Test
    fun anUnlockReadsTheListAndTheTagsAgainWithTheSameSearchSegmentAndTags() = runTest(main) {
        store.tags = listOf(tag(1))
        val model = loaded()
        model.select(PrayerSegment.All)
        model.selectTags(setOf(1))
        model.search("peace")
        advanceUntilIdle()
        store.reads.clear()
        store.tagReads.clear()
        assertFalse(model.state.value.isSessionUnlocked)

        unlock()

        assertEquals(
            listOf(read(PrayerSegment.All, "peace", setOf(1), isSessionUnlocked = true)),
            store.reads,
        )
        assertEquals(listOf(true), store.tagReads)
        assertTrue(model.state.value.isSessionUnlocked)
        assertTrue((model.state.value.rows as PrayerRows.Loaded).isSessionUnlocked)
        assertEquals("peace", model.searchText)
        assertEquals(PrayerSegment.All, model.state.value.segment)
        assertEquals(setOf(1L), model.state.value.selectedTagIds)
    }

    @Test
    fun anUnlockThatFailsLeavesTheListAsItWas() = runTest(main) {
        val model = loaded()
        model.search("peace")
        advanceUntilIdle()
        store.reads.clear()
        val shown = model.state.value
        owner = DeviceOwnerAuthOutcome.Failed

        unlock()

        assertEquals(shown, model.state.value)
        assertEquals("peace", model.searchText)
        assertEquals(emptyList<Read>(), store.reads)
    }

    @Test
    fun aLockDropsTheUnlockedRowsBeforeTheLockedReadAndKeepsTheDeleteQuestionUntilThen() = runTest(main) {
        val model = loaded()
        unlock()
        model.requestDelete(1)
        var duringLockedRead: PrayersUiState? = null
        store.duringRead = { duringLockedRead = model.state.value }
        store.items = listOf(prayer(2))

        session.relock()
        advanceUntilIdle()

        assertEquals(PrayerRows.Loading, duringLockedRead?.rows)
        assertNull(duringLockedRead?.prayScope)
        assertEquals(1L, duringLockedRead?.deletingId)
        assertFalse(model.state.value.isSessionUnlocked)
        assertEquals(store.items, model.items)
        assertNull(model.state.value.deletingId)
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDropped() = runTest(main) {
        val model = loaded()
        val seen = mutableListOf<PrayersUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(seen) }
        store.duringRead = { read -> if (read.isSessionUnlocked) session.relock() }

        unlock()

        assertTrue("$seen", seen.none { (it.rows as? PrayerRows.Loaded)?.isSessionUnlocked == true })
        assertFalse((model.state.value.rows as PrayerRows.Loaded).isSessionUnlocked)
    }

    @Test
    fun aFailedReadAfterALockShowsFailedAndNoUnlockedRow() = runTest(main) {
        val model = loaded()
        unlock()
        store.readFailure = IllegalStateException("closed")

        session.relock()
        advanceUntilIdle()

        assertEquals(PrayerRows.Failed, model.state.value.rows)
    }

    @Test
    fun aLockClosesTheDeleteQuestionOfAProtectedPrayer() = runTest(main) {
        val model = loaded()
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
        val model = loaded()
        model.requestDelete(1)

        session.relock()
        advanceUntilIdle()

        assertEquals(1L, model.state.value.deletingId)
    }
}
