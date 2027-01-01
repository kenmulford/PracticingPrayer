package com.multithreadedllc.prayercards.cards

import android.content.res.Resources
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.onEachLock
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardMergePlan
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import kotlin.coroutines.cancellation.CancellationException
import com.multithreadedllc.prayercards.trimmed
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
private const val MERGING = "mergingCards"
private const val MERGE_NAME = "mergeName"

/** What an action over a selection did, with [count] the cards it changed. */
internal sealed interface CardBulkAnnouncement {
    val count: Int

    /** The message names something protected, so it goes with the lock. */
    val namesHidden: Boolean get() = false

    /** [collectionName] is null for Loose Cards. */
    data class Moved(override val count: Int, val collectionName: String?, override val namesHidden: Boolean = false) :
        CardBulkAnnouncement

    data class Archived(override val count: Int) : CardBulkAnnouncement

    data class Deleted(override val count: Int) : CardBulkAnnouncement

    /** [name] is the new card's. */
    data class Merged(override val count: Int, val name: String, override val namesHidden: Boolean = false) :
        CardBulkAnnouncement
}

/** What TalkBack hears of a selection, apart from its resources so that a JVM test can read it. */
internal class SelectionWords(val count: (selected: Int) -> String, val cancelled: () -> String)

internal fun selectionWords(resources: Resources) = SelectionWords(
    count = {
        if (it == 0) resources.getString(R.string.none_selected) else resources.getString(R.string.selected_count, it)
    },
    cancelled = { resources.getString(R.string.selection_cancelled) },
)

/** The page that names the card a merge makes. */
internal data class CardMergePage(
    /** The cards to merge, in the order they were selected. */
    val ids: List<Long>,
    /** The name the field started with, null until the cards are read. */
    val startingName: String? = null,
    /** Null until read, and after a read that failed. */
    val plan: CardMergePlan? = null,
) {
    val addedProtection: CardProtectionMode? get() = plan?.addedProtection
}

/** A merge that took [replaced]. [cardId] is the card it made, or null when that card may not be opened. */
internal data class MergedCards(val replaced: Set<Long>, val cardId: Long?)

/** The selection on the page of one collection. */
internal data class CardSelectionState(
    val isSelecting: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    /** The cards of the last read, none until one returns and after one fails. */
    val cards: List<CardListItem> = emptyList(),
    /** Null while the Move To sheet is closed. */
    val moveChoices: List<ListedCollection>? = null,
    val isAskingToDelete: Boolean = false,
    /** Null while the merge page is closed. */
    val mergePage: CardMergePage? = null,
    val isWorking: Boolean = false,
    val failure: ChangeFailure? = null,
    val mergeFailure: ChangeFailure? = null,
    /** The last merge, until the page has acted on it. */
    val merged: MergedCards? = null,
    /** The cards of the last archive, until the page has acted on it. */
    val archived: Set<Long> = emptySet(),
    /** Rises after each action on the selection, so that the other pane reads again. */
    val writes: Int = 0,
) {
    private val selected: List<CardListItem> get() = cards.filter { !it.isMasked && it.card.id in selectedIds }

    /** The cards that Move To takes. */
    val movableIds: Set<Long> get() = selected.mapTo(mutableSetOf()) { it.card.id }

    /** The cards that Archive, Delete and Merge take, which leaves out the app's own. */
    val changeable: List<CardListItem> get() = selected.filter { it.card.isSystem != true }

    /** The active prayers that Delete would take with its cards. */
    val prayerCount: Int get() = changeable.sumOf { it.activePrayerCount ?: 0 }

    val canMove: Boolean get() = !isWorking && movableIds.isNotEmpty()

    val canChange: Boolean get() = !isWorking && changeable.isNotEmpty()

    val canMerge: Boolean get() = !isWorking && changeable.size > 1

    /** The names of the cards on the merge page, in the order they were selected. */
    val mergingNames: List<String> get() = mergePage?.ids.orEmpty().mapNotNull(::title)

    fun title(cardId: Long): String? = cards.firstOrNull { it.card.id == cardId }?.card?.title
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
    private val session: ConfidentialSession,
    private val hidesCard: (id: Long) -> Boolean,
    private val words: SelectionWords,
    private val speak: (message: String) -> Unit = HighPriorityAnnouncement::post,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        CardSelectionState(
            isSelecting = savedState[SELECTING] ?: false,
            selectedIds = savedState.get<LongArray>(SELECTED)?.toSet().orEmpty(),
            isAskingToDelete = savedState[DELETING] ?: false,
            mergePage = savedState.get<LongArray>(MERGING)?.let { CardMergePage(it.toList()) },
        ),
    )
    val state: StateFlow<CardSelectionState> = mutableState.asStateFlow()

    private val current: CardSelectionState get() = state.value

    private var hasRead = false

    /** The new card's name on the merge page. */
    val mergeName = TextFieldState()

    private val moveTo = MoveToChoices(
        savedState = savedState,
        key = MOVING,
        scope = viewModelScope,
        session = session,
        ioDispatcher = ioDispatcher,
        collections = readCollections,
        shown = { current.moveChoices },
        show = { choices -> mutableState.update { it.copy(moveChoices = choices) } },
        fail = { failure -> mutableState.update { it.copy(moveChoices = null, failure = failure) } },
    )

    private var isMergeUnchecked = current.mergePage != null

    init {
        // The sheet that was open when the process died.
        moveTo.readIfWaiting()
        onEachLock(session, ::dropHidden)
    }

    /** Starts with [cardId] selected, or with no card. A card that cannot be selected starts nothing. */
    fun start(cardId: Long? = null) {
        if (current.isWorking || (cardId != null && !isSelectable(cardId))) return
        setSelecting(true)
        store(setOfNotNull(cardId))
        speakCount()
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

    /**
     * Close and system back. A finished action leaves without these words, because its snackbar speaks the
     * result.
     */
    fun end() {
        if (current.isWorking) return
        val wasSelecting = current.isSelecting
        leave()
        if (wasSelecting) speak(words.cancelled())
    }

    private fun leave() {
        setSelecting(false)
        select(emptySet())
        dismissMoveTo()
        dismissDelete()
        dismissMerge()
    }

    /** Takes what a good read of the page found, and drops a selected card that is gone or masked. */
    fun cardsRead(cards: List<CardListItem>) {
        hasRead = true
        mutableState.update { it.copy(cards = cards) }
        select(current.selectedIds.filterTo(mutableSetOf(), ::isSelectable))
        if (current.movableIds.isEmpty()) dismissMoveTo()
        if (current.changeable.isEmpty()) dismissDelete()
        // A merge page brought back after process death saw no lock, so its first locked read stands in.
        if (isMergeUnchecked && !session.isUnlocked.value) {
            val shown = cards.filterNot { it.isMasked }.mapTo(HashSet()) { it.card.id }
            if (!shown.containsAll(current.mergePage?.ids.orEmpty())) dismissMerge()
        }
        isMergeUnchecked = false
        // A card that is gone stays among the others, so that the merge is refused and merges none of them.
        if (current.mergePage != null && current.mergingNames.isEmpty()) dismissMerge()
        fillMergeName()
        if (!current.isWorking) readMergePlan()
    }

    /**
     * Keeps the selection, with nothing to act on until a read succeeds. A question or a sheet that was
     * restored waits for the first read that succeeds.
     */
    fun readFailed() {
        droppedByLock()
        if (hasRead) {
            dismissMoveTo()
            dismissDelete()
        }
        dismissMerge()
    }

    /** As [readFailed], but nothing closes here, because a lock closes only what names a hidden card. */
    fun droppedByLock() {
        mutableState.update { it.copy(cards = emptyList()) }
    }

    fun openMoveTo() {
        if (!current.canMove) return
        moveTo.open()
    }

    fun dismissMoveTo() = moveTo.close()

    /** [boxId] 0 is Loose Cards. */
    fun move(boxId: Long) {
        val choices = current.moveChoices ?: return
        if (!current.canMove) return
        val ids = current.movableIds
        dismissMoveTo()
        perform(
            announcement = { moved(it, boxId, choices) },
            lowers = { actions.moveRequiresOwnerVerification(ids, boxId) },
        ) { verified -> actions.move(ids, boxId, verified) }
    }

    fun archive() {
        if (!current.canChange) return
        val ids = changeableIds()
        perform(
            announcement = { CardBulkAnnouncement.Archived(it) },
            lowers = { actions.archiveRequiresOwnerVerification(ids) },
        ) { verified ->
            actions.archive(ids, verified).also { result ->
                mutableState.update { it.copy(archived = result.succeeded) }
            }
        }
    }

    fun requestDelete() {
        if (current.canChange) setAskingToDelete(true)
    }

    fun dismissDelete() = setAskingToDelete(false)

    fun confirmDelete() {
        if (!current.isAskingToDelete || !current.canChange) return
        val ids = changeableIds()
        dismissDelete()
        perform({ CardBulkAnnouncement.Deleted(it) }) { actions.delete(ids) }
    }

    fun openMerge() {
        if (!current.canMerge) return
        val mergeable = current.changeable.mapTo(mutableSetOf()) { it.card.id }
        val ids = current.selectedIds.filter { it in mergeable }
        savedState.remove<String>(MERGE_NAME)
        savedState[MERGING] = ids.toLongArray()
        mutableState.update { it.copy(mergePage = CardMergePage(ids)) }
        fillMergeName()
        readMergePlan()
    }

    fun dismissMerge() {
        savedState.remove<LongArray>(MERGING)
        savedState.remove<String>(MERGE_NAME)
        mutableState.update { it.copy(mergePage = null) }
    }

    /** Keeps the typed name for after process death, unless it belongs to a protected card. */
    fun mergeNameChanged() {
        // Null while it is not known whether a card is protected.
        val plan = current.mergePage?.plan ?: return
        if (plan.isProtected) {
            savedState.remove<String>(MERGE_NAME)
        } else {
            savedState[MERGE_NAME] = mergeName.text.toString()
        }
    }

    fun confirmMerge() {
        val page = current.mergePage ?: return
        val ids = page.ids
        val name = mergeName.text.toString().trimmed()
        if (current.isWorking || name.isEmpty()) return
        // Until the plan is read the new card counts as protected.
        val namesHidden = page.plan?.isProtected != false
        perform(
            announcement = { CardBulkAnnouncement.Merged(it, name, namesHidden) },
            failed = { copy(mergeFailure = it) },
            succeeded = { result -> result.mergedId?.let { reportMerge(ids, it) } },
        ) { actions.merge(ids, name) }
    }

    fun mergedShown() {
        mutableState.update { it.copy(merged = null) }
    }

    fun archivedShown() {
        mutableState.update { it.copy(archived = emptySet()) }
    }

    // A locked session opens no protected card.
    private suspend fun reportMerge(replaced: List<Long>, mergedId: Long) {
        val opens = session.isUnlocked.value || !withContext(ioDispatcher) { hidesCard(mergedId) }
        mutableState.update { it.copy(merged = MergedCards(replaced.toSet(), mergedId.takeIf { opens })) }
    }

    fun failureShown() {
        mutableState.update { it.copy(failure = null) }
    }

    fun mergeFailureShown() {
        mutableState.update { it.copy(mergeFailure = null) }
    }

    // Asks the store, because the page under another destination reads nothing into this model. The merge
    // page goes by the cards it holds, which need not be selected any more.
    private suspend fun dropHidden() {
        val merging = current.mergePage?.ids.orEmpty()
        val asked = current.selectedIds + merging
        val hidden = withContext(ioDispatcher) { asked.filterTo(mutableSetOf(), hidesCard) }
        if (merging.any { it in hidden }) dismissMerge()
        select(current.selectedIds - hidden)
        if (current.selectedIds.isEmpty()) {
            dismissMoveTo()
            dismissDelete()
        }
    }

    // Once for each time the page opens, and again after process death.
    @OptIn(ExperimentalFoundationApi::class)
    private fun fillMergeName() {
        val page = current.mergePage?.takeIf { it.startingName == null } ?: return
        val first = page.ids.firstNotNullOfOrNull(current::title) ?: return
        mergeName.setTextAndPlaceCursorAtEnd(savedState.get<String>(MERGE_NAME) ?: first)
        // Undo must not bring back the name of an earlier merge.
        mergeName.undoState.clearHistory()
        mutableState.update { it.copy(mergePage = page.copy(startingName = first)) }
    }

    private fun readMergePlan() {
        val ids = current.mergePage?.ids ?: return
        viewModelScope.launch {
            val plan = try {
                withContext(ioDispatcher) { actions.mergePlan(ids) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The merge reads the same plan, and says what is wrong when it is tried.
                return@launch
            }
            mutableState.update {
                if (it.mergePage?.ids == ids) it.copy(mergePage = it.mergePage.copy(plan = plan)) else it
            }
            mergeNameChanged()
        }
    }

    private fun changeableIds(): Set<Long> = current.changeable.mapTo(mutableSetOf()) { it.card.id }

    private fun isSelectable(cardId: Long): Boolean = current.cards.any { it.card.id == cardId && !it.isMasked }

    // A restored selection is not spoken, because nothing about it changes.
    private fun select(ids: Set<Long>) {
        val changesCount = current.isSelecting && ids.size != current.selectedIds.size
        store(ids)
        if (changesCount) speakCount()
    }

    private fun speakCount() = speak(words.count(current.selectedIds.size))

    private fun store(ids: Set<Long>) {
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

    /**
     * Names the destination by the lock state now, which the sheet's list may predate. [offered] stands
     * in when the collections cannot be read.
     */
    private suspend fun moved(count: Int, boxId: Long, offered: List<ListedCollection>): CardBulkAnnouncement {
        val boxes = try {
            withContext(ioDispatcher) { readCollections() }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            offered.map { it.box }
        }
        val targets = CollectionProtection.moveTargets(boxes, session.isUnlocked.value)
        val name = CollectionProtection.moveTargetName(targets, boxId)
        val box = boxes.firstOrNull { it.id == boxId }
        return CardBulkAnnouncement.Moved(count, name, CollectionProtection.namesHidden(box, name))
    }

    /**
     * One action at a time. [lowers] says whether it needs the owner check first, and is null for an action
     * that never does. An action that was asked for runs to its end even when the page goes away under it.
     */
    private fun perform(
        announcement: suspend (count: Int) -> CardBulkAnnouncement,
        failed: CardSelectionState.(ChangeFailure) -> CardSelectionState = { copy(failure = it) },
        lowers: (() -> Boolean)? = null,
        succeeded: suspend (CardBulkResult) -> Unit = {},
        work: (ownerVerified: Boolean) -> CardBulkResult,
    ) {
        mutableState.update { it.copy(isWorking = true) }
        viewModelScope.launch {
            withContext(NonCancellable) {
                val verified = if (lowers == null) false else session.ownerCheck(ioDispatcher, lowers)
                if (verified == null) {
                    mutableState.update { it.copy(isWorking = false) }
                    return@withContext
                }
                val result = withContext(ioDispatcher) { work(verified) }
                mutableState.update { it.copy(isWorking = false) }
                val error = result.error
                if (error == null) {
                    leave()
                    announce(announcement(result.succeeded.size))
                    succeeded(result)
                } else {
                    select(current.selectedIds - result.succeeded)
                    mutableState.update { it.failed(ChangeFailure(error.localizedMessage)) }
                }
                reload()
                mutableState.update { it.copy(writes = it.writes + 1) }
            }
        }
    }
}
