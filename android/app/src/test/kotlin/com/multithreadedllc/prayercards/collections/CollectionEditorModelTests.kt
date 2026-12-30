package com.multithreadedllc.prayercards.collections

import android.database.SQLException
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.confidential.CloseMarker
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.SavedValuesKey
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionDeleteOption
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionError
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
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
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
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

/** What the next process finds of [saved], which a model answered as the system asked for its saved state. */
internal fun endedProcess(saved: Map<String, Any?>) = SavedStateHandle(mapOf(SavedValuesKey to saved))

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

    override fun create(name: String, now: LocalDateTime, isSessionUnlocked: Boolean): Long {
        write("create '$name' unlocked=$isSessionUnlocked")
        return 100
    }

    override fun rename(id: Long, name: String, now: LocalDateTime, isSessionUnlocked: Boolean) =
        write("rename $id '$name' unlocked=$isSessionUnlocked")

    override fun setProtection(
        id: Long,
        protectAllCards: Boolean,
        mode: CardProtectionMode,
        now: LocalDateTime,
        ownerVerified: Boolean,
    ) = write("protect $id $protectAllCards $mode verified=$ownerVerified")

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

/** The collections that a locked session neither edits nor deletes, and an id that no collection has. */
internal val refusedCollections = listOf(
    collection(1, "System", isSystem = true),
    collection(3, "Hidden away", protectAllCards = true, mode = CardProtectionMode.Hidden),
)
internal val refusedIds = refusedCollections.map { it.id } + 99L

/** A session that is locked until [unlock], whose every prompt answers [outcome]. */
internal class TestSession(private val main: MainDispatcherRule) {
    var outcome = DeviceOwnerAuthOutcome.Success

    /** The reason of every prompt since the session was last unlocked by [unlock]. */
    val prompts = mutableListOf<Int>()

    /** Runs inside a prompt, before it answers. */
    var duringPrompt: () -> Unit = {}

    /** A prompt waits for this while it is set. */
    var held: CompletableDeferred<Unit>? = null

    val session = ConfidentialSession(
        { reason ->
            prompts += reason
            held?.await()
            duringPrompt()
            outcome
        },
        CoroutineScope(main.dispatcher),
        announce = {},
    )

    fun unlock() {
        session.toggle()
        main.idle()
        prompts.clear()
    }
}

/** A database of the test's own, for what only the store can show. */
internal class CollectionDatabase : ExternalResource() {
    private val folder = TemporaryFolder()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    lateinit var database: PrayerDatabase
        private set

    override fun before() {
        folder.create()
        database = PrayerDatabase.openOrCreate(folder.root.resolve("collections.db").path)
        SchemaUpkeep.runAtLaunch(database)
    }

    override fun after() {
        database.close()
        folder.delete()
    }

    private val store get() = CollectionStore(database)

    val calls: CollectionCalls get() = StoreCollectionCalls { database }

    fun collection(name: String, mode: CardProtectionMode = CardProtectionMode.Unprotected): Long {
        val id = store.create(name, now, isSessionUnlocked = true).id
        if (mode != CardProtectionMode.Unprotected) {
            store.setProtection(id, protectAllCards = true, mode, now, ownerVerified = true)
        }
        return id
    }

    fun card(title: String, boxId: Long, mode: CardProtectionMode = CardProtectionMode.Unprotected): Long =
        CardMutations(database, AppPreferences(MemoryKeyValueStore()))
            .create(CardDraft(title, boxId, mode), now).id

    fun stored(id: Long): CardBoxRecord? = store.collections().firstOrNull { it.id == id }

    fun named(name: String): List<CardBoxRecord> = store.collections().filter { it.name == name }

    fun storedCard(id: Long): PrayerCardRecord? = database.read { PrayerCardRecord.fetch(it, id) }

    /** What protects the card, by its own setting or its collection's. */
    fun protectionOfCard(id: Long): CardProtectionMode {
        val card = checkNotNull(storedCard(id))
        return ProtectionPolicy.effectiveMode(card, stored(card.boxId ?: 0))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionEditorModelTests {
    @get:Rule
    internal val main = MainDispatcherRule()

    @get:Rule
    internal val db = CollectionDatabase()

    private val announced = mutableListOf<Int>()
    private var rebuilds = 0
    private val owner by lazy { TestSession(main) }

    /** The collections that a locked session hides. */
    private val hiddenCollections = mutableSetOf<Long>()

    private fun editor(
        id: Long?,
        calls: CollectionCalls,
        savedState: SavedStateHandle = SavedStateHandle(),
        io: CoroutineDispatcher = main.dispatcher,
    ) = CollectionEditorModel(
        id,
        savedState,
        calls,
        owner.session,
        { it in hiddenCollections },
        io,
        { rebuilds++ },
    ) { announced += it }

    private fun opened(id: Long, calls: CollectionCalls, savedState: SavedStateHandle = SavedStateHandle()) =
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
    fun aSystemAHiddenOrAMissingCollectionClosesTheEditorUnnamed() {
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
        val model = opened(7, FakeCollectionCalls(collection(7, "Church")))
        model.changeName("Chapel")
        val calls = FakeCollectionCalls(collection(7, "Read later"))

        val restored = opened(7, calls, endedProcess(model.savedValues()))

        val state = restored.state.value
        assertEquals("Chapel", state.name)
        assertEquals("Chapel", restored.nameField.text.toString())
        assertEquals("Church", state.openedName)
        assertTrue(state.isChanged)
    }

    @Test
    fun aRestoredNewEditorKeepsItsTypedName() {
        val model = editor(null, FakeCollectionCalls())
        model.changeName("Ministry")

        val restored = editor(null, FakeCollectionCalls(), endedProcess(model.savedValues()))

        assertEquals("Ministry", restored.state.value.name)
        assertEquals("Ministry", restored.nameField.text.toString())
        assertTrue(restored.state.value.isChanged)
    }

    @Test
    fun aRestoredEditorSavedAgainBeforeItsReadKeepsWhatWasSaved() {
        val model = opened(7, FakeCollectionCalls(collection(7, "Church")))
        model.changeName("Chapel")

        val restored = editor(7, FakeCollectionCalls(collection(7, "Church")), endedProcess(model.savedValues()))

        assertEquals("Chapel", restored.savedValues()["typedName"])
    }

    @Test
    fun anEditorOfAHiddenCollectionSavesOnlyTheCloseMarker() {
        val id = db.collection("Kept apart", CardProtectionMode.Hidden)
        hiddenCollections += id
        owner.unlock()
        val model = opened(id, db.calls)
        model.changeName("Kept apart still")

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun aSaveInFlightSavesOnlyTheCloseMarkerAndSoDoesTheSavedEditor() {
        val model = editor(null, FakeCollectionCalls())
        model.changeName("Ministry")

        model.save()
        assertEquals(CloseMarker, model.savedValues())
        main.idle()

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun anEditorRestoredFromTheCloseMarkerCloses() {
        val restored = editor(7, FakeCollectionCalls(collection(7, "Church")), endedProcess(CloseMarker))

        assertTrue(restored.state.value.isClosed)
        assertEquals("", restored.state.value.name)
    }

    private fun CollectionEditorModel.settleSave() {
        save()
        main.idle()
    }

    /**
     * The store's calls. These tests load the driver over Android's stub of `SQLException`, which drops the
     * message that the store tells a duplicate name by, so this names the refused create as a device does.
     */
    private class DuplicateNaming(private val store: CollectionCalls) : CollectionCalls by store {
        override fun create(name: String, now: LocalDateTime, isSessionUnlocked: Boolean): Long = try {
            store.create(name, now, isSessionUnlocked)
        } catch (_: SQLException) {
            throw CollectionError.DuplicateName()
        }
    }

    /** The store's calls, but the protection write fails while [isFailing]. */
    private class FailingProtection(private val store: CollectionCalls) : CollectionCalls by store {
        var isFailing = true

        override fun setProtection(
            id: Long,
            protectAllCards: Boolean,
            mode: CardProtectionMode,
            now: LocalDateTime,
            ownerVerified: Boolean,
        ) {
            check(!isFailing) { "The disk is full" }
            store.setProtection(id, protectAllCards, mode, now, ownerVerified)
        }
    }

    @Test
    fun isDirtyIgnoresModeWhileProtectionOff() {
        val model = opened(db.collection("Dirty Test"), db.calls)
        assertFalse(model.state.value.isChanged)

        model.changeProtectionMode(CardProtectionMode.Hidden)
        assertFalse(model.state.value.isChanged)

        model.changeProtectAllCards(true)
        assertTrue(model.state.value.isChanged)
    }

    @Test
    fun newEditorDefaults() {
        val state = editor(null, db.calls).state.value

        assertTrue(state.isNew)
        assertEquals("", state.name)
        assertFalse(state.protectAllCards)
        assertEquals(CardProtectionMode.LockedVisible, state.protectionMode)
    }

    @Test
    fun aNewCollectionSwitchedOnAndOffAgainIsUnchanged() {
        val model = editor(null, db.calls)

        model.changeProtectAllCards(true)
        model.changeProtectionMode(CardProtectionMode.Hidden)
        assertTrue(model.state.value.isChanged)
        model.changeProtectAllCards(false)

        assertFalse(model.state.value.isChanged)
    }

    @Test
    fun anEditorOpensWithTheStoredSwitchAndChoice() {
        owner.unlock()
        val cases = listOf(
            Triple(false, CardProtectionMode.Unprotected, CardProtectionMode.LockedVisible),
            Triple(false, CardProtectionMode.Hidden, CardProtectionMode.Hidden),
            Triple(true, CardProtectionMode.LockedVisible, CardProtectionMode.LockedVisible),
            Triple(true, CardProtectionMode.Hidden, CardProtectionMode.Hidden),
        )
        for ((isOn, stored, chosen) in cases) {
            val box = collection(7, "Church", protectAllCards = isOn, mode = stored)

            val state = opened(7, FakeCollectionCalls(box)).state.value

            assertEquals("$isOn $stored", isOn, state.protectAllCards)
            assertEquals("$isOn $stored", chosen, state.protectionMode)
            assertFalse("$isOn $stored", state.isChanged)
        }
    }

    @Test
    fun aLockedCollectionOpensWithItsNameWhileLocked() {
        val id = db.collection("Counseling", CardProtectionMode.LockedVisible)

        val state = opened(id, db.calls).state.value

        assertFalse(state.isClosed)
        assertEquals("Counseling", state.name)
        assertTrue(state.protectAllCards)
    }

    @Test
    fun aHiddenCollectionOpensWhileUnlocked() {
        owner.unlock()
        val id = db.collection("Kept apart", CardProtectionMode.Hidden)

        val state = opened(id, db.calls).state.value

        assertFalse(state.isClosed)
        assertEquals("Kept apart", state.name)
        assertEquals(CardProtectionMode.Hidden, state.protectionMode)
    }

    @Test
    fun aRestoredEditorOfAHiddenCollectionClosesWhileLockedUnnamed() {
        val id = db.collection("Kept apart", CardProtectionMode.Hidden)
        owner.unlock()
        // The fake hides nothing here, so the values are saved as those of an open collection are.
        val model = opened(id, db.calls)
        model.changeName("Kept apart still")
        val saved = model.savedValues()
        owner.session.relock()

        val restored = editor(id, db.calls, endedProcess(saved))
        assertEquals("", restored.state.value.name)
        restored.load()
        main.idle()
        restored.settleSave()

        val state = restored.state.value
        assertTrue(state.isClosed)
        assertEquals("", state.name)
        assertNull(state.openedName)
        assertEquals("Kept apart", db.stored(id)?.name)
    }

    @Test
    fun theSwitchAndTheChoiceSurviveARestore() {
        val id = db.collection("Church")
        val model = opened(id, db.calls).apply {
            changeProtectAllCards(true)
            changeProtectionMode(CardProtectionMode.Hidden)
        }

        val state = opened(id, db.calls, endedProcess(model.savedValues())).state.value

        assertTrue(state.protectAllCards)
        assertEquals(CardProtectionMode.Hidden, state.protectionMode)
        assertTrue(state.isChanged)
    }

    @Test
    fun aNewCollectionSavedWithTheSwitchOnStoresTheChoice() {
        val model = editor(null, db.calls)
        model.changeName("Counseling")
        model.changeProtectAllCards(true)
        model.changeProtectionMode(CardProtectionMode.Hidden)

        model.settleSave()

        val stored = db.named("Counseling").single()
        assertTrue(stored.protectAllCards)
        assertEquals(CardProtectionMode.Hidden, stored.cardProtectionMode)
        assertTrue(model.state.value.isClosed)
        assertEquals(listOf(R.string.collection_saved), announced)
        assertEquals(1, rebuilds)
        assertEquals(emptyList<Int>(), owner.prompts)
    }

    @Test
    fun saveEditPersistsNameAndProtection() {
        val id = db.collection("Before")
        val model = opened(id, db.calls)
        model.changeName("After")
        model.changeProtectAllCards(true)
        model.changeProtectionMode(CardProtectionMode.Hidden)

        model.settleSave()

        val stored = checkNotNull(db.stored(id))
        assertEquals("After", stored.name)
        assertTrue(stored.protectAllCards)
        assertEquals(CardProtectionMode.Hidden, stored.cardProtectionMode)
    }

    @Test
    fun aSaveThatTurnsTheSwitchOffAsksAndKeepsTheStoredMode() {
        owner.unlock()
        val id = db.collection("Kept apart", CardProtectionMode.Hidden)
        val model = opened(id, db.calls)
        model.changeProtectionMode(CardProtectionMode.LockedVisible)
        model.changeProtectAllCards(false)

        model.settleSave()

        val stored = checkNotNull(db.stored(id))
        assertFalse(stored.protectAllCards)
        assertEquals(CardProtectionMode.Hidden, stored.cardProtectionMode)
        assertEquals(listOf(R.string.change_collection_protection), owner.prompts)
    }

    @Test
    fun aLoweringSaveAsksBeforeAnythingIsWrittenAlsoWhileUnlocked() {
        owner.unlock()
        val id = db.collection("Kept apart", CardProtectionMode.Hidden)
        val model = opened(id, db.calls)
        model.changeName("Shared")
        model.changeProtectionMode(CardProtectionMode.LockedVisible)
        var nameAtPrompt: String? = null
        owner.duringPrompt = { nameAtPrompt = db.stored(id)?.name }

        model.settleSave()

        assertEquals("Kept apart", nameAtPrompt)
        assertEquals(listOf(R.string.change_collection_protection), owner.prompts)
        assertEquals("Shared", db.stored(id)?.name)
        assertEquals(CardProtectionMode.LockedVisible, db.stored(id)?.cardProtectionMode)
    }

    @Test
    fun aRefusedOwnerCheckWritesNothingAndKeepsTheEditor() {
        val id = db.collection("Counseling", CardProtectionMode.LockedVisible)
        val model = opened(id, db.calls)
        model.changeName("Shared")
        model.changeProtectAllCards(false)
        owner.outcome = DeviceOwnerAuthOutcome.Failed

        model.settleSave()

        val state = model.state.value
        assertEquals("Counseling", db.stored(id)?.name)
        assertTrue(db.stored(id)?.protectAllCards == true)
        assertFalse(state.isClosed)
        assertNull(state.error)
        assertEquals("Shared", state.name)
        assertFalse(state.protectAllCards)
        assertTrue(state.canSave)
        assertEquals(emptyList<Int>(), announced)
        assertEquals(0, rebuilds)
    }

    @Test
    fun aSecondSaveWhileTheOwnerCheckIsOpenWritesNothing() {
        val id = db.collection("Counseling", CardProtectionMode.LockedVisible)
        val model = opened(id, db.calls)
        model.changeProtectAllCards(false)
        val held = CompletableDeferred<Unit>()
        owner.held = held

        model.settleSave()
        assertTrue(model.state.value.isSaving)
        model.settleSave()
        held.complete(Unit)
        main.idle()

        assertEquals(1, owner.prompts.size)
        assertEquals(1, rebuilds)
    }

    @Test
    fun aSaveThatRaisesOrKeepsTheProtectionAsksForNoCheck() {
        owner.unlock()
        val cases = listOf(
            CardProtectionMode.Unprotected to CardProtectionMode.LockedVisible,
            CardProtectionMode.LockedVisible to CardProtectionMode.LockedVisible,
            CardProtectionMode.LockedVisible to CardProtectionMode.Hidden,
            CardProtectionMode.Hidden to CardProtectionMode.Hidden,
        )
        for ((index, case) in cases.withIndex()) {
            val (from, to) = case
            val id = db.collection("Church $index", from)
            val model = opened(id, db.calls)
            model.changeName("Chapel $index")
            model.changeProtectAllCards(true)
            model.changeProtectionMode(to)

            model.settleSave()

            assertEquals("$from to $to", to, db.stored(id)?.cardProtectionMode)
        }
        assertEquals(emptyList<Int>(), owner.prompts)
    }

    @Test
    fun saveWhileLockedWithAHiddenNameSetsNoAlert() {
        for (isEditing in listOf(false, true)) {
            val name = "Family $isEditing"
            val hidden = db.collection(name, CardProtectionMode.Hidden)
            val id = if (isEditing) db.collection("Home") else null
            val model = if (id == null) editor(null, db.calls) else opened(id, db.calls)
            model.changeName(name)

            model.settleSave()

            assertNull("$isEditing", model.state.value.error)
            assertTrue("$isEditing", model.state.value.isClosed)
            assertEquals("$name 2", db.stored(hidden)?.name)
            assertTrue("$isEditing", db.named(name).single().id != hidden)
        }
    }

    @Test
    fun saveWhileUnlockedWithAHiddenNameSetsTheDuplicateAlert() {
        owner.unlock()
        val hidden = db.collection("Family", CardProtectionMode.Hidden)
        val model = editor(null, DuplicateNaming(db.calls))
        model.changeName("Family")
        model.changeProtectAllCards(true)

        model.settleSave()

        assertEquals(CollectionEditorError.DuplicateName("Family"), model.state.value.error)
        assertEquals(listOf(hidden), db.named("Family").map { it.id })
        assertEquals(CardProtectionMode.Hidden, db.stored(hidden)?.cardProtectionMode)
        assertEquals(0, rebuilds)
    }

    @Test
    fun theLockStateIsReadAfterTheOwnerCheck() {
        val hidden = db.collection("Family", CardProtectionMode.Hidden)
        val id = db.collection("Counseling", CardProtectionMode.LockedVisible)
        owner.unlock()
        val model = opened(id, db.calls)
        model.changeName("Family")
        model.changeProtectAllCards(false)
        owner.duringPrompt = { owner.session.relock() }

        model.settleSave()

        assertNull(model.state.value.error)
        assertEquals("Family", db.stored(id)?.name)
        assertEquals("Family 2", db.stored(hidden)?.name)
    }

    @Test
    fun aFailedProtectionWriteShowsItAndASecondSaveWritesTheSameNewCollection() {
        val calls = FailingProtection(db.calls)
        val savedState = SavedStateHandle()
        val model = editor(null, calls, savedState)
        model.changeName("Counseling")
        model.changeProtectAllCards(true)

        model.settleSave()

        assertEquals(CollectionEditorError.Failure("The disk is full"), model.state.value.error)
        assertFalse(model.state.value.isClosed)
        assertEquals(0, rebuilds)
        val created = db.named("Counseling").single()

        calls.isFailing = false
        model.dismissError()
        model.changeName("Care")
        model.settleSave()

        assertEquals(emptyList<CardBoxRecord>(), db.named("Counseling"))
        assertEquals(listOf(created.id), db.named("Care").map { it.id })
        assertTrue(db.stored(created.id)?.protectAllCards == true)
        assertTrue(model.state.value.isClosed)
        assertEquals(1, rebuilds)
    }

    @Test
    fun aNameTypedBackAfterAFailedProtectionWriteIsRenamedBack() {
        val id = db.collection("Church")
        val calls = FailingProtection(db.calls)
        val model = opened(id, calls)
        model.changeName("Chapel")
        model.changeProtectAllCards(true)
        model.settleSave()
        assertEquals("Chapel", db.stored(id)?.name)

        calls.isFailing = false
        model.changeName("Church")
        model.settleSave()

        assertEquals("Church", db.stored(id)?.name)
    }

    @Test
    fun aSaveThatProtectsACollectionsCardsRebuildsTheirReminders() {
        for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
            rebuilds = 0
            val id = db.collection("Collection Reminder $mode")
            val card = db.card("Reminded $mode", id)
            val model = opened(id, db.calls)
            model.changeProtectAllCards(true)
            model.changeProtectionMode(mode)

            model.settleSave()

            assertEquals(mode, db.protectionOfCard(card))
            assertEquals(1, rebuilds)
        }
    }

    @Test
    fun aRefusedOrFailedCollectionSaveStartsNoRebuild() {
        val id = db.collection("Counseling", CardProtectionMode.LockedVisible)
        val calls = FailingProtection(db.calls)
        val lowering = opened(id, calls)
        lowering.changeProtectAllCards(false)
        owner.outcome = DeviceOwnerAuthOutcome.Failed
        lowering.settleSave()

        owner.unlock()
        val duplicate = editor(null, db.calls)
        duplicate.changeName("Counseling")
        duplicate.settleSave()
        assertEquals(0, rebuilds)

        owner.outcome = DeviceOwnerAuthOutcome.Success
        lowering.settleSave()

        assertEquals(CollectionEditorError.Failure("The disk is full"), lowering.state.value.error)
        assertEquals(0, rebuilds)
    }

    private fun lock() {
        owner.session.relock()
        main.idle()
    }

    @Test
    fun aLockClosesTheEditorOfAHiddenCollectionAndNothingIsWritten() {
        val calls = FakeCollectionCalls(collection(7, "Church"))
        val model = opened(7, calls)
        model.changeName("Chapel")
        hiddenCollections += 7L

        lock()
        model.save()
        main.idle()

        assertTrue(model.state.value.isClosed)
        assertEquals(emptyList<String>(), calls.writes)
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun aLockLeavesTheEditorOfACollectionThatIsNotHidden() {
        val model = opened(7, FakeCollectionCalls(collection(7, "Church")))
        model.changeName("Chapel")

        lock()

        assertFalse(model.state.value.isClosed)
        assertEquals("Chapel", model.state.value.name)
    }

    @Test
    fun aLockLeavesANewCollectionsEditorOpen() {
        val model = editor(null, FakeCollectionCalls())
        model.changeName("Ministry")
        hiddenCollections += 7L

        lock()

        assertFalse(model.state.value.isClosed)
        assertEquals("Ministry", model.state.value.name)
    }

    @Test
    fun anEditorThatALockClosedDuringTheOwnerCheckWritesNothing() {
        val calls = FakeCollectionCalls(
            collection(7, "Family", protectAllCards = true, mode = CardProtectionMode.Hidden),
        )
        owner.unlock()
        val model = opened(7, calls)
        model.changeProtectAllCards(false)
        val prompt = CompletableDeferred<Unit>()
        owner.held = prompt
        model.save()
        main.idle()
        hiddenCollections += 7L

        lock()
        prompt.complete(Unit)
        main.idle()

        assertTrue(model.state.value.isClosed)
        assertEquals(emptyList<String>(), calls.writes)
    }
}
