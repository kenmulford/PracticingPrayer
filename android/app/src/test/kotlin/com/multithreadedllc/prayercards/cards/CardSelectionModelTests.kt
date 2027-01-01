package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.multithreadedllc.prayercards.collections.MainDispatcherRule
import com.multithreadedllc.prayercards.collections.collection
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardMergePlan
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val SARAH = listItem("Sarah", id = 1, active = 3)
private val DAVID = listItem("David", id = 2, active = 1)
private val ROSA = listItem("Aunt Rosa", id = 3)
private val SECRET = listItem("Protected", id = 4, isMasked = true)
private val QUICK_ADD = listItem("Quick Add", id = 9, active = 5).let { it.copy(card = it.card.copy(isSystem = true)) }

private val EVERY_CARD = listOf(SARAH, DAVID, ROSA, SECRET, QUICK_ADD)

private const val MERGED_ID = 40L

internal class CardSelectionModelTests {
    @get:Rule
    val main = MainDispatcherRule()

    private var collections: List<CardBoxRecord> = listOf(collection(7, "Family"), collection(8, "Church"))
    private var collectionsFailure: Exception? = null
    private val writes = mutableListOf<String>()
    private val failures = mutableMapOf<Long, Exception>()
    private val announced = mutableListOf<CardBulkAnnouncement>()
    /** What TalkBack is told without its focus moving. */
    private val spoken = mutableListOf<String>()
    private var reloads = 0
    /** The cards that a locked session hides. */
    private val hiddenCards = mutableSetOf<Long>()

    /** Runs as each card is written. */
    private var duringWrite: () -> Unit = {}

    private var plan = CardMergePlan(
        boxId = 0,
        preArchiveBoxId = null,
        isFavorite = false,
        protectionMode = CardProtectionMode.Unprotected,
        addedProtection = null,
        isProtected = false,
    )
    private var planFailure: Exception? = null

    /** The cards that a move or an archive would take protection from. */
    private var lowered = emptySet<Long>()

    /** For each move or archive written, whether it was told that the owner passed. */
    private val verified = mutableListOf<Boolean>()
    private var rebuilds = 0

    private var outcome = DeviceOwnerAuthOutcome.Success
    private val prompts = mutableListOf<Int>()

    /** While set, a prompt stays open until the test answers it. */
    private var prompt: CompletableDeferred<DeviceOwnerAuthOutcome>? = null

    private val session by lazy {
        ConfidentialSession(
            { reason ->
                prompts += reason
                prompt?.await() ?: outcome
            },
            CoroutineScope(main.dispatcher),
            announce = {},
        )
    }

    private val actions = CardBulkActions(
        moveCard = { id, boxId, ownerVerified ->
            write(id, "move $id to $boxId")
            verified += ownerVerified
        },
        archiveCard = { id, ownerVerified ->
            write(id, "archive $id")
            verified += ownerVerified
        },
        deleteCard = { write(it, "delete $it") },
        mergeCards = { ids, title ->
            write(ids.first(), "merge $ids $title")
            MERGED_ID
        },
        planMerge = {
            planFailure?.let { throw it }
            plan
        },
        reconcileReminders = { rebuilds++ },
        moveLowers = { id, _ -> id in lowered },
        archiveLowers = { it in lowered },
    )

    private fun write(id: Long, line: String) {
        duringWrite()
        failures[id]?.let { throw it }
        writes += line
    }

    private fun unlock() {
        session.toggle()
        main.idle()
        prompts.clear()
    }

    private fun relock() {
        session.relock()
        main.idle()
    }

    private fun model(
        savedState: SavedStateHandle = SavedStateHandle(),
        ioDispatcher: CoroutineDispatcher = main.dispatcher,
    ) = CardSelectionModel(
        savedState = savedState,
        actions = actions,
        readCollections = {
            collectionsFailure?.let { throw it }
            collections
        },
        announce = { announced += it },
        reload = { reloads++ },
        session = session,
        hidesCard = { it in hiddenCards },
        words = SelectionWords(
            count = { if (it == 0) "None Selected" else "$it Selected" },
            cancelled = { "Selection cancelled" },
        ),
        speak = { spoken += it },
        ioDispatcher = ioDispatcher,
    )

    /** A model that has read [cards] and selects [selected], which is in selection even with none. */
    private fun selecting(
        vararg selected: CardListItem,
        cards: List<CardListItem> = EVERY_CARD,
        savedState: SavedStateHandle = SavedStateHandle(),
    ) = model(savedState).apply {
        cardsRead(cards)
        start()
        selected.forEach { toggle(it.card.id) }
        main.idle()
    }

    private fun CardSelectionModel.settle(action: CardSelectionModel.() -> Unit) {
        action()
        main.idle()
    }

    private val CardSelectionModel.selectedIds: Set<Long> get() = state.value.selectedIds

    private val CardSelectionModel.typedName: String get() = mergeName.text.toString()

    /** What the field does as the person types. */
    private fun CardSelectionModel.typeName(name: String) {
        mergeName.setTextAndPlaceCursorAtEnd(name)
        mergeNameChanged()
    }

    private fun SavedStateHandle.holds(name: String): Boolean = keys().any { get<Any>(it) == name }

    @Test
    fun aPageStartsOutsideSelection() {
        val state = model().state.value

        assertFalse(state.isSelecting)
        assertEquals(emptySet<Long>(), state.selectedIds)
    }

    @Test
    fun selectionStartsWithTheCardThatWasPressedOrWithNone() {
        val pressed = model()
        pressed.cardsRead(EVERY_CARD)
        pressed.start(DAVID.card.id)
        val chosen = model()
        chosen.cardsRead(EVERY_CARD)
        chosen.start()

        assertTrue(pressed.state.value.isSelecting)
        assertEquals(setOf(2L), pressed.selectedIds)
        assertTrue(chosen.state.value.isSelecting)
        assertEquals(emptySet<Long>(), chosen.selectedIds)
    }

    @Test
    fun aTapTogglesACardAndSelectionStaysOnWithNone() {
        val model = selecting(SARAH)

        model.toggle(DAVID.card.id)
        assertEquals(setOf(1L, 2L), model.selectedIds)
        model.toggle(SARAH.card.id)
        model.toggle(DAVID.card.id)

        assertEquals(emptySet<Long>(), model.selectedIds)
        assertTrue(model.state.value.isSelecting)
    }

    @Test
    fun aMaskedOrAMissingCardCannotBeSelected() {
        val model = selecting()

        model.toggle(SECRET.card.id)
        model.toggle(100)

        assertEquals(emptySet<Long>(), model.selectedIds)
        val pressed = model()
        pressed.cardsRead(EVERY_CARD)
        pressed.start(SECRET.card.id)
        assertFalse(pressed.state.value.isSelecting)
    }

    @Test
    fun endingClearsEveryCardAndWritesNothing() {
        val model = selecting(SARAH, DAVID)
        model.settle { openMoveTo() }

        model.end()

        assertFalse(model.state.value.isSelecting)
        assertEquals(emptySet<Long>(), model.selectedIds)
        assertNull(model.state.value.moveChoices)
        assertEquals(emptyList<String>(), writes)
        assertEquals(emptyList<CardBulkAnnouncement>(), announced)
    }

    @Test
    fun startingSpeaksTheCount() {
        val pressed = model()
        pressed.cardsRead(EVERY_CARD)
        pressed.start(DAVID.card.id)
        assertEquals(listOf("1 Selected"), spoken)
        spoken.clear()

        val chosen = model()
        chosen.cardsRead(EVERY_CARD)
        chosen.start()

        assertEquals(listOf("None Selected"), spoken)
    }

    @Test
    fun eachChangeOfTheCountIsSpoken() {
        val model = selecting()
        spoken.clear()

        model.toggle(SARAH.card.id)
        model.toggle(DAVID.card.id)
        model.toggle(SARAH.card.id)
        model.toggle(SECRET.card.id)
        model.cardsRead(listOf(SARAH))

        assertEquals(listOf("1 Selected", "2 Selected", "1 Selected", "None Selected"), spoken)
    }

    @Test
    fun cancellingIsSpokenOnceAndOnlyWhileSelecting() {
        val model = selecting(SARAH)
        spoken.clear()

        model.end()
        model.end()

        assertEquals(listOf("Selection cancelled"), spoken)
    }

    @Test
    fun aMoveAnArchiveAndADeleteAreNotSpokenAsACancel() {
        val changes = listOf<CardSelectionModel.() -> Unit>(
            {
                openMoveTo()
                main.idle()
                move(LOOSE_CARDS_ID)
            },
            { archive() },
            {
                requestDelete()
                confirmDelete()
            },
        )

        for (change in changes) {
            val model = selecting(SARAH)
            spoken.clear()

            model.settle(change)

            assertFalse(model.state.value.isSelecting)
            assertEquals(emptyList<String>(), spoken)
        }
    }

    @Test
    fun aRestoredSelectionIsNotSpoken() {
        val savedState = SavedStateHandle()
        selecting(SARAH, DAVID, savedState = savedState)
        spoken.clear()

        val restored = model(savedState)
        restored.cardsRead(EVERY_CARD)
        main.idle()

        assertEquals(emptyList<String>(), spoken)
    }

    @Test
    fun theActionsFollowWhatIsSelected() {
        val model = selecting()
        assertFalse(model.state.value.canMove)
        assertFalse(model.state.value.canChange)

        model.toggle(QUICK_ADD.card.id)
        assertTrue(model.state.value.canMove)
        assertFalse(model.state.value.canChange)

        model.toggle(ROSA.card.id)
        assertTrue(model.state.value.canChange)
    }

    @Test
    fun theDeleteCountAndPrayerTotalLeaveTheQuickAddCardOut() {
        val model = selecting(SARAH, DAVID, ROSA, QUICK_ADD)

        model.requestDelete()

        val state = model.state.value
        assertTrue(state.isAskingToDelete)
        assertEquals(listOf(1L, 2L, 3L), state.changeable.map { it.card.id })
        assertEquals(4, state.prayerCount)
    }

    @Test
    fun theQuickAddCardAloneIsNeitherArchivedNorDeleted() {
        val model = selecting(QUICK_ADD)

        model.settle { archive() }
        model.requestDelete()
        model.settle { confirmDelete() }

        assertFalse(model.state.value.isAskingToDelete)
        assertEquals(emptyList<String>(), writes)
        assertEquals(setOf(9L), model.selectedIds)
    }

    @Test
    fun moveToOffersTheCollectionsByNameAndCancellingKeepsTheSelection() {
        val model = selecting(SARAH)

        model.settle { openMoveTo() }
        assertEquals(listOf("Church", "Family"), model.state.value.moveChoices?.map { it.name })
        model.settle { dismissMoveTo() }

        assertNull(model.state.value.moveChoices)
        assertTrue(model.state.value.isSelecting)
        assertEquals(setOf(1L), model.selectedIds)
        assertEquals(emptyList<String>(), writes)
    }

    @Test
    fun moveToNeverOffersAHiddenNameWhileLocked() {
        collections = listOf(
            collection(7, "Family"),
            collection(8, "Kept apart", protectAllCards = true, mode = CardProtectionMode.Hidden),
        )
        val model = selecting(SARAH)

        model.settle { openMoveTo() }

        assertEquals(listOf("Family"), model.state.value.moveChoices?.map { it.name })
    }

    @Test
    fun aDismissedSheetStaysClosedWhenItsChoicesArriveLate() {
        val model = selecting(SARAH)

        model.openMoveTo()
        model.dismissMoveTo()
        main.idle()

        assertNull(model.state.value.moveChoices)
    }

    @Test
    fun choicesThatCannotBeReadShowTheFailure() {
        collectionsFailure = IllegalStateException("Disk")
        val model = selecting(SARAH)

        model.settle { openMoveTo() }

        assertNull(model.state.value.moveChoices)
        assertEquals(ChangeFailure("Disk"), model.state.value.failure)
        assertEquals(setOf(1L), model.selectedIds)
    }

    @Test
    fun aMoveMovesEveryCardAndNamesWhereTheyWent() {
        val model = selecting(DAVID, SARAH, QUICK_ADD)
        model.settle { openMoveTo() }

        model.settle { move(7) }

        assertEquals(listOf("move 1 to 7", "move 2 to 7", "move 9 to 7"), writes)
        assertEquals(listOf(CardBulkAnnouncement.Moved(3, "Family")), announced)
        assertFalse(model.state.value.isSelecting)
        assertEquals(emptySet<Long>(), model.selectedIds)
        assertNull(model.state.value.moveChoices)
        assertEquals(1, reloads)
    }

    @Test
    fun aMoveToLooseCardsNamesNoCollection() {
        val model = selecting(SARAH)
        model.settle { openMoveTo() }

        model.settle { move(LOOSE_CARDS_ID) }

        assertEquals(listOf("move 1 to 0"), writes)
        assertEquals(listOf(CardBulkAnnouncement.Moved(1, null)), announced)
    }

    @Test
    fun anArchiveThatLowersNothingAsksNothingAndLeavesTheQuickAddCard() {
        val model = selecting(SARAH, DAVID, QUICK_ADD)

        model.settle { archive() }

        assertEquals(listOf("archive 1", "archive 2"), writes)
        assertEquals(listOf(false, false), verified)
        assertEquals(emptyList<Int>(), prompts)
        assertEquals(listOf(CardBulkAnnouncement.Archived(2)), announced)
        assertFalse(model.state.value.isSelecting)
        assertEquals(1, reloads)
    }

    @Test
    fun aDeleteWritesOnlyOnceItIsConfirmed() {
        val model = selecting(SARAH, DAVID, QUICK_ADD)

        model.settle { confirmDelete() }
        model.requestDelete()
        model.dismissDelete()
        model.settle { confirmDelete() }
        assertEquals(emptyList<String>(), writes)
        assertEquals(setOf(1L, 2L, 9L), model.selectedIds)

        model.requestDelete()
        model.settle { confirmDelete() }

        assertEquals(listOf("delete 1", "delete 2"), writes)
        assertEquals(listOf(CardBulkAnnouncement.Deleted(2)), announced)
        assertFalse(model.state.value.isSelecting)
        assertFalse(model.state.value.isAskingToDelete)
        assertEquals(1, reloads)
    }

    @Test
    fun aFailurePartWayKeepsTheRestSelectedAndSaysNothingElse() {
        failures[2] = IllegalStateException("The disk is full")
        val model = selecting(SARAH, DAVID, ROSA)

        model.settle { archive() }

        assertEquals(listOf("archive 1"), writes)
        assertEquals(setOf(2L, 3L), model.selectedIds)
        assertTrue(model.state.value.isSelecting)
        assertFalse(model.state.value.isWorking)
        assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
        assertEquals(emptyList<CardBulkAnnouncement>(), announced)
        assertEquals(1, reloads)

        model.failureShown()
        assertNull(model.state.value.failure)
    }

    @Test
    fun aFailureWithNoMessageIsShownAsAFailure() {
        failures[1] = IllegalStateException()
        val model = selecting(SARAH)

        model.requestDelete()
        model.settle { confirmDelete() }

        assertEquals(ChangeFailure(null), model.state.value.failure)
        assertEquals(setOf(1L), model.selectedIds)
        assertTrue(model.state.value.isSelecting)
        assertEquals(emptyList<CardBulkAnnouncement>(), announced)
    }

    @Test
    fun whileAnActionRunsNothingElseActsAndNoSecondWriteStarts() {
        val model = selecting(SARAH, DAVID)

        model.archive()
        assertTrue(model.state.value.isWorking)
        assertFalse(model.state.value.canMove)
        assertFalse(model.state.value.canChange)
        model.archive()
        model.requestDelete()
        model.openMoveTo()
        model.toggle(ROSA.card.id)
        model.toggle(SARAH.card.id)
        model.end()
        assertTrue(model.state.value.isSelecting)
        assertEquals(setOf(1L, 2L), model.selectedIds)
        assertFalse(model.state.value.isAskingToDelete)
        main.idle()

        assertEquals(listOf("archive 1", "archive 2"), writes)
        assertFalse(model.state.value.isWorking)
    }

    @Test
    fun anActionThatHasStartedFinishesWhenThePageIsLeft() {
        val store = ViewModelStore()
        val built = selecting(SARAH, DAVID)
        val model = ViewModelProvider.create(store, viewModelFactory { initializer { built } })[
            CardSelectionModel::class,
        ]
        duringWrite = { store.clear() }

        model.settle { archive() }

        assertEquals(listOf("archive 1", "archive 2"), writes)
        assertEquals(listOf(CardBulkAnnouncement.Archived(2)), announced)
    }

    @Test
    fun aFailedReadKeepsTheSelectionAndDisablesTheActions() {
        val model = selecting(SARAH, DAVID)
        model.requestDelete()

        model.readFailed()

        assertEquals(setOf(1L, 2L), model.selectedIds)
        assertTrue(model.state.value.isSelecting)
        assertFalse(model.state.value.canMove)
        assertFalse(model.state.value.canChange)
        assertFalse(model.state.value.isAskingToDelete)
    }

    @Test
    fun aFailedFirstReadAfterARestoreKeepsTheDeleteQuestionForTheRetry() {
        val savedState = SavedStateHandle()
        selecting(SARAH, DAVID, savedState = savedState).settle { requestDelete() }
        val restored = model(savedState)

        restored.readFailed()
        restored.cardsRead(listOf(SARAH, DAVID))

        assertTrue(restored.state.value.isAskingToDelete)
        assertEquals(setOf(1L, 2L), restored.selectedIds)
    }

    @Test
    fun aMissingOrAMaskedCardLeavesTheSelectionAfterAGoodRead() {
        val model = selecting(SARAH, DAVID, ROSA)

        model.cardsRead(listOf(SARAH, DAVID.copy(isMasked = true)))

        assertEquals(setOf(1L), model.selectedIds)
        assertTrue(model.state.value.isSelecting)
    }

    @Test
    fun theQuestionAndTheSheetGoWithTheLastCardTheyWereAbout() {
        val asked = selecting(SARAH)
        asked.requestDelete()
        val moving = selecting(SARAH)
        moving.settle { openMoveTo() }

        asked.cardsRead(listOf(DAVID))
        moving.cardsRead(listOf(DAVID))

        assertFalse(asked.state.value.isAskingToDelete)
        assertNull(moving.state.value.moveChoices)
    }

    @Test
    fun theSelectionAndTheQuestionSurviveARestoreFromSavedState() {
        val savedState = SavedStateHandle()
        selecting(SARAH, DAVID, savedState = savedState).requestDelete()

        val restored = model(savedState)

        assertTrue(restored.state.value.isSelecting)
        assertTrue(restored.state.value.isAskingToDelete)
        assertEquals(setOf(1L, 2L), restored.selectedIds)
        restored.cardsRead(EVERY_CARD)
        assertEquals(4, restored.state.value.prayerCount)
    }

    @Test
    fun anOpenSheetSurvivesARestoreFromSavedState() {
        val savedState = SavedStateHandle()
        selecting(SARAH, savedState = savedState).settle { openMoveTo() }

        val restored = model(savedState)
        main.idle()
        restored.cardsRead(EVERY_CARD)

        assertEquals(listOf("Church", "Family"), restored.state.value.moveChoices?.map { it.name })
        assertEquals(setOf(1L), restored.selectedIds)
    }

    @Test
    fun aMergeNeedsTwoCardsThatCanBeMerged() {
        val model = selecting()
        assertFalse(model.state.value.canMerge)

        model.toggle(SARAH.card.id)
        model.toggle(QUICK_ADD.card.id)
        assertFalse(model.state.value.canMerge)
        model.settle { openMerge() }
        assertNull(model.state.value.mergePage)

        model.toggle(DAVID.card.id)
        assertTrue(model.state.value.canMerge)
    }

    @Test
    fun theMergePageTakesTheCardsInTheOrderSelectedAndTheFirstOnesName() {
        val model = selecting(DAVID, QUICK_ADD, SARAH)

        model.settle { openMerge() }

        assertEquals(listOf(2L, 1L), model.state.value.mergePage?.ids)
        assertEquals(listOf("David", "Sarah"), model.state.value.mergingNames)
        assertEquals("David", model.typedName)
        assertEquals("David", model.state.value.mergePage?.startingName)
    }

    @Test
    fun aFirstCardThatWasDeselectedGivesItsNameToTheEarliestStillSelected() {
        val model = selecting(DAVID, SARAH, ROSA)
        model.toggle(DAVID.card.id)
        model.toggle(DAVID.card.id)

        model.settle { openMerge() }

        assertEquals(listOf(1L, 3L, 2L), model.state.value.mergePage?.ids)
        assertEquals("Sarah", model.typedName)
    }

    @Test
    fun closingTheMergePageWritesNothingAndKeepsTheSelection() {
        val model = selecting(SARAH, DAVID)
        model.settle { openMerge() }
        model.typeName("Together")

        model.dismissMerge()

        assertNull(model.state.value.mergePage)
        assertTrue(model.state.value.isSelecting)
        assertEquals(setOf(1L, 2L), model.selectedIds)
        assertEquals(emptyList<String>(), writes)
        model.settle { openMerge() }
        assertEquals("Sarah", model.typedName)
    }

    @Test
    fun aMergeWritesOnceEndsSelectionAndNamesTheNewCard() {
        val model = selecting(DAVID, SARAH, QUICK_ADD)
        model.settle { openMerge() }
        model.typeName("  Family ")

        model.settle { confirmMerge() }

        assertEquals(listOf("merge [2, 1] Family"), writes)
        assertEquals(listOf(CardBulkAnnouncement.Merged(2, "Family")), announced)
        assertFalse(model.state.value.isSelecting)
        assertNull(model.state.value.mergePage)
        assertEquals(1, reloads)
    }

    @Test
    fun aMergeSaysWhichCardsItTookAndTheCardItMadeUntilThePageHasActedOnIt() {
        val model = selecting(DAVID, SARAH)
        model.settle { openMerge() }
        model.typeName("Family")

        model.settle { confirmMerge() }

        assertEquals(MergedCards(setOf(1L, 2L), MERGED_ID), model.state.value.merged)
        assertEquals(1, model.state.value.writes)
        model.mergedShown()
        assertNull(model.state.value.merged)
    }

    @Test
    fun aLockedSessionOpensNoProtectedCardThatAMergeMade() {
        hiddenCards += MERGED_ID
        val model = selecting(DAVID, SARAH)
        model.settle { openMerge() }
        model.typeName("Family")

        model.settle { confirmMerge() }

        assertEquals(MergedCards(setOf(1L, 2L), cardId = null), model.state.value.merged)
    }

    @Test
    fun theMessageOfAMergeWithAProtectedCardHidesItsNameWithTheLock() {
        plan = plan.copy(isProtected = true)
        val model = selecting(DAVID, SARAH)
        model.settle { openMerge() }
        model.typeName("Family")

        model.settle { confirmMerge() }

        assertEquals(listOf(CardBulkAnnouncement.Merged(2, "Family", namesHidden = true)), announced)
    }

    @Test
    fun aBlankNameMergesNothing() {
        val model = selecting(SARAH, DAVID)
        model.settle { openMerge() }
        model.typeName("   ")

        model.settle { confirmMerge() }

        assertEquals(emptyList<String>(), writes)
        assertTrue(model.state.value.mergePage != null)
    }

    @Test
    fun aSecondTapWhileAMergeRunsWritesNothing() {
        val model = selecting(SARAH, DAVID)
        model.settle { openMerge() }

        model.confirmMerge()
        assertTrue(model.state.value.isWorking)
        assertFalse(model.state.value.canMerge)
        model.confirmMerge()
        main.idle()

        assertEquals(listOf("merge [1, 2] Sarah"), writes)
    }

    @Test
    fun aMergeThatHasStartedFinishesWhenThePageIsLeft() {
        val store = ViewModelStore()
        val built = selecting(SARAH, DAVID)
        val model = ViewModelProvider.create(store, viewModelFactory { initializer { built } })[
            CardSelectionModel::class,
        ]
        model.settle { openMerge() }
        duringWrite = { store.clear() }

        model.settle { confirmMerge() }

        assertEquals(listOf("merge [1, 2] Sarah"), writes)
        assertEquals(listOf(CardBulkAnnouncement.Merged(2, "Sarah")), announced)
    }

    @Test
    fun aFailedMergeKeepsThePageTheNameAndTheSelection() {
        failures[1] = IllegalStateException("The disk is full")
        val model = selecting(SARAH, DAVID)
        model.settle { openMerge() }
        model.typeName("Together")

        model.settle { confirmMerge() }

        assertEquals(ChangeFailure("The disk is full"), model.state.value.mergeFailure)
        assertNull(model.state.value.failure)
        assertEquals(setOf(1L, 2L), model.selectedIds)
        assertEquals("Together", model.typedName)
        assertEquals(listOf(1L, 2L), model.state.value.mergePage?.ids)
        assertEquals(emptyList<CardBulkAnnouncement>(), announced)
        assertEquals(1, reloads)

        model.mergeFailureShown()
        assertNull(model.state.value.mergeFailure)
    }

    // The store then refuses the merge, where dropping the card would merge the others.
    @Test
    fun aCardGoneFromThePageStaysInTheMerge() {
        val model = selecting(SARAH, DAVID, ROSA)
        model.settle { openMerge() }

        model.settle { cardsRead(listOf(SARAH, ROSA)) }

        assertEquals(listOf(1L, 2L, 3L), model.state.value.mergePage?.ids)
        assertEquals(setOf(1L, 3L), model.selectedIds)
    }

    @Test
    fun theMergePageTheOrderAndTheTypedNameSurviveARestoreFromSavedState() {
        val savedState = SavedStateHandle()
        val model = selecting(DAVID, SARAH, savedState = savedState)
        model.settle { openMerge() }
        model.typeName("Together")

        val restored = model(savedState)
        restored.settle { cardsRead(EVERY_CARD) }

        assertEquals(listOf(2L, 1L), restored.state.value.mergePage?.ids)
        assertEquals("Together", restored.typedName)
        assertEquals("David", restored.state.value.mergePage?.startingName)
        restored.settle { confirmMerge() }
        assertEquals(listOf("merge [2, 1] Together"), writes)
    }

    @Test
    fun aRestoredMergePageClosesWhenALockedReadDoesNotShowEveryCardOfIt() {
        val maskedDavid = listItem("Protected", id = DAVID.card.id, isMasked = true)
        listOf(listOf(SARAH, maskedDavid), listOf(SARAH)).forEach { lockedRead ->
            val savedState = SavedStateHandle()
            selecting(DAVID, SARAH, savedState = savedState).settle { openMerge() }

            val restored = model(savedState)
            restored.settle { cardsRead(lockedRead) }

            assertNull(restored.state.value.mergePage)
        }
    }

    @Test
    fun aNameThatBelongsToAProtectedCardIsNeverSaved() {
        plan = plan.copy(isProtected = true)
        val savedState = SavedStateHandle()
        val model = selecting(SARAH, DAVID, savedState = savedState)
        model.settle { openMerge() }
        assertFalse(savedState.holds("Sarah"))

        model.typeName("Sarah and David")
        assertFalse(savedState.holds("Sarah and David"))

        val restored = model(savedState)
        restored.settle { cardsRead(EVERY_CARD) }
        assertEquals(listOf(1L, 2L), restored.state.value.mergePage?.ids)
        assertEquals("Sarah", restored.typedName)
    }

    @Test
    fun aNameIsNotSavedBeforeItIsKnownToBeUnprotected() {
        planFailure = IllegalStateException("Disk")
        val savedState = SavedStateHandle()
        val model = selecting(SARAH, DAVID, savedState = savedState)

        model.settle { openMerge() }
        model.typeName("Together")

        assertFalse(savedState.holds("Together"))
    }

    @Test
    fun thePageSaysWhichProtectionTheMergeAdds() {
        plan = plan.copy(addedProtection = CardProtectionMode.Hidden, isProtected = true)
        val model = selecting(SARAH, DAVID)

        model.settle { openMerge() }

        assertEquals(CardProtectionMode.Hidden, model.state.value.mergePage?.addedProtection)
    }

    @Test
    fun aFailedReadClosesTheMergePageAndKeepsTheSelection() {
        val model = selecting(SARAH, DAVID)
        model.settle { openMerge() }

        model.readFailed()

        assertNull(model.state.value.mergePage)
        assertEquals(setOf(1L, 2L), model.selectedIds)
    }

    @Test
    fun aRestoreAfterSelectionEndedStartsOutsideIt() {
        val savedState = SavedStateHandle()
        selecting(SARAH, savedState = savedState).end()

        val restored = model(savedState)

        assertFalse(restored.state.value.isSelecting)
        assertEquals(emptySet<Long>(), restored.selectedIds)
    }

    @Test
    fun oneLoweredCardAsksOnceAndAPassedCheckMovesEveryCard() {
        lowered = setOf(2)
        val model = selecting(SARAH, DAVID, QUICK_ADD)
        unlock()
        model.settle { openMoveTo() }

        model.settle { move(7) }

        assertEquals(listOf(R.string.change_card_protection), prompts)
        assertEquals(listOf("move 1 to 7", "move 2 to 7", "move 9 to 7"), writes)
        assertEquals(listOf(true, true, true), verified)
        assertEquals(1, rebuilds)
        assertEquals(listOf(CardBulkAnnouncement.Moved(3, "Family")), announced)
        assertFalse(model.state.value.isSelecting)
        assertTrue(session.isUnlocked.value)
    }

    @Test
    fun aCancelledCheckWritesNothingAndKeepsTheSelection() {
        lowered = setOf(1)
        outcome = DeviceOwnerAuthOutcome.Failed
        val model = selecting(SARAH, DAVID)
        model.settle { openMoveTo() }

        model.settle { move(LOOSE_CARDS_ID) }
        model.settle { archive() }

        assertEquals(2, prompts.size)
        assertEquals(emptyList<String>(), writes)
        assertEquals(0, rebuilds)
        assertEquals(0, reloads)
        assertEquals(emptyList<CardBulkAnnouncement>(), announced)
        assertNull(model.state.value.failure)
        assertNull(model.state.value.moveChoices)
        assertFalse(model.state.value.isWorking)
        assertTrue(model.state.value.isSelecting)
        assertEquals(setOf(1L, 2L), model.selectedIds)
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun aDeleteAsksNoOwnerCheck() {
        lowered = setOf(1)
        val model = selecting(SARAH)

        model.requestDelete()
        model.settle { confirmDelete() }

        assertEquals(emptyList<Int>(), prompts)
        assertEquals(listOf("delete 1"), writes)
    }

    @Test
    fun theCardsChangedAreThoseSelectedWhenTheCheckWasAsked() {
        lowered = setOf(1)
        val model = selecting(SARAH, DAVID, QUICK_ADD)
        unlock()
        val answer = CompletableDeferred<DeviceOwnerAuthOutcome>()
        prompt = answer
        model.settle { archive() }

        // A lock while the prompt is open: the page drops its cards and reads them again, masked.
        relock()
        model.settle { droppedByLock() }
        model.settle { cardsRead(listOf(SARAH.copy(isMasked = true), DAVID, ROSA, QUICK_ADD)) }
        answer.complete(DeviceOwnerAuthOutcome.Success)
        main.idle()

        assertEquals(listOf("archive 1", "archive 2"), writes)
        assertEquals(listOf(CardBulkAnnouncement.Archived(2)), announced)
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun aSecondTapWhileThePromptIsOpenStartsNoSecondPromptOrWrite() {
        lowered = setOf(1)
        val answer = CompletableDeferred<DeviceOwnerAuthOutcome>()
        prompt = answer
        val model = selecting(SARAH, DAVID)

        model.settle { archive() }
        assertTrue(model.state.value.isWorking)
        assertFalse(model.state.value.canMove)
        assertFalse(model.state.value.canChange)
        model.settle {
            archive()
            openMoveTo()
            requestDelete()
            toggle(ROSA.card.id)
            end()
        }

        assertEquals(1, prompts.size)
        assertEquals(emptyList<String>(), writes)
        assertNull(model.state.value.moveChoices)
        assertFalse(model.state.value.isAskingToDelete)
        assertEquals(setOf(1L, 2L), model.selectedIds)

        answer.complete(DeviceOwnerAuthOutcome.Success)
        main.idle()

        assertEquals(listOf("archive 1", "archive 2"), writes)
        assertFalse(model.state.value.isWorking)
    }

    @Test
    fun anAskedChangeRunsAlsoWhenThePageIsLeftUnderThePrompt() {
        lowered = setOf(1)
        val answer = CompletableDeferred<DeviceOwnerAuthOutcome>()
        prompt = answer
        val store = ViewModelStore()
        val built = selecting(SARAH)
        val model = ViewModelProvider.create(store, viewModelFactory { initializer { built } })[
            CardSelectionModel::class,
        ]
        model.settle { archive() }

        store.clear()
        answer.complete(DeviceOwnerAuthOutcome.Success)
        main.idle()

        assertEquals(listOf("archive 1"), writes)
    }

    @Test
    fun aWriteThatFailsAfterAPassedCheckKeepsTheRestSelected() {
        lowered = setOf(1)
        failures[2] = IllegalStateException("The disk is full")
        val model = selecting(SARAH, DAVID)

        model.settle { archive() }

        assertEquals(listOf("archive 1"), writes)
        assertEquals(setOf(2L), model.selectedIds)
        assertEquals(ChangeFailure("The disk is full"), model.state.value.failure)
    }

    @Test
    fun theSheetListsEveryCollectionWithNoMarkWhileUnlocked() {
        collections = listOf(
            collection(1, "System", isSystem = true),
            collection(2, "work"),
            collection(3, "Private", protectAllCards = true, mode = CardProtectionMode.LockedVisible),
            collection(4, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden),
        )
        val model = selecting(SARAH)
        unlock()

        model.settle { openMoveTo() }

        assertEquals(listOf("Private", "Secret", "work"), model.state.value.moveChoices?.map { it.name })
        assertEquals(listOf(false, false, false), model.state.value.moveChoices?.map { it.isLocked })
    }

    @Test
    fun anOpenSheetDropsWhatWasReadUnlockedBeforeTheLockedReadReturns() {
        collections = listOf(
            collection(7, "Family"),
            collection(8, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden),
        )
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val model = model(ioDispatcher = io)
        fun settle() {
            main.idle()
            io.scheduler.advanceUntilIdle()
            main.idle()
        }
        model.cardsRead(EVERY_CARD)
        model.start(SARAH.card.id)
        unlock()
        model.openMoveTo()
        settle()
        assertEquals(listOf("Family", "Secret"), model.state.value.moveChoices?.map { it.name })

        relock()

        assertEquals(emptyList<ListedCollection>(), model.state.value.moveChoices)
        settle()
        assertEquals(listOf("Family"), model.state.value.moveChoices?.map { it.name })
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDroppedFromTheSheet() {
        collections = listOf(collection(8, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden))
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val model = model(ioDispatcher = io)
        model.cardsRead(EVERY_CARD)
        model.start(SARAH.card.id)
        main.idle()
        unlock()
        model.openMoveTo()
        main.idle()
        // The unlocked read ends, and the lock comes before its result lands.
        io.scheduler.advanceUntilIdle()
        session.relock()
        main.idle()

        assertTrue(model.state.value.moveChoices.orEmpty().isEmpty())
        io.scheduler.advanceUntilIdle()
        main.idle()
        assertEquals(emptyList<ListedCollection>(), model.state.value.moveChoices)
    }

    @Test
    fun aLockThatDropsThePagesCardsLeavesTheSheetOpen() {
        val model = selecting(SARAH)
        unlock()
        model.settle { openMoveTo() }

        relock()
        model.settle { droppedByLock() }

        assertEquals(listOf("Church", "Family"), model.state.value.moveChoices?.map { it.name })
        assertEquals(setOf(1L), model.selectedIds)
        assertFalse(model.state.value.canMove)
    }

    @Test
    fun aFailedReadForAnOpenSheetClosesIt() {
        val model = selecting(SARAH)
        unlock()
        model.settle { openMoveTo() }
        collectionsFailure = IllegalStateException("Disk")

        relock()

        assertNull(model.state.value.moveChoices)
        assertEquals(ChangeFailure("Disk"), model.state.value.failure)
    }

    @Test
    fun theMoveNamesAHiddenCollectionOnlyWhileUnlockedAndMarksTheResult() {
        collections = listOf(collection(8, "Secret", protectAllCards = true, mode = CardProtectionMode.Hidden))
        val unlocked = selecting(SARAH)
        unlock()
        unlocked.settle { openMoveTo() }
        unlocked.settle { move(8) }
        assertEquals(CardBulkAnnouncement.Moved(1, "Secret", namesHidden = true), announced.last())

        val locking = selecting(SARAH)
        locking.settle { openMoveTo() }
        // The app locks while the write runs.
        duringWrite = { session.relock() }
        locking.settle { move(8) }
        assertEquals(CardBulkAnnouncement.Moved(1, ""), announced.last())
    }

    @Test
    fun aLockLeavesTheQuestionCountingOnlyTheCardsStillShown() {
        val model = selecting(SARAH, DAVID)
        model.requestDelete()
        hiddenCards += DAVID.card.id

        relock()

        assertEquals(setOf(1L), model.selectedIds)
        assertTrue(model.state.value.isAskingToDelete)
        assertEquals(listOf(1L), model.state.value.changeable.map { it.card.id })
        assertEquals(emptyList<String>(), writes)
    }

    @Test
    fun aLockClosesTheQuestionAndTheSheetWithNoSelectedCardLeft() {
        val model = selecting(SARAH)
        model.settle { openMoveTo() }
        model.requestDelete()
        hiddenCards += SARAH.card.id

        relock()
        model.confirmDelete()
        model.move(7)
        main.idle()

        assertNull(model.state.value.moveChoices)
        assertFalse(model.state.value.isAskingToDelete)
        assertEquals(emptyList<String>(), writes)
    }

    @Test
    fun aLockLeavesTheQuestionAndTheSheetForUnprotectedCards() {
        val model = selecting(SARAH)
        model.settle { openMoveTo() }
        model.requestDelete()

        relock()

        assertTrue(model.state.value.isAskingToDelete)
        assertEquals(listOf(7L, 8L).toSet(), model.state.value.moveChoices?.map { it.id }?.toSet())
        assertEquals(setOf(1L), model.selectedIds)
    }

    @Test
    fun aLockClosesAMergePageThatNamesAHiddenCardWhileOthersStaySelected() {
        val model = selecting(SARAH, DAVID, ROSA)
        model.settle { openMerge() }
        hiddenCards += DAVID.card.id

        relock()
        model.confirmMerge()
        main.idle()

        assertNull(model.state.value.mergePage)
        assertEquals(setOf(1L, 3L), model.selectedIds)
        assertEquals(emptyList<String>(), writes)
    }

    @Test
    fun aLockLeavesAMergePageThatNamesNoHiddenCardWithItsTypedName() {
        val model = selecting(SARAH, DAVID)
        model.settle { openMerge() }
        model.typeName("Family")

        relock()

        assertEquals(listOf(1L, 2L), model.state.value.mergePage?.ids)
        assertEquals("Family", model.typedName)
    }

    @Test
    fun droppedCardsCloseNothingAndCountAgainOnceRead() {
        val model = selecting(SARAH, DAVID)
        model.settle { openMerge() }
        model.requestDelete()

        model.droppedByLock()

        assertTrue(model.state.value.isAskingToDelete)
        assertEquals(listOf(1L, 2L), model.state.value.mergePage?.ids)
        assertFalse(model.state.value.canChange)

        model.cardsRead(EVERY_CARD)
        main.idle()

        assertEquals(listOf(1L, 2L), model.state.value.changeable.map { it.card.id })
    }
}
