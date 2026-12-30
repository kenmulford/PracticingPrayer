package com.multithreadedllc.prayercards.cards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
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
    /** The collection no longer exists or is protected while locked, so the page has nothing left to show. */
    val isGone: Boolean = false,
    /** What "Pray" takes: null before a read, after a failed one and with nothing to pray. */
    val prayScope: PrayerTimeScope? = null,
    /** Which of [cards] are Hidden, which only an unlocked read lists. */
    val hiddenIds: Set<Long> = emptySet(),
    /** Whether this was read unlocked, so that a lock drops it. */
    val isSessionUnlocked: Boolean = false,
    /** A lock took the cards away and the locked read has not returned. */
    val isDroppedByLock: Boolean = false,
) {
    /** There is a card to select: none while the first read runs, after a failed one or with every card masked. */
    val canSelect: Boolean get() = !hasFailed && cards.orEmpty().any { !it.isMasked }
}

/** The cards of the collection [collectionId]. Both reads block and run on [ioDispatcher]. */
internal class CollectionCardsViewModel(
    private val collectionId: Long,
    private val readCards: (isSessionUnlocked: Boolean) -> CardList,
    private val readCollections: () -> List<CardBoxRecord>,
    private val session: ConfidentialSession,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val initial = CollectionCardsState(isLooseCards = collectionId == LOOSE_CARDS_ID)
    private val mutableState = MutableStateFlow(initial)
    val state: StateFlow<CollectionCardsState> = mutableState.asStateFlow()

    private data class Request(val reload: Int, val isSessionUnlocked: Boolean)

    private val requests = MutableStateFlow(Request(0, session.isUnlocked.value))

    /** A tapped masked card, which opens once the person unlocks. */
    val protectedOpen = ProtectedOpen(session, viewModelScope)

    init {
        viewModelScope.launch { session.isUnlocked.collect(::sessionChanged) }
        viewModelScope.launch {
            requests.filter { it.reload > 0 }.collectLatest { read(it.isSessionUnlocked) }
        }
    }

    // A lock drops the cards here and not in the read, so that nothing read unlocked stays up while the
    // locked read runs or after it fails.
    private fun sessionChanged(isSessionUnlocked: Boolean) {
        if (!isSessionUnlocked && state.value.isSessionUnlocked) {
            mutableState.value = initial.copy(isDroppedByLock = true)
        }
        requests.update { it.copy(isSessionUnlocked = isSessionUnlocked) }
    }

    /** Reads again, and drops the result of a read that is still running. */
    fun reload() {
        requests.update { it.copy(reload = it.reload + 1) }
    }

    private suspend fun read(isSessionUnlocked: Boolean) {
        try {
            val read = withContext(ioDispatcher) { load(isSessionUnlocked) }
            // A lock can come between the end of the read and the cancel that it brings.
            if (isSessionUnlocked && !session.isUnlocked.value) return
            mutableState.value = read
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            mutableState.update { it.copy(hasFailed = true, prayScope = null) }
        }
    }

    private fun load(isSessionUnlocked: Boolean): CollectionCardsState {
        val list = readCards(isSessionUnlocked)
        val cards = list.sections.firstOrNull { it.boxId == collectionId }?.cards.orEmpty()
        val read = initial.copy(cards = cards, isSessionUnlocked = isSessionUnlocked)
        if (collectionId == LOOSE_CARDS_ID) {
            return read.copy(prayScope = listedScope(cards), hiddenIds = hiddenIds(cards, box = null))
        }

        // An empty System collection has no section, so the stored collection is read by itself.
        val box = readCollections().firstOrNull { it.id == collectionId }
        if (box == null || CollectionProtection.rootState(box, isSessionUnlocked) != CollectionRootState.Normal) {
            return initial.copy(isGone = true)
        }
        val isUserCollection = !box.isSystem && box.systemKey != "archived"
        return read.copy(
            name = box.name,
            isUserCollection = isUserCollection,
            prayScope = if (isUserCollection) ownScope(cards) else listedScope(cards),
            hiddenIds = hiddenIds(cards, box),
        )
    }

    private fun hiddenIds(cards: List<CardListItem>, box: CardBoxRecord?): Set<Long> = cards
        .filter { ProtectionPolicy.effectiveMode(it.card, box) == CardProtectionMode.Hidden }
        .mapTo(mutableSetOf()) { it.card.id }

    /** The collection as a whole, whose session leaves out its system cards. */
    private fun ownScope(cards: List<CardListItem>): PrayerTimeScope? =
        PrayerTimeScope.Collection(collectionId)
            .takeIf { hasActivePrayer(cards.filter { it.card.isSystem != true }) }

    /** Every listed card, system cards included. The launcher leaves out what a masked one holds. */
    private fun listedScope(cards: List<CardListItem>): PrayerTimeScope? =
        PrayerTimeScope.Cards(cards.mapTo(mutableSetOf()) { it.card.id }).takeIf { hasActivePrayer(cards) }

    private fun hasActivePrayer(cards: List<CardListItem>): Boolean =
        cards.any { !it.isMasked && (it.activePrayerCount ?: 0) > 0 }
}
