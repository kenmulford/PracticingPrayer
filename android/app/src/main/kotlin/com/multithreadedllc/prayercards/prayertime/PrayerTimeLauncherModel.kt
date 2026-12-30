package com.multithreadedllc.prayercards.prayertime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import java.io.Serializable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why a tap started no Prayer Time. */
internal sealed interface PrayerTimeFailure : Serializable {
    data object NothingToPray : PrayerTimeFailure

    data class ReadFailed(val message: String?) : PrayerTimeFailure
}

/** Which of the rows that need something to list the sheet of choices holds. */
internal data class PrayerTimeRows(
    val byTags: Boolean = false,
    val byCollection: Boolean = false,
    /** True for rows read while the session was unlocked, which a lock removes. */
    val isSessionUnlocked: Boolean = false,
) : Serializable

private const val SHEET = "prayerTimeSheet"
private const val FAILURE = "prayerTimeFailure"
private const val ROWS = "prayerTimeRows"
private const val TAG_IDS = "prayerTimeTagIds"
private const val COLLECTION_ID = "prayerTimeCollectionId"

/**
 * Home's choice of what to pray. Each list is read with [session]'s lock state, and read again when that
 * changes. [activePrayers], [tagOptions], [collectionOptions] and [startSession] block, so they run on
 * [dispatcher].
 */
internal class PrayerTimeLauncherModel(
    private val savedState: SavedStateHandle,
    private val session: ConfidentialSession,
    private val activePrayers: (isSessionUnlocked: Boolean) -> List<PrayerListItem>,
    private val tagOptions: (isSessionUnlocked: Boolean) -> List<PrayerTimeOption>,
    private val collectionOptions: (isSessionUnlocked: Boolean) -> List<PrayerTimeOption>,
    private val items: PrayerTimeRead,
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

    /** The sheet or screen to read for. [attempt] rises to read it again. */
    private data class Reading(val screen: PrayerTimeSheet?, val attempt: Int = 0)

    private val reading = MutableStateFlow(Reading(sheet.value))

    /** The lock state that this model read the sheet's rows with, and null while it has not. */
    private var rowsReadUnlocked: Boolean? = null

    init {
        viewModelScope.launch {
            // One flow for the screen and the lock, so that a newer read cancels an older one before it can
            // land. A screen restored after the system ended the process has no list yet.
            combine(reading, session.isUnlocked, ::Pair).collectLatest { (reading, isSessionUnlocked) ->
                when (reading.screen) {
                    PrayerTimeSheet.Choice -> readRows(isSessionUnlocked)
                    PrayerTimeSheet.Tags -> readTags(isSessionUnlocked)
                    PrayerTimeSheet.Collection -> readCollections(isSessionUnlocked)
                    PrayerTimeSheet.ChooseCards, null -> Unit
                }
            }
        }
    }

    /** Opens the list of what to pray, or says that there is nothing to pray. */
    fun openChoices() = runOneAtATime {
        var isSessionUnlocked: Boolean
        var found: PrayerTimeRows?
        // Read at the tap, so that a tap before Home's first read never reports an empty database.
        do {
            isSessionUnlocked = session.isUnlocked.value
            found = withContext(dispatcher) {
                if (activePrayers(isSessionUnlocked).isEmpty()) null else choices(isSessionUnlocked)
            }
            // A lock during the read would otherwise leave what was read unlocked on the sheet.
        } while (isOutdated(isSessionUnlocked))
        if (found == null) {
            savedState[FAILURE] = PrayerTimeFailure.NothingToPray
        } else {
            savedState[ROWS] = found
            rowsReadUnlocked = isSessionUnlocked
            savedState[SHEET] = PrayerTimeSheet.Choice
            read(PrayerTimeSheet.Choice)
        }
    }

    /** Puts the screen of cards to choose from in place of the list of what to pray. */
    fun chooseCards() {
        savedState[SHEET] = PrayerTimeSheet.ChooseCards
        read(PrayerTimeSheet.ChooseCards)
    }

    /** Opens By Tags or By Collection and reads its list. */
    fun openScreen(screen: PrayerTimeSheet) {
        savedState[SHEET] = screen
        load(screen)
    }

    fun load(screen: PrayerTimeSheet) {
        // Replaced at once, so that no frame shows the list of an earlier read.
        when (screen) {
            PrayerTimeSheet.Choice, PrayerTimeSheet.ChooseCards -> Unit
            PrayerTimeSheet.Tags -> tagLoader = ScopeLoader()
            PrayerTimeSheet.Collection -> collectionLoader = ScopeLoader()
        }
        read(screen)
    }

    private fun read(screen: PrayerTimeSheet?) {
        reading.update { Reading(screen, it.attempt + 1) }
    }

    private fun choices(isSessionUnlocked: Boolean) = PrayerTimeRows(
        byTags = tagOptions(isSessionUnlocked).isNotEmpty(),
        byCollection = collectionOptions(isSessionUnlocked).isNotEmpty(),
        isSessionUnlocked = isSessionUnlocked,
    )

    /** A lock can come between the end of an unlocked read and the cancel that it brings. */
    private fun isOutdated(isSessionUnlocked: Boolean) = isSessionUnlocked && !session.isUnlocked.value

    private suspend fun readRows(isSessionUnlocked: Boolean) {
        if (rowsReadUnlocked == isSessionUnlocked) return
        // Removed before the read, so that a slow or failed one leaves no row that was read unlocked.
        if (!isSessionUnlocked && rows.value.isSessionUnlocked) savedState[ROWS] = PrayerTimeRows()
        rowsReadUnlocked = null
        val found = try {
            withContext(dispatcher) { choices(isSessionUnlocked) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            savedState[FAILURE] = PrayerTimeFailure.ReadFailed(error.localizedMessage)
            return
        }
        if (isOutdated(isSessionUnlocked)) return
        savedState[ROWS] = found
        rowsReadUnlocked = isSessionUnlocked
    }

    private suspend fun readTags(isSessionUnlocked: Boolean) {
        val loader = ScopeLoader<List<PrayerTimeOption>>()
        tagLoader = loader
        loader.load(dispatcher) { tagOptions(isSessionUnlocked) }
        if (isOutdated(isSessionUnlocked)) {
            tagLoader = ScopeLoader()
            return
        }
        val options = (loader.state as? ScopeLoad.Loaded)?.value ?: return
        val listed = options.mapTo(mutableSetOf()) { it.id }
        savedState[TAG_IDS] = selectedTagIds.value.filterTo(HashSet()) { it in listed }
    }

    private suspend fun readCollections(isSessionUnlocked: Boolean) {
        val loader = ScopeLoader<List<PrayerTimeOption>>()
        collectionLoader = loader
        loader.load(dispatcher) { collectionOptions(isSessionUnlocked) }
        if (isOutdated(isSessionUnlocked)) {
            collectionLoader = ScopeLoader()
            return
        }
        val options = (loader.state as? ScopeLoad.Loaded)?.value ?: return
        if (options.none { it.id == selectedCollectionId.value }) savedState[COLLECTION_ID] = null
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
        // Before the owner check, so that the prompt opens over no sheet.
        dismissSheet()
        val found = items(scope, session, dispatcher)
        if (found.isNotEmpty()) withContext(dispatcher) { startSession(found) }
    }

    /** Closes the sheet or screen, so that a screen opened again has nothing chosen. */
    fun dismissSheet() {
        savedState[SHEET] = null
        savedState[TAG_IDS] = HashSet<Long>()
        savedState[COLLECTION_ID] = null
        read(null)
    }

    fun dismissFailure() {
        savedState[FAILURE] = null
    }

    // A second tap while a read runs or an owner check is open does nothing.
    private fun runOneAtATime(read: suspend () -> Unit) {
        if (running?.isActive == true) return
        running = viewModelScope.launch {
            try {
                read()
            } catch (error: CancellationException) {
                throw error
            } catch (_: PrayerTimeLauncherError.NoActivePrayers) {
                savedState[FAILURE] = PrayerTimeFailure.NothingToPray
            } catch (error: Exception) {
                savedState[FAILURE] = PrayerTimeFailure.ReadFailed(error.localizedMessage)
            }
        }
    }
}
