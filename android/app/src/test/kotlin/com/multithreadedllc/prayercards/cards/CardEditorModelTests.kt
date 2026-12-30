package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionError
import java.io.IOException
import java.time.LocalDateTime
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val SYSTEM = 1L
private const val ARCHIVED = 2L
private const val CHURCH = 3L
private const val FAMILY = 4L
private const val LOCKED = 5L
private const val HIDDEN = 6L
private const val GONE = 99L

private const val CARD = 7L

private fun box(
    id: Long,
    name: String,
    isSystem: Boolean = false,
    mode: CardProtectionMode = CardProtectionMode.Unprotected,
) = CardBoxRecord(
    id = id,
    name = name,
    isSystem = isSystem,
    systemKey = null,
    sortOrder = 0,
    protectAllCards = mode != CardProtectionMode.Unprotected,
    cardProtectionMode = mode,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

private fun card(
    id: Long,
    title: String,
    boxId: Long = 0,
    mode: CardProtectionMode = CardProtectionMode.Unprotected,
) = PrayerCardRecord(
    id = id,
    title = title,
    canNotify = false,
    prayerFrequency = PrayerFrequency.Weekly,
    isAnswered = false,
    isFavorite = false,
    isSystem = false,
    isImported = false,
    protectionMode = mode,
    boxId = boxId,
    preArchiveBoxId = null,
    systemKey = null,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

/** The store's calls, in place of a database. */
private class FakeCardEditorStore : CardEditorStore {
    val cards = mutableMapOf<Long, PrayerCardRecord>()

    // Archived Cards is not marked as a system collection here, so that only its ID can leave it out.
    var boxes = listOf(
        box(SYSTEM, "System", isSystem = true),
        box(ARCHIVED, "Archived Cards"),
        box(FAMILY, "family"),
        box(CHURCH, "Church"),
        box(LOCKED, "Men's group", mode = CardProtectionMode.LockedVisible),
        box(HIDDEN, "Kept apart", mode = CardProtectionMode.Hidden),
    )
    val prayerCounts = mutableMapOf<Long, Int>()
    val calls = mutableListOf<String>()
    val drafts = mutableListOf<CardDraft>()

    var cardFailure: Exception? = null
    var collectionsFailure: Exception? = null
    var writeFailure: Exception? = null
    var duringWrite: () -> Unit = {}

    private var nextId = 100L

    override fun card(id: Long): PrayerCardRecord? {
        cardFailure?.let { throw it }
        return cards[id]
    }

    override fun collections(): List<CardBoxRecord> {
        collectionsFailure?.let { throw it }
        return boxes
    }

    override fun archivedFolderId(): Long = ARCHIVED

    override fun prayerCount(cardId: Long): Int = prayerCounts[cardId] ?: 0

    override fun create(draft: CardDraft, now: LocalDateTime) {
        write("create")
        drafts += draft
        val id = nextId++
        cards[id] = card(id, draft.title, draft.boxId, draft.protectionMode)
    }

    override fun update(id: Long, draft: CardDraft, now: LocalDateTime) {
        write("update")
        drafts += draft
        cards[id] = cards.getValue(id).copy(title = draft.title, boxId = draft.boxId)
    }

    override fun archive(id: Long, now: LocalDateTime) {
        write("archive $id")
        val stored = cards.getValue(id)
        cards[id] = stored.copy(boxId = ARCHIVED, preArchiveBoxId = stored.boxId)
    }

    override fun unarchive(id: Long, now: LocalDateTime) {
        write("unarchive $id")
        val stored = cards.getValue(id)
        cards[id] = stored.copy(boxId = stored.preArchiveBoxId ?: 0, preArchiveBoxId = null)
    }

    override fun delete(id: Long) {
        write("delete $id")
        cards.remove(id)
    }

    private fun write(call: String) {
        calls += call
        writeFailure?.let { throw it }
        duringWrite()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CardEditorModelTests {
    private val dispatcher = StandardTestDispatcher()
    private val store = FakeCardEditorStore()
    private val announced = mutableListOf<Int>()
    private var rebuilds = 0

    @Before
    fun replaceTheMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun restoreTheMainDispatcher() = Dispatchers.resetMain()

    private fun unloaded(
        cardId: Long? = null,
        collectionId: Long? = null,
        savedState: SavedStateHandle = SavedStateHandle(),
    ) = CardEditorModel(
        cardId = cardId,
        collectionId = collectionId,
        store = store,
        savedState = savedState,
        announce = { announced += it },
        reconcileReminders = { rebuilds++ },
        ioDispatcher = dispatcher,
    )

    private fun editor(
        cardId: Long? = null,
        collectionId: Long? = null,
        savedState: SavedStateHandle = SavedStateHandle(),
    ) = unloaded(cardId, collectionId, savedState).also {
        it.load()
        settle()
    }

    private fun settle() = dispatcher.scheduler.advanceUntilIdle()

    private fun stored(
        title: String = "Sarah Mitchell",
        boxId: Long = CHURCH,
        mode: CardProtectionMode = CardProtectionMode.Unprotected,
    ): Long {
        store.cards[CARD] = card(CARD, title, boxId, mode)
        return CARD
    }

    private fun CardEditorModel.type(text: String) = title.setTextAndPlaceCursorAtEnd(text)

    private val CardEditorModel.current get() = state.value

    private val CardEditorModel.typed get() = title.text.toString()

    private val CardEditorModel.isChanged get() = current.isChanged(title.text)

    private val CardEditorModel.canSave get() = current.canSave(title.text)

    private fun CardEditorModel.saveAndSettle() {
        save()
        settle()
    }

    @Test
    fun aNewCardOpensEmptyAndUnchangedWithSaveOffUntilTheFirstRead() {
        val model = unloaded()
        assertEquals(CardEditorPhase.Ready, model.current.phase)
        assertEquals("", model.typed)
        assertEquals(0L, model.current.boxId)
        assertFalse(model.isChanged)
        model.type("Early")
        assertFalse(model.canSave)

        model.load()
        settle()

        assertEquals("Early", model.typed)
        assertTrue(model.canSave)
        assertFalse(model.current.isArchived)
        assertNull(model.current.systemBox)
    }

    @Test
    fun aNewCardStartsInTheCollectionItWasOpenedFrom() {
        for (id in listOf(CHURCH, LOCKED, HIDDEN)) {
            val model = editor(collectionId = id)

            assertEquals(id, model.current.boxId)
            assertFalse(model.isChanged)
        }
    }

    @Test
    fun aNewCardFallsBackToLooseCards() {
        for (id in listOf(null, 0L, SYSTEM, ARCHIVED, GONE)) {
            val model = editor(collectionId = id)

            assertEquals("opened from $id", 0L, model.current.boxId)
            assertFalse(model.isChanged)
            assertNull(model.current.systemBox)
        }
    }

    @Test
    fun aPickMadeBeforeTheFirstReadStays() {
        val model = unloaded(collectionId = CHURCH)
        model.chooseCollection(0)

        model.load()
        settle()

        assertEquals(0L, model.current.boxId)
        assertTrue(model.isChanged)
    }

    @Test
    fun theChoicesAreThePersonsOwnFromAToZWithoutHiddenOnesAndWithLockedOnesMarked() {
        val model = editor()

        assertEquals(listOf("Church", "family", "Men's group"), model.current.collections.map { it.name })
        assertEquals(listOf(false, false, true), model.current.collections.map { it.isLocked })
    }

    @Test
    fun aHiddenStartingCollectionIsSavedIntoWithoutBeingListed() {
        val model = editor(collectionId = HIDDEN)
        assertFalse(model.current.collections.any { it.id == HIDDEN })
        model.type("In the hidden one")

        model.saveAndSettle()

        assertEquals(HIDDEN, store.drafts.single().boxId)
    }

    @Test
    fun anExistingCardOpensWithItsStoredValuesAndIsUnchanged() {
        val id = stored()
        val loading = unloaded(cardId = id)
        assertEquals(CardEditorPhase.Loading, loading.current.phase)
        assertFalse(loading.canSave)

        loading.load()
        settle()

        assertEquals(CardEditorPhase.Ready, loading.current.phase)
        assertEquals("Sarah Mitchell", loading.typed)
        assertEquals("Sarah Mitchell", loading.current.storedTitle)
        assertEquals(CHURCH, loading.current.boxId)
        assertFalse(loading.current.isArchived)
        assertFalse(loading.isChanged)
        assertTrue(loading.canSave)
        loading.type("Sarah M.")
        assertTrue(loading.isChanged)
        loading.type("Sarah Mitchell")
        assertFalse(loading.isChanged)
        loading.chooseCollection(FAMILY)
        assertTrue(loading.isChanged)
    }

    @Test
    fun aCardInASystemOrArchivedCollectionKeepsThatCollectionsName() {
        for ((boxId, name) in listOf(SYSTEM to "System", ARCHIVED to "Archived Cards")) {
            val model = editor(cardId = stored(boxId = boxId))

            assertEquals(name, model.current.systemBox?.name)
            assertEquals(boxId == ARCHIVED, model.current.isArchived)
            model.chooseCollection(CHURCH)
            assertEquals(name, model.current.systemBox?.name)
        }
    }

    @Test
    fun aMaskedNameIsNeverSavedAndACardMayBeNamedProtected() {
        val id = stored(title = "Real name", boxId = 0, mode = CardProtectionMode.LockedVisible)
        val model = editor(cardId = id)
        assertEquals("Real name", model.typed)

        model.chooseCollection(CHURCH)
        model.saveAndSettle()

        assertEquals("Real name", store.drafts.single().title)
        assertEquals(CardProtectionMode.LockedVisible, store.drafts.single().protectionMode)

        val renamed = editor(cardId = id)
        renamed.type("Protected")
        renamed.saveAndSettle()

        assertEquals("Protected", store.cards.getValue(id).title)
        assertEquals("Protected", editor(cardId = id).typed)
    }

    @Test
    fun anUnchangedSaveWritesNothingAndStillSaysSo() {
        val model = editor(cardId = stored(title = "  Spaced  "))

        model.saveAndSettle()
        model.saveAndSettle()

        assertEquals(emptyList<String>(), store.calls)
        assertEquals(listOf(R.string.card_saved), announced)
        assertEquals(1, rebuilds)
        assertEquals(CardEditorEnd.Saved, model.current.end)
        assertFalse(model.canSave)
    }

    @Test
    fun aCreateStoresTheTrimmedTitleUnprotected() {
        val model = editor()
        model.type("  Neighbors \u00A0")
        model.chooseCollection(LOCKED)

        model.saveAndSettle()

        assertEquals(CardDraft("Neighbors", boxId = LOCKED), store.drafts.single())
        assertEquals(1, rebuilds)
        assertEquals(listOf(R.string.card_saved), announced)
        assertEquals(CardEditorEnd.Saved, model.current.end)
        assertFalse(CardEditorEnd.Saved.closesCardPage)
    }

    @Test
    fun aBlankTitleCannotSave() {
        val model = editor()
        model.type(" \n\u00A0")

        assertFalse(model.canSave)
        model.saveAndSettle()
        model.saveAndAddAnother()
        settle()

        assertEquals(emptyList<String>(), store.calls)
    }

    @Test
    fun aSecondSaveWhileOneRunsWritesNothing() {
        val model = editor()
        model.type("Once")

        model.save()
        assertTrue(model.current.isBusy)
        assertFalse(model.canSave)
        model.save()
        model.saveAndAddAnother()
        settle()
        model.saveAndSettle()

        assertEquals(listOf("create"), store.calls)
    }

    @Test
    fun saveAndAddAnotherEmptiesTheTitleAndKeepsTheCollection() {
        val model = editor(collectionId = CHURCH)
        model.type("First")

        model.saveAndAddAnother()
        settle()

        assertEquals("", model.typed)
        assertEquals(CHURCH, model.current.boxId)
        assertEquals(1, model.current.clearings)
        assertNull(model.current.end)
        assertFalse(model.isChanged)
        assertEquals(listOf(R.string.card_saved), announced)

        model.chooseCollection(FAMILY)
        model.type("Second")
        model.saveAndAddAnother()
        settle()

        // The collection now differs from the one the editor opened with.
        assertTrue(model.isChanged)
        model.chooseCollection(CHURCH)
        assertFalse(model.isChanged)
        assertEquals(listOf("First" to CHURCH, "Second" to FAMILY), store.drafts.map { it.title to it.boxId })
        assertEquals(2, rebuilds)
    }

    @Test
    fun saveAndAddAnotherKeepsATitleTypedWhileItRuns() {
        val model = editor(collectionId = CHURCH)
        model.type("First")
        store.duringWrite = { model.type("Second") }

        model.saveAndAddAnother()
        settle()

        assertEquals("Second", model.typed)
        assertTrue(model.isChanged)
    }

    @Test
    fun archiveWritesTheStoredCardAndNotTheUnsavedValues() {
        val id = stored()
        val model = editor(cardId = id)
        model.type("Unsaved")
        model.chooseCollection(FAMILY)

        model.archive()
        settle()

        assertEquals(listOf("archive $id"), store.calls)
        assertEquals("Sarah Mitchell", store.cards.getValue(id).title)
        assertEquals(CHURCH, store.cards.getValue(id).preArchiveBoxId)
        assertEquals(CardEditorEnd.Archived, model.current.end)
        assertEquals(1, rebuilds)
        assertTrue(CardEditorEnd.Archived.closesCardPage)
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun unarchiveWritesTheStoredCardAndLeavesItsPage() {
        val id = stored(boxId = ARCHIVED)
        val model = editor(cardId = id)
        model.chooseCollection(FAMILY)
        assertTrue(model.current.isArchived)

        model.unarchive()
        settle()

        assertEquals(listOf("unarchive $id"), store.calls)
        assertEquals(CardEditorEnd.Unarchived, model.current.end)
        assertEquals(1, rebuilds)
        assertFalse(CardEditorEnd.Unarchived.closesCardPage)
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun aDeleteCountsThePrayersAndRemovesTheCard() {
        val id = stored()
        store.prayerCounts[id] = 3
        val loading = unloaded(cardId = id)
        assertFalse(loading.current.canDelete)
        loading.delete()

        loading.load()
        settle()
        assertEquals(3, loading.current.prayerCount)
        assertTrue(loading.current.canDelete)
        loading.delete()
        settle()

        assertEquals(listOf("delete $id"), store.calls)
        assertTrue(store.cards.isEmpty())
        assertEquals(CardEditorEnd.Deleted, loading.current.end)
        assertEquals(1, rebuilds)
        assertTrue(CardEditorEnd.Deleted.closesCardPage)
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun aCardThatIsGoneOrCannotBeReadTurnsEveryWriteOff() {
        val gone = editor(cardId = GONE)
        store.cardFailure = IOException("Unreadable")
        val unreadable = editor(cardId = stored())

        assertEquals("No card has the id $GONE", gone.current.failure?.message)
        assertEquals("Unreadable", unreadable.current.failure?.message)
        for (model in listOf(gone, unreadable)) {
            assertEquals(CardEditorPhase.Unreadable, model.current.phase)
            assertEquals("", model.typed)
            model.type("Typed")
            assertFalse(model.canSave)
            assertFalse(model.isChanged)
            assertFalse(model.current.canChangeStored)
            assertFalse(model.current.canDelete)
            model.saveAndSettle()
            model.archive()
            model.unarchive()
            model.delete()
            settle()
        }
        assertEquals(emptyList<String>(), store.calls)
    }

    @Test
    fun aFailedWriteShowsItsErrorAndKeepsTheValues() {
        val id = stored()
        val model = editor(cardId = id)
        model.type("Typed")
        model.chooseCollection(FAMILY)
        store.writeFailure = IOException("The disk is full")

        val writes = listOf(model::save, model::archive, model::unarchive, model::delete)
        for (write in writes) {
            write()
            settle()

            assertEquals(ChangeFailure("The disk is full"), model.current.failure)
            assertNull(model.current.end)
            assertFalse(model.current.isBusy)
            assertEquals("Typed", model.typed)
            assertEquals(FAMILY, model.current.boxId)
            model.dismissFailure()
            assertNull(model.current.failure)
        }
        assertEquals(emptyList<Int>(), announced)
        assertEquals(0, rebuilds)
    }

    @Test
    fun aRefusedLoweringOfProtectionShowsItsError() {
        val model = editor(cardId = stored(boxId = LOCKED))
        model.chooseCollection(0)
        store.writeFailure = ProtectionError.OwnerVerificationRequired()

        model.saveAndSettle()

        assertEquals("The owner must be verified first", model.current.failure?.message)
        assertNull(model.current.end)
    }

    @Test
    fun aFailedReadOfTheCollectionsForANewCardKeepsTheTitleUsable() {
        store.collectionsFailure = IOException("Unreadable")

        val model = editor(collectionId = HIDDEN)

        assertEquals(CardEditorPhase.Ready, model.current.phase)
        assertEquals(ChangeFailure("Unreadable"), model.current.failure)
        // Unknown, not gone, so a Hidden collection is not traded for Loose Cards.
        assertEquals(HIDDEN, model.current.boxId)
        model.type("Still usable")
        assertTrue(model.canSave)
    }

    @Test
    fun aSaveFinishesWhenTheEditorIsClosedWhileItRuns() {
        val model = unloaded(cardId = stored())
        val owner = ViewModelStore()
        ViewModelProvider.create(owner, viewModelFactory { initializer { model } })[CardEditorModel::class]
        model.load()
        settle()
        model.type("Closed")
        store.duringWrite = { owner.clear() }

        model.saveAndSettle()

        assertEquals("Closed", store.cards.getValue(CARD).title)
        assertEquals(listOf(R.string.card_saved), announced)
        assertEquals(1, rebuilds)
    }

    @Test
    fun aRestoredEditorKeepsItsEditsOverTheStoredCard() {
        val id = stored()
        val savedState = SavedStateHandle()
        val model = editor(cardId = id, savedState = savedState)
        model.chooseCollection(FAMILY)
        store.cards[id] = card(id, "Changed elsewhere", boxId = 0)

        val restored = editor(cardId = id, savedState = savedState)

        assertEquals(CardEditorPhase.Ready, restored.current.phase)
        assertEquals(FAMILY, restored.current.boxId)
        assertEquals(CHURCH, restored.current.openedBoxId)
        assertEquals("Sarah Mitchell", restored.current.openedTitle)
        // The title field is saved with the activity's state, which a JVM test has no part of.
        assertEquals("", restored.typed)
        assertTrue(restored.isChanged)
    }

    @Test
    fun aRestoredNewCardKeepsItsPick() {
        val savedState = SavedStateHandle()
        val model = editor(collectionId = CHURCH, savedState = savedState)
        model.chooseCollection(FAMILY)

        val restored = editor(collectionId = CHURCH, savedState = savedState)

        assertEquals(FAMILY, restored.current.boxId)
        assertEquals(CHURCH, restored.current.openedBoxId)
        assertTrue(restored.isChanged)
    }
}
