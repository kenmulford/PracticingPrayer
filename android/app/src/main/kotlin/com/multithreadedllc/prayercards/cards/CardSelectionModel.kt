package com.multithreadedllc.prayercards.cards

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SELECTING = "selecting"
private const val SELECTED = "selectedCards"
private const val MOVING = "movingCards"
private const val DELETING = "deletingCards"

/** What an action over a selection did, with [count] the cards it changed. */
internal sealed interface CardBulkAnnouncement {
    val count: Int

    /** [collectionName] is null for Loose Cards. */
    data class Moved(override val count: Int, val collectionName: String?) : CardBulkAnnouncement

    data class Archived(override val count: Int) : CardBulkAnnouncement

    data class Deleted(override val count: Int) : CardBulkAnnouncement
}

/** The selection on the page of one collection. */
internal data class CardSelectionState(
    val isSelecting: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    /** The cards of the last read, none until one returns and after one fails. */
    val cards: List<CardListItem> = emptyList(),
    /** Null while the Move To sheet is closed. */
    val moveChoices: List<ListedCollection>? = null,
    val isAskingToDelete: Boolean = false,
    val isWorking: Boolean = false,
    val failure: ChangeFailure? = null,
) {
    private val selected: List<CardListItem> get() = cards.filter { !it.isMasked && it.card.id in selectedIds }

    /** The cards that Move To takes. */
    val movableIds: Set<Long> get() = selected.mapTo(mutableSetOf()) { it.card.id }

    /** The cards that Archive and Delete take, which leaves out the app's own. */
    val changeable: List<CardListItem> get() = selected.filter { it.card.isSystem != true }

    /** The active prayers that Delete would take with its cards. */
    val prayerCount: Int get() = changeable.sumOf { it.activePrayerCount ?: 0 }

    val canMove: Boolean get() = !isWorking && movableIds.isNotEmpty()

    val canChange: Boolean get() = !isWorking && changeable.isNotEmpty()
}

/**
 * Which cards of a collection's page are selected, and what is done with them. The calls into the store
 * block, so each runs on [ioDispatcher]. [reload] reads the page again after an action.
 */
internal class CardSelectionModel(
    private val savedState: SavedStateHandle,
    private val actions: CardBulkActions,
    private val readCollections: () -> List<CardBoxRecord>,
    private val announce: (CardBulkAnnouncement) -> Unit,
    private val reload: () -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        CardSelectionState(
            isSelecting = savedState[SELECTING] ?: false,
            selectedIds = savedState.get<LongArray>(SELECTED)?.toSet().orEmpty(),
            isAskingToDelete = savedState[DELETING] ?: false,
        ),
    )
    val state: StateFlow<CardSelectionState> = mutableState.asStateFlow()

    private val current: CardSelectionState get() = state.value

    init {
        // The sheet that was open when the process died.
        if (savedState.get<Boolean>(MOVING) == true) readMoveChoices()
    }

    /** Starts with [cardId] selected, or with no card. A card that cannot be selected starts nothing. */
    fun start(cardId: Long? = null) {
        if (current.isWorking || (cardId != null && !isSelectable(cardId))) return
        setSelecting(true)
        select(setOfNotNull(cardId))
    }

    fun toggle(cardId: Long) {
        if (!current.isSelecting || current.isWorking) return
        val selected = current.selectedIds
        if (cardId in selected) {
            select(selected - cardId)
        } else if (isSelectable(cardId)) {
            select(selected + cardId)
        }
    }

    fun end() {
        if (current.isWorking) return
        setSelecting(false)
        select(emptySet())
        dismissMoveTo()
        dismissDelete()
    }

    /** Takes what a good read of the page found, and drops a selected card that is gone or masked. */
    fun cardsRead(cards: List<CardListItem>) {
        mutableState.update { it.copy(cards = cards) }
        select(current.selectedIds.filterTo(mutableSetOf(), ::isSelectable))
        if (current.movableIds.isEmpty()) dismissMoveTo()
        if (current.changeable.isEmpty()) dismissDelete()
    }

    /** Keeps the selection, with nothing to act on until a read succeeds. */
    fun readFailed() {
        mutableState.update { it.copy(cards = emptyList()) }
        dismissMoveTo()
        dismissDelete()
    }

    fun openMoveTo() {
        if (!current.canMove) return
        savedState[MOVING] = true
        readMoveChoices()
    }

    fun dismissMoveTo() {
        savedState[MOVING] = false
        mutableState.update { it.copy(moveChoices = null) }
    }

    /** [boxId] 0 is Loose Cards. */
    fun move(boxId: Long) {
        val choices = current.moveChoices ?: return
        if (!current.canMove) return
        val ids = current.movableIds
        val name = CollectionProtection.moveTargetName(choices, boxId)
        dismissMoveTo()
        perform({ CardBulkAnnouncement.Moved(it, name) }) { actions.move(ids, boxId) }
    }

    fun archive() {
        if (!current.canChange) return
        val ids = changeableIds()
        perform(CardBulkAnnouncement::Archived) { actions.archive(ids) }
    }

    fun requestDelete() {
        if (current.canChange) setAskingToDelete(true)
    }

    fun dismissDelete() = setAskingToDelete(false)

    fun confirmDelete() {
        if (!current.isAskingToDelete || !current.canChange) return
        val ids = changeableIds()
        dismissDelete()
        perform(CardBulkAnnouncement::Deleted) { actions.delete(ids) }
    }

    fun failureShown() {
        mutableState.update { it.copy(failure = null) }
    }

    private fun changeableIds(): Set<Long> = current.changeable.mapTo(mutableSetOf()) { it.card.id }

    private fun isSelectable(cardId: Long): Boolean = current.cards.any { it.card.id == cardId && !it.isMasked }

    private fun select(ids: Set<Long>) {
        savedState[SELECTED] = ids.toLongArray()
        mutableState.update { it.copy(selectedIds = ids) }
    }

    private fun setSelecting(selecting: Boolean) {
        savedState[SELECTING] = selecting
        mutableState.update { it.copy(isSelecting = selecting) }
    }

    private fun setAskingToDelete(asking: Boolean) {
        savedState[DELETING] = asking
        mutableState.update { it.copy(isAskingToDelete = asking) }
    }

    private fun readMoveChoices() {
        viewModelScope.launch {
            try {
                val choices = withContext(ioDispatcher) {
                    CollectionProtection.moveTargets(readCollections(), isSessionUnlocked = false)
                }
                // Not when the sheet was dismissed while the read ran.
                if (savedState.get<Boolean>(MOVING) == true) mutableState.update { it.copy(moveChoices = choices) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                savedState[MOVING] = false
                mutableState.update { it.copy(failure = ChangeFailure(error.localizedMessage)) }
            }
        }
    }

    /** One action at a time, which runs to its end even when the page goes away under it. */
    private fun perform(announcement: (count: Int) -> CardBulkAnnouncement, work: () -> CardBulkResult) {
        mutableState.update { it.copy(isWorking = true) }
        viewModelScope.launch {
            withContext(NonCancellable) {
                val result = withContext(ioDispatcher) { work() }
                mutableState.update { it.copy(isWorking = false) }
                val error = result.error
                if (error == null) {
                    end()
                    announce(announcement(result.succeeded.size))
                } else {
                    select(current.selectedIds - result.succeeded)
                    mutableState.update { it.copy(failure = ChangeFailure(error.localizedMessage)) }
                }
                reload()
            }
        }
    }
}
