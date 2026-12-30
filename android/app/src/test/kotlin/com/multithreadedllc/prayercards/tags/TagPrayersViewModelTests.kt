package com.multithreadedllc.prayercards.tags

import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.PrayerRows
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import java.io.File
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
private const val TAG_ID = 7L

private data class Read(
    val segment: PrayerSegment,
    val search: String,
    val tagIds: Set<Long>,
    val isSessionUnlocked: Boolean,
    val includesArchived: Boolean,
)

private fun read(segment: PrayerSegment, search: String = "", isSessionUnlocked: Boolean = false) =
    Read(segment, search, setOf(TAG_ID), isSessionUnlocked, includesArchived = false)

private fun prayer(id: Long) = samplePrayer(id, "Prayer $id", "Card")

private fun tag(id: Long = TAG_ID, name: String = "Family", isSystem: Boolean = false) =
    PrayerTagRecord(id, name, "#B84040", isSystem = isSystem, createdAtTicks = 0, updatedAtTicks = 0)

/** Stands for both stores, and records each call into them. */
private class FakeStores {
    var tags = listOf(tag(1, "Other"), tag())
    var items = listOf(prayer(1), prayer(2))
    val reads = mutableListOf<Read>()
    val tagReads = mutableListOf<Boolean>()
    val writes = mutableListOf<String>()
    var tagReadFailure: Exception? = null
    var readFailure: Exception? = null
    var writeFailure: Exception? = null
    var rebuilds = 0

    /** Runs inside a read, before it returns. */
    var duringRead: (Read) -> Unit = {}

    fun readTags(isSessionUnlocked: Boolean): List<TagSummary> {
        tagReads += isSessionUnlocked
        tagReadFailure?.let { throw it }
        return tags.map { TagSummary(it, 0) }
    }

    fun read(
        segment: PrayerSegment,
        search: String,
        tagIds: Set<Long>,
        isSessionUnlocked: Boolean,
        includesArchived: Boolean,
    ): List<PrayerListItem> {
        val read = Read(segment, search, tagIds, isSessionUnlocked, includesArchived)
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
class TagPrayersViewModelTests {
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

    private fun model(savedState: SavedStateHandle = SavedStateHandle()) = TagPrayersViewModel(
        tagId = TAG_ID,
        savedState = savedState,
        session = session,
        hidesPrayer = { it in hiddenPrayers },
        readTags = store::readTags,
        readPrayers = store::read,
        markAnswered = { id, now -> store.write("answered $id $now") },
        markActive = { id, now -> store.write("active $id $now") },
        delete = { id -> store.write("delete $id") },
        deleteTag = { id -> store.write("deleteTag $id") },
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

    private fun TestScope.unlock() {
        session.toggle()
        advanceUntilIdle()
    }

    private fun TestScope.loaded(savedState: SavedStateHandle = SavedStateHandle()): TagPrayersViewModel {
        val model = model(savedState)
        advanceUntilIdle()
        store.reads.clear()
        store.tagReads.clear()
        return model
    }

    private val TagPrayersViewModel.items: List<PrayerListItem>
        get() = (state.value.rows as PrayerRows.Loaded).items

    @Test
    fun theFirstReadIsThisTagsActivePrayersWithNoSearchAndTheSessionLocked() = runTest(main) {
        val model = model()
        assertEquals(PrayerRows.Loading, model.state.value.rows)
        assertNull(model.state.value.tag)

        advanceUntilIdle()

        assertEquals(tag(), model.state.value.tag)
        assertEquals(PrayerSegment.Active, model.state.value.segment)
        assertEquals("", model.searchText)
        assertEquals(listOf(false), store.tagReads)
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
        assertEquals(listOf(false, false, false), store.tagReads)
        assertEquals(PrayerRows.Loaded(store.items, PrayerSegment.All, "peace"), model.state.value.rows)
    }

    @Test
    fun anOlderReadNeverReplacesTheRowsOfANewerQuery() = runTest(main) {
        val model = loaded()
        val seen = mutableListOf<TagPrayersUiState>()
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
    fun aPrayerDeleteAsksFirstAndThenDeletesAndReadsAgain() = runTest(main) {
        val model = loaded()

        model.requestDelete(2)
        assertEquals(prayer(2), model.state.value.deleting)
        model.dismissDelete()
        model.confirmDelete()
        advanceUntilIdle()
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
        assertFalse(model.state.value.isClosed)
    }

    @Test
    fun aTagDeleteAsksFirstAndThenDeletesClosesAndReadsNothingMore() = runTest(main) {
        val model = loaded()

        model.requestTagDelete()
        assertTrue(model.state.value.isAskingTagDelete)
        model.dismissTagDelete()
        model.confirmTagDelete()
        advanceUntilIdle()
        assertEquals(emptyList<String>(), store.writes)
        assertFalse(model.state.value.isClosed)

        model.requestTagDelete()
        model.confirmTagDelete()
        advanceUntilIdle()

        assertEquals(listOf("deleteTag $TAG_ID"), store.writes)
        assertEquals(R.string.tag_deleted, model.state.value.result)
        assertTrue(model.state.value.isClosed)
        assertFalse(model.state.value.isAskingTagDelete)

        model.reload()
        advanceUntilIdle()

        assertEquals(emptyList<Read>(), store.reads)
        assertEquals(emptyList<Boolean>(), store.tagReads)
        // A tag holds no reminder.
        assertEquals(0, store.rebuilds)
    }

    @Test
    fun aReadThatRunsWhileTheTagIsDeletedDoesNotCloseThePageEarly() = runTest(main) {
        val model = loaded()
        val seen = mutableListOf<TagPrayersUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(seen) }

        model.requestTagDelete()
        model.confirmTagDelete()
        store.tags = emptyList()
        model.reload()
        advanceUntilIdle()

        assertTrue(seen.none { it.isClosed && it.result != R.string.tag_deleted })
        assertEquals(R.string.tag_deleted, model.state.value.result)
    }

    @Test
    fun aFailedPrayerChangeReportsItsMessageWithNoResultAndReadsAgain() = runTest(main) {
        val model = loaded()
        store.writeFailure = IllegalStateException("The disk is full")

        model.setAnswered(1, answered = true)
        advanceUntilIdle()

        assertEquals(
            TagPrayersFailure(R.string.couldnt_update_prayer, ChangeFailure("The disk is full")),
            model.state.value.failure,
        )
        assertNull(model.state.value.result)
        assertEquals(1, store.reads.size)
        assertEquals(store.items, model.items)
        model.failureShown()
        assertNull(model.state.value.failure)

        store.writeFailure = IllegalStateException()
        model.requestDelete(1)
        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(
            TagPrayersFailure(R.string.couldnt_update_prayer, ChangeFailure(null)),
            model.state.value.failure,
        )
        assertNull(model.state.value.result)
        assertEquals(2, store.reads.size)
        assertEquals(0, store.rebuilds)
    }

    @Test
    fun aFailedTagDeleteReportsItKeepsThePageAndReadsAgain() = runTest(main) {
        val model = loaded()
        store.writeFailure = IllegalStateException("The disk is full")

        model.requestTagDelete()
        model.confirmTagDelete()
        advanceUntilIdle()

        assertEquals(
            TagPrayersFailure(R.string.couldnt_delete_tag, ChangeFailure("The disk is full")),
            model.state.value.failure,
        )
        assertNull(model.state.value.result)
        assertFalse(model.state.value.isClosed)
        assertEquals(1, store.reads.size)

        model.reload()
        advanceUntilIdle()

        assertEquals(2, store.reads.size)
    }

    @Test
    fun aCancelledChangeIsNotReportedAsAFailure() = runTest(main) {
        val model = loaded()
        store.writeFailure = CancellationException()

        model.setAnswered(1, answered = true)
        model.requestTagDelete()
        model.confirmTagDelete()
        advanceUntilIdle()

        assertNull(model.state.value.failure)
        assertNull(model.state.value.result)
    }

    @Test
    fun aFailedReadOfEitherStoreShowsItAndARetryReadsAgain() = runTest(main) {
        store.tagReadFailure = IllegalStateException()
        val model = model()
        advanceUntilIdle()
        assertEquals(PrayerRows.Failed, model.state.value.rows)
        assertNull(model.state.value.tag)
        assertFalse(model.state.value.isClosed)

        store.tagReadFailure = null
        model.reload()
        advanceUntilIdle()
        assertEquals(store.items, model.items)

        store.readFailure = IllegalStateException()
        model.reload()
        advanceUntilIdle()

        assertEquals(PrayerRows.Failed, model.state.value.rows)
        assertEquals("A later failed read keeps the title", tag(), model.state.value.tag)
        assertFalse(model.state.value.isClosed)
    }

    @Test
    fun aPersonsTagCanBeDeletedAndTheSystemTagCannot() = runTest(main) {
        val person = loaded()
        assertTrue(person.state.value.canDelete)

        store.tags = listOf(tag(name = "Recently Notified", isSystem = true))
        val system = loaded()

        assertFalse(system.state.value.canDelete)
        system.requestTagDelete()
        system.confirmTagDelete()
        advanceUntilIdle()
        assertFalse(system.state.value.isAskingTagDelete)
        assertEquals(emptyList<String>(), store.writes)
    }

    @Test
    fun aReadWithoutTheTagClosesThePage() = runTest(main) {
        val model = loaded()
        store.tags = listOf(tag(1, "Other"))

        model.reload()
        advanceUntilIdle()

        assertTrue(model.state.value.isClosed)
        assertNull(model.state.value.result)
        assertEquals(emptyList<Read>(), store.reads)
    }

    @Test
    fun theSegmentTheSearchTextAndBothDeleteQuestionsSurviveInSavedState() = runTest(main) {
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

        restored.dismissDelete()
        restored.requestTagDelete()

        assertTrue(model(savedState).state.value.isAskingTagDelete)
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
    fun anUnlockReadsTheTagAndItsPrayersAgainWithTheSameSearchAndSegment() = runTest(main) {
        val model = loaded()
        model.select(PrayerSegment.All)
        model.search("peace")
        advanceUntilIdle()
        store.reads.clear()
        store.tagReads.clear()

        unlock()

        assertEquals(listOf(true), store.tagReads)
        assertEquals(listOf(read(PrayerSegment.All, "peace", isSessionUnlocked = true)), store.reads)
        assertTrue((model.state.value.rows as PrayerRows.Loaded).isSessionUnlocked)
        assertEquals("peace", model.searchText)
        assertEquals(PrayerSegment.All, model.state.value.segment)
    }

    @Test
    fun aLockDropsTheUnlockedRowsBeforeTheLockedReadAndKeepsTheDeleteQuestionUntilThen() = runTest(main) {
        val model = loaded()
        unlock()
        model.requestDelete(1)
        var duringLockedRead: TagPrayersUiState? = null
        store.duringRead = { duringLockedRead = model.state.value }
        store.items = listOf(prayer(2))

        session.relock()
        advanceUntilIdle()

        assertEquals(PrayerRows.Loading, duringLockedRead?.rows)
        assertEquals(1L, duringLockedRead?.deletingId)
        assertEquals(store.items, model.items)
        assertNull(model.state.value.deletingId)
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDropped() = runTest(main) {
        val model = loaded()
        val seen = mutableListOf<TagPrayersUiState>()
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
