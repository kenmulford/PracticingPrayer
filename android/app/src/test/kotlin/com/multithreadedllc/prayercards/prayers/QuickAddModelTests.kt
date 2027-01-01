package com.multithreadedllc.prayercards.prayers

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.multithreadedllc.prayercards.collections.endedProcess
import com.multithreadedllc.prayercards.confidential.CloseMarker
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddPrayer
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddRequest
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddSystemCard
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddTarget
import java.io.IOException
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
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
private const val CHURCH = 3L
private const val LOCKED = 5L
private const val HIDDEN = 6L

private const val QUICK = 4L
private const val PICKED = 9L
private const val OTHER = 10L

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

private fun quickCard(title: String = "Quick Add", mode: CardProtectionMode = CardProtectionMode.Unprotected) =
    QuickAddSystemCard(
        card = PrayerCardRecord(
            id = QUICK,
            title = title,
            canNotify = false,
            prayerFrequency = PrayerFrequency.Weekly,
            isAnswered = false,
            isFavorite = false,
            isSystem = true,
            isImported = false,
            protectionMode = mode,
            boxId = SYSTEM,
            preArchiveBoxId = null,
            systemKey = "quick_add",
            createdAtTicks = 0,
            updatedAtTicks = 0,
        ),
        box = box(SYSTEM, "System", isSystem = true),
    )

private data class FakeCard(val title: String, val mode: CardProtectionMode = CardProtectionMode.Unprotected)

/** The store's calls, in place of a database. */
private class FakeQuickAddStore : QuickAddStore {
    var boxes = listOf(
        box(SYSTEM, "System", isSystem = true),
        box(CHURCH, "Church"),
        box(LOCKED, "Men's group", mode = CardProtectionMode.LockedVisible),
        box(HIDDEN, "Kept apart", mode = CardProtectionMode.Hidden),
    )
    var card: QuickAddSystemCard? = quickCard()

    /** The cards that Select Card can hand the form. */
    val cards = mutableMapOf(PICKED to FakeCard("Picked"), OTHER to FakeCard("Other"))

    val requests = mutableListOf<QuickAddRequest>()
    val systemSaves = mutableListOf<List<QuickAddPrayer>>()

    var collectionsFailure: Exception? = null
    var cardFailure: Exception? = null
    var titleFailure: Exception? = null
    var writeFailure: Exception? = null
    var duringWrite: () -> Unit = {}

    override fun collections(): List<CardBoxRecord> {
        collectionsFailure?.let { throw it }
        return boxes
    }

    override fun systemCard(): QuickAddSystemCard? {
        cardFailure?.let { throw it }
        return card
    }

    override fun cardTitle(id: Long, isSessionUnlocked: Boolean): String? {
        titleFailure?.let { throw it }
        return cards[id]?.takeIf { isSessionUnlocked || it.mode == CardProtectionMode.Unprotected }?.title
    }

    override fun save(request: QuickAddRequest, now: LocalDateTime): Int {
        write()
        requests += request
        return request.prayers.count { it.title.isNotBlank() }
    }

    override fun saveToSystemCard(prayers: List<QuickAddPrayer>, now: LocalDateTime): Int {
        write()
        systemSaves += prayers
        return prayers.count { it.title.isNotBlank() }
    }

    private fun write() {
        writeFailure?.let { throw it }
        duringWrite()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class QuickAddModelTests {
    private val dispatcher = StandardTestDispatcher()
    private val store = FakeQuickAddStore()
    private val announced = mutableListOf<Int>()

    /** Null leaves the prompt open until [prompt] completes. */
    private var outcome: DeviceOwnerAuthOutcome? = DeviceOwnerAuthOutcome.Success
    private val prompt = CompletableDeferred<DeviceOwnerAuthOutcome>()
    private var prompts = 0
    private val session = newSession()

    private fun newSession() = ConfidentialSession(
        authenticator = {
            prompts++
            outcome ?: prompt.await()
        },
        scope = CoroutineScope(dispatcher),
        announce = {},
    )

    @Before
    fun replaceTheMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun restoreTheMainDispatcher() = Dispatchers.resetMain()

    private fun unloaded(
        savedState: SavedStateHandle = SavedStateHandle(),
        session: ConfidentialSession = this.session,
        ioDispatcher: CoroutineDispatcher = dispatcher,
    ) = QuickAddModel(
        store = store,
        session = session,
        savedState = savedState,
        announce = { announced += it },
        preselectsSystemCard = true,
        ioDispatcher = ioDispatcher,
    )

    private fun quickAdd(
        savedState: SavedStateHandle = SavedStateHandle(),
        session: ConfidentialSession = this.session,
    ) = unloaded(savedState, session).also {
        it.load()
        settle()
    }

    private fun unlock() {
        session.toggle()
        settle()
    }

    private fun lock() {
        session.relock()
        settle()
    }

    /** The form a caller opens with its own prayers, without the Quick Add preselection. */
    private fun given(
        prayers: List<QuickAddPrayer> = listOf(QuickAddPrayer("Given", "Why")),
        cardTitle: String = "Given card",
        savedState: SavedStateHandle = SavedStateHandle(),
    ) = QuickAddModel(
        store = store,
        session = session,
        savedState = savedState,
        announce = { announced += it },
        startingPrayers = prayers,
        startingCardTitle = cardTitle,
        ioDispatcher = dispatcher,
    ).also {
        it.load()
        settle()
    }

    private fun settle() = dispatcher.scheduler.advanceUntilIdle()

    private val QuickAddModel.current get() = state.value

    private fun QuickAddModel.entry(index: Int) = current.entries[index]

    private val QuickAddModel.typedCardTitle get() = cardTitle.text.toString()

    private val QuickAddModel.titles get() = current.entries.map { it.title.text.toString() }

    private val QuickAddModel.canSave get() = current.canSave(cardTitle.text)

    private val QuickAddModel.isChanged get() = current.isChanged(cardTitle.text)

    private fun QuickAddModel.typeTitle(text: String, at: Int = 0) = entry(at).title.type(text)

    private fun TextFieldState.type(text: String) {
        setTextAndPlaceCursorAtEnd(text)
        // Nothing composes here to tell the watchers of a write.
        Snapshot.sendApplyNotifications()
    }

    private fun QuickAddModel.saveAndSettle() {
        save()
        settle()
    }

    @Test
    fun itOpensOnTheQuickAddCardWithOneBlankPrayer() {
        val model = quickAdd()

        assertEquals(QuickAddTo.ExistingCard, model.current.addTo)
        assertEquals(listOf(""), model.titles)
        assertEquals(QUICK, model.current.selectedCardId)
        assertEquals("Quick Add", model.current.systemCardTitle)
        assertFalse(model.canSave)
        assertFalse(model.isChanged)
    }

    @Test
    fun beforeTheFirstReadsAPrayerTitleAloneCanBeSaved() {
        val model = unloaded()

        assertNull(model.current.systemCardTitle)
        assertEquals(emptyList<String>(), model.current.collections.map { it.name })
        model.typeTitle("Healing")
        assertTrue(model.canSave)
    }

    @Test
    fun withoutAQuickAddCardNothingIsWrittenUntilSave() {
        store.card = null
        val model = quickAdd()

        assertNull(model.current.selectedCardId)
        assertNull(model.current.systemCardTitle)
        assertTrue(store.systemSaves.isEmpty())
        model.typeTitle("Healing")
        model.saveAndSettle()

        assertEquals(listOf("Healing"), store.systemSaves.single().map { it.title })
    }

    @Test
    fun saveNeedsAFilledPrayerTitle() {
        val model = quickAdd()
        model.entry(0).details.type("Details alone")

        for (blank in listOf("", "  ", "\u00A0", " \n\u2007\u202F\u3000")) {
            model.typeTitle(blank)
            assertFalse("saves ${blank.map { it.code }}", model.canSave)
            model.saveAndSettle()
        }
        model.addPrayer()
        model.typeTitle("Healing", at = 1)

        assertTrue(model.canSave)
        assertTrue(store.systemSaves.isEmpty())
    }

    @Test
    fun aNewCardNeedsAFilledCardTitle() {
        val model = quickAdd()
        model.typeTitle("Healing")
        model.chooseAddTo(QuickAddTo.NewCard)

        assertFalse(model.canSave)
        model.cardTitle.type(" \u00A0 ")
        assertFalse(model.canSave)
        model.cardTitle.type("Family")
        assertTrue(model.canSave)
    }

    @Test
    fun aCallersExistingCardNeedsAPick() {
        val model = given()

        model.chooseAddTo(QuickAddTo.ExistingCard)

        assertNull(model.current.selectedCardId)
        assertFalse(model.current.targetsSystemCard)
        assertFalse(model.canSave)
        model.selectCard(PICKED, "Picked")
        assertTrue(model.canSave)
    }

    @Test
    fun typedTextAndAnAddedEntryAreChanges() {
        val model = quickAdd()

        model.typeTitle("Healing")
        assertTrue(model.isChanged)
        model.typeTitle("  ")
        assertFalse(model.isChanged)
        model.entry(0).details.type("Soon")
        assertTrue(model.isChanged)
        model.entry(0).details.type("")
        model.addPrayer()
        assertTrue(model.isChanged)
    }

    @Test
    fun addToAndCollectionAloneAreNoChange() {
        val model = quickAdd()

        model.chooseAddTo(QuickAddTo.NewCard)
        assertFalse(model.isChanged)
        model.chooseCollection(CHURCH)
        assertFalse(model.isChanged)
        model.cardTitle.type("Family")
        assertTrue(model.isChanged)
        model.chooseAddTo(QuickAddTo.ExistingCard)
        assertFalse(model.isChanged)
    }

    @Test
    fun onlyACardOtherThanTheQuickAddCardIsAChange() {
        val model = quickAdd()

        model.selectCard(QUICK, "Quick Add")
        assertFalse(model.isChanged)
        assertNull(model.current.pickedCardTitle)
        model.selectCard(PICKED, "Picked")
        assertTrue(model.isChanged)
        assertEquals(PICKED, model.current.selectedCardId)
    }

    @Test
    fun existingCardClearsTheOtherTargetAndKeepsThePrayers() {
        val model = quickAdd()
        model.typeTitle("Healing")
        model.chooseAddTo(QuickAddTo.NewCard)
        model.cardTitle.type("Family")
        model.chooseCollection(CHURCH)

        model.chooseAddTo(QuickAddTo.ExistingCard)

        assertEquals("", model.typedCardTitle)
        assertEquals(0L, model.current.collectionId)
        assertEquals(QUICK, model.current.selectedCardId)
        assertEquals(listOf("Healing"), model.titles)
    }

    @Test
    fun newCardDropsThePickAndKeepsThePrayers() {
        val model = quickAdd()
        model.typeTitle("Healing")
        model.selectCard(PICKED, "Picked")

        model.chooseAddTo(QuickAddTo.NewCard)

        assertNull(model.current.pickedCardId)
        assertNull(model.current.pickedCardTitle)
        assertEquals(listOf("Healing"), model.titles)
        model.chooseAddTo(QuickAddTo.ExistingCard)
        assertEquals(QUICK, model.current.selectedCardId)
    }

    @Test
    fun removingAnEntryKeepsTheOthersAndTheLastOneStays() {
        val model = quickAdd()
        val only = model.entry(0).id
        model.removePrayer(only)
        assertEquals(1, model.current.entries.size)

        model.typeTitle("First")
        model.addPrayer()
        model.typeTitle("Second", at = 1)
        model.addPrayer()
        model.typeTitle("Third", at = 2)
        model.removePrayer(model.entry(1).id)

        assertEquals(listOf("First", "Third"), model.titles)
        model.removePrayer(only)
        model.addPrayer()
        assertEquals(listOf("Third", ""), model.titles)
        assertEquals(2, model.current.entries.map { it.id }.distinct().size)
    }

    @Test
    fun aSaveGoesToTheQuickAddCardInOrder() {
        val model = quickAdd()
        model.typeTitle("First")
        model.addPrayer()
        model.typeTitle("Second", at = 1)
        model.entry(1).details.type("Soon")

        model.saveAndSettle()

        assertEquals(
            listOf(QuickAddPrayer("First", ""), QuickAddPrayer("Second", "Soon")),
            store.systemSaves.single(),
        )
        assertTrue(store.requests.isEmpty())
        assertEquals(listOf(2), announced)
        assertTrue(model.current.isSaved)
        assertFalse(model.canSave)
    }

    @Test
    fun aPickOfTheQuickAddCardStillSavesToIt() {
        val model = quickAdd()
        model.selectCard(QUICK, "Quick Add")
        model.typeTitle("Healing")

        model.saveAndSettle()

        assertEquals(1, store.systemSaves.size)
        assertTrue(store.requests.isEmpty())
    }

    @Test
    fun aSaveGoesToANewCardInItsCollection() {
        val model = quickAdd()
        model.chooseAddTo(QuickAddTo.NewCard)
        model.cardTitle.type("Family")
        model.chooseCollection(CHURCH)
        model.typeTitle("Healing")

        model.saveAndSettle()

        assertEquals(QuickAddTarget.NewCard("Family", CHURCH), store.requests.single().target)
        assertTrue(store.systemSaves.isEmpty())
        assertEquals(listOf(1), announced)
    }

    @Test
    fun aSaveGoesToAPickedCard() {
        val model = quickAdd()
        model.selectCard(PICKED, "Picked")
        model.typeTitle("Healing")

        model.saveAndSettle()

        assertEquals(QuickAddTarget.ExistingCard(PICKED), store.requests.single().target)
        assertTrue(store.systemSaves.isEmpty())
    }

    @Test
    fun aCallersSaverWritesWhatDoesNotGoToTheQuickAddCard() {
        val saved = mutableListOf<QuickAddRequest>()
        val model = QuickAddModel(
            store = store,
            session = session,
            savedState = SavedStateHandle(),
            announce = { announced += it },
            startingPrayers = listOf(QuickAddPrayer("Given")),
            startingCardTitle = "Given card",
            saver = { request, _ ->
                saved += request
                7
            },
            ioDispatcher = dispatcher,
        )

        model.saveAndSettle()

        assertEquals(QuickAddTarget.NewCard("Given card", 0), saved.single().target)
        assertTrue(store.requests.isEmpty())
        assertEquals(listOf(7), announced)
    }

    @Test
    fun aSecondSaveWhileOneRunsWritesNothing() {
        val model = quickAdd()
        model.typeTitle("Once")

        model.save()
        assertTrue(model.current.isSaving)
        assertFalse(model.canSave)
        model.save()
        model.addPrayer()
        settle()
        model.saveAndSettle()

        assertEquals(1, store.systemSaves.size)
        assertEquals(1, model.current.entries.size)
        assertFalse(model.current.isSaving)
    }

    @Test
    fun aSaveFinishesWhenTheFormIsClosedWhileItRuns() {
        val model = unloaded()
        val owner = ViewModelStore()
        ViewModelProvider.create(owner, viewModelFactory { initializer { model } })[QuickAddModel::class]
        model.typeTitle("Closed")
        store.duringWrite = { owner.clear() }

        model.saveAndSettle()

        assertEquals(1, store.systemSaves.size)
        assertEquals(listOf(1), announced)
    }

    @Test
    fun aFailedSaveShowsItsErrorAndKeepsTheEntries() {
        val model = quickAdd()
        model.chooseAddTo(QuickAddTo.NewCard)
        model.cardTitle.type("Family")
        model.typeTitle("Healing")
        store.writeFailure = IOException("The disk is full")

        model.saveAndSettle()

        assertEquals(ChangeFailure("The disk is full"), model.current.saveFailure)
        assertFalse(model.current.isSaved)
        assertFalse(model.current.isSaving)
        assertEquals(listOf("Healing"), model.titles)
        assertEquals("Family", model.typedCardTitle)
        assertEquals(emptyList<Int>(), announced)
        model.dismissSaveFailure()
        assertNull(model.current.saveFailure)
        assertTrue(model.canSave)
    }

    @Test
    fun aProtectedQuickAddCardIsMaskedAndStillSavedTo() {
        for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
            store.card = quickCard("Private", mode)
            val model = quickAdd()

            assertEquals("Protected", model.current.systemCardTitle)
            model.typeTitle("Healing")
            model.saveAndSettle()
        }
        assertEquals(2, store.systemSaves.size)
    }

    @Test
    fun theCollectionsLeaveOutSystemAndHiddenOnesAndMarkLockedOnes() {
        val model = quickAdd()

        assertEquals(listOf("Church", "Men's group"), model.current.collections.map { it.name })
        assertEquals(listOf(false, true), model.current.collections.map { it.isLocked })
    }

    @Test
    fun aFailedReadOfTheCollectionsShowsItsErrorAndKeepsTheFormUsable() {
        store.collectionsFailure = IOException("Unreadable")

        val model = quickAdd()

        assertEquals(ChangeFailure("Unreadable"), model.current.readFailure)
        assertEquals(emptyList<String>(), model.current.collections.map { it.name })
        assertEquals("Quick Add", model.current.systemCardTitle)
        model.typeTitle("Healing")
        assertTrue(model.canSave)
        model.dismissReadFailure()
        assertNull(model.current.readFailure)
    }

    @Test
    fun aFailedReadOfTheQuickAddCardForgetsTheNameReadBefore() {
        store.card = quickCard("Named before")
        val model = quickAdd()
        assertEquals("Named before", model.current.systemCardTitle)
        store.cardFailure = IOException("Unreadable")

        model.load()
        settle()

        assertEquals(ChangeFailure("Unreadable"), model.current.readFailure)
        assertNull(model.current.systemCardTitle)
        assertTrue(model.current.targetsSystemCard)
        assertFalse(model.isChanged)
        assertEquals(listOf("Church", "Men's group"), model.current.collections.map { it.name })
    }

    @Test
    fun aCallersPrayersAndCardTitleOpenOnNewCardUnchanged() {
        val model = given(listOf(QuickAddPrayer("First", "Why"), QuickAddPrayer("Second")))

        assertEquals(QuickAddTo.NewCard, model.current.addTo)
        assertEquals("Given card", model.typedCardTitle)
        assertEquals(listOf("First", "Second"), model.titles)
        assertEquals("Why", model.entry(0).details.text.toString())
        assertFalse(model.isChanged)
        assertTrue(model.canSave)
        model.typeTitle("Other")
        assertTrue(model.isChanged)
        model.typeTitle("First")
        assertFalse(model.isChanged)
    }

    @Test
    fun aReturnToNewCardRestoresTheGivenCardTitle() {
        val model = given()
        model.cardTitle.type("Edited")

        model.chooseAddTo(QuickAddTo.ExistingCard)
        assertTrue(model.isChanged)
        model.chooseAddTo(QuickAddTo.NewCard)

        assertEquals("Given card", model.typedCardTitle)
        assertFalse(model.isChanged)
    }

    @Test
    fun aRestoredFormKeepsItsEntriesAndNewCardTarget() {
        val model = quickAdd()
        model.chooseAddTo(QuickAddTo.NewCard)
        model.cardTitle.type("Family")
        model.chooseCollection(CHURCH)
        model.typeTitle("First")
        model.addPrayer()
        model.typeTitle("Second", at = 1)
        model.entry(1).details.type("Soon")
        settle()

        val restored = quickAdd(endedProcess(model.savedValues()))

        assertEquals(QuickAddTo.NewCard, restored.current.addTo)
        assertEquals("Family", restored.typedCardTitle)
        assertEquals(CHURCH, restored.current.collectionId)
        assertEquals(listOf("First", "Second"), restored.titles)
        assertEquals("Soon", restored.entry(1).details.text.toString())
        assertEquals(model.current.entries.map { it.id }, restored.current.entries.map { it.id })
        assertTrue(restored.isChanged)
        restored.addPrayer()
        assertEquals(3, restored.current.entries.map { it.id }.distinct().size)
    }

    @Test
    fun aRestoredFormKeepsItsPickAndReadsTheQuickAddCardAgain() {
        store.card = quickCard("Named before")
        val model = quickAdd()
        model.selectCard(PICKED, "Picked")
        settle()
        store.card = quickCard("Private", CardProtectionMode.LockedVisible)

        val restored = quickAdd(endedProcess(model.savedValues()))

        assertEquals(PICKED, restored.current.selectedCardId)
        assertEquals("Picked", restored.current.pickedCardTitle)
        assertEquals("Protected", restored.current.systemCardTitle)
        assertTrue(restored.isChanged)
    }

    @Test
    fun aRestoredFormStillComparesWithWhatItOpenedWith() {
        val saved = given().savedValues()

        // Process death can lose what the caller passed.
        val restored = given(prayers = emptyList(), cardTitle = "", savedState = endedProcess(saved))

        assertEquals("Given card", restored.typedCardTitle)
        assertEquals(listOf("Given"), restored.titles)
        assertFalse(restored.isChanged)
        restored.chooseAddTo(QuickAddTo.ExistingCard)
        restored.chooseAddTo(QuickAddTo.NewCard)
        assertEquals("Given card", restored.typedCardTitle)
    }

    @Test
    fun theCollectionsFollowAnUnlockAndALock() {
        val model = quickAdd()

        unlock()

        assertEquals(listOf("Church", "Men's group", "Kept apart"), model.current.collections.map { it.name })
        assertEquals(listOf(false, false, false), model.current.collections.map { it.isLocked })

        lock()

        assertEquals(listOf("Church", "Men's group"), model.current.collections.map { it.name })
        assertEquals(listOf(false, true), model.current.collections.map { it.isLocked })
    }

    @Test
    fun aLockDropsProtectedNamesBeforeTheNewReadEnds() {
        store.card = quickCard("Private", CardProtectionMode.LockedVisible)
        store.cards[PICKED] = FakeCard("Kept picked", CardProtectionMode.LockedVisible)
        // A scheduler of its own, so that a read waits until the test runs it.
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        fun drain() = repeat(8) {
            settle()
            io.scheduler.advanceUntilIdle()
        }
        val model = unloaded(ioDispatcher = io)
        session.toggle()
        model.load()
        drain()
        assertEquals("Private", model.current.systemCardTitle)
        model.selectCard(PICKED, "Kept picked")

        lock()

        assertNull(model.current.systemCardTitle)
        assertNull(model.current.pickedCardTitle)
        assertEquals(listOf("Church", "Men's group"), model.current.collections.map { it.name })
        drain()
        assertNull(model.current.pickedCardId)
        assertEquals("Protected", model.current.systemCardTitle)
    }

    @Test
    fun aLockClearsAProtectedPickAndAnUnlockDoesNotBringItBack() {
        for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
            store.cards[PICKED] = FakeCard("Private", mode)
            val model = quickAdd()
            unlock()
            model.selectCard(PICKED, "Private")
            model.typeTitle("Healing")

            lock()

            assertNull(model.current.pickedCardId)
            assertNull(model.current.pickedCardTitle)
            assertEquals(QUICK, model.current.selectedCardId)
            assertEquals(listOf("Healing"), model.titles)
            unlock()
            assertNull(model.current.pickedCardId)
            lock()
        }
    }

    @Test
    fun aLockKeepsAnUnprotectedPick() {
        val model = quickAdd()
        unlock()
        model.selectCard(PICKED, "Picked")

        lock()

        assertEquals(PICKED, model.current.selectedCardId)
        assertEquals("Picked", model.current.pickedCardTitle)
    }

    @Test
    fun aLockKeepsAProtectedQuickAddCardMaskedAndSavedTo() {
        store.card = quickCard("Private", CardProtectionMode.Hidden)
        val model = quickAdd()
        unlock()
        assertEquals("Private", model.current.systemCardTitle)
        model.selectCard(QUICK, "Private")

        lock()

        assertEquals("Protected", model.current.systemCardTitle)
        assertEquals(QUICK, model.current.selectedCardId)
        model.typeTitle("Healing")
        model.saveAndSettle()
        assertEquals(1, store.systemSaves.size)
    }

    @Test
    fun aPickedCardThatCantBeReadAtTheLockIsCleared() {
        val model = quickAdd()
        unlock()
        model.selectCard(PICKED, "Picked")
        store.titleFailure = IOException("Unreadable")

        lock()

        assertNull(model.current.pickedCardId)
        assertNull(model.current.pickedCardTitle)
        assertEquals(ChangeFailure("Unreadable"), model.current.readFailure)
    }

    @Test
    fun aFormWithoutThePreselectionReadsNoneAfterALockClearsItsPick() {
        store.cards[PICKED] = FakeCard("Private", CardProtectionMode.LockedVisible)
        val model = given()
        model.chooseAddTo(QuickAddTo.ExistingCard)
        unlock()
        model.selectCard(PICKED, "Private")

        lock()

        assertNull(model.current.selectedCardId)
        assertNull(model.current.pickedCardTitle)
        assertFalse(model.canSave)
    }

    @Test
    fun aChosenCollectionThatTurnsHiddenIsKeptAndSavedInto() {
        val model = quickAdd()
        unlock()
        model.chooseAddTo(QuickAddTo.NewCard)
        model.cardTitle.type("Family")
        model.chooseCollection(HIDDEN)
        model.typeTitle("Healing")

        lock()

        assertEquals(HIDDEN, model.current.collectionId)
        assertFalse(model.current.collections.any { it.id == HIDDEN })
        model.saveAndSettle()
        assertEquals(QuickAddTarget.NewCard("Family", HIDDEN), store.requests.single().target)
    }

    @Test
    fun aRestoredFormOpensLockedWithAProtectedPickCleared() {
        store.cards[PICKED] = FakeCard("Private")
        val model = quickAdd()
        unlock()
        model.selectCard(PICKED, "Private")
        model.typeTitle("Healing")
        settle()
        val saved = model.savedValues()
        assertFalse(saved.toString().contains("Private"))
        store.cards[PICKED] = FakeCard("Private", CardProtectionMode.LockedVisible)

        // Process death ends the unlocked session with the process.
        val restored = quickAdd(endedProcess(saved), newSession())

        assertNull(restored.current.pickedCardId)
        assertNull(restored.current.pickedCardTitle)
        assertEquals(listOf("Healing"), restored.titles)
        assertEquals(CloseMarker, restored.savedValues())
    }

    /** A "New Card" form with a card title and a prayer typed. */
    private fun typedNewCard(collectionId: Long) = quickAdd().also {
        it.chooseAddTo(QuickAddTo.NewCard)
        it.cardTitle.type("Family")
        it.chooseCollection(collectionId)
        it.typeTitle("Healing")
        settle()
    }

    private fun assertKeepsTheTypedText(model: QuickAddModel, message: String = "") {
        val restored = quickAdd(endedProcess(model.savedValues()), newSession())

        assertFalse(message, restored.current.isSaved)
        assertEquals(message, model.titles, restored.titles)
        assertEquals(message, model.typedCardTitle, restored.typedCardTitle)
        assertTrue(message, restored.savedValues() != CloseMarker)
    }

    @Test
    fun aNewCardInAProtectedCollectionSavesOnlyTheCloseMarkerLockedAndUnlocked() {
        for (isUnlocked in listOf(false, true)) {
            if (isUnlocked) unlock()
            for (id in listOf(LOCKED, HIDDEN)) {
                val model = quickAdd()
                model.chooseAddTo(QuickAddTo.NewCard)
                model.chooseCollection(id)
                assertEquals("collection $id, nothing typed", CloseMarker, model.savedValues())
                model.cardTitle.type("Family")
                model.typeTitle("Healing")

                assertEquals("collection $id, unlocked $isUnlocked", CloseMarker, model.savedValues())
            }
        }
    }

    @Test
    fun aNewCardInAnUnprotectedCollectionKeepsItsTextAndSoDoesAChangeBack() {
        for (id in listOf(0L, CHURCH)) {
            assertKeepsTheTypedText(typedNewCard(id), "collection $id")
        }
        val model = typedNewCard(LOCKED)
        assertEquals(CloseMarker, model.savedValues())

        model.chooseCollection(CHURCH)
        assertKeepsTheTypedText(model, "back to Church")
        model.chooseCollection(HIDDEN)
        assertEquals(CloseMarker, model.savedValues())
        model.chooseAddTo(QuickAddTo.ExistingCard)
        assertKeepsTheTypedText(model, "back to Existing Card")
    }

    @Test
    fun aProtectedPickedCardSavesOnlyTheCloseMarkerAndAChangeBackSavesAgain() {
        unlock()
        for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
            store.cards[PICKED] = FakeCard("Private", mode)
            val model = quickAdd()
            model.selectCard(PICKED, "Private")
            settle()
            assertEquals("$mode, nothing typed", CloseMarker, model.savedValues())
            model.typeTitle("Healing")
            assertEquals("$mode", CloseMarker, model.savedValues())

            model.selectCard(OTHER, "Other")
            settle()
            assertKeepsTheTypedText(model, "another card")
            model.selectCard(PICKED, "Private")
            settle()
            assertEquals(CloseMarker, model.savedValues())
            model.chooseAddTo(QuickAddTo.NewCard)
            assertKeepsTheTypedText(model, "New Card")
        }
    }

    @Test
    fun aProtectedQuickAddCardSavesOnlyTheCloseMarker() {
        for (isUnlocked in listOf(false, true)) {
            if (isUnlocked) unlock()
            for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
                store.card = quickCard("Private", mode)
                val model = quickAdd()
                assertEquals("$mode, nothing typed", CloseMarker, model.savedValues())
                model.typeTitle("Healing")

                assertEquals("$mode, unlocked $isUnlocked", CloseMarker, model.savedValues())
                model.selectCard(PICKED, "Picked")
                settle()
                assertKeepsTheTypedText(model, "an unprotected card instead")
                model.selectCard(QUICK, "Private")
                settle()
                assertEquals(CloseMarker, model.savedValues())
            }
        }
    }

    @Test
    fun anUnprotectedTargetKeepsItsTextWithAndWithoutAQuickAddCard() {
        for (card in listOf(quickCard(), null)) {
            store.card = card
            val model = quickAdd()
            model.typeTitle("Healing")

            assertKeepsTheTypedText(model, "the Quick Add card ${card?.card?.id}")
        }
        val given = given()
        given.chooseAddTo(QuickAddTo.ExistingCard)
        assertTrue(given.savedValues() != CloseMarker)
    }

    @Test
    fun aProtectionNotReadCountsAsProtected() {
        val unread = unloaded()
        unread.typeTitle("Healing")
        assertEquals(CloseMarker, unread.savedValues())
        unread.chooseAddTo(QuickAddTo.NewCard)
        assertTrue(unread.savedValues() != CloseMarker)
        unread.chooseCollection(CHURCH)
        assertEquals(CloseMarker, unread.savedValues())

        val pending = quickAdd()
        pending.selectCard(PICKED, "Picked")
        assertEquals(CloseMarker, pending.savedValues())
        settle()
        assertTrue(pending.savedValues() != CloseMarker)
    }

    @Test
    fun aProtectionThatCannotBeReadCountsAsProtected() {
        store.cardFailure = IOException("Unreadable")
        assertEquals("the Quick Add card", CloseMarker, quickAdd().savedValues())
        store.cardFailure = null

        store.collectionsFailure = IOException("Unreadable")
        assertEquals("a chosen collection", CloseMarker, typedNewCard(CHURCH).savedValues())
        assertTrue(typedNewCard(0).savedValues() != CloseMarker)
        store.collectionsFailure = null

        val model = quickAdd()
        store.titleFailure = IOException("Unreadable")
        model.selectCard(PICKED, "Picked")
        settle()
        assertEquals("a picked card", CloseMarker, model.savedValues())
        assertNull(model.current.readFailure)
    }

    @Test
    fun aLockAsTheAppStopsPutsNoProtectedTextIntoTheSavedState() {
        store.cards[PICKED] = FakeCard("Private", CardProtectionMode.LockedVisible)
        unlock()
        val picked = quickAdd()
        picked.selectCard(PICKED, "Private")
        picked.typeTitle("Healing")
        val newCard = typedNewCard(HIDDEN)

        session.appStopped()

        assertEquals(CloseMarker, picked.savedValues())
        assertEquals(CloseMarker, newCard.savedValues())
    }

    @Test
    fun aPickDroppedByALockStaysOutOfTheSavedStateUntilThePersonChangesTheTarget() {
        store.cards[PICKED] = FakeCard("Private", CardProtectionMode.LockedVisible)
        val changes = listOf<Pair<String, QuickAddModel.() -> Unit>>(
            "Add To" to { chooseAddTo(QuickAddTo.NewCard) },
            "the card" to { selectCard(OTHER, "Other") },
        )
        for ((name, change) in changes) {
            val model = quickAdd()
            unlock()
            model.selectCard(PICKED, "Private")
            model.typeTitle("Healing")

            lock()

            assertNull(model.current.pickedCardId)
            assertEquals(listOf("Healing"), model.titles)
            assertEquals(CloseMarker, model.savedValues())
            unlock()
            assertEquals(CloseMarker, model.savedValues())
            model.change()
            settle()
            assertKeepsTheTypedText(model, name)
            lock()
        }
    }

    @Test
    fun aSaveInFlightSavesOnlyTheCloseMarkerAndSoDoesTheSavedForm() {
        val model = given()

        model.save()
        assertEquals(CloseMarker, model.savedValues())
        settle()

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun aFormRestoredFromTheCloseMarkerClosesAndSavesNothing() {
        val restored = given(savedState = endedProcess(CloseMarker))

        assertTrue(restored.current.isSaved)
        restored.save()
        settle()
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun aMaskedTapPicksTheCardOnceItIsUnlockedAndClosesThePicker() {
        store.cards[PICKED] = FakeCard("Private", CardProtectionMode.LockedVisible)
        val model = quickAdd()
        model.typeTitle("Healing")
        model.picker.open()

        model.picker.pickMasked(PICKED)
        settle()

        assertEquals(PICKED, model.current.selectedCardId)
        assertEquals("Private", model.current.pickedCardTitle)
        assertFalse(model.picker.isOpen.value)
        assertEquals(listOf("Healing"), model.titles)
    }

    @Test
    fun aFailedUnlockKeepsThePickerOpenAndTheEarlierPick() {
        val model = quickAdd()
        model.selectCard(OTHER, "Other")
        model.picker.open()
        outcome = DeviceOwnerAuthOutcome.Failed

        model.picker.pickMasked(PICKED)
        settle()

        assertTrue(model.picker.isOpen.value)
        assertFalse(model.picker.hasFailed.value)
        assertEquals(OTHER, model.current.selectedCardId)
    }

    @Test
    fun aSecondTapWhileThePromptIsUpPicksNothingMore() {
        val model = quickAdd()
        model.picker.open()
        outcome = null

        model.picker.pickMasked(PICKED)
        settle()
        model.picker.pickMasked(OTHER)
        settle()
        prompt.complete(DeviceOwnerAuthOutcome.Success)
        settle()

        assertEquals(1, prompts)
        assertEquals(PICKED, model.current.selectedCardId)
    }

    @Test
    fun aPickerClosedWhileThePromptIsUpPicksNothing() {
        val model = quickAdd()
        model.picker.open()
        outcome = null
        model.picker.pickMasked(PICKED)
        settle()

        model.picker.close()
        prompt.complete(DeviceOwnerAuthOutcome.Success)
        settle()

        assertNull(model.current.pickedCardId)
    }

    /** A form on a locked session, which notes whether the picker was up at each unlock it was told to speak. */
    private fun spokenUnlocks(openAtEach: MutableList<Boolean>, sessionSpoke: MutableList<Int>): QuickAddModel {
        val session = ConfidentialSession(
            authenticator = { outcome ?: prompt.await() },
            scope = CoroutineScope(dispatcher),
            announce = { sessionSpoke += it },
        )
        lateinit var model: QuickAddModel
        model = QuickAddModel(
            store = store,
            session = session,
            savedState = SavedStateHandle(),
            announce = { announced += it },
            announceUnlock = { openAtEach += model.picker.isOpen.value },
            ioDispatcher = dispatcher,
        )
        model.load()
        settle()
        model.picker.open()
        return model
    }

    @Test
    fun anUnlockFromThePickerIsSpokenOnceAfterThePickerCloses() {
        store.cards[PICKED] = FakeCard("Private", CardProtectionMode.LockedVisible)
        val openAtEach = mutableListOf<Boolean>()
        val sessionSpoke = mutableListOf<Int>()
        val model = spokenUnlocks(openAtEach, sessionSpoke)

        model.picker.pickMasked(PICKED)
        settle()

        assertEquals(listOf(false), openAtEach)
        assertEquals(emptyList<Int>(), sessionSpoke)
    }

    @Test
    fun anUnlockFromThePickerIsSpokenInsideItWhenTheCardCannotBeRead() {
        val openAtEach = mutableListOf<Boolean>()
        val model = spokenUnlocks(openAtEach, mutableListOf())
        store.titleFailure = IOException("Unreadable")

        model.picker.pickMasked(PICKED)
        settle()
        // The session is unlocked by now, so a second tap has no unlock to speak.
        model.picker.pickMasked(PICKED)
        settle()

        assertEquals(listOf(true), openAtEach)
    }

    @Test
    fun aFailedUnlockFromThePickerSpeaksNothing() {
        val openAtEach = mutableListOf<Boolean>()
        val sessionSpoke = mutableListOf<Int>()
        val model = spokenUnlocks(openAtEach, sessionSpoke)
        outcome = DeviceOwnerAuthOutcome.Failed

        model.picker.pickMasked(PICKED)
        settle()

        assertEquals(emptyList<Boolean>(), openAtEach)
        assertEquals(emptyList<Int>(), sessionSpoke)
    }

    @Test
    fun aCardReadThatFailsAfterTheUnlockShowsInThePickerUntilRetry() {
        val model = quickAdd()
        model.picker.open()
        store.titleFailure = IOException("Unreadable")

        model.picker.pickMasked(PICKED)
        settle()

        assertTrue(model.picker.hasFailed.value)
        assertTrue(model.picker.isOpen.value)
        assertNull(model.current.pickedCardId)
        model.picker.retry()
        assertFalse(model.picker.hasFailed.value)
    }
}
