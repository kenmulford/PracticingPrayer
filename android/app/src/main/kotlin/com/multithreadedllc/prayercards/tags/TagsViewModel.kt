package com.multithreadedllc.prayercards.tags

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DELETING = "deleting"

/** What the last read of the tags gave. */
internal sealed interface TagRows {
    /** No read has returned yet. */
    data object Loading : TagRows

    data object Failed : TagRows

    data class Loaded(val tags: List<TagSummary>, val isSessionUnlocked: Boolean = false) : TagRows
}

internal data class TagsUiState(
    val rows: TagRows = TagRows.Loading,
    /** The tag that awaits an answer to the delete question. */
    val deletingId: Long? = null,
    /** The result of a delete, until the screen has shown it. */
    @param:StringRes val result: Int? = null,
    val failure: ChangeFailure? = null,
) {
    val deleting: TagSummary?
        get() = (rows as? TagRows.Loaded)?.tags?.firstOrNull { it.tag.id == deletingId }
}

/** The Tags list. The calls into the store block, so each runs on [dispatcher]. */
internal class TagsViewModel(
    private val savedState: SavedStateHandle,
    private val session: ConfidentialSession,
    private val readTags: (isSessionUnlocked: Boolean) -> List<TagSummary>,
    private val delete: (id: Long) -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow(TagsUiState(deletingId = savedState[DELETING]))
    val state: StateFlow<TagsUiState> = mutableState.asStateFlow()

    private data class Query(val isSessionUnlocked: Boolean, val reload: Int = 0)

    // One flow for every input, so that a newer read cancels an older one before it can land.
    private val query = MutableStateFlow(Query(session.isUnlocked.value))

    init {
        viewModelScope.launch { session.isUnlocked.collect(::sessionChanged) }
        viewModelScope.launch { query.collectLatest { read(it.isSessionUnlocked) } }
    }

    // A lock drops the counts here and not in the read, so that none read unlocked stays up while the
    // locked read runs or after it fails.
    private fun sessionChanged(isSessionUnlocked: Boolean) {
        mutableState.update {
            val isExposed = (it.rows as? TagRows.Loaded)?.let { read -> session.isOutdated(read.isSessionUnlocked) } == true
            if (isExposed) it.copy(rows = TagRows.Loading) else it
        }
        query.update { it.copy(isSessionUnlocked = isSessionUnlocked) }
    }

    /** Reads the tags again, keeping the shown rows until the new ones arrive. A lock drops them. */
    fun reload() {
        query.update { it.copy(reload = it.reload + 1) }
    }

    fun requestDelete(id: Long) = setDeleting(id)

    fun dismissDelete() = setDeleting(null)

    fun confirmDelete() {
        val id = state.value.deletingId ?: return
        dismissDelete()
        viewModelScope.launch {
            try {
                withContext(dispatcher) { delete(id) }
                mutableState.update { it.copy(result = R.string.tag_deleted) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update { it.copy(failure = ChangeFailure(error.localizedMessage)) }
            }
            reload()
        }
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

    private suspend fun read(isSessionUnlocked: Boolean) {
        val rows = try {
            TagRows.Loaded(withContext(dispatcher) { readTags(isSessionUnlocked) }, isSessionUnlocked)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            TagRows.Failed
        }
        // A lock can come between the end of the read and the cancel that it brings.
        if (session.isOutdated(isSessionUnlocked)) return
        mutableState.update { it.copy(rows = rows) }
        // The question goes with a tag that the list no longer holds.
        if (rows is TagRows.Loaded && state.value.deletingId != null && state.value.deleting == null) {
            dismissDelete()
        }
    }
}
