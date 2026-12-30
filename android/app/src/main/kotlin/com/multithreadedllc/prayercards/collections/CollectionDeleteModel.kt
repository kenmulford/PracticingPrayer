package com.multithreadedllc.prayercards.collections

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionDeleteOption
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionError
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where one delete of the collection [id] stands. */
internal sealed interface CollectionDeleteState {
    val id: Long?

    data object Idle : CollectionDeleteState {
        override val id: Long? = null
    }

    data class Reading(override val id: Long) : CollectionDeleteState

    data class Asking(override val id: Long, val name: String, val isProtected: Boolean = false) :
        CollectionDeleteState

    data class Deleting(override val id: Long) : CollectionDeleteState

    /** A failed read or delete. [message] is the error's own, when it has one. */
    data class Failed(override val id: Long, val message: String?) : CollectionDeleteState

    /** The flow is over, and [isDeleted] says whether the collection went. */
    data class Ended(override val id: Long, val isDeleted: Boolean) : CollectionDeleteState
}

internal class CollectionDeleteModel(
    private val calls: CollectionCalls,
    private val session: ConfidentialSession,
    private val ioDispatcher: CoroutineDispatcher,
    private val reconcileReminders: () -> Unit,
    private val announce: (messageId: Int) -> Unit,
) : ViewModel() {
    private val mutableState = MutableStateFlow<CollectionDeleteState>(CollectionDeleteState.Idle)
    val state: StateFlow<CollectionDeleteState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch { session.relockCount.drop(1).collect { closeIfHidden() } }
    }

    /** Reads the collection to ask about. A flow that is already under way for [id] goes on. */
    fun start(id: Long) {
        if (mutableState.value.id == id) return
        val reading = CollectionDeleteState.Reading(id)
        mutableState.value = reading
        viewModelScope.launch {
            val next = try {
                val stored = withContext(ioDispatcher) { calls.ownCollection(id) }
                if (stored == null || !stored.showsIn(session)) {
                    CollectionDeleteState.Ended(id, isDeleted = false)
                } else {
                    val isProtected = ProtectionPolicy.collectionMode(stored) != CardProtectionMode.Unprotected
                    CollectionDeleteState.Asking(id, stored.name, isProtected)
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
        viewModelScope.launch { mutableState.value = deleted(asking, option) }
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

    // The collection may have turned Hidden since its name was read for the question, so it is read again.
    private suspend fun closeIfHidden() {
        val asking = mutableState.value as? CollectionDeleteState.Asking ?: return
        val isShown = try {
            withContext(ioDispatcher) { calls.ownCollection(asking.id) }?.showsIn(session) == true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            false
        }
        if (!isShown) {
            mutableState.compareAndSet(asking, CollectionDeleteState.Ended(asking.id, isDeleted = false))
        }
    }

    private suspend fun deleted(
        asking: CollectionDeleteState.Asking,
        option: CollectionDeleteOption,
    ): CollectionDeleteState = try {
        val isDeleted = if (asking.isProtected) {
            writeOnceVerified(asking.id, option, R.string.delete_protected_collection)
        } else {
            try {
                write(asking.id, option, ownerVerified = false)
                true
            } catch (_: ProtectionError.OwnerVerificationRequired) {
                // The store refuses an unprotected collection only for a protected card it would delete.
                writeOnceVerified(asking.id, option, R.string.delete_protected_cards)
            }
        }
        CollectionDeleteState.Ended(asking.id, isDeleted)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        CollectionDeleteState.Failed(asking.id, error.localizedMessage)
    }

    // The check is not part of the write, so that a screen that closes while it waits deletes nothing.
    private suspend fun writeOnceVerified(id: Long, option: CollectionDeleteOption, reason: Int): Boolean {
        if (!session.verifyOwner(reason)) return false
        write(id, option, ownerVerified = true)
        return true
    }

    // A delete that has started finishes when the screen closes while it runs.
    private suspend fun write(id: Long, option: CollectionDeleteOption, ownerVerified: Boolean) =
        withContext(NonCancellable) {
            val isUnlocked = session.isUnlocked.value
            withContext(ioDispatcher) { calls.delete(id, option, ownerVerified, isUnlocked) }
            reconcileReminders()
            announce(R.string.collection_deleted)
        }
}
