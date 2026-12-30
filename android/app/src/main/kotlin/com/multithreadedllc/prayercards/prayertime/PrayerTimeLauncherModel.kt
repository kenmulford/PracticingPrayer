package com.multithreadedllc.prayercards.prayertime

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

private const val SHEET = "prayerTimeSheet"
private const val FAILURE = "prayerTimeFailure"

/**
 * Home's choice of what to pray. [activePrayers], [items] and [startSession] block, so they run on
 * [dispatcher].
 */
internal class PrayerTimeLauncherModel(
    private val savedState: SavedStateHandle,
    private val activePrayers: () -> List<PrayerListItem>,
    private val items: (PrayerTimeScope) -> List<PrayerListItem>,
    private val startSession: (List<PrayerListItem>) -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    /** Null while no sheet is open. */
    val sheet: StateFlow<PrayerTimeSheet?> = savedState.getStateFlow(SHEET, null)

    /** Null while no dialog is open. */
    val failure: StateFlow<PrayerTimeFailure?> = savedState.getStateFlow(FAILURE, null)

    private var running: Job? = null

    /** Opens the list of what to pray, or says that there is nothing to pray. */
    fun openChoices() = runOneAtATime {
        // Read at the tap, so that a tap before Home's first read never reports an empty database.
        if (withContext(dispatcher) { activePrayers() }.isEmpty()) {
            savedState[FAILURE] = PrayerTimeFailure.NothingToPray
        } else {
            savedState[SHEET] = PrayerTimeSheet.Choice
        }
    }

    /** Puts the screen of cards to choose from in place of the list of what to pray. */
    fun chooseCards() {
        savedState[SHEET] = PrayerTimeSheet.ChooseCards
    }

    /** Closes the sheet and opens Prayer Time on the prayers of [scope], when it has any. */
    fun start(scope: PrayerTimeScope) = runOneAtATime {
        savedState[SHEET] = null
        withContext(dispatcher) {
            val found = items(scope)
            if (found.isNotEmpty()) startSession(found)
        }
    }

    fun dismissSheet() {
        savedState[SHEET] = null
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
