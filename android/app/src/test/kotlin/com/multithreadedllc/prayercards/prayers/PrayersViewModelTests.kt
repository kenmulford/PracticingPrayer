package com.multithreadedllc.prayercards.prayers

import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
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
)

private fun read(segment: PrayerSegment, search: String = "") =
    Read(segment, search, isSessionUnlocked = false, includesArchived = false)

private fun prayer(id: Long, title: String = "Prayer $id") = samplePrayer(id, title, "Card")

/** Stands for the store, and records each call into it. */
private class FakePrayers {
    val reads = mutableListOf<Read>()
    val writes = mutableListOf<String>()
    var items = listOf(prayer(1), prayer(2))
    var readFailure: Exception? = null
    var writeFailure: Exception? = null

    /** Runs inside a read, before it returns. */
    var duringRead: (Read) -> Unit = {}

    fun read(
        segment: PrayerSegment,
        search: String,
        isSessionUnlocked: Boolean,
        includesArchived: Boolean,
    ): List<PrayerListItem> {
        val read = Read(segment, search, isSessionUnlocked, includesArchived)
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

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    private fun model(savedState: SavedStateHandle = SavedStateHandle()) = PrayersViewModel(
        savedState = savedState,
        readPrayers = store::read,
        markAnswered = { id, now -> store.write("answered $id $now") },
        markActive = { id, now -> store.write("active $id $now") },
        delete = { id -> store.write("delete $id") },
        dispatcher = io,
        now = { NOW },
    )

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

        model.requestDelete(2)
        store.items = listOf(prayer(1))
        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(listOf("delete 2"), store.writes)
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
}
