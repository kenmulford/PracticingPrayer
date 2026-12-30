package com.multithreadedllc.prayercards.cards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The collection ID of the cards that are in no collection. */
internal const val LOOSE_CARDS_ID = 0L

/** What the page of one collection shows. */
internal data class CollectionCardsState(
    val isLooseCards: Boolean = false,
    /** The stored name, empty until read, and never a protected collection's. */
    val name: String = "",
    /** A collection the person made, which can be edited and deleted. */
    val isUserCollection: Boolean = false,
    /** Null until the first read returns. */
    val cards: List<CardListItem>? = null,
    val hasFailed: Boolean = false,
    /** The collection no longer exists or is protected, so the page has nothing left to show. */
    val isGone: Boolean = false,
) {
    /** There is a card to select: none while the first read runs, after a failed one or with every card masked. */
    val canSelect: Boolean get() = !hasFailed && cards.orEmpty().any { !it.isMasked }
}

/** The cards of the collection [collectionId]. Both reads block and run on [ioDispatcher]. */
internal class CollectionCardsViewModel(
    private val collectionId: Long,
    private val readCards: (isSessionUnlocked: Boolean) -> CardList,
    private val readCollections: () -> List<CardBoxRecord>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val initial = CollectionCardsState(isLooseCards = collectionId == LOOSE_CARDS_ID)
    private val mutableState = MutableStateFlow(initial)
    val state: StateFlow<CollectionCardsState> = mutableState.asStateFlow()

    private val requests = MutableStateFlow(0)

    init {
        viewModelScope.launch { requests.filter { it > 0 }.collectLatest { read() } }
    }

    /** Reads again, and drops the result of a read that is still running. */
    fun reload() {
        requests.update { it + 1 }
    }

    private suspend fun read() {
        try {
            mutableState.value = withContext(ioDispatcher) { load() }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            mutableState.update { it.copy(hasFailed = true) }
        }
    }

    private fun load(): CollectionCardsState {
        val list = readCards(false)
        val cards = list.sections.firstOrNull { it.boxId == collectionId }?.cards.orEmpty()
        if (collectionId == LOOSE_CARDS_ID) return initial.copy(cards = cards)

        // An empty System collection has no section, so the stored collection is read by itself.
        val box = readCollections().firstOrNull { it.id == collectionId }
        if (box == null || ProtectionPolicy.collectionMode(box) != CardProtectionMode.Unprotected) {
            return initial.copy(isGone = true)
        }
        return initial.copy(
            name = box.name,
            isUserCollection = !box.isSystem && box.systemKey != "archived",
            cards = cards,
        )
    }
}
