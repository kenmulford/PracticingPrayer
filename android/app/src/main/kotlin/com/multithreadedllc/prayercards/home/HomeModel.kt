package com.multithreadedllc.prayercards.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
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
        val isSessionUnlocked: Boolean = false,
    ) : HomeValues

    /** A lock dropped the counts, and no locked read has returned yet. A protected prayer counts in [lastPrayed]. */
    data class Relocking(val lastPrayed: LocalDateTime?) : HomeValues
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
    private val session: ConfidentialSession,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> LocalDateTime = LocalDateTime::now,
) : ViewModel() {
    private val mutableState = MutableStateFlow(HomeUiState(clock()))
    val state: StateFlow<HomeUiState> = mutableState.asStateFlow()

    private data class Query(val isSessionUnlocked: Boolean, val reload: Int = 0)

    // One flow for every input, so that a newer read cancels an older one before it can land.
    private val query = MutableStateFlow(Query(session.isUnlocked.value))

    init {
        viewModelScope.launch { session.isUnlocked.collect(::sessionChanged) }
        viewModelScope.launch { query.collectLatest { read(it.isSessionUnlocked) } }
    }

    // A lock drops the counts here and not in the read, so that none read unlocked stays up while the
    // locked read runs or after it fails.
    private fun sessionChanged(isSessionUnlocked: Boolean) {
        mutableState.update {
            val values = it.values
            val isExposed = (values as? HomeValues.Loaded)?.let { read -> session.isOutdated(read.isSessionUnlocked) } == true
            if (isExposed) it.copy(values = HomeValues.Relocking(values.lastPrayed)) else it
        }
        query.update { it.copy(isSessionUnlocked = isSessionUnlocked) }
    }

    /** Reads again, keeping the shown values until the new ones arrive. A lock drops them. */
    fun reload() {
        query.update { it.copy(reload = it.reload + 1) }
    }

    private suspend fun read(isSessionUnlocked: Boolean) {
        val now = clock()
        val loaded = try {
            val metrics = withContext(dispatcher) { readMetrics(now, isSessionUnlocked) }
            HomeValues.Loaded(
                overdue = metrics.overdue.size,
                unanswered = metrics.unanswered,
                activeCards = metrics.activeCards,
                answeredOnThisDay = metrics.answeredOnThisDay.size,
                lastPrayed = metrics.lastPrayed,
                isSessionUnlocked = isSessionUnlocked,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            null
        }
        // A lock can come between the end of the read and the cancel that it brings.
        if (session.isOutdated(isSessionUnlocked)) return
        mutableState.update {
            if (loaded == null) it.copy(values = HomeValues.Failed) else HomeUiState(readAt = now, values = loaded)
        }
    }
}
