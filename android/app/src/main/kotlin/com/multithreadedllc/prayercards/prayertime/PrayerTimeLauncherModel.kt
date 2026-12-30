package com.multithreadedllc.prayercards.prayertime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import java.io.Serializable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why a tap started no Prayer Time. */
internal sealed interface PrayerTimeFailure : Serializable {
    data object NothingToPray : PrayerTimeFailure

    data class ReadFailed(val message: String?) : PrayerTimeFailure
}

/** Which of the rows that need something to list the sheet of choices holds. */
internal data class PrayerTimeRows(val byTags: Boolean = false, val byCollection: Boolean = false) : Serializable

private const val SHEET = "prayerTimeSheet"
private const val FAILURE = "prayerTimeFailure"
private const val ROWS = "prayerTimeRows"
private const val TAG_IDS = "prayerTimeTagIds"
private const val COLLECTION_ID = "prayerTimeCollectionId"

/**
 * Home's choice of what to pray. [activePrayers], [tagOptions], [collectionOptions], [items] and
 * [startSession] block, so they run on [dispatcher].
 */
internal class PrayerTimeLauncherModel(
    private val savedState: SavedStateHandle,
    private val activePrayers: () -> List<PrayerListItem>,
    private val tagOptions: () -> List<PrayerTimeOption>,
    private val collectionOptions: () -> List<PrayerTimeOption>,
    private val items: (PrayerTimeScope) -> List<PrayerListItem>,
    private val startSession: (List<PrayerListItem>) -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    /** Null while no sheet and no screen is open. */
    val sheet: StateFlow<PrayerTimeSheet?> = savedState.getStateFlow(SHEET, null)

    /** Null while no dialog is open. */
    val failure: StateFlow<PrayerTimeFailure?> = savedState.getStateFlow(FAILURE, null)

    /** Saved with the open sheet, so that a restored one holds the same rows. */
    val rows: StateFlow<PrayerTimeRows> = savedState.getStateFlow(ROWS, PrayerTimeRows())

    val selectedTagIds: StateFlow<Set<Long>> = savedState.getStateFlow(TAG_IDS, HashSet<Long>())

    val selectedCollectionId: StateFlow<Long?> = savedState.getStateFlow(COLLECTION_ID, null)

    // A new loader for each read, so that a screen shows Loading and never the list of an earlier read.
    private var tagLoader by mutableStateOf(ScopeLoader<List<PrayerTimeOption>>())
    private var collectionLoader by mutableStateOf(ScopeLoader<List<PrayerTimeOption>>())

    /** What By Tags lists. */
    val tags: ScopeLoad<List<PrayerTimeOption>> get() = tagLoader.state

    /** What By Collection lists. */
    val collections: ScopeLoad<List<PrayerTimeOption>> get() = collectionLoader.state

    private var running: Job? = null
    private var tagRead: Job? = null
    private var collectionRead: Job? = null

    init {
        // A screen restored after the system ended the process has no list yet.
        sheet.value?.let(::load)
    }

    /** Opens the list of what to pray, or says that there is nothing to pray. */
    fun openChoices() = runOneAtATime {
        // Read at the tap, so that a tap before Home's first read never reports an empty database.
        val found = withContext(dispatcher) {
            if (activePrayers().isEmpty()) {
                null
            } else {
                PrayerTimeRows(tagOptions().isNotEmpty(), collectionOptions().isNotEmpty())
            }
        }
        if (found == null) {
            savedState[FAILURE] = PrayerTimeFailure.NothingToPray
        } else {
            savedState[ROWS] = found
            savedState[SHEET] = PrayerTimeSheet.Choice
        }
    }

    /** Puts the screen of cards to choose from in place of the list of what to pray. */
    fun chooseCards() {
        savedState[SHEET] = PrayerTimeSheet.ChooseCards
    }

    /** Opens By Tags or By Collection and reads its list. */
    fun openScreen(screen: PrayerTimeSheet) {
        savedState[SHEET] = screen
        load(screen)
    }

    fun load(screen: PrayerTimeSheet) {
        when (screen) {
            PrayerTimeSheet.Choice, PrayerTimeSheet.ChooseCards -> Unit
            PrayerTimeSheet.Tags -> loadTags()
            PrayerTimeSheet.Collection -> loadCollections()
        }
    }

    private fun loadTags() {
        tagRead?.cancel()
        val loader = ScopeLoader<List<PrayerTimeOption>>()
        tagLoader = loader
        tagRead = viewModelScope.launch {
            loader.load(dispatcher, tagOptions)
            val options = (loader.state as? ScopeLoad.Loaded)?.value ?: return@launch
            val listed = options.mapTo(mutableSetOf()) { it.id }
            savedState[TAG_IDS] = selectedTagIds.value.filterTo(HashSet()) { it in listed }
        }
    }

    private fun loadCollections() {
        collectionRead?.cancel()
        val loader = ScopeLoader<List<PrayerTimeOption>>()
        collectionLoader = loader
        collectionRead = viewModelScope.launch {
            loader.load(dispatcher, collectionOptions)
            val options = (loader.state as? ScopeLoad.Loaded)?.value ?: return@launch
            if (options.none { it.id == selectedCollectionId.value }) savedState[COLLECTION_ID] = null
        }
    }

    fun toggleTag(id: Long) {
        val selected = selectedTagIds.value
        savedState[TAG_IDS] = HashSet(if (id in selected) selected - id else selected + id)
    }

    fun chooseCollection(id: Long) {
        savedState[COLLECTION_ID] = id
    }

    /** Closes the sheet or screen and opens Prayer Time on the prayers of [scope], when it has any. */
    fun start(scope: PrayerTimeScope) = runOneAtATime {
        dismissSheet()
        withContext(dispatcher) {
            val found = items(scope)
            if (found.isNotEmpty()) startSession(found)
        }
    }

    /** Closes the sheet or screen, so that a screen opened again has nothing chosen. */
    fun dismissSheet() {
        savedState[SHEET] = null
        savedState[TAG_IDS] = HashSet<Long>()
        savedState[COLLECTION_ID] = null
    }

    fun dismissFailure() {
        savedState[FAILURE] = null
    }

    // A second tap while a read runs does nothing.
    private fun runOneAtATime(read: suspend () -> Unit) {
        if (running?.isActive == true) return
        running = viewModelScope.launch {
            try {
                read()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                savedState[FAILURE] = PrayerTimeFailure.ReadFailed(error.localizedMessage)
            }
        }
    }
}
