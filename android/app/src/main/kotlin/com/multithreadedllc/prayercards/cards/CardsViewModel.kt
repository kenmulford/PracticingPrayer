package com.multithreadedllc.prayercards.cards

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace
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

private const val SEARCH = "search"

/** What the last read of Collections gave. */
internal sealed interface CardsState {
    /** No read has returned yet. */
    data object Loading : CardsState

    data object Failed : CardsState

    /** [query] is what [list] was read for, which the screen follows while a newer read runs. */
    data class Loaded(val list: CardList, val query: String = "") : CardsState {
        // Blank as `cardList` trims it, because a query it reads as none lists the Locked cards.
        val isSearch: Boolean get() = !query.all { it.isUnicodeWhitespace() }
    }
}

/** The Cards destination's first screen. [readCards] blocks, so it runs on [ioDispatcher]. */
internal class CardsViewModel(
    private val savedState: SavedStateHandle,
    private val readCards: (searchText: String, isSessionUnlocked: Boolean) -> CardList,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    /** Apart from [state], because a text field drops typing when its text comes back through a flow. */
    var searchText by mutableStateOf(savedState.get<String>(SEARCH).orEmpty())
        private set

    private val mutableState = MutableStateFlow<CardsState>(CardsState.Loading)
    val state: StateFlow<CardsState> = mutableState.asStateFlow()

    private data class Query(val search: String, val reload: Int = 0)

    private val query = MutableStateFlow(Query(searchText))

    init {
        viewModelScope.launch { query.collectLatest { read(it.search) } }
    }

    fun search(text: String) {
        searchText = text
        savedState[SEARCH] = text
        query.update { it.copy(search = text) }
    }

    /** Reads again, keeping the shown rows until the new ones arrive. */
    fun reload() {
        query.update { it.copy(reload = it.reload + 1) }
    }

    private suspend fun read(search: String) {
        mutableState.value = try {
            // Nothing unlocks a session yet.
            CardsState.Loaded(withContext(ioDispatcher) { readCards(search, false) }, search)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            CardsState.Failed
        }
    }
}
