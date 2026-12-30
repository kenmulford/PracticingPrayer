package com.multithreadedllc.prayercards.tags

import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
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

private fun tag(id: Long, name: String = "Tag $id") = TagSummary(
    PrayerTagRecord(
        id = id,
        name = name,
        color = "#112233",
        isSystem = false,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    prayerCount = 0,
)

/** Stands for the store, and records each call into it. */
private class FakeTags {
    /** The session flag of each read. */
    val reads = mutableListOf<Boolean>()
    val deletes = mutableListOf<Long>()
    var tags = listOf(tag(1), tag(2))
    var readFailure: Exception? = null
    var deleteFailure: Exception? = null

    /** Runs inside a read, before it returns or fails. */
    var duringRead: () -> Unit = {}

    fun read(isSessionUnlocked: Boolean): List<TagSummary> {
        reads += isSessionUnlocked
        val result = tags
        val failure = readFailure
        duringRead()
        failure?.let { throw it }
        return result
    }

    fun delete(id: Long) {
        deleteFailure?.let { throw it }
        deletes += id
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TagsViewModelTests {
    private val main = StandardTestDispatcher()

    // A second dispatcher on the same clock, so that a move to it is a real dispatch.
    private val io = StandardTestDispatcher(main.scheduler)
    private val store = FakeTags()
    private val session = ConfidentialSession(
        authenticator = { DeviceOwnerAuthOutcome.Success },
        scope = CoroutineScope(main),
        announce = {},
    )

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    private fun model(savedState: SavedStateHandle = SavedStateHandle()) = TagsViewModel(
        savedState = savedState,
        session = session,
        readTags = store::read,
        delete = store::delete,
        dispatcher = io,
    )

    private fun TestScope.unlock() {
        session.toggle()
        advanceUntilIdle()
    }

    private fun TestScope.loaded(savedState: SavedStateHandle = SavedStateHandle()): TagsViewModel {
        val model = model(savedState)
        advanceUntilIdle()
        store.reads.clear()
        return model
    }

    private fun TestScope.record(model: TagsViewModel): List<TagsUiState> {
        val seen = mutableListOf<TagsUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(seen) }
        return seen
    }

    @Test
    fun theFirstReadIsMadeWithTheSessionLockedAndShowsLoadingUntilItReturns() = runTest(main) {
        val model = model()
        assertEquals(TagRows.Loading, model.state.value.rows)

        advanceUntilIdle()

        assertEquals(listOf(false), store.reads)
        assertEquals(TagRows.Loaded(store.tags), model.state.value.rows)
    }

    @Test
    fun aReloadKeepsTheShownRowsUntilItsReadReturns() = runTest(main) {
        val model = loaded()
        val shown = model.state.value.rows
        store.tags = listOf(tag(3))

        model.reload()
        assertEquals(shown, model.state.value.rows)
        advanceUntilIdle()

        assertEquals(TagRows.Loaded(listOf(tag(3))), model.state.value.rows)
        assertEquals(listOf(false), store.reads)
    }

    @Test
    fun theReadAndTheDeleteRunOnTheInjectedDispatcher() = runTest(main) {
        // A clock of its own, so that nothing on it runs with the main dispatcher's work.
        val other = StandardTestDispatcher(TestCoroutineScheduler())
        val model = TagsViewModel(SavedStateHandle(), session, store::read, store::delete, other)
        advanceUntilIdle()
        assertTrue(store.reads.isEmpty())
        other.scheduler.advanceUntilIdle()
        advanceUntilIdle()
        assertEquals(TagRows.Loaded(store.tags), model.state.value.rows)

        model.requestDelete(1)
        model.confirmDelete()
        advanceUntilIdle()

        assertTrue(store.deletes.isEmpty())
        other.scheduler.advanceUntilIdle()
        assertEquals(listOf(1L), store.deletes)
    }

    @Test
    fun aFailedReadShowsItAndARetryReadsAgain() = runTest(main) {
        store.readFailure = IllegalStateException()
        val model = model()
        advanceUntilIdle()
        assertEquals(TagRows.Failed, model.state.value.rows)

        store.readFailure = null
        model.reload()
        advanceUntilIdle()

        assertEquals(TagRows.Loaded(store.tags), model.state.value.rows)
        assertEquals(listOf(false, false), store.reads)
    }

    @Test
    fun theRowsOfAnOlderReadNeverReplaceTheNewerOnes() = runTest(main) {
        val model = loaded()
        val seen = record(model)
        val older = listOf(tag(3, "Older"))
        val newer = listOf(tag(4, "Newer"))
        store.tags = older
        // A second read is asked for while the first of the two is still running.
        store.duringRead = {
            if (store.tags == older) {
                store.tags = newer
                model.reload()
            }
        }

        model.reload()
        advanceUntilIdle()

        assertTrue("$seen", seen.none { it.rows == TagRows.Loaded(older) })
        assertEquals(TagRows.Loaded(newer), model.state.value.rows)
    }

    @Test
    fun anOlderReadThatFailsSaysNothing() = runTest(main) {
        val model = loaded()
        val seen = record(model)
        store.readFailure = IllegalStateException()
        store.duringRead = {
            if (store.readFailure != null) {
                store.readFailure = null
                model.reload()
            }
        }

        model.reload()
        advanceUntilIdle()

        assertTrue("$seen", seen.none { it.rows == TagRows.Failed })
    }

    @Test
    fun aDeleteAsksFirstAndThenDeletesAndReadsAgain() = runTest(main) {
        val model = loaded()

        model.requestDelete(2)
        assertEquals(tag(2), model.state.value.deleting)
        model.dismissDelete()
        advanceUntilIdle()
        assertNull(model.state.value.deleting)
        assertEquals(emptyList<Long>(), store.deletes)

        model.requestDelete(2)
        store.tags = listOf(tag(1))
        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(listOf(2L), store.deletes)
        assertNull(model.state.value.deletingId)
        assertEquals(TagRows.Loaded(listOf(tag(1))), model.state.value.rows)
        assertEquals(R.string.tag_deleted, model.state.value.result)
        model.resultShown()
        assertNull(model.state.value.result)
    }

    @Test
    fun aConfirmWithNoQuestionOpenDeletesNothing() = runTest(main) {
        val model = loaded()

        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(emptyList<Long>(), store.deletes)
        assertEquals(emptyList<Boolean>(), store.reads)
    }

    @Test
    fun aFailedDeleteReportsItsMessageWithNoResultAndReadsAgain() = runTest(main) {
        val model = loaded()
        store.deleteFailure = IllegalStateException("The disk is full")

        model.requestDelete(1)
        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
        assertNull(model.state.value.result)
        assertEquals(listOf(false), store.reads)
        assertEquals(TagRows.Loaded(store.tags), model.state.value.rows)
        model.failureShown()
        assertNull(model.state.value.failure)

        store.deleteFailure = IllegalStateException()
        model.requestDelete(1)
        model.confirmDelete()
        advanceUntilIdle()

        assertEquals(ChangeFailure(null), model.state.value.failure)
    }

    @Test
    fun aCancelledDeleteIsNotReportedAsAFailure() = runTest(main) {
        val model = loaded()
        store.deleteFailure = CancellationException()

        model.requestDelete(1)
        model.confirmDelete()
        advanceUntilIdle()

        assertNull(model.state.value.failure)
        assertNull(model.state.value.result)
    }

    @Test
    fun theDeleteQuestionIsRestoredFromSavedState() = runTest(main) {
        val savedState = SavedStateHandle()
        loaded(savedState).requestDelete(2)

        val restored = model(savedState)
        assertNull(restored.state.value.deleting)
        advanceUntilIdle()

        assertEquals(tag(2), restored.state.value.deleting)
    }

    @Test
    fun theDeleteQuestionGoesWithATagThatIsNoLongerListed() = runTest(main) {
        val model = loaded()
        model.requestDelete(2)

        store.tags = listOf(tag(1))
        model.reload()
        advanceUntilIdle()

        assertNull(model.state.value.deletingId)
    }

    @Test
    fun anUnlockReadsTheCountsAgainWithTheSessionUnlocked() = runTest(main) {
        val model = loaded()
        val counted = listOf(tag(1).copy(prayerCount = 2))
        store.tags = counted

        unlock()

        assertEquals(listOf(true), store.reads)
        assertEquals(TagRows.Loaded(counted, isSessionUnlocked = true), model.state.value.rows)
    }

    @Test
    fun aLockDropsTheUnlockedCountsBeforeTheLockedReadReturns() = runTest(main) {
        val model = loaded()
        unlock()
        model.requestDelete(2)
        var duringLockedRead: TagsUiState? = null
        store.duringRead = { duringLockedRead = model.state.value }

        session.relock()
        advanceUntilIdle()

        assertEquals(TagRows.Loading, duringLockedRead?.rows)
        assertNull(duringLockedRead?.deleting)
        assertEquals(TagRows.Loaded(store.tags), model.state.value.rows)
        assertEquals(tag(2), model.state.value.deleting)
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDropped() = runTest(main) {
        val model = loaded()
        val seen = record(model)
        store.duringRead = { if (store.reads.last()) session.relock() }

        unlock()

        assertFalse(seen.any { (it.rows as? TagRows.Loaded)?.isSessionUnlocked == true })
        assertEquals(TagRows.Loaded(store.tags), model.state.value.rows)
    }

    @Test
    fun aFailedReadAfterALockShowsFailedAndNoUnlockedCount() = runTest(main) {
        val model = loaded()
        unlock()
        store.readFailure = IllegalStateException()

        session.relock()
        advanceUntilIdle()

        assertEquals(TagRows.Failed, model.state.value.rows)
    }
}
