package com.multithreadedllc.prayercards.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.prayerkit.prayers.HomeMetrics
import java.time.LocalDate
import java.time.LocalDateTime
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

/** What the last read of Home gave. */
internal sealed interface HomeValues {
    /** No read has returned yet. */
    data object Loading : HomeValues

    data object Failed : HomeValues

    data class Loaded(
        val overdue: Int,
        val unanswered: Int,
        val activeCards: Int,
        val answeredOnThisDay: Int,
        val lastPrayed: LocalDateTime?,
    ) : HomeValues
}

internal data class HomeUiState(
    /** When the shown values were read, and before the first read when the screen opened. */
    val readAt: LocalDateTime,
    val values: HomeValues = HomeValues.Loading,
)

/** The day of the last praying, as the line above the Today card says it. */
internal sealed interface LastPrayed {
    data object Never : LastPrayed

    data object Today : LastPrayed

    data object Yesterday : LastPrayed

    data class ThisYear(val day: LocalDate) : LastPrayed

    data class AnotherYear(val day: LocalDate) : LastPrayed
}

/** Goes by calendar day, so a praying late last night was yesterday. */
internal fun lastPrayedDay(lastPrayed: LocalDateTime?, readAt: LocalDateTime): LastPrayed {
    val day = lastPrayed?.toLocalDate() ?: return LastPrayed.Never
    val today = readAt.toLocalDate()
    return when {
        day == today -> LastPrayed.Today
        day == today.minusDays(1) -> LastPrayed.Yesterday
        day.year == today.year -> LastPrayed.ThisYear(day)
        else -> LastPrayed.AnotherYear(day)
    }
}

/** Home's counts. [readMetrics] blocks, so it runs on [dispatcher]. */
internal class HomeModel(
    private val readMetrics: (now: LocalDateTime, isSessionUnlocked: Boolean) -> HomeMetrics,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> LocalDateTime = LocalDateTime::now,
) : ViewModel() {
    private val mutableState = MutableStateFlow(HomeUiState(clock()))
    val state: StateFlow<HomeUiState> = mutableState.asStateFlow()

    private val reloads = MutableStateFlow(0)

    init {
        viewModelScope.launch { reloads.collectLatest { read() } }
    }

    /** Reads again, keeping the shown values until the new ones arrive. */
    fun reload() {
        reloads.update { it + 1 }
    }

    private suspend fun read() {
        val now = clock()
        try {
            // Nothing unlocks a session yet.
            val metrics = withContext(dispatcher) { readMetrics(now, false) }
            mutableState.value = HomeUiState(
                readAt = now,
                values = HomeValues.Loaded(
                    overdue = metrics.overdue.size,
                    unanswered = metrics.unanswered,
                    activeCards = metrics.activeCards,
                    answeredOnThisDay = metrics.answeredOnThisDay.size,
                    lastPrayed = metrics.lastPrayed,
                ),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            mutableState.update { it.copy(values = HomeValues.Failed) }
        }
    }
}
