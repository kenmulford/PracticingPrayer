package com.multithreadedllc.prayercards.cards

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.composed
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.onEachLock
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.lastPrayed
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import com.multithreadedllc.prayercards.trimmed
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val SEARCH = "search"
private const val SEARCH_OPEN = "searchOpen"
private const val ANSWERED_EXPANDED = "answeredExpanded"
private const val MOVING = "moving"
private const val DELETING_CARD = "deletingCard"
private const val DELETING_PRAYER = "deletingPrayer"
private const val ARCHIVED_WHEN_EDITED = "archivedWhenEdited"

/** The calls of the card page into the store. Each one blocks. */
internal interface CardDetailCalls {
    fun cardList(isSessionUnlocked: Boolean): CardList

    fun collections(): List<CardBoxRecord>

    fun prayers(cardId: Long): List<PrayerListItem>

    fun lastPrayed(cardId: Long): LocalDateTime?

    fun archivedFolderId(): Long

    fun setFavorite(id: Long, isFavorite: Boolean, now: LocalDateTime)

    fun moveLowersProtection(id: Long, boxId: Long): Boolean

    fun archiveLowersProtection(id: Long): Boolean

    fun unarchiveLowersProtection(id: Long): Boolean

    fun move(id: Long, boxId: Long, now: LocalDateTime, ownerVerified: Boolean)

    fun archive(id: Long, now: LocalDateTime, ownerVerified: Boolean)

    fun unarchive(id: Long, now: LocalDateTime, ownerVerified: Boolean)

    fun delete(id: Long)

    fun markAnswered(prayerId: Long, now: LocalDateTime)

    fun markActive(prayerId: Long, now: LocalDateTime)

    fun deletePrayer(prayerId: Long)
}

/** [database] is asked on each call, so that a database that replaced the open one is the one used. */
internal class StoreCardDetailCalls(
    private val database: () -> PrayerDatabase,
    private val preferences: AppPreferences,
) : CardDetailCalls {
    private fun mutations() = CardMutations(database(), preferences)

    private fun store() = PrayerStore(database())

    override fun cardList(isSessionUnlocked: Boolean) = database().cardList(isSessionUnlocked = isSessionUnlocked)

    override fun collections() = CollectionStore(database()).collections()

    override fun prayers(cardId: Long) = store().prayers(cardId)

    override fun lastPrayed(cardId: Long) = database().lastPrayed(cardId)

    override fun archivedFolderId() = preferences.archivedFolderId.toLong()

    override fun setFavorite(id: Long, isFavorite: Boolean, now: LocalDateTime) =
        mutations().setFavorite(id, isFavorite, now)

    override fun moveLowersProtection(id: Long, boxId: Long) = mutations().moveLowersProtection(id, boxId)

    override fun archiveLowersProtection(id: Long) = mutations().archiveLowersProtection(id)

    override fun unarchiveLowersProtection(id: Long) = mutations().unarchiveLowersProtection(id)

    override fun move(id: Long, boxId: Long, now: LocalDateTime, ownerVerified: Boolean) =
        mutations().move(id, boxId, now, ownerVerified)

    override fun archive(id: Long, now: LocalDateTime, ownerVerified: Boolean) =
        mutations().archive(id, now, ownerVerified)

    override fun unarchive(id: Long, now: LocalDateTime, ownerVerified: Boolean) =
        mutations().unarchive(id, now, ownerVerified)

    override fun delete(id: Long) = mutations().delete(id)

    override fun markAnswered(prayerId: Long, now: LocalDateTime) = store().markAnswered(prayerId, now = now)

    override fun markActive(prayerId: Long, now: LocalDateTime) = store().markActive(prayerId, now)

    override fun deletePrayer(prayerId: Long) = store().delete(prayerId)
}

/** What a read of the card gave. */
internal data class CardDetail(
    val card: PrayerCardRecord,
    /** Null for Loose Cards, and empty for a Hidden collection, whose name is withheld. */
    val collectionName: String?,
    val isArchived: Boolean,
    val lastPrayed: LocalDateTime?,
    /** Active and answered, in title order. */
    val prayers: List<PrayerListItem>,
    /** Hidden by its own setting or by its collection's. */
    val isHidden: Boolean = false,
    /** Locked or Hidden, by its own setting or by its collection's. A protected card is not shared. */
    val isProtected: Boolean = false,
    /** Whether [collectionName] is one that the lock withholds. */
    val namesHiddenCollection: Boolean = false,
) {
    /** A page only ever holds a card that it may show. */
    val actions: List<CardRowAction>
        get() = CardRowActionModel(card.isFavorite, isArchived, card.isSystem == true, isMasked = false).menuActions

    /** Whether the card has a prayer for Prayer Time, whatever a search of the page shows. */
    val canPray: Boolean get() = prayers.any { !it.record.isAnswered }
}

internal sealed interface CardContent {
    /** No read has returned yet. */
    data object Loading : CardContent

    /** The first read failed. [message] is null when the error has none. */
    data class Failed(val message: String?) : CardContent

    data class Loaded(val detail: CardDetail) : CardContent
}

internal sealed interface CardResult {
    data object Favorited : CardResult

    data object Unfavorited : CardResult

    /** [collectionName] is null for Loose Cards. [namesHidden] takes the message down with the lock. */
    data class Moved(val collectionName: String?, val namesHidden: Boolean = false) : CardResult

    data object Archived : CardResult

    data object Unarchived : CardResult

    data object Deleted : CardResult

    data object PrayerAnswered : CardResult

    data object PrayerActive : CardResult

    data object PrayerDeleted : CardResult
}

internal data class CardDetailState(
    val content: CardContent = CardContent.Loading,
    val isSearchOpen: Boolean = false,
    val isAnsweredExpanded: Boolean = false,
    /** Null while the Move To sheet is closed. */
    val moveChoices: List<ListedCollection>? = null,
    val isDeletingCard: Boolean = false,
    /** The prayer that awaits an answer to the delete question. */
    val deletingPrayerId: Long? = null,
    val isChanging: Boolean = false,
    /** The result of a change, until the screen has shown it. */
    val result: CardResult? = null,
    val failure: ChangeFailure? = null,
    /** The page has nothing more to show and leaves. */
    val isClosed: Boolean = false,
)

/** The prayers whose title holds [searchText], in any case. Text of spaces alone keeps every prayer. */
internal fun matchingPrayers(prayers: List<PrayerListItem>, searchText: String): List<PrayerListItem> {
    val query = composed(searchText.trimmed())
    if (query.isEmpty()) return prayers
    return prayers.filter { composed(it.record.title).contains(query, ignoreCase = true) }
}

// So that an accent typed apart from its letter still finds the one stored with it.
/** One opened card. The calls into the store block, so each runs on [dispatcher]. */
internal class CardDetailModel(
    private val cardId: Long,
    private val savedState: SavedStateHandle,
    private val calls: CardDetailCalls,
    private val reconcileReminders: () -> Unit,
    private val session: ConfidentialSession,
    private val hidesCard: (id: Long) -> Boolean,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> LocalDateTime = LocalDateTime::now,
) : ViewModel() {
    /** Apart from [state], because a text field drops typing when its text comes back through a flow. */
    var searchText by mutableStateOf(savedState.get<String>(SEARCH).orEmpty())
        private set

    private val mutableState = MutableStateFlow(
        CardDetailState(
            isSearchOpen = savedState[SEARCH_OPEN] ?: false,
            isAnsweredExpanded = savedState[ANSWERED_EXPANDED] ?: false,
            isDeletingCard = savedState[DELETING_CARD] ?: false,
            deletingPrayerId = savedState[DELETING_PRAYER],
        ),
    )
    val state: StateFlow<CardDetailState> = mutableState.asStateFlow()

    // One read at a time, so that an older one never lands over a newer one.
    private val reads = Mutex()

    private val shownDetail: CardDetail? get() = (state.value.content as? CardContent.Loaded)?.detail

    private val isBusy: Boolean get() = state.value.isChanging || state.value.isClosed

    private var choicesRead: Job? = null

    init {
        // A page under another one reads again too, because it does not resume when the app locks.
        viewModelScope.launch { session.isUnlocked.drop(1).collect { read() } }
        // Apart from the page's read, so that a slow one leaves no choice read unlocked on the sheet.
        viewModelScope.launch {
            session.isUnlocked.drop(1).collect { isUnlocked ->
                if (savedState.get<Boolean>(MOVING) != true) return@collect
                if (!isUnlocked) {
                    mutableState.update { if (it.moveChoices == null) it else it.copy(moveChoices = emptyList()) }
                }
                readMoveChoices()
            }
        }
        onEachLock(session) {
            if (withContext(dispatcher) { hidesCard(cardId) }) {
                dismissMoveTo()
                dismissDelete()
                dismissDeletePrayer()
            }
        }
    }

    /** Reads the page, as it does each time the page comes to the front. */
    fun reload() {
        viewModelScope.launch {
            if (read()) closeIfArchivedInEditor()
        }
    }

    fun retry() {
        mutableState.update { it.copy(content = CardContent.Loading) }
        viewModelScope.launch { read() }
    }

    /** Called as the card editor opens, so that the return can tell whether the editor archived the card. */
    fun editingCard() {
        savedState[ARCHIVED_WHEN_EDITED] = shownDetail?.isArchived ?: return
    }

    fun openSearch() = setSearchOpen(true)

    fun closeSearch() {
        search("")
        setSearchOpen(false)
    }

    fun search(text: String) {
        searchText = text
        savedState[SEARCH] = text
    }

    fun toggleAnswered() {
        val expanded = !state.value.isAnsweredExpanded
        savedState[ANSWERED_EXPANDED] = expanded
        mutableState.update { it.copy(isAnsweredExpanded = expanded) }
    }

    fun toggleFavorite() {
        val favorite = !(shownDetail ?: return).card.isFavorite
        val time = now()
        val result = if (favorite) CardResult.Favorited else CardResult.Unfavorited
        change(result = { result }, write = { calls.setFavorite(cardId, favorite, time) })
    }

    fun openMoveTo() {
        if (isBusy) return
        savedState[MOVING] = true
        readMoveChoices()
    }

    fun dismissMoveTo() {
        savedState[MOVING] = false
        mutableState.update { it.copy(moveChoices = null) }
    }

    /** [boxId] 0 is Loose Cards. */
    fun move(boxId: Long) {
        if (isBusy) return
        dismissMoveTo()
        val time = now()
        change(
            result = { CardResult.Moved(it.collectionName, it.namesHiddenCollection) },
            write = rebuilding { verified -> calls.move(cardId, boxId, time, verified) },
            lowers = { calls.moveLowersProtection(cardId, boxId) },
        )
    }

    fun archive() {
        val time = now()
        closingChange(
            result = CardResult.Archived,
            write = rebuilding { verified -> calls.archive(cardId, time, verified) },
            lowers = { calls.archiveLowersProtection(cardId) },
        )
    }

    fun unarchive() {
        val time = now()
        change(
            result = { CardResult.Unarchived },
            write = rebuilding { verified -> calls.unarchive(cardId, time, verified) },
            lowers = { calls.unarchiveLowersProtection(cardId) },
        )
    }

    fun requestDelete() {
        if (!isBusy) setDeletingCard(true)
    }

    fun dismissDelete() = setDeletingCard(false)

    fun confirmDelete() {
        if (!state.value.isDeletingCard) return
        dismissDelete()
        closingChange(CardResult.Deleted, rebuilding { calls.delete(cardId) })
    }

    fun setAnswered(prayerId: Long, answered: Boolean) {
        val time = now()
        if (answered) {
            change({ CardResult.PrayerAnswered }, rebuilding { calls.markAnswered(prayerId, time) })
        } else {
            change({ CardResult.PrayerActive }, rebuilding { calls.markActive(prayerId, time) })
        }
    }

    fun requestDeletePrayer(prayerId: Long) {
        if (!isBusy) setDeletingPrayer(prayerId)
    }

    fun dismissDeletePrayer() = setDeletingPrayer(null)

    fun confirmDeletePrayer() {
        val id = state.value.deletingPrayerId ?: return
        dismissDeletePrayer()
        change({ CardResult.PrayerDeleted }, rebuilding { calls.deletePrayer(id) })
    }

    fun resultShown() {
        mutableState.update { it.copy(result = null) }
    }

    fun failureShown() {
        mutableState.update { it.copy(failure = null) }
    }

    private fun setSearchOpen(open: Boolean) {
        savedState[SEARCH_OPEN] = open
        mutableState.update { it.copy(isSearchOpen = open) }
    }

    private fun setDeletingCard(deleting: Boolean) {
        savedState[DELETING_CARD] = deleting
        mutableState.update { it.copy(isDeletingCard = deleting) }
    }

    private fun setDeletingPrayer(prayerId: Long?) {
        savedState[DELETING_PRAYER] = prayerId
        mutableState.update { it.copy(deletingPrayerId = prayerId) }
    }

    private fun close(result: CardResult? = null) {
        dismissMoveTo()
        dismissDelete()
        dismissDeletePrayer()
        mutableState.update { it.copy(result = result, isClosed = true) }
    }

    private fun closeIfArchivedInEditor() {
        val shown = shownDetail ?: return
        val wasArchived = savedState.remove<Boolean>(ARCHIVED_WHEN_EDITED) ?: return
        if (!wasArchived && shown.isArchived) close()
    }

    /** True when the page now shows what the store holds. */
    private suspend fun read(): Boolean = reads.withLock {
        if (state.value.isClosed) return@withLock false
        val isShown = shownDetail != null
        val isSessionUnlocked = session.isUnlocked.value
        try {
            val read = withContext(dispatcher) { fetch(isShown, isSessionUnlocked) }
            // Read unlocked and back after a lock, whose own read follows this one.
            if (isSessionUnlocked && !session.isUnlocked.value) return@withLock false
            if (read == null) {
                close()
                return@withLock false
            }
            mutableState.update { it.copy(content = CardContent.Loaded(read)) }
            // The question goes with a prayer that the card no longer holds.
            val deleting = state.value.deletingPrayerId
            if (deleting != null && read.prayers.none { it.record.id == deleting }) dismissDeletePrayer()
            // The sheet that was open when the process died.
            val isSheetWaiting = savedState.get<Boolean>(MOVING) == true && state.value.moveChoices == null
            if (isSheetWaiting && choicesRead?.isActive != true) readMoveChoices()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            mutableState.update {
                if (isShown) {
                    it.copy(failure = ChangeFailure(error.localizedMessage))
                } else {
                    it.copy(content = CardContent.Failed(error.localizedMessage))
                }
            }
            false
        }
    }

    /** Null when the page has to close. */
    private fun fetch(isShown: Boolean, isSessionUnlocked: Boolean): CardDetail? {
        var found = calls.cardList(isSessionUnlocked).find(cardId)
        if (found == null || found.second.isMasked) {
            // A page that already shows the card keeps it when a change of its own has locked it.
            if (!isShown) return null
            found = calls.cardList(isSessionUnlocked = true).find(cardId) ?: return null
        }
        val (section, item) = found
        val folder = calls.archivedFolderId()
        val mode = ProtectionPolicy.effectiveMode(item.card, section.box)
        val collectionName = section.box?.let { box ->
            CollectionProtection.listed(listOf(box), isSessionUnlocked).firstOrNull()?.name.orEmpty()
        }
        return CardDetail(
            card = item.card,
            collectionName = collectionName,
            namesHiddenCollection = CollectionProtection.namesHidden(section.box, collectionName),
            isArchived = folder != 0L && item.card.boxId == folder,
            lastPrayed = calls.lastPrayed(cardId),
            prayers = calls.prayers(cardId),
            isHidden = mode == CardProtectionMode.Hidden,
            isProtected = mode != CardProtectionMode.Unprotected,
        )
    }

    private fun CardList.find(id: Long): Pair<CardSection, CardListItem>? = sections.firstNotNullOfOrNull { section ->
        section.cards.firstOrNull { it.card.id == id }?.let { section to it }
    }

    private fun readMoveChoices() {
        choicesRead?.cancel()
        choicesRead = viewModelScope.launch {
            val isSessionUnlocked = session.isUnlocked.value
            try {
                val choices = withContext(dispatcher) {
                    CollectionProtection.moveTargets(calls.collections(), isSessionUnlocked)
                }
                // Read unlocked and back after a lock, whose own read follows this one.
                if (isSessionUnlocked && !session.isUnlocked.value) return@launch
                // Not when the sheet was dismissed while the read ran.
                if (savedState.get<Boolean>(MOVING) == true) mutableState.update { it.copy(moveChoices = choices) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // A read that a newer one replaced says nothing.
                currentCoroutineContext().ensureActive()
                savedState[MOVING] = false
                mutableState.update { it.copy(moveChoices = null, failure = ChangeFailure(error.localizedMessage)) }
            }
        }
    }

    /** [write], then the request for the rebuild, which a failed write never reaches. */
    private fun rebuilding(write: (ownerVerified: Boolean) -> Unit): (Boolean) -> Unit = { ownerVerified ->
        write(ownerVerified)
        reconcileReminders()
    }

    /** A change that keeps the page, which [result] names from what the page reads afterwards. */
    private fun change(
        result: (CardDetail) -> CardResult,
        write: (ownerVerified: Boolean) -> Unit,
        lowers: (() -> Boolean)? = null,
    ) {
        perform(write, lowers) {
            val read = if (read()) shownDetail else null
            mutableState.update { it.copy(result = read?.let(result), isChanging = false) }
        }
    }

    /** A change that takes the card off the page, which stays busy until it has left. */
    private fun closingChange(
        result: CardResult,
        write: (ownerVerified: Boolean) -> Unit,
        lowers: (() -> Boolean)? = null,
    ) {
        perform(write, lowers) { close(result) }
    }

    /**
     * One change at a time. [lowers] says whether it needs the owner check first, and is null for a change
     * that never does. A change that was asked for runs to its end even when the page goes away under it.
     */
    private fun perform(
        write: (ownerVerified: Boolean) -> Unit,
        lowers: (() -> Boolean)?,
        written: suspend () -> Unit,
    ) {
        if (isBusy) return
        mutableState.update { it.copy(isChanging = true) }
        viewModelScope.launch {
            try {
                val isWritten = withContext(NonCancellable) {
                    val verified = if (lowers == null) false else session.ownerCheck(dispatcher, lowers)
                    if (verified != null) withContext(dispatcher) { write(verified) }
                    verified != null
                }
                if (isWritten) written() else mutableState.update { it.copy(isChanging = false) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update { it.copy(failure = ChangeFailure(error.localizedMessage), isChanging = false) }
            }
        }
    }
}
