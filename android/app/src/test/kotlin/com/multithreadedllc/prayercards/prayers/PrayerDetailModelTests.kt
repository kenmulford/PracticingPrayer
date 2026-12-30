package com.multithreadedllc.prayercards.prayers

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStoreError
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.sharing.ShareButton
import com.multithreadedllc.prayercards.sharing.ShareItemBuilder
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import java.io.File
import java.io.IOException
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

private const val ID = 7L
private val NOW: LocalDateTime = LocalDateTime.of(2027, 3, 5, 9, 0)

private fun record(id: Long, title: String, isAnswered: Boolean = false) = PrayerRequestRecord(
    id = id,
    prayerCardId = 2,
    title = title,
    details = null,
    canNotify = false,
    prayerFrequency = PrayerFrequency.Weekly,
    isAnswered = isAnswered,
    answeredAtTicks = null,
    notifyHour = 9,
    notifyMinute = 0,
    notifyDayOfWeek = -1,
    notifyDayOfMonth = -1,
    notifyDateTicks = null,
    isImported = null,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

private fun tag(id: Long, name: String) =
    PrayerTagRecord(id, name, "#505050", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)

/** The store's calls, in place of a database. A protected prayer is left out of a locked read. */
private class FakePrayerStore {
    var item: PrayerListItem? = PrayerListItem(record(ID, "PrayerDetailModelTests"), "Card seven", listOf(3, 1))
    var isProtected = false
    var prayed = 0
    var readFailure: Exception? = null
    var changeFailure: Exception? = null
    val reads = mutableListOf<Pair<Boolean, Boolean>>()
    val tagReads = mutableListOf<Boolean>()
    val changes = mutableListOf<String>()

    /** For each rebuild asked for, the changes made before it. */
    val rebuilds = mutableListOf<List<String>>()
    var rebuildFailure: Exception? = null

    /** Runs inside a change, before it returns. */
    var duringChange: () -> Unit = {}

    /** Runs inside a read of the prayers, before it returns. */
    var duringRead: () -> Unit = {}

    /** The store's order, which is not the order of the ids. */
    private val tags = listOf(tag(1, "Family"), tag(2, "Health"), tag(3, "Work"))

    fun readPrayers(isSessionUnlocked: Boolean, includesArchived: Boolean): List<PrayerListItem> {
        reads += isSessionUnlocked to includesArchived
        readFailure?.let { throw it }
        val other = PrayerListItem(record(ID + 1, "Another"), "Other card", emptyList())
        val result = listOfNotNull(other, item?.takeUnless { isProtected && !isSessionUnlocked })
        duringRead()
        return result
    }

    fun readTags(isSessionUnlocked: Boolean): List<TagSummary> {
        tagReads += isSessionUnlocked
        return tags.map { TagSummary(it, 0) }
    }

    fun countPrayed(prayerId: Long): Int = if (prayerId == ID) prayed else 0

    fun markAnswered(id: Long, now: LocalDateTime) = change("answered $id $now") {
        it.copy(isAnswered = true, answeredAtTicks = 1)
    }

    fun markActive(id: Long, now: LocalDateTime) = change("active $id $now") {
        it.copy(isAnswered = false, answeredAtTicks = null)
    }

    fun delete(id: Long) {
        changes += "delete $id"
        changeFailure?.let { throw it }
        item = null
        duringChange()
    }

    fun rebuild() {
        rebuilds += changes.toList()
        rebuildFailure?.let { throw it }
    }

    private fun change(name: String, changed: (PrayerRequestRecord) -> PrayerRequestRecord) {
        changes += name
        changeFailure?.let { throw it }
        val stored = item ?: throw PrayerStoreError.PrayerNotFound(ID)
        item = stored.copy(record = changed(stored.record))
        duringChange()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PrayerDetailModelTests {
    private val dispatcher = StandardTestDispatcher()
    private val store = FakePrayerStore()
    private val saved = SavedStateHandle()
    private val session = ConfidentialSession(
        authenticator = { DeviceOwnerAuthOutcome.Success },
        scope = CoroutineScope(dispatcher),
        announce = {},
    )

    private var isShareable = true
    private var protectionFailure: Exception? = null
    private var buildFailure: Exception? = null

    // Only text shares are made here, so nothing is written.
    private val shareLauncher = ShareLauncher(
        readPrayers = { listOfNotNull(store.item?.takeUnless { store.isProtected }) },
        readCard = { null },
        readCardPrayers = { emptyList() },
        isShareable = { protectionFailure?.let { throw it } ?: isShareable },
        directory = File("unwritten"),
        dispatcher = dispatcher,
        buildPrayer = { prayer -> buildFailure?.let { throw it } ?: ShareItemBuilder.prayer(prayer) },
    )

    @Before
    fun replaceTheMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun restoreTheMainDispatcher() = Dispatchers.resetMain()

    private fun model(savedState: SavedStateHandle = saved) = PrayerDetailModel(
        prayerId = ID,
        session = session,
        readPrayers = store::readPrayers,
        readTags = store::readTags,
        countPrayed = store::countPrayed,
        writeAnswered = store::markAnswered,
        writeActive = store::markActive,
        writeDelete = store::delete,
        reconcile = { store.rebuild() },
        shareLauncher = shareLauncher,
        savedState = savedState,
        dispatcher = dispatcher,
    )

    private fun loadedModel() = model().also {
        it.load()
        dispatcher.scheduler.advanceUntilIdle()
    }

    private fun TestScope.unlock() {
        session.toggle()
        advanceUntilIdle()
    }

    private val PrayerDetailModel.page get() = state.value.page

    private val PrayerDetailModel.loaded get() = page as PrayerPage.Loaded

    @Test
    fun aModelIsLoadingUntilTheFirstReadReturns() = runTest(dispatcher) {
        val model = model()
        model.load()
        assertEquals(PrayerPage.Loading, model.page)

        advanceUntilIdle()

        assertEquals("PrayerDetailModelTests", model.loaded.prayer.title)
    }

    @Test
    fun aLoadTakesThePrayerItsCardAndItsTagsInTheStoresOrder() = runTest(dispatcher) {
        val model = loadedModel()

        assertEquals("Card seven", model.loaded.cardTitle)
        assertEquals(listOf("Family", "Work"), model.loaded.tags.map { it.name })
        // Locked, and with Archived Cards, so that a prayer on one never counts as deleted.
        assertEquals(listOf(false to true), store.reads)
        assertEquals(listOf(false), store.tagReads)
    }

    @Test
    fun aPrayerOnAnUnprotectedCardOffersShare() = runTest(dispatcher) {
        val model = loadedModel()

        assertEquals(ShareButton(isShown = true, isEnabled = true), model.loaded.shareButton)
    }

    @Test
    fun aPrayerOnAProtectedCardOffersNoShare() = runTest(dispatcher) {
        isShareable = false

        val model = loadedModel()

        assertEquals(ShareButton(), model.loaded.shareButton)
    }

    @Test
    fun aProtectionReadThatFailsLeavesShareOut() = runTest(dispatcher) {
        protectionFailure = IOException("no read")

        val model = loadedModel()

        assertEquals(ShareButton(), model.loaded.shareButton)
        assertNull(model.state.value.error)
    }

    @Test
    fun aShareThatCannotBeBuiltDisablesShareAndShowsTheFailure() = runTest(dispatcher) {
        buildFailure = IOException("Too big")

        val model = loadedModel()

        assertEquals(false, model.loaded.shareButton.isEnabled)
        assertEquals(ChangeFailure("Too big"), model.state.value.share.failure)
        model.shareFailureShown()
        assertNull(model.state.value.share.failure)
    }

    @Test
    fun aTapOnShareHoldsTheShareUntilTheSheetOpens() = runTest(dispatcher) {
        val model = loadedModel()

        model.share()
        advanceUntilIdle()

        assertEquals("PrayerDetailModelTests", model.state.value.share.pending?.title)
        model.shareOpened()
        assertNull(model.state.value.share.pending)
    }

    @Test
    fun aTapOnShareOfADeletedPrayerSendsNothingAndReadsAgain() = runTest(dispatcher) {
        val model = loadedModel()
        store.item = null

        model.share()
        advanceUntilIdle()

        assertNull(model.state.value.share.pending)
        assertEquals(PrayerPage.NotFound, model.page)
    }

    @Test
    fun aMissingPrayerIsNotFound() = runTest(dispatcher) {
        store.item = null

        val model = loadedModel()

        assertEquals(PrayerPage.NotFound, model.page)
        assertNull(model.state.value.error)
    }

    @Test
    fun aPrayerTheLockedSessionLeavesOutIsNotFound() = runTest(dispatcher) {
        store.isProtected = true

        val model = loadedModel()

        assertEquals(PrayerPage.NotFound, model.page)
        assertEquals(listOf(false to true), store.reads)
    }

    @Test
    fun thePrayedCountIsReadAtZeroOneAndMore() = runTest(dispatcher) {
        val model = loadedModel()
        assertEquals(0, model.loaded.prayedCount)

        listOf(1, 3).forEach { count ->
            store.prayed = count
            model.load()
            advanceUntilIdle()
            assertEquals(count, model.loaded.prayedCount)
        }
    }

    @Test
    fun markingAnsweredAndThenActiveReadsAgainAndReportsEach() = runTest(dispatcher) {
        val model = loadedModel()

        model.markAnswered(NOW)
        assertEquals(true, model.state.value.isChanging)
        model.markAnswered(NOW)
        model.delete()
        advanceUntilIdle()

        assertEquals(listOf("answered $ID $NOW"), store.changes)
        assertEquals(true, model.loaded.prayer.isAnswered)
        assertEquals(PrayerResult.MarkedAnswered, model.state.value.result)
        assertEquals(false, model.state.value.isChanging)

        model.onResultShown()
        assertNull(model.state.value.result)
        model.markActive(NOW)
        advanceUntilIdle()

        assertEquals("active $ID $NOW", store.changes.last())
        assertEquals(false, model.loaded.prayer.isAnswered)
        assertEquals(PrayerResult.MarkedActive, model.state.value.result)
        assertEquals(listOf(store.changes.take(1), store.changes.toList()), store.rebuilds)
    }

    @Test
    fun aDeleteReportsItAndReadsNothingMore() = runTest(dispatcher) {
        val model = loadedModel()

        model.delete()
        model.delete()
        advanceUntilIdle()
        model.load()
        advanceUntilIdle()

        assertEquals(listOf("delete $ID"), store.changes)
        assertEquals(1, store.reads.size)
        assertEquals(listOf(listOf("delete $ID")), store.rebuilds)
        assertEquals(PrayerResult.Deleted, model.state.value.result)
        assertEquals(true, model.state.value.isChanging)
        assertEquals("PrayerDetailModelTests", model.loaded.prayer.title)
    }

    @Test
    fun aFailedChangeKeepsThePageWithItsMessageAndNoResult() = runTest(dispatcher) {
        val model = loadedModel()
        store.changeFailure = IOException("Prayer detail test")

        listOf<() -> Unit>({ model.markAnswered(NOW) }, { model.markActive(NOW) }, model::delete).forEach { change ->
            change()
            advanceUntilIdle()

            assertEquals("Prayer detail test", model.state.value.error)
            assertNull(model.state.value.result)
            assertEquals(false, model.state.value.isChanging)
            assertEquals("PrayerDetailModelTests", model.loaded.prayer.title)
            model.onErrorShown()
            assertNull(model.state.value.error)
        }
        assertEquals(emptyList<List<String>>(), store.rebuilds)
    }

    @Test
    fun aFailedRebuildAfterAMarkShowsItsMessageWithTheMarkStored() = runTest(dispatcher) {
        val model = loadedModel()
        store.rebuildFailure = IOException("Prayer detail test")

        model.markAnswered(NOW)
        advanceUntilIdle()

        assertEquals("Prayer detail test", model.state.value.error)
        assertNull(model.state.value.result)
        assertEquals(false, model.state.value.isChanging)
        assertEquals(true, model.loaded.prayer.isAnswered)
    }

    @Test
    fun aFailedRebuildAfterADeleteShowsItsMessageOverAPageWithNoPrayer() = runTest(dispatcher) {
        val model = loadedModel()
        store.rebuildFailure = IOException("Prayer detail test")

        model.delete()
        advanceUntilIdle()

        assertEquals("Prayer detail test", model.state.value.error)
        assertNull(model.state.value.result)
        assertEquals(PrayerPage.NotFound, model.page)
    }

    @Test
    fun aPageThatClosesDuringAWriteStillAsksForTheRebuild() = runTest(dispatcher) {
        listOf<PrayerDetailModel.() -> Unit>({ markAnswered(NOW) }, { delete() }).forEach { change ->
            val model = loadedModel()
            store.rebuilds.clear()
            store.duringChange = { model.viewModelScope.cancel() }

            model.change()
            advanceUntilIdle()

            assertEquals(1, store.rebuilds.size)
        }
    }

    @Test
    fun aCancelledChangeIsNoFailure() = runTest(dispatcher) {
        val model = loadedModel()
        store.changeFailure = CancellationException("Prayer detail test")

        model.markAnswered(NOW)
        advanceUntilIdle()

        assertNull(model.state.value.error)
        assertNull(model.state.value.result)
    }

    @Test
    fun aFailedFirstReadShowsFailedWithItsMessageAndNoDialog() = runTest(dispatcher) {
        store.readFailure = IOException("Prayer detail test")

        val model = loadedModel()

        assertEquals(PrayerPage.Failed("Prayer detail test"), model.page)
        assertNull(model.state.value.error)
    }

    @Test
    fun aRetryShowsLoadingAndReadsAgain() = runTest(dispatcher) {
        store.readFailure = IOException("Prayer detail test")
        val model = loadedModel()
        store.readFailure = null

        model.retry()
        assertEquals(PrayerPage.Loading, model.page)
        advanceUntilIdle()

        assertEquals("PrayerDetailModelTests", model.loaded.prayer.title)
    }

    @Test
    fun aFailedLaterReadKeepsThePage() = runTest(dispatcher) {
        val model = loadedModel()
        store.readFailure = IOException("Prayer detail test")

        model.load()
        advanceUntilIdle()

        assertEquals("PrayerDetailModelTests", model.loaded.prayer.title)
        assertEquals("Prayer detail test", model.state.value.error)
    }

    @Test
    fun aDeleteMadeInTheEditorClosesThePage() = runTest(dispatcher) {
        val model = loadedModel()
        model.onEditorOpened()
        store.item = null

        model.load()
        advanceUntilIdle()

        assertEquals(PrayerPage.Closed, model.page)
    }

    @Test
    fun aDeleteMadeInTheEditorClosesAPageThatWasRecreatedUnderIt() = runTest(dispatcher) {
        loadedModel().onEditorOpened()
        store.item = null

        // A new model of the same entry, with what was saved.
        val recreated = loadedModel()

        assertEquals(PrayerPage.Closed, recreated.page)
    }

    @Test
    fun aPrayerThatGoesAfterTheEditorClosedIsNotFound() = runTest(dispatcher) {
        val model = loadedModel()
        model.onEditorOpened()
        model.load()
        advanceUntilIdle()
        store.item = null

        model.load()
        advanceUntilIdle()

        assertEquals(PrayerPage.NotFound, model.page)
    }

    @Test
    fun anUnlockShowsAProtectedPrayerWithoutANewLoad() = runTest(dispatcher) {
        store.isProtected = true
        val model = loadedModel()

        unlock()

        assertEquals("PrayerDetailModelTests", model.loaded.prayer.title)
        assertEquals("Card seven", model.loaded.cardTitle)
        assertEquals(true, model.loaded.isSessionUnlocked)
        assertEquals(true to true, store.reads.last())
        assertEquals(true, store.tagReads.last())
    }

    @Test
    fun aLockTakesAProtectedPrayerOffThePageBeforeTheLockedReadReturns() = runTest(dispatcher) {
        store.isProtected = true
        val model = loadedModel()
        unlock()
        var duringLockedRead: PrayerPage? = null
        store.duringRead = { duringLockedRead = model.page }

        session.relock()
        advanceUntilIdle()

        assertEquals(PrayerPage.Loading, duringLockedRead)
        assertEquals(PrayerPage.NotFound, model.page)
    }

    @Test
    fun aLockClosesAProtectedPrayersPageThatOpenedTheEditor() = runTest(dispatcher) {
        store.isProtected = true
        val model = loadedModel()
        unlock()
        model.onEditorOpened()

        session.relock()
        advanceUntilIdle()

        assertEquals(PrayerPage.Closed, model.page)
    }

    @Test
    fun aReadMadeUnderTheEditorDoesNotForgetTheEditor() = runTest(dispatcher) {
        val model = loadedModel()
        model.onEditorOpened()
        unlock()
        store.item = null

        model.load()
        advanceUntilIdle()

        assertEquals(PrayerPage.Closed, model.page)
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDropped() = runTest(dispatcher) {
        store.isProtected = true
        val model = loadedModel()
        val seen = mutableListOf<PrayerPage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect { seen += it.page } }
        store.duringRead = { if (store.reads.last().first) session.relock() }

        unlock()

        assertTrue("$seen", seen.none { it is PrayerPage.Loaded })
        assertEquals(PrayerPage.NotFound, model.page)
    }

    @Test
    fun aFailedReadAfterALockShowsFailedAndNoUnlockedText() = runTest(dispatcher) {
        val model = loadedModel()
        unlock()
        store.readFailure = IOException("Prayer detail test")

        session.relock()
        advanceUntilIdle()

        assertEquals(PrayerPage.Failed("Prayer detail test"), model.page)
        assertNull(model.state.value.error)
    }
}
