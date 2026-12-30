package com.multithreadedllc.prayercards.collections

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.cards.ListedCollection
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
    ) : CollectionsState
}

/** The Collections page of Settings. Both reads block, so they run on [ioDispatcher]. */
internal class CollectionsViewModel(
    private val readCollections: () -> List<CardBoxRecord>,
    private val readCards: (isSessionUnlocked: Boolean) -> CardList,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow<CollectionsState>(CollectionsState.Loading)
    val state: StateFlow<CollectionsState> = mutableState.asStateFlow()

    private val reloads = MutableStateFlow(0)

    init {
        viewModelScope.launch { reloads.collectLatest { read() } }
    }

    /** Reads again, keeping the shown rows until the new ones arrive. */
    fun reload() {
        reloads.update { it + 1 }
    }

    private suspend fun read() {
        mutableState.value = try {
            withContext(ioDispatcher) { loaded() }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            CollectionsState.Failed
        }
    }

    private fun loaded(): CollectionsState.Loaded {
        // Nothing unlocks a session yet.
        val isSessionUnlocked = false
        val collections = CollectionProtection.listed(readCollections(), isSessionUnlocked)
        val sections = readCards(isSessionUnlocked).sections
        return CollectionsState.Loaded(collections, sections.associate { it.boxId to it.cards.size })
    }
}
