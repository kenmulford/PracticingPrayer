package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.multithreadedllc.prayercards.collections.MainDispatcherRule
import com.multithreadedllc.prayercards.collections.collection
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardMergePlan
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayers.ChangeFailure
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

internal class CardSelectionModelTests {
    @get:Rule
    val main = MainDispatcherRule()

    private var collections: List<CardBoxRecord> = listOf(collection(7, "Family"), collection(8, "Church"))
    private var collectionsFailure: Exception? = null
    private val writes = mutableListOf<String>()
    private val failures = mutableMapOf<Long, Exception>()
    private val announced = mutableListOf<CardBulkAnnouncement>()
    private var reloads = 0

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

    private val actions = CardBulkActions(
        moveCard = { id, boxId -> write(id, "move $id to $boxId") },
        archiveCard = { write(it, "archive $it") },
        deleteCard = { write(it, "delete $it") },
        mergeCards = { ids, title -> write(ids.first(), "merge $ids $title") },
        planMerge = {
            planFailure?.let { throw it }
            plan
        },
        reconcileReminders = {},
    )

    private fun write(id: Long, line: String) {
        duringWrite()
        failures[id]?.let { throw it }
        writes += line
    }

    private fun model(savedState: SavedStateHandle = SavedStateHandle()) = CardSelectionModel(
        savedState = savedState,
        actions = actions,
        readCollections = {
            collectionsFailure?.let { throw it }
            collections
        },
        announce = { announced += it },
        reload = { reloads++ },
        ioDispatcher = main.dispatcher,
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
    fun moveToNeverOffersAHiddenName() {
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
    fun anArchiveAsksNothingAndLeavesTheQuickAddCard() {
        val model = selecting(SARAH, DAVID, QUICK_ADD)

        model.settle { archive() }

        assertEquals(listOf("archive 1", "archive 2"), writes)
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
}
