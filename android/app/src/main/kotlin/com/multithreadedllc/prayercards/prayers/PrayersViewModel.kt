package com.multithreadedllc.prayercards.prayers

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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

/** What the last read of the list gave. */
sealed interface PrayerRows {
    /** No read has returned yet. */
    data object Loading : PrayerRows

    data object Failed : PrayerRows

    /**
     * [segment] and [searchText] are what [items] were read for, which the words of an empty list
     * follow while a newer read runs.
     */
    data class Loaded(
        val items: List<PrayerListItem>,
        val segment: PrayerSegment = PrayerSegment.Active,
        val searchText: String = "",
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
) {
    val deleting: PrayerListItem?
        get() = (rows as? PrayerRows.Loaded)?.items?.firstOrNull { it.record.id == deletingId }
}

/** The Prayers list. The calls into the store block, so each runs on [dispatcher]. */
class PrayersViewModel(
    private val savedState: SavedStateHandle,
    private val readPrayers: (
        segment: PrayerSegment,
        search: String,
        isSessionUnlocked: Boolean,
        includesArchived: Boolean,
    ) -> List<PrayerListItem>,
    private val markAnswered: (id: Long, now: LocalDateTime) -> Unit,
    private val markActive: (id: Long, now: LocalDateTime) -> Unit,
    private val delete: (id: Long) -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> LocalDateTime = LocalDateTime::now,
) : ViewModel() {
    /** Apart from [state], because a text field drops typing when its text comes back through a flow. */
    var searchText by mutableStateOf(savedState.get<String>(SEARCH).orEmpty())
        private set

    private val mutableState = MutableStateFlow(
        PrayersUiState(
            segment = savedState[SEGMENT] ?: PrayerSegment.Active,
            deletingId = savedState[DELETING],
        ),
    )
    val state: StateFlow<PrayersUiState> = mutableState.asStateFlow()

    private data class Query(val segment: PrayerSegment, val search: String, val reload: Int = 0)

    private val query = MutableStateFlow(Query(mutableState.value.segment, searchText))

    init {
        viewModelScope.launch { query.collectLatest(::read) }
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

    /** Reads the list again, keeping the shown rows until the new ones arrive. */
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
        val rows = try {
            val items = withContext(dispatcher) {
                // Nothing unlocks a session yet, and no list here shows Archived Cards.
                readPrayers(query.segment, query.search, false, false)
            }
            PrayerRows.Loaded(items, query.segment, query.search)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            PrayerRows.Failed
        }
        mutableState.update { it.copy(rows = rows) }
        // The question goes with a prayer that the list no longer holds.
        if (rows is PrayerRows.Loaded && state.value.deletingId != null && state.value.deleting == null) {
            dismissDelete()
        }
    }

    private fun change(@StringRes result: Int, write: () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(dispatcher) { write() }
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
