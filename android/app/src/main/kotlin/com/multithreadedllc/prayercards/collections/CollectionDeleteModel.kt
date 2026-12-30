package com.multithreadedllc.prayercards.collections

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionDeleteOption
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionError
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where one delete of the collection [id] stands. */
internal sealed interface CollectionDeleteState {
    val id: Long?

    data object Idle : CollectionDeleteState {
        override val id: Long? = null
    }

    data class Reading(override val id: Long) : CollectionDeleteState

    data class Asking(override val id: Long, val name: String) : CollectionDeleteState

    data class Deleting(override val id: Long) : CollectionDeleteState

    /** A failed read or delete. [message] is the error's own, when it has one. */
    data class Failed(
        override val id: Long,
        val message: String?,
        val hasProtectedCards: Boolean = false,
    ) : CollectionDeleteState

    /** The flow is over, and [isDeleted] says whether the collection went. */
    data class Ended(override val id: Long, val isDeleted: Boolean) : CollectionDeleteState
}

internal class CollectionDeleteModel(
    private val calls: CollectionCalls,
    private val ioDispatcher: CoroutineDispatcher,
    private val reconcileReminders: () -> Unit,
    private val announce: (messageId: Int) -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow<CollectionDeleteState>(CollectionDeleteState.Idle)
    val state: StateFlow<CollectionDeleteState> = mutableState.asStateFlow()

    /** Reads the collection to ask about. A flow that is already under way for [id] goes on. */
    fun start(id: Long) {
        if (mutableState.value.id == id) return
        val reading = CollectionDeleteState.Reading(id)
        mutableState.value = reading
        viewModelScope.launch {
            val next = try {
                val stored = withContext(ioDispatcher) { calls.editableCollection(id) }
                if (stored == null) {
                    CollectionDeleteState.Ended(id, isDeleted = false)
                } else {
                    CollectionDeleteState.Asking(id, stored.name)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                CollectionDeleteState.Failed(id, error.localizedMessage)
            }
            mutableState.compareAndSet(reading, next)
        }
    }

    fun delete(option: CollectionDeleteOption) {
        val asking = mutableState.value as? CollectionDeleteState.Asking ?: return
        mutableState.value = CollectionDeleteState.Deleting(asking.id)
        viewModelScope.launch {
            // A delete that has started finishes when the screen closes while it runs.
            withContext(NonCancellable) { mutableState.value = deleted(asking.id, option) }
        }
    }

    /** Ends the flow from its question or its error, with nothing written. */
    fun end() {
        val current = mutableState.value
        if (current is CollectionDeleteState.Asking || current is CollectionDeleteState.Failed) {
            mutableState.value = CollectionDeleteState.Ended(checkNotNull(current.id), isDeleted = false)
        }
    }

    /** Makes way for the next flow, once the caller has heard how this one ended. */
    fun reset() {
        mutableState.value = CollectionDeleteState.Idle
    }

    private suspend fun deleted(id: Long, option: CollectionDeleteOption): CollectionDeleteState = try {
        withContext(ioDispatcher) { calls.delete(id, option, ownerVerified = false, isSessionUnlocked = false) }
        reconcileReminders()
        announce(R.string.collection_deleted)
        CollectionDeleteState.Ended(id, isDeleted = true)
    } catch (error: CancellationException) {
        throw error
    } catch (error: ProtectionError.OwnerVerificationRequired) {
        val hasProtectedCards = option == CollectionDeleteOption.DeleteAll
        CollectionDeleteState.Failed(id, error.localizedMessage, hasProtectedCards)
    } catch (error: Exception) {
        CollectionDeleteState.Failed(id, error.localizedMessage)
    }
}
