package com.multithreadedllc.prayercards.collections

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionDeleteOption
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionError
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Runs what a model starts only when a test asks it to. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class MainDispatcherRule : TestWatcher() {
    val dispatcher = StandardTestDispatcher()

    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()

    fun idle() = dispatcher.scheduler.advanceUntilIdle()

    fun runCurrent() = dispatcher.scheduler.runCurrent()
}

/** Records the writes and leaves the collections as they are. */
internal class FakeCollectionCalls(vararg collections: CardBoxRecord) : CollectionCalls {
    var stored = collections.toList()
    val writes = mutableListOf<String>()
    var readFailure: Exception? = null
    var writeFailure: Exception? = null

    override fun collections(): List<CardBoxRecord> {
        readFailure?.let { throw it }
        return stored
    }

    override fun create(name: String, now: LocalDateTime, isSessionUnlocked: Boolean) =
        write("create '$name' unlocked=$isSessionUnlocked")

    override fun rename(id: Long, name: String, now: LocalDateTime, isSessionUnlocked: Boolean) =
        write("rename $id '$name' unlocked=$isSessionUnlocked")

    override fun delete(id: Long, option: CollectionDeleteOption, ownerVerified: Boolean, isSessionUnlocked: Boolean) =
        write("delete $id $option verified=$ownerVerified unlocked=$isSessionUnlocked")

    private fun write(call: String) {
        writeFailure?.let { throw it }
        writes += call
    }
}

internal fun collection(
    id: Long,
    name: String,
    isSystem: Boolean = false,
    protectAllCards: Boolean = false,
    mode: CardProtectionMode = CardProtectionMode.Unprotected,
) = CardBoxRecord(
    id = id,
    name = name,
    isSystem = isSystem,
    systemKey = null,
    sortOrder = 0,
    protectAllCards = protectAllCards,
    cardProtectionMode = mode,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

/** The collections that are neither edited nor deleted, and an id that no collection has. */
internal val refusedCollections = listOf(
    collection(1, "System", isSystem = true),
    collection(2, "Locked away", protectAllCards = true, mode = CardProtectionMode.LockedVisible),
    collection(3, "Hidden away", protectAllCards = true, mode = CardProtectionMode.Hidden),
)
internal val refusedIds = refusedCollections.map { it.id } + 99L

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionEditorModelTests {
    @get:Rule
    internal val main = MainDispatcherRule()

    private val announced = mutableListOf<Int>()
    private var rebuilds = 0

    private fun editor(
        id: Long?,
        calls: FakeCollectionCalls,
        savedState: SavedStateHandle = SavedStateHandle(),
        io: CoroutineDispatcher = main.dispatcher,
    ) = CollectionEditorModel(id, savedState, calls, io, { rebuilds++ }) { announced += it }

    private fun opened(id: Long, calls: FakeCollectionCalls, savedState: SavedStateHandle = SavedStateHandle()) =
        editor(id, calls, savedState).also {
            it.load()
            main.idle()
        }

    @Test
    fun aNewCollectionOpensEmptyAndUnchangedWithSaveOff() {
        val state = editor(null, FakeCollectionCalls()).state.value

        assertTrue(state.isNew)
        assertTrue(state.isRead)
        assertFalse(state.isLoading)
        assertEquals("", state.name)
        assertFalse(state.isChanged)
        assertFalse(state.canSave)
    }

    @Test
    fun theStoredNameOpensUnchangedAndSaveWaitsForTheRead() {
        val model = editor(7, FakeCollectionCalls(collection(7, "Church")))
        model.load()

        assertTrue(model.state.value.isLoading)
        assertFalse(model.state.value.canSave)

        main.idle()
        val state = model.state.value
        assertFalse(state.isLoading)
        assertEquals("Church", state.name)
        assertFalse(state.isChanged)
        assertTrue(state.canSave)

        model.changeName("Church ")
        assertTrue(model.state.value.isChanged)
        model.changeName("Church")
        assertFalse(model.state.value.isChanged)
    }

    @Test
    fun saveNeedsATrimmedNameOfOneToFiftyCharacters() {
        val model = editor(null, FakeCollectionCalls())

        for (name in listOf("", "   ", "\u00A0\t\n", "\u0085", "a".repeat(51))) {
            model.changeName(name)
            assertFalse(name, model.state.value.canSave)
        }
        // A character is what a reader sees, so an accent written apart adds none.
        for (name in listOf("a", "a".repeat(50), "  " + "a".repeat(50) + "  ", "e\u0301".repeat(50))) {
            model.changeName(name)
            assertTrue(name, model.state.value.canSave)
        }
    }

    @Test
    fun savingANewCollectionCreatesItAnnouncesAndCloses() {
        val calls = FakeCollectionCalls()
        val model = editor(null, calls)
        model.changeName("Ministry")

        model.save()
        main.idle()

        assertEquals(listOf("create 'Ministry' unlocked=false"), calls.writes)
        assertEquals(1, rebuilds)
        assertEquals(listOf(R.string.collection_saved), announced)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun aDifferentNameIsRenamed() {
        val calls = FakeCollectionCalls(collection(7, "Church"))
        val model = opened(7, calls)
        model.changeName("Chapel")

        model.save()
        main.idle()

        assertEquals(listOf("rename 7 'Chapel' unlocked=false"), calls.writes)
        assertEquals(1, rebuilds)
        assertEquals(listOf(R.string.collection_saved), announced)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun anUnchangedSaveWritesNothingButStillAnnouncesAndCloses() {
        val calls = FakeCollectionCalls(collection(7, "Church"))
        val model = opened(7, calls)

        model.save()
        main.idle()

        assertEquals(emptyList<String>(), calls.writes)
        assertEquals(listOf(R.string.collection_saved), announced)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun aSecondSaveWritesNothing() {
        val calls = FakeCollectionCalls()
        val model = editor(null, calls)
        model.changeName("Ministry")

        model.save()
        assertTrue(model.state.value.isSaving)
        assertFalse(model.state.value.canSave)
        model.save()
        main.idle()
        // Also once the save ended, while the editor is still going.
        model.save()
        main.idle()

        assertEquals(1, calls.writes.size)
    }

    @Test
    fun aSaveThatStartedFinishesWhenTheEditorClosesWhileItRuns() {
        val calls = FakeCollectionCalls()
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val model = editor(null, calls, io = io)
        model.changeName("Ministry")
        model.save()
        main.runCurrent()

        model.viewModelScope.cancel()
        io.scheduler.advanceUntilIdle()
        main.idle()

        assertEquals(1, calls.writes.size)
        assertEquals(1, rebuilds)
        assertEquals(listOf(R.string.collection_saved), announced)
    }

    @Test
    fun aDuplicateNameKeepsTheTypedTextAndNamesTheTrimmedOne() {
        val calls = FakeCollectionCalls().apply { writeFailure = CollectionError.DuplicateName() }
        val model = editor(null, calls)
        model.changeName("  Family  ")

        model.save()
        main.idle()

        val state = model.state.value
        assertEquals(CollectionEditorError.DuplicateName("Family"), state.error)
        assertEquals("  Family  ", state.name)
        assertFalse(state.isClosed)
        assertTrue(state.canSave)
        assertEquals(emptyList<Int>(), announced)
        assertEquals(0, rebuilds)

        model.dismissError()
        assertNull(model.state.value.error)
    }

    @Test
    fun aHiddenCollectionsNameIsSavedWithTheSessionLockedAndNoDialog() {
        val calls = FakeCollectionCalls(
            collection(3, "Family", protectAllCards = true, mode = CardProtectionMode.Hidden),
        )
        val model = editor(null, calls)
        model.changeName("Family")

        model.save()
        main.idle()

        // Locked is what makes `CollectionStore` rename the Hidden one.
        assertEquals(listOf("create 'Family' unlocked=false"), calls.writes)
        assertNull(model.state.value.error)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun aFailedSaveShowsTheErrorsMessageAndKeepsTheText() {
        val calls = FakeCollectionCalls(collection(7, "Church"))
        val model = opened(7, calls)
        model.changeName("Chapel")
        calls.writeFailure = IllegalStateException("The disk is full")

        model.save()
        main.idle()

        val state = model.state.value
        assertEquals(CollectionEditorError.Failure("The disk is full"), state.error)
        assertEquals("Chapel", state.name)
        assertFalse(state.isClosed)
        assertTrue(state.canSave)
        assertEquals(emptyList<Int>(), announced)
        assertEquals(0, rebuilds)
    }

    @Test
    fun aSystemAProtectedOrAMissingCollectionClosesTheEditorUnnamed() {
        for (id in refusedIds) {
            val calls = FakeCollectionCalls(*refusedCollections.toTypedArray())

            val model = opened(id, calls)
            model.save()
            main.idle()

            val state = model.state.value
            assertTrue("$id", state.isClosed)
            assertFalse("$id", state.isRead)
            assertEquals("$id", "", state.name)
            assertNull("$id", state.openedName)
            assertEquals("$id", emptyList<String>(), calls.writes)
        }
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun aFailedReadLeavesSaveOffAndWritesNothing() {
        val calls = FakeCollectionCalls().apply { readFailure = IllegalStateException("No such table") }

        val model = opened(7, calls)

        val state = model.state.value
        assertEquals(CollectionEditorError.Failure("No such table"), state.error)
        assertFalse(state.isRead)
        assertFalse(state.isLoading)
        assertFalse(state.canSave)

        model.dismissError()
        model.save()
        main.idle()
        assertFalse(model.state.value.isLoading)
        assertEquals(emptyList<String>(), calls.writes)
    }

    @Test
    fun aRestoredEditorKeepsItsEditsAndItsOpenedName() {
        val savedState = SavedStateHandle()
        opened(7, FakeCollectionCalls(collection(7, "Church")), savedState).changeName("Chapel")
        val calls = FakeCollectionCalls(collection(7, "Read later"))

        val restored = opened(7, calls, savedState)

        val state = restored.state.value
        assertEquals("Chapel", state.name)
        assertEquals("Church", state.openedName)
        assertTrue(state.isChanged)
    }

    @Test
    fun aRestoredNewEditorKeepsItsTypedName() {
        val savedState = SavedStateHandle()
        editor(null, FakeCollectionCalls(), savedState).changeName("Ministry")

        val restored = editor(null, FakeCollectionCalls(), savedState)

        assertEquals("Ministry", restored.state.value.name)
        assertTrue(restored.state.value.isChanged)
    }
}
