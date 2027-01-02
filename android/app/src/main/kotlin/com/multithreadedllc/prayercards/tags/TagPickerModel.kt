package com.multithreadedllc.prayercards.tags

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.data.TextSearch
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

/** A tag the picker has still to check. [isNew] when a create made it. */
data class TagToCheck(val tag: PrayerTagRecord, val isNew: Boolean, val isFromCreateRow: Boolean = false)

/** The names a comma has ended in [text], in the order written, without the blank ones. */
internal fun commaEndedNames(text: String): List<String> =
    text.split(',').dropLast(1).map { it.trimmed() }.filter { it.isNotEmpty() }

/** True when the change from [old] to [new] types or pastes a comma. */
internal fun addsComma(old: String, new: String): Boolean {
    val start = old.commonPrefixWith(new).length
    val kept = new.substring(start).commonSuffixWith(old.substring(start)).length
    return ',' in new.substring(start, new.length - kept)
}

data class TagPickerState(
    val loadState: TagLoadState = TagLoadState.Loading,
    val tags: List<PrayerTagRecord> = emptyList(),
    val isCreating: Boolean = false,
    /** Which create failed, counted from the first, so that each failure is a message of its own. */
    val failedCreate: Int? = null,
    /** In the order their names came, until the picker has checked them. */
    val tagsToCheck: List<TagToCheck> = emptyList(),
    /** Names that could not be added, until the picker has put them back in its field or, closed, named them. */
    val returnedNames: List<String> = emptyList(),
) {
    fun visibleTags(searchText: String): List<PrayerTagRecord> {
        val typed = searchText.trimmed()
        if (typed.isEmpty()) return if (searchText.isEmpty()) tags else emptyList()
        return tags.filter { TextSearch.contains(it.name, typed) }
    }

    /** The name the Create row offers, or null when there is no such row. */
    fun createCandidate(searchText: String): String? {
        val names = if (',' in searchText) commaEndedNames(searchText) else listOf(searchText.trimmed())
        return names.firstOrNull { it.isNotEmpty() && tagNamed(it) == null }
    }

    /**
     * The listed tag with [name] as [TextSearch] compares them. One that differs only in case and composition
     * comes before one that also differs in "ss" and "ß".
     */
    fun tagNamed(name: String): PrayerTagRecord? {
        val order = TextOrder.caseInsensitive()
        val named = tags.filter { TextSearch.areEqual(it.name, name) }
        return named.firstOrNull { order.compare(it.name, name) == 0 } ?: named.firstOrNull()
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
    private var creating: Job? = null
    private var naming: Job? = null
    private val pendingNames = ArrayDeque<String>()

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
        creating = viewModelScope.launch {
            try {
                val tag = store(name)
                mutableState.update { it.adding(tag).checking(TagToCheck(tag, isNew = true, isFromCreateRow = true)) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // The name was taken after the list was read.
                if (error is TagError.DuplicateName) read()
                // A closed picker shows no error, so the name is returned for a message to say.
                mutableState.update {
                    val returned = if (isOpen) it.returnedNames else it.returnedNames + name
                    it.copy(failedCreate = attempt, returnedNames = returned)
                }
            } finally {
                // Names queued meanwhile keep the Create row dimmed.
                if (pendingNames.isEmpty()) mutableState.update { it.copy(isCreating = false) }
            }
        }
    }

    /** Queues [names], which a comma ended, to be checked or created one at a time in this order. */
    fun addNames(names: List<String>) {
        val typed = names.map { it.trimmed() }.filter { it.isNotEmpty() }
        if (typed.isEmpty()) return
        pendingNames.addAll(typed)
        mutableState.update { it.copy(isCreating = true, failedCreate = null) }
        if (naming?.isActive == true) return
        val earlier = creating
        naming = viewModelScope.launch { handleNames(earlier) }
    }

    fun clearCreateError() {
        mutableState.update { it.copy(failedCreate = null) }
    }

    /** Drops the first [count] of [TagPickerState.tagsToCheck]. */
    fun onTagsChecked(count: Int) {
        mutableState.update { it.copy(tagsToCheck = it.tagsToCheck.drop(count)) }
    }

    /** Drops the first [count] of [TagPickerState.returnedNames]. */
    fun onNamesReturned(count: Int) {
        mutableState.update { it.copy(returnedNames = it.returnedNames.drop(count)) }
    }

    private suspend fun handleNames(earlierCreate: Job?) {
        try {
            earlierCreate?.join()
            while (pendingNames.isNotEmpty()) {
                // A newer read cancels the one waited for, so the newest is waited for too.
                while (reading?.isActive == true) reading?.join()
                if (state.value.loadState != TagLoadState.Loaded || !checkOrCreate(pendingNames.first())) {
                    returnPendingNames()
                } else {
                    pendingNames.removeFirst()
                }
            }
        } finally {
            mutableState.update { it.copy(isCreating = false) }
        }
    }

    /** False when no tag named [name] is listed and none could be created. */
    private suspend fun checkOrCreate(name: String): Boolean {
        state.value.tagNamed(name)?.let { listed ->
            mutableState.update { it.checking(TagToCheck(listed, isNew = false)) }
            return true
        }
        val attempt = ++creates
        try {
            val tag = store(name)
            mutableState.update { it.adding(tag).checking(TagToCheck(tag, isNew = true)) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error is TagError.DuplicateName) {
                read()
                if (state.value.tagNamed(name) != null) return checkOrCreate(name)
            }
            mutableState.update { it.copy(failedCreate = attempt) }
            return false
        }
        return true
    }

    private fun returnPendingNames() {
        val names = pendingNames.toList()
        pendingNames.clear()
        mutableState.update { it.copy(returnedNames = it.returnedNames + names) }
    }

    private suspend fun store(name: String): PrayerTagRecord = withContext(dispatcher) {
        createTag(name, UserColorStore.defaultPaletteHexValues[0], LocalDateTime.now())
    }

    private fun TagPickerState.adding(tag: PrayerTagRecord): TagPickerState {
        val byName = TextOrder.localizedStandard()
        val others = tags.filterNot { it.id == tag.id }
        return copy(tags = (others + tag).sortedWith { a, b -> byName.compare(a.name, b.name) })
    }

    private fun TagPickerState.checking(due: TagToCheck) = copy(tagsToCheck = tagsToCheck + due)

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
