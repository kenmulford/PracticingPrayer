package com.multithreadedllc.prayercards.collections

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionDeleteOption
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionError
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TYPED_NAME = "typedName"
private const val OPENED_NAME = "openedName"

/** The calls of [CollectionStore] that the editor and the delete flow make. Each one blocks. */
internal interface CollectionCalls {
    fun collections(): List<CardBoxRecord>

    fun create(name: String, now: LocalDateTime, isSessionUnlocked: Boolean)

    fun rename(id: Long, name: String, now: LocalDateTime, isSessionUnlocked: Boolean)

    fun delete(id: Long, option: CollectionDeleteOption, ownerVerified: Boolean, isSessionUnlocked: Boolean)
}

/** [database] is asked for on each call, so that it is first read off the main thread. */
internal class StoreCollectionCalls(private val database: () -> PrayerDatabase) : CollectionCalls {
    private val store get() = CollectionStore(database())

    override fun collections() = store.collections()

    override fun create(name: String, now: LocalDateTime, isSessionUnlocked: Boolean) {
        store.create(name, now, isSessionUnlocked)
    }

    override fun rename(id: Long, name: String, now: LocalDateTime, isSessionUnlocked: Boolean) =
        store.rename(id, name, now, isSessionUnlocked)

    override fun delete(id: Long, option: CollectionDeleteOption, ownerVerified: Boolean, isSessionUnlocked: Boolean) =
        store.delete(id, option, ownerVerified, isSessionUnlocked)
}

/**
 * The collection with [id], or null when it is gone, a system one or protected, none of which is edited
 * or deleted. The list holds Hidden and Locked collections, so no name leaves here for one of those.
 */
internal fun CollectionCalls.editableCollection(id: Long): CardBoxRecord? =
    collections().firstOrNull { it.id == id }
        ?.takeUnless { it.isSystem || ProtectionPolicy.collectionMode(it) != CardProtectionMode.Unprotected }

// One extended grapheme cluster, which is one character as a reader sees it.
private val character = Regex("\\X")

// Trimmed and counted as `CollectionStore` does, so that Save is on only for a name it takes.
private fun trimmedName(name: String) = name.trim { it.isUnicodeWhitespace() }

private fun isAllowedName(name: String): Boolean {
    val trimmed = trimmedName(name)
    return trimmed.isNotEmpty() && character.findAll(trimmed).count() <= CollectionStore.maxNameLength
}

internal sealed interface CollectionEditorError {
    data class DuplicateName(val name: String) : CollectionEditorError

    /** A failed read or save. [message] is the error's own, when it has one. */
    data class Failure(val message: String?) : CollectionEditorError
}

internal data class CollectionEditorState(
    val isNew: Boolean,
    val name: String = "",
    /** The stored name when the editor opened, and null until it is read. */
    val openedName: String? = null,
    val isRead: Boolean = false,
    val hasReadFailed: Boolean = false,
    val isSaving: Boolean = false,
    val isClosed: Boolean = false,
    val error: CollectionEditorError? = null,
) {
    val isLoading: Boolean get() = !isRead && !hasReadFailed

    val isChanged: Boolean get() = openedName != null && name != openedName

    val canSave: Boolean get() = isRead && !isSaving && isAllowedName(name)
}

/** The editor of one collection, or of a new one when [collectionId] is null. */
internal class CollectionEditorModel(
    private val collectionId: Long?,
    private val savedState: SavedStateHandle,
    private val calls: CollectionCalls,
    private val ioDispatcher: CoroutineDispatcher,
    private val announce: (messageId: Int) -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        CollectionEditorState(
            isNew = collectionId == null,
            name = savedState[TYPED_NAME] ?: "",
            openedName = if (collectionId == null) "" else savedState[OPENED_NAME],
            isRead = collectionId == null,
        ),
    )
    val state: StateFlow<CollectionEditorState> = mutableState.asStateFlow()

    private var isReadStarted = false

    /** Reads the stored collection, once. */
    fun load() {
        val id = collectionId ?: return
        if (isReadStarted) return
        isReadStarted = true
        viewModelScope.launch {
            try {
                val stored = withContext(ioDispatcher) { calls.editableCollection(id) }
                if (stored == null) mutableState.update { it.copy(isClosed = true) } else open(stored.name)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val failure = CollectionEditorError.Failure(error.localizedMessage)
                mutableState.update { it.copy(hasReadFailed = true, error = failure) }
            }
        }
    }

    // What the saved state holds wins, so that a restored editor does not load over its edits.
    private fun open(storedName: String) {
        val opened = savedState[OPENED_NAME] ?: storedName
        val typed = savedState[TYPED_NAME] ?: storedName
        savedState[OPENED_NAME] = opened
        savedState[TYPED_NAME] = typed
        mutableState.update { it.copy(name = typed, openedName = opened, isRead = true) }
    }

    fun changeName(name: String) {
        savedState[TYPED_NAME] = name
        mutableState.update { it.copy(name = name) }
    }

    fun save() {
        val current = mutableState.value
        if (!current.canSave) return
        mutableState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            // A save that has started finishes when the editor closes while it runs.
            withContext(NonCancellable) {
                try {
                    withContext(ioDispatcher) { write(current) }
                    announce(R.string.collection_saved)
                    // `isSaving` stays on, so that nothing is written again before the editor goes.
                    mutableState.update { it.copy(isClosed = true) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: CollectionError.DuplicateName) {
                    fail(CollectionEditorError.DuplicateName(trimmedName(current.name)))
                } catch (error: Exception) {
                    fail(CollectionEditorError.Failure(error.localizedMessage))
                }
            }
        }
    }

    fun dismissError() {
        mutableState.update { it.copy(error = null) }
    }

    private fun write(edited: CollectionEditorState) {
        val now = LocalDateTime.now()
        if (collectionId == null) {
            calls.create(edited.name, now, isSessionUnlocked = false)
        } else if (edited.name != edited.openedName) {
            calls.rename(collectionId, edited.name, now, isSessionUnlocked = false)
        }
    }

    private fun fail(error: CollectionEditorError) {
        mutableState.update { it.copy(isSaving = false, error = error) }
    }
}
