package com.multithreadedllc.prayercards.collections

import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionDeleteOption
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionDeleteModelTests {
    @get:Rule
    internal val main = MainDispatcherRule()

    @get:Rule
    internal val db = CollectionDatabase()

    private val announced = mutableListOf<Int>()
    private var rebuilds = 0
    private val owner by lazy { TestSession(main) }

    private fun model(calls: CollectionCalls, io: CoroutineDispatcher = main.dispatcher) =
        CollectionDeleteModel(calls, owner.session, io, { rebuilds++ }) { announced += it }

    private fun church() = FakeCollectionCalls(collection(7, "Church"))

    private fun asked(calls: CollectionCalls, id: Long = 7) = model(calls).also {
        it.start(id)
        main.idle()
    }

    private fun CollectionDeleteModel.settle(option: CollectionDeleteOption = CollectionDeleteOption.DeleteAll) {
        delete(option)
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
    fun aSystemAHiddenOrAMissingCollectionEndsWithNoQuestion() {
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

    /** A collection with one card, which the delete tests read back. */
    private fun seeded(
        mode: CardProtectionMode,
        cardMode: CardProtectionMode = CardProtectionMode.Unprotected,
    ): Pair<Long, Long> {
        val id = db.collection("Doomed", mode)
        return id to db.card("In Doomed", id, cardMode)
    }

    @Test
    fun aProtectedCollectionIsDeletedOnceTheOwnerCheckPasses() {
        for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
            owner.unlock()
            announced.clear()
            rebuilds = 0
            val (id, card) = seeded(mode)
            val model = asked(db.calls, id)
            var announcedAtPrompt: List<Int>? = null
            owner.duringPrompt = { announcedAtPrompt = announced.toList() }

            model.settle()

            assertEquals(emptyList<Int>(), announcedAtPrompt)
            assertEquals(listOf(R.string.delete_protected_collection), owner.prompts)
            assertEquals(listOf(R.string.collection_deleted), announced)
            assertEquals(1, rebuilds)
            assertNull(db.stored(id))
            assertNull(db.storedCard(card))
            assertEquals(CollectionDeleteState.Ended(id, isDeleted = true), model.state.value)
            owner.session.relock()
            main.idle()
        }
    }

    @Test
    fun aRefusedOwnerCheckDeletesNothing() {
        owner.unlock()
        val (id, card) = seeded(CardProtectionMode.Hidden)
        val model = asked(db.calls, id)
        owner.outcome = DeviceOwnerAuthOutcome.Failed

        model.settle()

        assertEquals(CollectionDeleteState.Ended(id, isDeleted = false), model.state.value)
        assertEquals(emptyList<Int>(), announced)
        assertEquals(0, rebuilds)
        assertNotNull(db.stored(id))
        assertNotNull(db.storedCard(card))
    }

    @Test
    fun aDeleteThatThrowsAfterTheCheckShowsItAndAnnouncesNothing() {
        val (id, card) = seeded(CardProtectionMode.LockedVisible)
        val failing = object : CollectionCalls by db.calls {
            override fun delete(
                id: Long,
                option: CollectionDeleteOption,
                ownerVerified: Boolean,
                isSessionUnlocked: Boolean,
            ) = error("The disk is full")
        }
        val model = asked(failing, id)

        model.settle()

        assertEquals(CollectionDeleteState.Failed(id, "The disk is full"), model.state.value)
        assertEquals(emptyList<Int>(), announced)
        assertEquals(0, rebuilds)
        assertNotNull(db.stored(id))
        assertNotNull(db.storedCard(card))
    }

    @Test
    fun anUnprotectedCollectionIsDeletedWithNoOwnerCheck() {
        val (id, card) = seeded(CardProtectionMode.Unprotected)
        val model = asked(db.calls, id)

        model.settle(CollectionDeleteOption.UnassignCards)

        assertEquals(emptyList<Int>(), owner.prompts)
        assertEquals(listOf(R.string.collection_deleted), announced)
        assertNull(db.stored(id))
        assertNotNull(db.storedCard(card))
    }

    @Test
    fun deleteAllWithAProtectedCardAsksForNoCheckWhileUnlocked() {
        owner.unlock()
        val (id, card) = seeded(CardProtectionMode.Unprotected, CardProtectionMode.Hidden)
        val model = asked(db.calls, id)

        model.settle()

        assertEquals(emptyList<Int>(), owner.prompts)
        assertNull(db.stored(id))
        assertNull(db.storedCard(card))
    }

    @Test
    fun deleteAllWithAProtectedCardAsksAtOnceWhileLockedAndDeletesOncePassed() {
        val (id, card) = seeded(CardProtectionMode.Unprotected, CardProtectionMode.LockedVisible)
        val model = asked(db.calls, id)

        model.settle()

        assertEquals(listOf(R.string.delete_protected_cards), owner.prompts)
        assertEquals(CollectionDeleteState.Ended(id, isDeleted = true), model.state.value)
        assertEquals(listOf(R.string.collection_deleted), announced)
        assertEquals(1, rebuilds)
        assertNull(db.stored(id))
        assertNull(db.storedCard(card))
    }

    @Test
    fun deleteAllWithAProtectedCardAndARefusedCheckWritesNothing() {
        val (id, card) = seeded(CardProtectionMode.Unprotected, CardProtectionMode.LockedVisible)
        val model = asked(db.calls, id)
        owner.outcome = DeviceOwnerAuthOutcome.Failed

        model.settle()

        assertEquals(listOf(R.string.delete_protected_cards), owner.prompts)
        assertEquals(CollectionDeleteState.Ended(id, isDeleted = false), model.state.value)
        assertEquals(emptyList<Int>(), announced)
        assertEquals(0, rebuilds)
        assertNotNull(db.stored(id))
        assertNotNull(db.storedCard(card))
    }

    @Test
    fun aSecondChoiceWhileTheOwnerCheckIsOpenWritesNothing() {
        val (id, card) = seeded(CardProtectionMode.LockedVisible)
        val model = asked(db.calls, id)
        val held = CompletableDeferred<Unit>()
        owner.held = held

        model.settle()
        assertEquals(CollectionDeleteState.Deleting(id), model.state.value)
        model.settle(CollectionDeleteOption.UnassignCards)
        held.complete(Unit)
        main.idle()

        assertEquals(1, owner.prompts.size)
        assertEquals(1, rebuilds)
        assertNull(db.storedCard(card))
    }

    @Test
    fun aLockedCollectionIsAskedAboutByNameWhileLocked() {
        val id = db.collection("Counseling", CardProtectionMode.LockedVisible)

        val model = asked(db.calls, id)

        assertEquals(CollectionDeleteState.Asking(id, "Counseling", isProtected = true), model.state.value)
    }

    @Test
    fun aRelockDropsAPendingHiddenCollectionOnly() {
        for (mode in CardProtectionMode.entries) {
            owner.unlock()
            val id = db.collection("Box $mode", mode)
            val model = asked(db.calls, id)
            val question = model.state.value

            owner.session.relock()
            main.idle()

            val expected = if (mode == CardProtectionMode.Hidden) {
                CollectionDeleteState.Ended(id, isDeleted = false)
            } else {
                question
            }
            assertEquals("$mode", expected, model.state.value)
            assertNotNull(db.stored(id))
        }
    }

    @Test
    fun aRelockDropsAQuestionWhoseCollectionTurnedHiddenSinceItWasRead() {
        owner.unlock()
        val id = db.collection("Church")
        val model = asked(db.calls, id)
        db.calls.setProtection(id, true, CardProtectionMode.Hidden, LocalDateTime.of(2026, 3, 11, 9, 0), false)

        owner.session.relock()
        main.idle()

        assertEquals(CollectionDeleteState.Ended(id, isDeleted = false), model.state.value)
    }
}
