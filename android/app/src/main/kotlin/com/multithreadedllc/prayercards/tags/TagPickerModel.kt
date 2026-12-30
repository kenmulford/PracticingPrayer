package com.multithreadedllc.prayercards.tags

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.composed
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.tags.TagError
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import com.multithreadedllc.prayercards.trimmed
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class TagLoadState { Loading, Loaded, Failed }

data class TagPickerState(
    val loadState: TagLoadState = TagLoadState.Loading,
    val tags: List<PrayerTagRecord> = emptyList(),
    val isCreating: Boolean = false,
    /** Which create failed, counted from the first, so that each failure is a message of its own. */
    val failedCreate: Int? = null,
    /** The tag a create made, until the picker has checked it. */
    val createdTag: PrayerTagRecord? = null,
) {
    fun visibleTags(searchText: String): List<PrayerTagRecord> {
        val typed = composed(searchText.trimmed())
        if (typed.isEmpty()) return if (searchText.isEmpty()) tags else emptyList()
        return tags.filter { composed(it.name).contains(typed, ignoreCase = true) }
    }

    /** The name the Create row offers, or null when there is no such row. */
    fun createCandidate(searchText: String): String? {
        val typed = searchText.trimmed()
        if (typed.isEmpty()) return null
        val order = TextOrder.caseInsensitive()
        return typed.takeIf { tags.none { order.compare(it.name, typed) == 0 } }
    }
}

/** The tags of the picker. [readTags] and [createTag] block, so they run on [dispatcher]. */
class TagPickerModel(
    private val readTags: () -> List<TagSummary>,
    private val createTag: (name: String, color: String, now: LocalDateTime) -> PrayerTagRecord,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow(TagPickerState())
    val state: StateFlow<TagPickerState> = mutableState.asStateFlow()

    private var isOpen = false
    private var reading: Job? = null
    private var creates = 0

    /**
     * Reads the tags when the picker opens. A recreated screen reports the opening it already had,
     * which keeps the error that shows.
     */
    fun onOpenChange(open: Boolean) {
        if (open == isOpen) return
        isOpen = open
        clearCreateError()
        if (open) load()
    }

    /** Also the "Retry" of a failed read. Tags already read stay listed while they are read again. */
    fun load() {
        reading?.cancel()
        mutableState.update {
            if (it.loadState == TagLoadState.Failed) it.copy(loadState = TagLoadState.Loading) else it
        }
        reading = viewModelScope.launch { read() }
    }

    /** Creates a tag named [name], unless a create is running. */
    fun create(name: String) {
        if (state.value.isCreating) return
        mutableState.update { it.copy(isCreating = true, failedCreate = null) }
        val attempt = ++creates
        viewModelScope.launch {
            try {
                val tag = withContext(dispatcher) {
                    createTag(name, UserColorStore.defaultPaletteHexValues[0], LocalDateTime.now())
                }
                val byName = TextOrder.localizedStandard()
                mutableState.update { current ->
                    val others = current.tags.filterNot { it.id == tag.id }
                    current.copy(
                        tags = (others + tag).sortedWith { a, b -> byName.compare(a.name, b.name) },
                        createdTag = tag,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // The name was taken after the list was read.
                if (error is TagError.DuplicateName) read()
                mutableState.update { it.copy(failedCreate = attempt) }
            } finally {
                mutableState.update { it.copy(isCreating = false) }
            }
        }
    }

    fun clearCreateError() {
        mutableState.update { it.copy(failedCreate = null) }
    }

    fun onCreatedTagChecked(id: Long) {
        mutableState.update { if (it.createdTag?.id == id) it.copy(createdTag = null) else it }
    }

    private suspend fun read() {
        try {
            val tags = withContext(dispatcher) { readTags() }.map { it.tag }.filterNot { it.isSystem == true }
            mutableState.update { it.copy(loadState = TagLoadState.Loaded, tags = tags) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            mutableState.update { it.copy(loadState = TagLoadState.Failed) }
        }
    }
}
