package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.endedProcess
import com.multithreadedllc.prayercards.confidential.CloseMarker
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionError
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import java.io.IOException
import java.time.LocalDateTime
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    /** What each write of a stored card was told about the owner check, in order. */
    val verified = mutableListOf<Boolean>()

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

    override fun update(id: Long, draft: CardDraft, now: LocalDateTime, ownerVerified: Boolean) {
        write("update")
        drafts += draft
        verified += ownerVerified
        cards[id] = cards.getValue(id)
            .copy(title = draft.title, boxId = draft.boxId, protectionMode = draft.protectionMode)
    }

    override fun archiveLowersProtection(id: Long): Boolean =
        cards[id]?.let { lowers(it, it.copy(boxId = ARCHIVED)) } ?: false

    override fun unarchiveLowersProtection(id: Long): Boolean = cards[id]
        ?.takeIf { it.boxId == ARCHIVED }
        ?.let { lowers(it, it.copy(boxId = it.preArchiveBoxId ?: 0)) } ?: false

    private fun lowers(stored: PrayerCardRecord, moved: PrayerCardRecord): Boolean {
        fun mode(card: PrayerCardRecord) =
            ProtectionPolicy.effectiveMode(card, boxes.firstOrNull { it.id == card.boxId })
        return ProtectionPolicy.isLowering(mode(stored), mode(moved))
    }

    override fun archive(id: Long, now: LocalDateTime, ownerVerified: Boolean) {
        write("archive $id")
        verified += ownerVerified
        val stored = cards.getValue(id)
        cards[id] = stored.copy(boxId = ARCHIVED, preArchiveBoxId = stored.boxId)
    }

    override fun unarchive(id: Long, now: LocalDateTime, ownerVerified: Boolean) {
        write("unarchive $id")
        verified += ownerVerified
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
    /** The cards that a locked session hides. */
    private val hiddenCards = mutableSetOf<Long>()

    private var outcome = DeviceOwnerAuthOutcome.Success
    private val prompts = mutableListOf<Int>()

    /** While set, the owner check stays open until a test completes it. */
    private var openPrompt: CompletableDeferred<DeviceOwnerAuthOutcome>? = null

    private val session by lazy {
        ConfidentialSession(
            authenticator = { reason ->
                prompts += reason
                openPrompt?.await() ?: outcome
            },
            scope = CoroutineScope(dispatcher),
            announce = {},
        )
    }

    private fun unlock() {
        session.toggle()
        settle()
        prompts.clear()
    }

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
        session = session,
        hidesCard = { it in hiddenCards },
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
        val model = editor(cardId = id)
        model.type("Typed")
        model.chooseCollection(FAMILY)
        store.cards[id] = card(id, "Changed elsewhere", boxId = 0)

        val restored = editor(cardId = id, savedState = endedProcess(model.savedValues()))

        assertEquals(CardEditorPhase.Ready, restored.current.phase)
        assertEquals(FAMILY, restored.current.boxId)
        assertEquals(CHURCH, restored.current.openedBoxId)
        assertEquals("Sarah Mitchell", restored.current.openedTitle)
        assertEquals("Typed", restored.typed)
        assertTrue(restored.isChanged)
    }

    @Test
    fun aRestoredNewCardKeepsItsPick() {
        val model = editor(collectionId = CHURCH)
        model.chooseCollection(FAMILY)

        val restored = editor(collectionId = CHURCH, savedState = endedProcess(model.savedValues()))

        assertEquals(FAMILY, restored.current.boxId)
        assertEquals(CHURCH, restored.current.openedBoxId)
        assertTrue(restored.isChanged)
    }

    @Test
    fun aNewCardStartsAtOffAndSaveStoresTheChosenProtectionWithoutAsking() {
        for (mode in CardProtectionMode.entries) {
            val model = editor()
            assertEquals(CardProtectionMode.Unprotected, model.current.protection)
            model.type("Chosen $mode")
            model.chooseProtection(mode)

            model.saveAndSettle()

            assertEquals(mode, store.drafts.last().protectionMode)
            assertEquals(CardEditorEnd.Saved, model.current.end)
        }
        assertEquals(emptyList<Int>(), prompts)
        assertEquals(CardProtectionMode.entries.size, rebuilds)
    }

    @Test
    fun aNewCardWithNoCollectionOfItsOwnOffersProtectionTheSameWay() {
        store.boxes = listOf(box(SYSTEM, "System", isSystem = true), box(ARCHIVED, "Archived Cards"))
        val model = editor()
        assertTrue(model.current.collections.isEmpty())
        model.type("Alone")
        model.chooseProtection(CardProtectionMode.Hidden)

        model.saveAndSettle()

        assertEquals(CardDraft("Alone", protectionMode = CardProtectionMode.Hidden), store.drafts.single())
    }

    @Test
    fun saveAndAddAnotherStoresTheProtectionThenReturnsToOffAndKeepsTheCollection() {
        val model = editor(collectionId = CHURCH)
        model.type("First")
        model.chooseProtection(CardProtectionMode.LockedVisible)

        model.saveAndAddAnother()
        settle()

        assertEquals(
            CardDraft("First", boxId = CHURCH, protectionMode = CardProtectionMode.LockedVisible),
            store.drafts.single(),
        )
        assertEquals(CardProtectionMode.Unprotected, model.current.protection)
        assertEquals(CHURCH, model.current.boxId)
        assertEquals("", model.typed)
        assertFalse(model.isChanged)
        assertEquals(emptyList<Int>(), prompts)
        assertEquals(1, rebuilds)
    }

    @Test
    fun aProtectionChoiceThatDiffersFromTheStoredOneIsAChangeThatSaveStores() {
        val model = editor(cardId = stored(mode = CardProtectionMode.LockedVisible))
        assertEquals(CardProtectionMode.LockedVisible, model.current.protection)
        assertFalse(model.isChanged)

        model.chooseProtection(CardProtectionMode.Hidden)
        assertTrue(model.isChanged)
        model.chooseProtection(CardProtectionMode.LockedVisible)
        assertFalse(model.isChanged)
        model.chooseProtection(CardProtectionMode.Hidden)
        model.saveAndSettle()

        assertEquals(CardProtectionMode.Hidden, store.cards.getValue(CARD).protectionMode)
        assertEquals(1, rebuilds)
    }

    @Test
    fun aSaveThatLowersProtectionAsksTheOwnerAndThenWrites() {
        val off = CardProtectionMode.Unprotected
        val locked = CardProtectionMode.LockedVisible
        val hidden = CardProtectionMode.Hidden
        val changes = listOf<Pair<Pair<Long, CardProtectionMode>, CardEditorModel.() -> Unit>>(
            (0L to locked) to { chooseProtection(off) },
            (0L to hidden) to { chooseProtection(off) },
            (0L to hidden) to { chooseProtection(locked) },
            (LOCKED to off) to { chooseCollection(0) },
            (HIDDEN to off) to { chooseCollection(LOCKED) },
            // Its own setting then governs it, which is weaker than its collection's.
            (HIDDEN to off) to { chooseProtection(locked) },
        )
        changes.forEachIndexed { index, (card, change) ->
            val model = editor(cardId = stored(boxId = card.first, mode = card.second))
            model.change()

            model.saveAndSettle()

            assertEquals("change $index", List(index + 1) { R.string.change_card_protection }, prompts)
            assertEquals("change $index", CardEditorEnd.Saved, model.current.end)
        }
        assertEquals(List(changes.size) { true }, store.verified)
        assertEquals(changes.size, rebuilds)
    }

    @Test
    fun anUnlockedSessionStillAsksBeforeALoweringSave() {
        val id = stored(mode = CardProtectionMode.LockedVisible)
        unlock()
        val model = editor(cardId = id)
        model.chooseProtection(CardProtectionMode.Unprotected)

        model.saveAndSettle()

        assertEquals(listOf(R.string.change_card_protection), prompts)
        assertEquals(listOf(true), store.verified)
    }

    @Test
    fun aSaveThatRaisesOrKeepsProtectionAsksNothing() {
        val off = CardProtectionMode.Unprotected
        val locked = CardProtectionMode.LockedVisible
        val changes = listOf<Pair<Pair<Long, CardProtectionMode>, CardEditorModel.() -> Unit>>(
            (CHURCH to off) to { chooseProtection(locked) },
            (CHURCH to locked) to { chooseProtection(CardProtectionMode.Hidden) },
            (CHURCH to off) to { chooseCollection(HIDDEN) },
            (LOCKED to off) to { type("Renamed") },
            (CHURCH to locked) to { chooseCollection(HIDDEN) },
        )
        for ((card, change) in changes) {
            val model = editor(cardId = stored(boxId = card.first, mode = card.second))
            model.change()

            model.saveAndSettle()

            assertEquals(CardEditorEnd.Saved, model.current.end)
        }
        assertEquals(emptyList<Int>(), prompts)
        assertEquals(List(changes.size) { false }, store.verified)
        assertEquals(changes.size, rebuilds)
    }

    @Test
    fun aRefusedCheckWritesNothingAndKeepsTheEditorWithItsValues() {
        outcome = DeviceOwnerAuthOutcome.Failed
        val model = editor(cardId = stored(boxId = LOCKED))
        model.type("Typed")
        model.chooseCollection(FAMILY)
        model.chooseProtection(CardProtectionMode.Unprotected)

        for (write in listOf(model::save, model::archive)) {
            write()
            settle()

            assertNull(model.current.end)
            assertNull(model.current.failure)
            assertFalse(model.current.isBusy)
            assertEquals("Typed", model.typed)
            assertEquals(FAMILY, model.current.boxId)
            assertEquals(CardProtectionMode.Unprotected, model.current.protection)
            assertTrue(model.canSave)
        }
        assertEquals(2, prompts.size)
        assertEquals(emptyList<String>(), store.calls)
        assertEquals(emptyList<Int>(), announced)
        assertEquals(0, rebuilds)
    }

    @Test
    fun everyWriteIsOffWhileTheOwnerCheckRuns() {
        val prompt = CompletableDeferred<DeviceOwnerAuthOutcome>()
        openPrompt = prompt
        val model = editor(cardId = stored(boxId = LOCKED))
        model.chooseCollection(0)

        model.save()
        settle()
        assertTrue(model.current.isBusy)
        assertFalse(model.canSave)
        assertFalse(model.current.canChangeStored)
        assertFalse(model.current.canDelete)
        model.save()
        model.archive()
        model.unarchive()
        model.delete()
        prompt.complete(DeviceOwnerAuthOutcome.Success)
        settle()

        assertEquals(listOf("update"), store.calls)
        assertEquals(1, prompts.size)
    }

    @Test
    fun archiveAsksWhenItLowersProtectionWhateverIsChosenAndNotSaved() {
        val id = stored(boxId = LOCKED)
        val model = editor(cardId = id)
        model.chooseProtection(CardProtectionMode.Hidden)
        model.chooseCollection(HIDDEN)

        model.archive()
        settle()

        assertEquals(listOf(R.string.change_card_protection), prompts)
        assertEquals(listOf("archive $id"), store.calls)
        assertEquals(listOf(true), store.verified)
        assertEquals(1, rebuilds)
    }

    @Test
    fun archiveThatKeepsTheCardsOwnProtectionAsksNothing() {
        val id = stored(mode = CardProtectionMode.LockedVisible)
        val model = editor(cardId = id)
        model.chooseProtection(CardProtectionMode.Unprotected)

        model.archive()
        settle()

        assertEquals(emptyList<Int>(), prompts)
        assertEquals(listOf(false), store.verified)
    }

    @Test
    fun unarchiveAsksWhenItLowersProtection() {
        store.boxes = store.boxes.map {
            if (it.id == ARCHIVED) box(ARCHIVED, it.name, mode = CardProtectionMode.LockedVisible) else it
        }
        val id = stored(boxId = ARCHIVED)
        outcome = DeviceOwnerAuthOutcome.Failed
        val model = editor(cardId = id)

        model.unarchive()
        settle()
        assertEquals(emptyList<String>(), store.calls)
        outcome = DeviceOwnerAuthOutcome.Success
        model.unarchive()
        settle()

        assertEquals(listOf("unarchive $id"), store.calls)
        assertEquals(listOf(true), store.verified)
        assertEquals(1, rebuilds)
    }

    @Test
    fun deleteAsksNoOwnerCheck() {
        val id = stored(mode = CardProtectionMode.Hidden)
        val model = editor(cardId = id)

        model.delete()
        settle()

        assertEquals(emptyList<Int>(), prompts)
        assertEquals(listOf("delete $id"), store.calls)
    }

    @Test
    fun theCollectionsRelistAsTheSessionUnlocksAndLocksAndTheChoicesStay() {
        val model = editor(collectionId = CHURCH)
        model.type("Typed")
        model.chooseProtection(CardProtectionMode.Hidden)
        model.chooseCollection(HIDDEN)

        unlock()

        val unlocked = model.current.collections
        assertEquals(listOf("Church", "family", "Kept apart", "Men's group"), unlocked.map { it.name })
        assertEquals(listOf(false, false, false, false), unlocked.map { it.isLocked })

        session.relock()
        settle()

        assertEquals(listOf("Church", "family", "Men's group"), model.current.collections.map { it.name })
        assertEquals(listOf(false, false, true), model.current.collections.map { it.isLocked })
        assertEquals("Typed", model.typed)
        assertEquals(HIDDEN, model.current.boxId)
        assertEquals(CardProtectionMode.Hidden, model.current.protection)
    }

    @Test
    fun theChosenProtectionSurvivesTheProcess() {
        val model = editor(cardId = stored())
        model.chooseProtection(CardProtectionMode.Hidden)

        val restored = editor(cardId = CARD, savedState = endedProcess(model.savedValues()))

        assertEquals(CardProtectionMode.Hidden, restored.current.protection)
        assertEquals(CardProtectionMode.Unprotected, restored.current.openedProtection)
        assertTrue(restored.isChanged)
    }

    @Test
    fun aRestoredEditorOfAProtectedCardClosesWhileLockedWithoutItsTitle() {
        for ((boxId, mode) in listOf(
            0L to CardProtectionMode.LockedVisible,
            0L to CardProtectionMode.Hidden,
            HIDDEN to CardProtectionMode.Unprotected,
        )) {
            val first = editor(cardId = stored(boxId = boxId, mode = mode))
            assertNull("A card opened while locked stays", first.current.end)

            // The fake hides no card here, so the values are saved as those of an open card are.
            val restored = editor(cardId = CARD, savedState = endedProcess(first.savedValues()))

            assertEquals(CardEditorEnd.Locked, restored.current.end)
            assertEquals(CardEditorPhase.Loading, restored.current.phase)
            assertEquals("", restored.typed)
            assertNull(restored.current.storedTitle)
        }
        assertFalse(CardEditorEnd.Locked.closesCardPage)
        assertEquals(emptyList<String>(), store.calls)
    }

    @Test
    fun aRestoredEditorStaysWhileUnlocked() {
        val saved = editor(cardId = stored(mode = CardProtectionMode.Hidden)).savedValues()
        unlock()

        val restored = editor(cardId = CARD, savedState = endedProcess(saved))

        assertNull(restored.current.end)
        assertEquals("Sarah Mitchell", restored.current.storedTitle)
    }

    @Test
    fun anEditorOfAProtectedCardSavesOnlyTheCloseMarker() {
        hiddenCards += CARD
        unlock()
        val model = editor(cardId = stored(mode = CardProtectionMode.Hidden))
        model.type("Typed")

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun aNewCardWithHiddenChosenSavesWhatIsTyped() {
        val model = editor()
        model.type("Typed")
        model.chooseProtection(CardProtectionMode.Hidden)

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun aProtectedNewCardSavesOnlyTheCloseMarkerLockedAndUnlocked() {
        val choices = listOf<Pair<String, CardEditorModel.() -> Unit>>(
            "a Locked collection" to { chooseCollection(LOCKED) },
            "a Hidden collection" to { chooseCollection(HIDDEN) },
            "Locked itself" to { chooseProtection(CardProtectionMode.LockedVisible) },
            "Hidden itself" to { chooseProtection(CardProtectionMode.Hidden) },
        )
        for (isUnlocked in listOf(false, true)) {
            if (isUnlocked) unlock()
            for ((name, choose) in choices) {
                val model = editor()
                model.choose()
                assertEquals("$name, unlocked $isUnlocked, nothing typed", CloseMarker, model.savedValues())
                model.type("Typed")
                assertEquals("$name, unlocked $isUnlocked", CloseMarker, model.savedValues())
            }
        }
    }

    @Test
    fun aProtectedNewCardDoesNotComeBackAndWritesNothing() {
        val model = editor(collectionId = HIDDEN)
        model.type("Typed")

        val restored = editor(collectionId = HIDDEN, savedState = endedProcess(model.savedValues()))

        assertNotNull(restored.current.end)
        assertEquals("", restored.typed)
        assertEquals(emptyList<String>(), store.calls)
    }

    @Test
    fun anUnprotectedNewCardSavesWhatIsTypedAndSoDoesAChangeBack() {
        for (id in listOf(0L, CHURCH)) {
            val model = editor(collectionId = id)
            model.type("Typed")

            assertEquals("collection $id", "Typed", model.savedValues()["title"])
        }
        val model = editor()
        model.type("Typed")

        model.chooseCollection(LOCKED)
        assertEquals(CloseMarker, model.savedValues())
        model.chooseCollection(CHURCH)
        assertEquals("Typed", model.savedValues()["title"])
        model.chooseProtection(CardProtectionMode.Hidden)
        assertEquals(CloseMarker, model.savedValues())
        model.chooseProtection(CardProtectionMode.Unprotected)
        assertEquals("Typed", model.savedValues()["title"])
    }

    @Test
    fun aNewCardWithAnUnreadCollectionSavesOnlyTheCloseMarker() {
        val unread = unloaded(collectionId = CHURCH)
        unread.type("Typed")
        assertEquals(CloseMarker, unread.savedValues())
        val loose = unloaded()
        loose.type("Typed")
        assertEquals("Typed", loose.savedValues()["title"])

        store.collectionsFailure = IOException("Unreadable")
        val failed = editor(collectionId = CHURCH)
        failed.type("Typed")

        assertEquals(CloseMarker, failed.savedValues())
    }

    @Test
    fun aLockAsTheAppStopsPutsNoTextOfAProtectedNewCardIntoTheSavedState() {
        unlock()
        val model = editor()
        model.chooseCollection(HIDDEN)
        model.type("Typed")

        session.appStopped()

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun anExistingUnprotectedCardKeepsItsTitleWhateverIsChosenAndNotSaved() {
        val model = editor(cardId = stored())
        model.type("Typed")
        model.chooseCollection(HIDDEN)
        model.chooseProtection(CardProtectionMode.Hidden)

        assertEquals("Typed", model.savedValues()["title"])
    }

    @Test
    fun aSaveInFlightSavesOnlyTheCloseMarkerAndSoDoesTheSavedEditor() {
        val model = editor()
        model.type("Once")

        model.save()
        assertEquals(CloseMarker, model.savedValues())
        settle()

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun anEditorRestoredFromTheCloseMarkerClosesAndWritesNothing() {
        val restored = editor(cardId = stored(), savedState = endedProcess(CloseMarker))

        assertNotNull(restored.current.end)
        assertEquals("", restored.typed)
        assertNull(restored.current.storedTitle)
        assertEquals(emptyList<String>(), store.calls)
    }

    @Test
    fun aRestoredEditorThatCannotJudgeProtectionWhileLockedShowsNothing() {
        val saved = editor(cardId = stored()).savedValues()
        store.collectionsFailure = IOException("Unreadable")

        val restored = editor(cardId = CARD, savedState = endedProcess(saved))

        assertEquals(CardEditorPhase.Unreadable, restored.current.phase)
        assertEquals("", restored.typed)
        assertNull(restored.current.storedTitle)
        assertEquals(ChangeFailure("Unreadable"), restored.current.failure)
    }

    private fun lock() {
        session.relock()
        settle()
    }

    @Test
    fun aLockClosesTheEditorOfAHiddenCardAndNothingIsWritten() {
        val model = editor(cardId = stored())
        model.type("Typed before the lock")
        hiddenCards += CARD

        lock()
        model.saveAndSettle()
        model.archive()
        model.delete()
        settle()

        assertEquals(CardEditorEnd.Locked, model.current.end)
        assertEquals(emptyList<String>(), store.calls)
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun aLockOfALockedSessionClosesItToo() {
        val model = editor(cardId = stored())
        lock()
        assertNull(model.current.end)
        hiddenCards += CARD

        lock()

        assertEquals(CardEditorEnd.Locked, model.current.end)
    }

    @Test
    fun aLockLeavesAnUnprotectedCardsEditorWithItsTypedText() {
        val model = editor(cardId = stored())
        model.type("Typed before the lock")

        lock()

        assertNull(model.current.end)
        assertEquals("Typed before the lock", model.typed)
        assertTrue(model.canSave)
    }

    @Test
    fun aLockDuringTheOwnerCheckWritesNothing() {
        val prompt = CompletableDeferred<DeviceOwnerAuthOutcome>()
        openPrompt = prompt
        val model = editor(cardId = stored(boxId = LOCKED))
        model.chooseCollection(0)
        model.save()
        settle()
        hiddenCards += CARD

        lock()
        prompt.complete(DeviceOwnerAuthOutcome.Success)
        settle()

        assertEquals(CardEditorEnd.Locked, model.current.end)
        assertEquals(emptyList<String>(), store.calls)
    }

    @Test
    fun aLockLeavesANewCardsEditorOpen() {
        val model = editor(collectionId = CHURCH)
        model.type("Not saved yet")
        hiddenCards += CARD

        lock()

        assertNull(model.current.end)
        assertEquals("Not saved yet", model.typed)
    }
}
