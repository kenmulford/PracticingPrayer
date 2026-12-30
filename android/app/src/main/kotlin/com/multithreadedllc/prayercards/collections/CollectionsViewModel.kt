package com.multithreadedllc.prayercards.collections

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.cards.ListedCollection
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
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

/** What the last read of the collections and their cards gave. */
internal sealed interface CollectionsState {
    /** No read has returned yet. */
    data object Loading : CollectionsState

    data object Failed : CollectionsState

    /** [counts] is the number of cards in a collection by its ID, and lacks some that have none. */
    data class Loaded(
        val collections: List<ListedCollection>,
        val counts: Map<Long, Int> = emptyMap(),
        /** The session state of the read that gave the rows. */
        val isSessionUnlocked: Boolean = false,
    ) : CollectionsState
}

/** The Collections page of Settings. Both reads block, so they run on [ioDispatcher]. */
internal class CollectionsViewModel(
    private val readCollections: () -> List<CardBoxRecord>,
    private val readCards: (isSessionUnlocked: Boolean) -> CardList,
    private val session: ConfidentialSession,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow<CollectionsState>(CollectionsState.Loading)
    val state: StateFlow<CollectionsState> = mutableState.asStateFlow()

    private data class Request(val reload: Int, val isSessionUnlocked: Boolean)

    private val requests = MutableStateFlow(Request(reload = 0, session.isUnlocked.value))

    init {
        viewModelScope.launch { session.isUnlocked.collect(::sessionChanged) }
        viewModelScope.launch { requests.collectLatest { read(it.isSessionUnlocked) } }
    }

    /** Reads again, keeping the shown rows until the new ones arrive. */
    fun reload() {
        requests.update { it.copy(reload = it.reload + 1) }
    }

    // Here and not in the read, so that nothing read unlocked stays up while the locked read runs or after
    // it fails.
    private fun sessionChanged(isSessionUnlocked: Boolean) {
        val isExposed = (mutableState.value as? CollectionsState.Loaded)?.let { read -> session.isOutdated(read.isSessionUnlocked) } == true
        if (isExposed) mutableState.value = CollectionsState.Loading
        requests.update { it.copy(isSessionUnlocked = isSessionUnlocked) }
    }

    private suspend fun read(isSessionUnlocked: Boolean) {
        val next = try {
            withContext(ioDispatcher) { loaded(isSessionUnlocked) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            CollectionsState.Failed
        }
        // An unlocked read can return after the lock, before the newer read has replaced it.
        if (session.isOutdated(isSessionUnlocked)) return
        mutableState.value = next
    }

    private fun loaded(isSessionUnlocked: Boolean): CollectionsState.Loaded {
        val collections = CollectionProtection.listed(readCollections(), isSessionUnlocked)
        val sections = readCards(isSessionUnlocked).sections
        val counts = sections.associate { it.boxId to it.cards.size }
        return CollectionsState.Loaded(collections, counts, isSessionUnlocked)
    }
}
