package com.multithreadedllc.prayercards.prayers

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.onEachLock
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import com.multithreadedllc.prayercards.sharing.ShareRequests
import com.multithreadedllc.prayercards.sharing.ShareState
import com.multithreadedllc.prayercards.tags.pruned
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SEGMENT = "segment"
private const val SEARCH = "search"
private const val DELETING = "deleting"
private const val TAG_IDS = "tagIds"

/** What the last read of the list gave. */
sealed interface PrayerRows {
    /** No read has returned yet. */
    data object Loading : PrayerRows

    data object Failed : PrayerRows

    /**
     * [segment], [searchText], [tagIds] and [isSessionUnlocked] are what [items] were read for, which
     * the words of an empty list follow while a newer read runs.
     */
    data class Loaded(
        val items: List<PrayerListItem>,
        val segment: PrayerSegment = PrayerSegment.Active,
        val searchText: String = "",
        val tagIds: Set<Long> = emptySet(),
        val isSessionUnlocked: Boolean = false,
    ) : PrayerRows
}

/** A mark or a delete that failed. [message] is null when the error has none. */
data class ChangeFailure(val message: String?)

data class PrayersUiState(
    val segment: PrayerSegment = PrayerSegment.Active,
    val rows: PrayerRows = PrayerRows.Loading,
    /** The prayer that awaits an answer to the delete question. */
    val deletingId: Long? = null,
    /** The result of a change, until the screen has shown it. */
    @param:StringRes val result: Int? = null,
    val failure: ChangeFailure? = null,
    /** The tags to choose from. Empty before the first read and after one that failed. */
    val tags: List<PrayerTagRecord> = emptyList(),
    val selectedTagIds: Set<Long> = emptySet(),
    /** What the lock button shows, which a lock or unlock changes before the rows follow. */
    val isSessionUnlocked: Boolean = false,
    /** The cards whose rows offer Share. */
    val shareableCardIds: Set<Long> = emptySet(),
    val share: ShareState = ShareState(),
    /** The open prayer of the other pane, once a read no longer finds it. */
    val goneId: Long? = null,
) {
    val deleting: PrayerListItem?
        get() = (rows as? PrayerRows.Loaded)?.items?.firstOrNull { it.record.id == deletingId }

    /** What "Prayer Time" takes: the active prayers the list shows, or null when it shows none. */
    internal val prayScope: PrayerTimeScope?
        get() = (rows as? PrayerRows.Loaded)?.let { PrayerTimeScope.activePrayers(it.items) }
}

/** The Prayers list. The calls into the store block, so each runs on [dispatcher]. */
class PrayersViewModel(
    private val savedState: SavedStateHandle,
    private val session: ConfidentialSession,
    private val hidesPrayer: (id: Long) -> Boolean,
    private val readPrayers: (
        segment: PrayerSegment,
        search: String,
        tagIds: Set<Long>,
        isSessionUnlocked: Boolean,
        includesArchived: Boolean,
    ) -> List<PrayerListItem>,
    private val readTags: (isSessionUnlocked: Boolean) -> List<PrayerTagRecord>,
    private val markAnswered: (id: Long, now: LocalDateTime) -> Unit,
    private val markActive: (id: Long, now: LocalDateTime) -> Unit,
    private val delete: (id: Long) -> Unit,
    private val reconcileReminders: () -> Unit,
    private val shareLauncher: ShareLauncher,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> LocalDateTime = LocalDateTime::now,
) : ViewModel() {
    /** Apart from [state], because a text field drops typing when its text comes back through a flow. */
    var searchText by mutableStateOf(savedState.get<String>(SEARCH).orEmpty())
        private set

    /** The prayer whose page the other pane shows, which each read looks for. Null with one pane. */
    var openPrayerId: Long? = null

    private val mutableState = MutableStateFlow(
        PrayersUiState(
            segment = savedState[SEGMENT] ?: PrayerSegment.Active,
            deletingId = savedState[DELETING],
            selectedTagIds = savedState.get<LongArray>(TAG_IDS)?.toSet().orEmpty(),
            isSessionUnlocked = session.isUnlocked.value,
        ),
    )
    val state: StateFlow<PrayersUiState> = mutableState.asStateFlow()

    private val shareRequests = ShareRequests(
        shareLauncher,
        viewModelScope,
        shown = { state.value.share },
        show = { share -> mutableState.update { it.copy(share = share) } },
        nothingToSend = ::reload,
    )

    private data class Query(
        val segment: PrayerSegment,
        val search: String,
        val tagIds: Set<Long>,
        val isSessionUnlocked: Boolean,
        val reload: Int = 0,
    )

    // One flow for every input, so that a newer read cancels an older one before it can land.
    private val query = MutableStateFlow(
        Query(
            mutableState.value.segment,
            searchText,
            mutableState.value.selectedTagIds,
            session.isUnlocked.value,
        ),
    )

    init {
        viewModelScope.launch { session.isUnlocked.collect(::sessionChanged) }
        viewModelScope.launch { query.collectLatest(::read) }
        onEachLock(session) {
            val id = state.value.deletingId ?: return@onEachLock
            if (withContext(dispatcher) { hidesPrayer(id) }) dismissDelete()
        }
        // The tags are read with the first list and again with each reload, lock and unlock.
        viewModelScope.launch {
            query.map { it.reload to it.isSessionUnlocked }
                .distinctUntilChanged()
                .collectLatest { (_, isSessionUnlocked) -> refreshTags(isSessionUnlocked) }
        }
    }

    // A lock drops the rows here and not in the read, so that nothing read unlocked stays up while the
    // locked read runs or after it fails.
    private fun sessionChanged(isSessionUnlocked: Boolean) {
        mutableState.update {
            val isExposed = (it.rows as? PrayerRows.Loaded)?.let { read -> session.isOutdated(read.isSessionUnlocked) } == true
            it.copy(isSessionUnlocked = isSessionUnlocked, rows = if (isExposed) PrayerRows.Loading else it.rows)
        }
        query.update { it.copy(isSessionUnlocked = isSessionUnlocked) }
    }

    fun select(segment: PrayerSegment) {
        savedState[SEGMENT] = segment
        mutableState.update { it.copy(segment = segment) }
        query.update { it.copy(segment = segment) }
    }

    fun search(text: String) {
        searchText = text
        savedState[SEARCH] = text
        query.update { it.copy(search = text) }
    }

    fun selectTags(ids: Set<Long>) {
        savedState[TAG_IDS] = ids.toLongArray()
        mutableState.update { it.copy(selectedTagIds = ids) }
        query.update { it.copy(tagIds = ids) }
    }

    /** Reads the list and the tags again, keeping the shown rows until the new ones arrive. A lock drops them. */
    fun reload() {
        query.update { it.copy(reload = it.reload + 1) }
    }

    fun setAnswered(id: Long, answered: Boolean) {
        val time = now()
        if (answered) {
            change(R.string.prayer_marked_answered) { markAnswered(id, time) }
        } else {
            change(R.string.prayer_marked_active) { markActive(id, time) }
        }
    }

    fun requestDelete(id: Long) = setDeleting(id)

    fun dismissDelete() = setDeleting(null)

    fun confirmDelete() {
        val id = state.value.deletingId ?: return
        dismissDelete()
        change(R.string.prayer_deleted) { delete(id) }
    }

    fun share(id: Long) = shareRequests.prayer(id)

    fun shareOpened() = shareRequests.opened()

    fun shareFailureShown() = shareRequests.failureShown()

    fun resultShown() {
        mutableState.update { it.copy(result = null) }
    }

    fun failureShown() {
        mutableState.update { it.copy(failure = null) }
    }

    private fun setDeleting(id: Long?) {
        savedState[DELETING] = id
        mutableState.update { it.copy(deletingId = id) }
    }

    private suspend fun read(query: Query) {
        val isSessionUnlocked = query.isSessionUnlocked
        val openId = openPrayerId
        var goneId: Long? = null
        val (rows, shareableCardIds) = try {
            val (items, shareable) = withContext(dispatcher) {
                // No list here shows Archived Cards.
                val items = readPrayers(query.segment, query.search, query.tagIds, isSessionUnlocked, false)
                // With Archived Cards, and whatever the list narrows to, so that only a deleted or protected
                // prayer is gone.
                goneId = openId?.takeIf { id ->
                    readPrayers(PrayerSegment.All, "", emptySet(), isSessionUnlocked, true).none { it.record.id == id }
                }
                items to shareLauncher.shareableCardIds(items.map { it.record.prayerCardId })
            }
            PrayerRows.Loaded(items, query.segment, query.search, query.tagIds, isSessionUnlocked) to shareable
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            PrayerRows.Failed to emptySet()
        }
        // A lock can come between the end of the read and the cancel that it brings.
        if (session.isOutdated(isSessionUnlocked)) return
        mutableState.update {
            it.copy(
                rows = rows,
                shareableCardIds = shareableCardIds,
                goneId = if (rows is PrayerRows.Loaded) goneId else null,
            )
        }
        // The question goes with a prayer that the list no longer holds.
        if (rows is PrayerRows.Loaded && state.value.deletingId != null && state.value.deleting == null) {
            dismissDelete()
        }
    }

    // A read that fails gives no tags, which drops every choice and so lists everything.
    private suspend fun refreshTags(isSessionUnlocked: Boolean) {
        val tags = try {
            withContext(dispatcher) { readTags(isSessionUnlocked) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            emptyList()
        }
        mutableState.update { it.copy(tags = tags) }
        val chosen = state.value.selectedTagIds
        val kept = pruned(chosen, tags)
        if (kept != chosen) selectTags(kept)
    }

    private fun change(@StringRes result: Int, write: () -> Unit) {
        viewModelScope.launch {
            try {
                // A screen that closes at once must still ask for the rebuild.
                withContext(NonCancellable + dispatcher) {
                    write()
                    reconcileReminders()
                }
                mutableState.update { it.copy(result = result) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update { it.copy(failure = ChangeFailure(error.localizedMessage)) }
            }
            reload()
        }
    }
}
