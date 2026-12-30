package com.multithreadedllc.prayercards.collections

import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionDeleteOption
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionError
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionDeleteModelTests {
    @get:Rule
    internal val main = MainDispatcherRule()

    private val announced = mutableListOf<Int>()
    private var rebuilds = 0

    private fun model(calls: FakeCollectionCalls, io: CoroutineDispatcher = main.dispatcher) =
        CollectionDeleteModel(calls, io, { rebuilds++ }) { announced += it }

    private fun church() = FakeCollectionCalls(collection(7, "Church"))

    private fun asked(calls: FakeCollectionCalls, id: Long = 7) = model(calls).also {
        it.start(id)
        main.idle()
    }

    @Test
    fun theQuestionNamesTheStoredCollection() {
        val model = asked(church())

        assertEquals(CollectionDeleteState.Asking(7, "Church"), model.state.value)
    }

    @Test
    fun eitherChoiceDeletesAsAnUnverifiedLockedSessionAndAnnounces() {
        for (option in CollectionDeleteOption.entries) {
            announced.clear()
            rebuilds = 0
            val calls = church()
            val model = asked(calls)

            model.delete(option)
            main.idle()

            assertEquals(listOf("delete 7 $option verified=false unlocked=false"), calls.writes)
            assertEquals(listOf(R.string.collection_deleted), announced)
            assertEquals(1, rebuilds)
            assertEquals(CollectionDeleteState.Ended(7, isDeleted = true), model.state.value)
        }
    }

    @Test
    fun aRefusedDeleteAllSaysThatTheCollectionHasProtectedCards() {
        val calls = church()
        val model = asked(calls)
        val refusal = ProtectionError.OwnerVerificationRequired()
        calls.writeFailure = refusal

        model.delete(CollectionDeleteOption.DeleteAll)
        main.idle()

        assertEquals(
            CollectionDeleteState.Failed(7, refusal.localizedMessage, hasProtectedCards = true),
            model.state.value,
        )
        assertEquals(emptyList<Int>(), announced)
        assertEquals(0, rebuilds)

        model.end()
        assertEquals(CollectionDeleteState.Ended(7, isDeleted = false), model.state.value)
    }

    @Test
    fun aFailedDeleteShowsTheErrorsMessage() {
        val calls = church()
        val model = asked(calls)
        calls.writeFailure = IllegalStateException("The disk is full")

        model.delete(CollectionDeleteOption.UnassignCards)
        main.idle()

        assertEquals(CollectionDeleteState.Failed(7, "The disk is full"), model.state.value)
        assertEquals(emptyList<Int>(), announced)
        assertEquals(0, rebuilds)
    }

    @Test
    fun cancelWritesNothing() {
        val calls = church()
        val model = asked(calls)

        model.end()

        assertEquals(CollectionDeleteState.Ended(7, isDeleted = false), model.state.value)
        assertEquals(emptyList<String>(), calls.writes)
        assertEquals(0, rebuilds)
    }

    @Test
    fun aSystemAProtectedOrAMissingCollectionEndsWithNoQuestion() {
        for (id in refusedIds) {
            val calls = FakeCollectionCalls(*refusedCollections.toTypedArray())
            val model = asked(calls, id)

            assertEquals(CollectionDeleteState.Ended(id, isDeleted = false), model.state.value)
            model.delete(CollectionDeleteOption.DeleteAll)
            main.idle()
            assertEquals(emptyList<String>(), calls.writes)
        }
    }

    @Test
    fun aFailedReadShowsItsMessageAndWritesNothing() {
        val calls = church().apply { readFailure = IllegalStateException("No such table") }

        val model = asked(calls)

        assertEquals(CollectionDeleteState.Failed(7, "No such table"), model.state.value)
        model.delete(CollectionDeleteOption.DeleteAll)
        main.idle()
        assertEquals(emptyList<String>(), calls.writes)
    }

    @Test
    fun aSecondChoiceWhileOneRunsWritesNothing() {
        val calls = church()
        val model = asked(calls)

        model.delete(CollectionDeleteOption.UnassignCards)
        model.delete(CollectionDeleteOption.DeleteAll)
        model.end()
        main.idle()

        assertEquals(listOf("delete 7 UnassignCards verified=false unlocked=false"), calls.writes)
        assertEquals(CollectionDeleteState.Ended(7, isDeleted = true), model.state.value)
    }

    @Test
    fun aDeleteThatStartedFinishesWhenTheScreenClosesWhileItRuns() {
        val calls = church()
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val model = model(calls, io)
        model.start(7)
        main.runCurrent()
        io.scheduler.advanceUntilIdle()
        main.idle()
        model.delete(CollectionDeleteOption.DeleteAll)
        main.runCurrent()

        model.viewModelScope.cancel()
        io.scheduler.advanceUntilIdle()
        main.idle()

        assertEquals(1, calls.writes.size)
        assertEquals(1, rebuilds)
        assertEquals(listOf(R.string.collection_deleted), announced)
    }

    @Test
    fun startingTheSameFlowAgainKeepsItAndOneAfterAResetReadsAgain() {
        val calls = church()
        val model = asked(calls)
        calls.stored = listOf(collection(7, "Chapel"))

        model.start(7)
        main.idle()
        assertEquals(CollectionDeleteState.Asking(7, "Church"), model.state.value)

        model.end()
        model.reset()
        model.start(7)
        main.idle()
        assertEquals(CollectionDeleteState.Asking(7, "Chapel"), model.state.value)
    }
}
