package com.multithreadedllc.prayercards.cards

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
     * [query] and [tagIds] are what [list] was read for, which the screen follows while a newer read
     * runs.
     */
    data class Loaded(val list: CardList, val query: String = "", val tagIds: Set<Long> = emptySet()) : CardsState {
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
)

/** The Cards destination's first screen. The calls into the database block, so each runs on [ioDispatcher]. */
internal class CardsViewModel(
    private val savedState: SavedStateHandle,
    private val readCards: (filter: CardListFilter, isSessionUnlocked: Boolean) -> CardList,
    private val readTags: (isSessionUnlocked: Boolean) -> List<PrayerTagRecord>,
    private val preferences: AppPreferences,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    /** Apart from [state], because a text field drops typing when its text comes back through a flow. */
    var searchText by mutableStateOf(savedState.get<String>(SEARCH).orEmpty())
        private set

    private val mutableState = MutableStateFlow(
        CardsUiState(
            selectedTagIds = savedState.get<LongArray>(TAG_IDS)?.toSet().orEmpty(),
            isCollectionsTipDismissed = preferences.collectionsBannerDismissed,
        ),
    )
    val state: StateFlow<CardsUiState> = mutableState.asStateFlow()

    private data class Query(val search: String, val tagIds: Set<Long>, val reload: Int = 0)

    private val query = MutableStateFlow(Query(searchText, mutableState.value.selectedTagIds))

    init {
        viewModelScope.launch { query.collectLatest(::read) }
        // The tags are read with the first list and again with each reload.
        viewModelScope.launch { query.map { it.reload }.distinctUntilChanged().collectLatest { refreshTags() } }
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

    /** Reads the list and the tags again, keeping the shown rows until the new ones arrive. */
    fun reload() {
        query.update { it.copy(reload = it.reload + 1) }
    }

    private suspend fun read(query: Query) {
        val rows = try {
            val filter = CardListFilter(query.search, query.tagIds)
            // Nothing unlocks a session yet.
            val list = withContext(ioDispatcher) { readCards(filter, false) }
            CardsState.Loaded(list, query.search, query.tagIds)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            CardsState.Failed
        }
        mutableState.update { it.copy(rows = rows) }
    }

    // A read that fails gives no tags, which drops every choice and so lists everything.
    private suspend fun refreshTags() {
        val tags = try {
            // Nothing unlocks a session yet.
            withContext(ioDispatcher) { readTags(false) }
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
