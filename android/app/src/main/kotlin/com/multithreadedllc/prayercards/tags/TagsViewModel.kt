package com.multithreadedllc.prayercards.tags

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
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

    data class Loaded(val tags: List<TagSummary>) : TagRows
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
    private val readTags: (isSessionUnlocked: Boolean) -> List<TagSummary>,
    private val delete: (id: Long) -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow(TagsUiState(deletingId = savedState[DELETING]))
    val state: StateFlow<TagsUiState> = mutableState.asStateFlow()

    private val reloads = MutableStateFlow(0)

    init {
        viewModelScope.launch { reloads.collectLatest { read() } }
    }

    /** Reads the tags again, keeping the shown rows until the new ones arrive. */
    fun reload() {
        reloads.update { it + 1 }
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

    private suspend fun read() {
        val rows = try {
            // Nothing unlocks a session yet.
            TagRows.Loaded(withContext(dispatcher) { readTags(false) })
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            TagRows.Failed
        }
        mutableState.update { it.copy(rows = rows) }
        // The question goes with a tag that the list no longer holds.
        if (rows is TagRows.Loaded && state.value.deletingId != null && state.value.deleting == null) {
            dismissDelete()
        }
    }
}
