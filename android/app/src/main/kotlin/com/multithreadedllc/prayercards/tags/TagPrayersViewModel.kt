package com.multithreadedllc.prayercards.tags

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
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.PrayerRows
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import com.multithreadedllc.prayercards.sharing.ShareRequests
import com.multithreadedllc.prayercards.sharing.ShareState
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SEGMENT = "segment"
private const val SEARCH = "search"
private const val DELETING = "deleting"
private const val ASKING_TAG_DELETE = "askingTagDelete"

/** A change that failed, under the [title] that names what it was. */
data class TagPrayersFailure(@param:StringRes val title: Int, val change: ChangeFailure)

data class TagPrayersUiState(
    /** Null until the first read returns it. */
    val tag: PrayerTagRecord? = null,
    val segment: PrayerSegment = PrayerSegment.Active,
    val rows: PrayerRows = PrayerRows.Loading,
    /** The prayer that awaits an answer to the delete question. */
    val deletingId: Long? = null,
    val isAskingTagDelete: Boolean = false,
    /** The result of a change, until the screen has shown it. */
    @param:StringRes val result: Int? = null,
    val failure: TagPrayersFailure? = null,
    /** The tag no longer exists, so the page has nothing to show. */
    val isClosed: Boolean = false,
    /** The cards whose rows offer Share. */
    val shareableCardIds: Set<Long> = emptySet(),
    val share: ShareState = ShareState(),
) {
    val deleting: PrayerListItem?
        get() = (rows as? PrayerRows.Loaded)?.items?.firstOrNull { it.record.id == deletingId }

    /** The system tag cannot be deleted. */
    val canDelete: Boolean
        get() = tag != null && tag.isSystem != true
}

/** The page of the tag [tagId]. The calls into the stores block, so each runs on [dispatcher]. */
class TagPrayersViewModel(
    private val tagId: Long,
    private val savedState: SavedStateHandle,
    private val session: ConfidentialSession,
    private val hidesPrayer: (id: Long) -> Boolean,
    private val readTags: (isSessionUnlocked: Boolean) -> List<TagSummary>,
    private val readPrayers: (
        segment: PrayerSegment,
        search: String,
        tagIds: Set<Long>,
        isSessionUnlocked: Boolean,
        includesArchived: Boolean,
    ) -> List<PrayerListItem>,
    private val markAnswered: (id: Long, now: LocalDateTime) -> Unit,
    private val markActive: (id: Long, now: LocalDateTime) -> Unit,
    private val delete: (id: Long) -> Unit,
    private val deleteTag: (id: Long) -> Unit,
    private val reconcileReminders: () -> Unit,
    private val shareLauncher: ShareLauncher,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> LocalDateTime = LocalDateTime::now,
) : ViewModel() {
    /** Apart from [state], because a text field drops typing when its text comes back through a flow. */
    var searchText by mutableStateOf(savedState.get<String>(SEARCH).orEmpty())
        private set

    private val mutableState = MutableStateFlow(
        TagPrayersUiState(
            segment = savedState[SEGMENT] ?: PrayerSegment.Active,
            deletingId = savedState[DELETING],
            isAskingTagDelete = savedState[ASKING_TAG_DELETE] ?: false,
        ),
    )
    val state: StateFlow<TagPrayersUiState> = mutableState.asStateFlow()

    private data class Query(
        val segment: PrayerSegment,
        val search: String,
        val isSessionUnlocked: Boolean,
        val reload: Int = 0,
    )

    // One flow for every input, so that a newer read cancels an older one before it can land.
    private val query = MutableStateFlow(Query(mutableState.value.segment, searchText, session.isUnlocked.value))

    private val shareRequests = ShareRequests(
        shareLauncher,
        viewModelScope,
        shown = { state.value.share },
        show = { share -> mutableState.update { it.copy(share = share) } },
        nothingToSend = ::reload,
    )

    private var reading = startReading()

    init {
        // Apart from [reading], which a tag delete cancels.
        viewModelScope.launch { session.isUnlocked.collect(::sessionChanged) }
        onEachLock(session) {
            val id = state.value.deletingId ?: return@onEachLock
            if (withContext(dispatcher) { hidesPrayer(id) }) dismissDelete()
        }
    }

    // A lock drops the rows here and not in the read, so that nothing read unlocked stays up while the
    // locked read runs or after it fails.
    private fun sessionChanged(isSessionUnlocked: Boolean) {
        mutableState.update {
            val isExposed = (it.rows as? PrayerRows.Loaded)?.let { read -> session.isOutdated(read.isSessionUnlocked) } == true
            if (isExposed) it.copy(rows = PrayerRows.Loading) else it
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

    /** Reads the tag and its prayers again, keeping the shown rows until the new ones arrive. A lock drops them. */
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

    fun requestTagDelete() {
        if (state.value.canDelete) setAskingTagDelete(true)
    }

    fun dismissTagDelete() = setAskingTagDelete(false)

    fun confirmTagDelete() {
        if (!state.value.isAskingTagDelete || !state.value.canDelete) return
        dismissTagDelete()
        // A read that saw the tag gone would close the page before the result is reported.
        reading.cancel()
        viewModelScope.launch {
            try {
                withContext(dispatcher) { deleteTag(tagId) }
                mutableState.update { it.copy(result = R.string.tag_deleted, isClosed = true) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                report(R.string.couldnt_delete_tag, error)
                reading = startReading()
            }
        }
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

    private fun setAskingTagDelete(isAsking: Boolean) {
        savedState[ASKING_TAG_DELETE] = isAsking
        mutableState.update { it.copy(isAskingTagDelete = isAsking) }
    }

    private fun report(@StringRes title: Int, error: Exception) {
        val failure = TagPrayersFailure(title, ChangeFailure(error.localizedMessage))
        mutableState.update { it.copy(failure = failure) }
    }

    private fun startReading() = viewModelScope.launch { query.collectLatest(::read) }

    private suspend fun read(query: Query) {
        val isSessionUnlocked = query.isSessionUnlocked
        try {
            val page = withContext(dispatcher) {
                // No list here shows Archived Cards.
                val tag = readTags(isSessionUnlocked).firstOrNull { it.tag.id == tagId }?.tag
                tag?.let {
                    val items = readPrayers(query.segment, query.search, setOf(tagId), isSessionUnlocked, false)
                    Triple(it, items, shareLauncher.shareableCardIds(items.map { item -> item.record.prayerCardId }))
                }
            }
            // A lock can come between the end of the read and the cancel that it brings.
            if (session.isOutdated(isSessionUnlocked)) return
            if (page == null) {
                mutableState.update { it.copy(isClosed = true) }
                return
            }
            val (tag, items, shareableCardIds) = page
            val rows = PrayerRows.Loaded(items, query.segment, query.search, isSessionUnlocked = isSessionUnlocked)
            mutableState.update { it.copy(tag = tag, rows = rows, shareableCardIds = shareableCardIds) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            mutableState.update { it.copy(rows = PrayerRows.Failed, shareableCardIds = emptySet()) }
            return
        }
        // The question goes with a prayer that the list no longer holds.
        if (state.value.deletingId != null && state.value.deleting == null) dismissDelete()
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
                report(R.string.couldnt_update_prayer, error)
            }
            reload()
        }
    }
}
