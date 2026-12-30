package com.multithreadedllc.prayercards.collections

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.cards.CollectionRootState
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.onEachLock
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionDeleteOption
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionError
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import com.multithreadedllc.prayercards.trimmed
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
private const val PROTECT_ALL_CARDS = "protectAllCards"
private const val PROTECTION_MODE = "protectionMode"
private const val OPENED_PROTECT_ALL_CARDS = "openedProtectAllCards"
private const val STORED_MODE = "storedMode"
private const val CREATED_ID = "createdId"
private const val STORED_NAME = "storedName"

/** The calls of [CollectionStore] that the editor and the delete flow make. Each one blocks. */
internal interface CollectionCalls {
    fun collections(): List<CardBoxRecord>

    /** Returns the id of the new collection. */
    fun create(name: String, now: LocalDateTime, isSessionUnlocked: Boolean): Long

    fun rename(id: Long, name: String, now: LocalDateTime, isSessionUnlocked: Boolean)

    fun setProtection(
        id: Long,
        protectAllCards: Boolean,
        mode: CardProtectionMode,
        now: LocalDateTime,
        ownerVerified: Boolean,
    )

    fun delete(id: Long, option: CollectionDeleteOption, ownerVerified: Boolean, isSessionUnlocked: Boolean)
}

/** [database] is asked for on each call, so that it is first read off the main thread. */
internal class StoreCollectionCalls(private val database: () -> PrayerDatabase) : CollectionCalls {
    private val store get() = CollectionStore(database())

    override fun collections() = store.collections()

    override fun create(name: String, now: LocalDateTime, isSessionUnlocked: Boolean) =
        store.create(name, now, isSessionUnlocked).id

    override fun rename(id: Long, name: String, now: LocalDateTime, isSessionUnlocked: Boolean) =
        store.rename(id, name, now, isSessionUnlocked)

    override fun setProtection(
        id: Long,
        protectAllCards: Boolean,
        mode: CardProtectionMode,
        now: LocalDateTime,
        ownerVerified: Boolean,
    ) = store.setProtection(id, protectAllCards, mode, now, ownerVerified)

    override fun delete(id: Long, option: CollectionDeleteOption, ownerVerified: Boolean, isSessionUnlocked: Boolean) =
        store.delete(id, option, ownerVerified, isSessionUnlocked)
}

/** The collection with [id], or null when it is gone or a system one, which is never edited or deleted. */
internal fun CollectionCalls.ownCollection(id: Long): CardBoxRecord? =
    collections().firstOrNull { it.id == id }?.takeUnless { it.isSystem }

/** Whether the name may be put on screen, which that of a Hidden collection may not while locked. */
internal fun CardBoxRecord.showsIn(session: ConfidentialSession): Boolean =
    CollectionProtection.rootState(this, session.isUnlocked.value) != CollectionRootState.Hidden

// One extended grapheme cluster, which is one character as a reader sees it.
private val character = Regex("\\X")

// Trimmed and counted as `CollectionStore` does, so that Save is on only for a name it takes.


private fun isAllowedName(name: String): Boolean {
    val trimmed = name.trimmed()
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
    val protectAllCards: Boolean = false,
    val protectionMode: CardProtectionMode = CardProtectionMode.LockedVisible,
    val openedProtectAllCards: Boolean = false,
    /** The mode the collection holds, which it keeps while the switch is off. */
    val storedMode: CardProtectionMode = CardProtectionMode.Unprotected,
    val isRead: Boolean = false,
    val hasReadFailed: Boolean = false,
    val isSaving: Boolean = false,
    val isClosed: Boolean = false,
    val error: CollectionEditorError? = null,
) {
    val isLoading: Boolean get() = !isRead && !hasReadFailed

    val isChanged: Boolean get() = openedName != null && (name != openedName || isProtectionChanged)

    private val isProtectionChanged: Boolean
        get() = protectAllCards != openedProtectAllCards ||
            protectAllCards && protectionMode != choiceFor(storedMode)

    val writesProtection: Boolean get() = if (isNew) protectAllCards else isProtectionChanged

    val lowersProtection: Boolean
        get() = ProtectionPolicy.isLowering(
            from = if (openedProtectAllCards) storedMode else CardProtectionMode.Unprotected,
            to = if (protectAllCards) protectionMode else CardProtectionMode.Unprotected,
        )

    val canSave: Boolean get() = isRead && !isSaving && !isClosed && isAllowedName(name)
}

private fun choiceFor(storedMode: CardProtectionMode): CardProtectionMode =
    if (storedMode == CardProtectionMode.Hidden) storedMode else CardProtectionMode.LockedVisible

// What the saved state holds wins, so that a restored editor does not load over its edits.
private fun <T : Any> SavedStateHandle.keep(key: String, read: T): T = get<T>(key) ?: read.also { set(key, it) }

/** The editor of one collection, or of a new one when [collectionId] is null. */
internal class CollectionEditorModel(
    private val collectionId: Long?,
    private val savedState: SavedStateHandle,
    private val calls: CollectionCalls,
    private val session: ConfidentialSession,
    private val hidesCollection: (id: Long) -> Boolean,
    private val ioDispatcher: CoroutineDispatcher,
    private val reconcileReminders: () -> Unit,
    private val announce: (messageId: Int) -> Unit,
) : ViewModel() {
    // An existing collection's saved values wait for the read, which decides whether its name may show.
    private val mutableState = MutableStateFlow(
        if (collectionId != null) {
            CollectionEditorState(isNew = false)
        } else {
            CollectionEditorState(
                isNew = true,
                name = savedState[TYPED_NAME] ?: "",
                openedName = "",
                protectAllCards = savedState[PROTECT_ALL_CARDS] ?: false,
                protectionMode = savedState[PROTECTION_MODE] ?: CardProtectionMode.LockedVisible,
                isRead = true,
            )
        },
    )
    val state: StateFlow<CollectionEditorState> = mutableState.asStateFlow()

    private var isReadStarted = false

    init {
        onEachLock(session) {
            val id = collectionId ?: return@onEachLock
            if (withContext(ioDispatcher) { hidesCollection(id) }) {
                mutableState.update { it.copy(isClosed = true) }
            }
        }
    }

    /** Reads the stored collection, once. */
    fun load() {
        val id = collectionId ?: return
        if (isReadStarted) return
        isReadStarted = true
        viewModelScope.launch {
            try {
                val stored = withContext(ioDispatcher) { calls.ownCollection(id) }
                if (stored == null || !stored.showsIn(session)) {
                    mutableState.update { it.copy(isClosed = true) }
                } else {
                    open(stored)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val failure = CollectionEditorError.Failure(error.localizedMessage)
                mutableState.update { it.copy(hasReadFailed = true, error = failure) }
            }
        }
    }

    private fun open(stored: CardBoxRecord) {
        val opened = savedState.keep(OPENED_NAME, stored.name)
        val typed = savedState.keep(TYPED_NAME, stored.name)
        val openedSwitch = savedState.keep(OPENED_PROTECT_ALL_CARDS, stored.protectAllCards)
        val switch = savedState.keep(PROTECT_ALL_CARDS, stored.protectAllCards)
        val storedMode = savedState.keep(STORED_MODE, stored.cardProtectionMode)
        val mode = savedState.keep(PROTECTION_MODE, choiceFor(stored.cardProtectionMode))
        mutableState.update {
            it.copy(
                name = typed,
                openedName = opened,
                protectAllCards = switch,
                protectionMode = mode,
                openedProtectAllCards = openedSwitch,
                storedMode = storedMode,
                isRead = true,
            )
        }
    }

    fun changeName(name: String) {
        savedState[TYPED_NAME] = name
        mutableState.update { it.copy(name = name) }
    }

    fun changeProtectAllCards(isOn: Boolean) {
        savedState[PROTECT_ALL_CARDS] = isOn
        mutableState.update { it.copy(protectAllCards = isOn) }
    }

    fun changeProtectionMode(mode: CardProtectionMode) {
        savedState[PROTECTION_MODE] = mode
        mutableState.update { it.copy(protectionMode = mode) }
    }

    fun save() {
        val current = mutableState.value
        if (!current.canSave) return
        mutableState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            // Outside the part that cannot be cancelled, so that an editor that closes during the check
            // writes nothing.
            val isVerified = current.lowersProtection
            if (isVerified && !session.verifyOwner(R.string.change_collection_protection)) {
                mutableState.update { it.copy(isSaving = false) }
                return@launch
            }
            // A lock can close the editor during the check, after which nothing is written.
            if (mutableState.value.isClosed) return@launch
            // A save that has started finishes when the editor closes while it runs.
            withContext(NonCancellable) {
                try {
                    write(current, ownerVerified = isVerified)
                    reconcileReminders()
                    announce(R.string.collection_saved)
                    // `isSaving` stays on, so that nothing is written again before the editor goes.
                    mutableState.update { it.copy(isClosed = true) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: CollectionError.DuplicateName) {
                    fail(CollectionEditorError.DuplicateName(current.name.trimmed()))
                } catch (error: Exception) {
                    fail(CollectionEditorError.Failure(error.localizedMessage))
                }
            }
        }
    }

    fun dismissError() {
        mutableState.update { it.copy(error = null) }
    }

    // Only the store's calls leave the main thread, which is where the saved state takes its writes.
    private suspend fun write(edited: CollectionEditorState, ownerVerified: Boolean) {
        val now = LocalDateTime.now()
        // Read here and not on open, because the session can lock during the owner check.
        val isUnlocked = session.isUnlocked.value
        // A new collection is kept when its protection fails to write, so the next save makes no second one.
        var id = collectionId ?: savedState.get<Long>(CREATED_ID)
        if (id == null) {
            id = withContext(ioDispatcher) { calls.create(edited.name, now, isUnlocked) }
            savedState[CREATED_ID] = id
            savedState[STORED_NAME] = edited.name
        } else if (edited.name != (savedState[STORED_NAME] ?: edited.openedName)) {
            withContext(ioDispatcher) { calls.rename(id, edited.name, now, isUnlocked) }
            savedState[STORED_NAME] = edited.name
        }
        if (edited.writesProtection) {
            val mode = if (edited.protectAllCards) edited.protectionMode else edited.storedMode
            withContext(ioDispatcher) { calls.setProtection(id, edited.protectAllCards, mode, now, ownerVerified) }
        }
    }

    private fun fail(error: CollectionEditorError) {
        mutableState.update { it.copy(isSaving = false, error = error) }
    }
}
