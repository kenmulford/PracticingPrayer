package com.multithreadedllc.prayercards.cards

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListFilter
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace
import com.multithreadedllc.prayercards.tags.pruned
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SEARCH = "search"
private const val TAG_IDS = "tagIds"

/** What the last read of Collections gave. */
internal sealed interface CardsState {
    /** No read has returned yet. */
    data object Loading : CardsState

    data object Failed : CardsState

    /**
     * [query], [tagIds] and [isSessionUnlocked] are what [list] was read for, which the screen follows
     * while a newer read runs.
     */
    data class Loaded(
        val list: CardList,
        val query: String = "",
        val tagIds: Set<Long> = emptySet(),
        val isSessionUnlocked: Boolean = false,
    ) : CardsState {
        // Blank as `cardList` trims it, because a query it reads as none lists the Locked cards.
        val isSearch: Boolean get() = !query.all { it.isUnicodeWhitespace() }

        /** Whether [list] holds matching cards and not the collections. */
        val isNarrowed: Boolean get() = isSearch || tagIds.isNotEmpty()
    }
}

internal data class CardsUiState(
    val rows: CardsState = CardsState.Loading,
    /** The tags to choose from. Empty before the first read and after one that failed. */
    val tags: List<PrayerTagRecord> = emptyList(),
    val selectedTagIds: Set<Long> = emptySet(),
    val isCollectionsTipDismissed: Boolean = true,
    /** What the lock button shows, which a lock or unlock changes before the rows follow. */
    val isSessionUnlocked: Boolean = false,
)

/** The Cards destination's first screen. The calls into the database block, so each runs on [ioDispatcher]. */
internal class CardsViewModel(
    private val savedState: SavedStateHandle,
    private val readCards: (filter: CardListFilter, isSessionUnlocked: Boolean) -> CardList,
    private val readTags: (isSessionUnlocked: Boolean) -> List<PrayerTagRecord>,
    private val preferences: AppPreferences,
    private val session: ConfidentialSession,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    /** Apart from [state], because a text field drops typing when its text comes back through a flow. */
    var searchText by mutableStateOf(savedState.get<String>(SEARCH).orEmpty())
        private set

    private val mutableState = MutableStateFlow(
        CardsUiState(
            selectedTagIds = savedState.get<LongArray>(TAG_IDS)?.toSet().orEmpty(),
            isCollectionsTipDismissed = preferences.collectionsBannerDismissed,
            isSessionUnlocked = session.isUnlocked.value,
        ),
    )
    val state: StateFlow<CardsUiState> = mutableState.asStateFlow()

    /** A tapped Locked collection, which opens once the person unlocks. */
    val protectedOpen = ProtectedOpen(session, viewModelScope)

    private data class Query(
        val search: String,
        val tagIds: Set<Long>,
        val isSessionUnlocked: Boolean,
        val reload: Int = 0,
    )

    // One flow for every input, so that a newer read cancels an older one before it can land.
    private val query =
        MutableStateFlow(Query(searchText, mutableState.value.selectedTagIds, session.isUnlocked.value))

    init {
        viewModelScope.launch { session.isUnlocked.collect(::sessionChanged) }
        viewModelScope.launch { query.collectLatest(::read) }
        // The tags are read with the first list and again with each reload, lock and unlock.
        viewModelScope.launch {
            query.map { it.reload to it.isSessionUnlocked }
                .distinctUntilChanged()
                .collectLatest { (_, isSessionUnlocked) -> refreshTags(isSessionUnlocked) }
        }
    }

    // A lock drops the rows here and not in the read, so that nothing read unlocked stays up while the
    // locked read runs or after it fails.
    private fun sessionChanged(isSessionUnlocked: Boolean) {
        mutableState.update {
            val isExposed = (it.rows as? CardsState.Loaded)?.let { read -> session.isOutdated(read.isSessionUnlocked) } == true
            it.copy(isSessionUnlocked = isSessionUnlocked, rows = if (isExposed) CardsState.Loading else it.rows)
        }
        query.update { it.copy(isSessionUnlocked = isSessionUnlocked) }
    }

    fun search(text: String) {
        searchText = text
        savedState[SEARCH] = text
        query.update { it.copy(search = text) }
    }

    fun selectTags(ids: Set<Long>) {
        savedState[TAG_IDS] = ids.toLongArray()
        mutableState.update { it.copy(selectedTagIds = ids) }
        query.update { it.copy(tagIds = ids) }
    }

    fun dismissCollectionsTip() {
        preferences.collectionsBannerDismissed = true
        mutableState.update { it.copy(isCollectionsTipDismissed = true) }
    }

    /** Reads the list and the tags again, keeping the shown rows until the new ones arrive. A lock drops them. */
    fun reload() {
        query.update { it.copy(reload = it.reload + 1) }
    }

    /**
     * Every card by the lock state now, whatever the search and the tags narrow [state] to. [CardsState.Loading]
     * is a read that a lock overtook.
     */
    suspend fun readEveryCard(): CardsState {
        val isSessionUnlocked = session.isUnlocked.value
        val rows = try {
            val list = withContext(ioDispatcher) { readCards(CardListFilter(), isSessionUnlocked) }
            CardsState.Loaded(list, isSessionUnlocked = isSessionUnlocked)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            CardsState.Failed
        }
        return if (session.isOutdated(isSessionUnlocked)) CardsState.Loading else rows
    }

    private suspend fun read(query: Query) {
        val isSessionUnlocked = query.isSessionUnlocked
        val rows = try {
            val filter = CardListFilter(query.search, query.tagIds)
            val list = withContext(ioDispatcher) { readCards(filter, isSessionUnlocked) }
            CardsState.Loaded(list, query.search, query.tagIds, isSessionUnlocked)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            CardsState.Failed
        }
        // A lock can come between the end of the read and the cancel that it brings.
        if (session.isOutdated(isSessionUnlocked)) return
        mutableState.update { it.copy(rows = rows) }
    }

    // A read that fails gives no tags, which drops every choice and so lists everything.
    private suspend fun refreshTags(isSessionUnlocked: Boolean) {
        val tags = try {
            withContext(ioDispatcher) { readTags(isSessionUnlocked) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            emptyList()
        }
        mutableState.update { it.copy(tags = tags) }
        val chosen = state.value.selectedTagIds
        val kept = pruned(chosen, tags)
        if (kept != chosen) selectTags(kept)
    }
}
