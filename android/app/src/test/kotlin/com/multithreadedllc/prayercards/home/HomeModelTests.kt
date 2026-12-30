package com.multithreadedllc.prayercards.home

import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.HomeMetrics
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private val NOW = LocalDateTime.of(2026, 12, 26, 9, 0)

private fun prayer(id: Long) = PrayerRequestRecord(
    id = id,
    prayerCardId = 1,
    title = "Prayer $id",
    details = null,
    canNotify = false,
    prayerFrequency = PrayerFrequency.OneTime,
    isAnswered = false,
    answeredAtTicks = null,
    notifyHour = null,
    notifyMinute = null,
    notifyDayOfWeek = null,
    notifyDayOfMonth = null,
    notifyDateTicks = null,
    isImported = null,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

private fun metrics(
    overdue: Int = 0,
    unanswered: Int = 0,
    activeCards: Int = 0,
    answeredOnThisDay: Int = 0,
    lastPrayed: LocalDateTime? = null,
) = HomeMetrics(
    overdue = List(overdue) { prayer(it + 1L) },
    activeCards = activeCards,
    unanswered = unanswered,
    lastPrayed = lastPrayed,
    answeredOnThisDay = List(answeredOnThisDay) { prayer(it + 100L) },
)

private fun loadedValues(unanswered: Int, isSessionUnlocked: Boolean = false) = HomeValues.Loaded(
    overdue = 0,
    unanswered = unanswered,
    activeCards = 0,
    answeredOnThisDay = 0,
    lastPrayed = null,
    isSessionUnlocked = isSessionUnlocked,
)

/** Stands for the database, and records each read of it. */
private class FakeHome {
    /** The time and the session flag of each read. */
    val reads = mutableListOf<Pair<LocalDateTime, Boolean>>()
    var metrics = metrics(unanswered = 1)
    var failure: Exception? = null

    /** Runs inside a read, before it returns or fails. */
    var duringRead: () -> Unit = {}

    fun read(now: LocalDateTime, isSessionUnlocked: Boolean): HomeMetrics {
        reads += now to isSessionUnlocked
        val result = metrics
        val error = failure
        duringRead()
        error?.let { throw it }
        return result
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeModelTests {
    private val main = StandardTestDispatcher()

    // A second dispatcher on the same clock, so that a move to it is a real dispatch.
    private val io = StandardTestDispatcher(main.scheduler)
    private val store = FakeHome()
    private var now = NOW
    private val session = ConfidentialSession(
        authenticator = { DeviceOwnerAuthOutcome.Success },
        scope = CoroutineScope(main),
        announce = {},
    )

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    private fun model() = HomeModel(store::read, session, io) { now }

    private fun TestScope.unlock() {
        session.toggle()
        advanceUntilIdle()
    }

    private fun TestScope.loaded(): HomeModel {
        val model = model()
        advanceUntilIdle()
        store.reads.clear()
        return model
    }

    private fun TestScope.record(model: HomeModel): List<HomeUiState> {
        val seen = mutableListOf<HomeUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(seen) }
        return seen
    }

    @Test
    fun theFirstReadIsMadeWithTheSessionLockedAndShowsLoadingUntilItReturns() = runTest(main) {
        store.metrics = metrics(
            overdue = 5,
            unanswered = 24,
            activeCards = 7,
            answeredOnThisDay = 2,
            lastPrayed = NOW.minusDays(1),
        )

        val model = model()
        assertEquals(HomeUiState(NOW, HomeValues.Loading), model.state.value)
        advanceUntilIdle()

        assertEquals(listOf(NOW to false), store.reads)
        assertEquals(HomeUiState(NOW, HomeValues.Loaded(5, 24, 7, 2, NOW.minusDays(1))), model.state.value)
    }

    @Test
    fun theDateAndTheCountsChangeTogetherWhenANewReadReturns() = runTest(main) {
        val model = loaded()
        val seen = record(model)
        val later = NOW.plusDays(1)
        now = later
        store.metrics = metrics(unanswered = 2)

        model.reload()
        assertEquals(HomeUiState(NOW, loadedValues(1)), model.state.value)
        advanceUntilIdle()

        assertEquals(listOf(HomeUiState(NOW, loadedValues(1)), HomeUiState(later, loadedValues(2))), seen)
        assertEquals(listOf(later to false), store.reads)
    }

    @Test
    fun theReadRunsOnTheInjectedDispatcher() = runTest(main) {
        // A clock of its own, so that nothing on it runs with the main dispatcher's work.
        val other = StandardTestDispatcher(TestCoroutineScheduler())
        val model = HomeModel(store::read, session, other) { now }
        advanceUntilIdle()
        assertTrue(store.reads.isEmpty())

        other.scheduler.advanceUntilIdle()
        advanceUntilIdle()

        assertEquals(HomeUiState(NOW, loadedValues(1)), model.state.value)
    }

    @Test
    fun aFailedReadDropsTheCountsAndARetryReadsAgain() = runTest(main) {
        val model = loaded()
        store.failure = IllegalStateException()
        model.reload()
        advanceUntilIdle()
        assertEquals(HomeValues.Failed, model.state.value.values)

        store.failure = null
        store.metrics = metrics(unanswered = 3)
        model.reload()
        advanceUntilIdle()

        assertEquals(loadedValues(3), model.state.value.values)
        assertEquals(2, store.reads.size)
    }

    @Test
    fun theCountsOfAnOlderReadNeverReplaceTheNewerOnes() = runTest(main) {
        val model = loaded()
        val seen = record(model)
        val older = metrics(unanswered = 2)
        store.metrics = older
        // A second read is asked for while the first of the two is still running.
        store.duringRead = {
            if (store.metrics == older) {
                store.metrics = metrics(unanswered = 3)
                model.reload()
            }
        }

        model.reload()
        advanceUntilIdle()

        assertTrue("$seen", seen.none { it.values == loadedValues(2) })
        assertEquals(loadedValues(3), model.state.value.values)
    }

    @Test
    fun anOlderReadThatFailsSaysNothing() = runTest(main) {
        val model = loaded()
        val seen = record(model)
        store.failure = IllegalStateException()
        store.duringRead = {
            if (store.failure != null) {
                store.failure = null
                model.reload()
            }
        }

        model.reload()
        advanceUntilIdle()

        assertTrue("$seen", seen.none { it.values == HomeValues.Failed })
    }

    @Test
    fun theFirstReadFollowsASessionThatIsAlreadyUnlocked() = runTest(main) {
        unlock()

        val model = model()
        advanceUntilIdle()

        assertEquals(listOf(NOW to true), store.reads)
        assertEquals(loadedValues(1, isSessionUnlocked = true), model.state.value.values)
    }

    @Test
    fun anUnlockReadsAgainAndKeepsTheShownCountsUntilTheReadReturns() = runTest(main) {
        val model = loaded()
        store.metrics = metrics(unanswered = 4)
        var duringUnlockedRead: HomeValues? = null
        store.duringRead = { duringUnlockedRead = model.state.value.values }

        unlock()

        assertEquals(loadedValues(1), duringUnlockedRead)
        assertEquals(listOf(NOW to true), store.reads)
        assertEquals(loadedValues(4, isSessionUnlocked = true), model.state.value.values)
    }

    @Test
    fun aLockDropsTheUnlockedCountsBeforeTheLockedReadAndKeepsTheDayOfTheLastPraying() = runTest(main) {
        store.metrics = metrics(unanswered = 4, answeredOnThisDay = 2, lastPrayed = NOW.minusDays(1))
        val model = loaded()
        unlock()
        store.reads.clear()
        store.metrics = metrics(unanswered = 1, lastPrayed = NOW.minusDays(1))
        var duringLockedRead: HomeValues? = null
        store.duringRead = { duringLockedRead = model.state.value.values }

        session.relock()
        advanceUntilIdle()

        assertEquals(HomeValues.Relocking(NOW.minusDays(1)), duringLockedRead)
        assertEquals(listOf(NOW to false), store.reads)
        assertEquals(HomeValues.Loaded(0, 1, 0, 0, NOW.minusDays(1)), model.state.value.values)
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDropped() = runTest(main) {
        val model = loaded()
        val seen = record(model)
        store.duringRead = { if (store.reads.last().second) session.relock() }

        unlock()

        assertTrue("$seen", seen.none { (it.values as? HomeValues.Loaded)?.isSessionUnlocked == true })
        assertEquals(loadedValues(1), model.state.value.values)
    }

    @Test
    fun aFailedReadAfterALockShowsFailedAndNoUnlockedCounts() = runTest(main) {
        val model = loaded()
        unlock()
        store.failure = IllegalStateException()

        session.relock()
        advanceUntilIdle()

        assertEquals(HomeValues.Failed, model.state.value.values)
    }

    @Test
    fun theLineSaysNotPrayedYetWhenNothingWasPrayed() {
        assertEquals(LastPrayed.Never, lastPrayedDay(null, NOW))
    }

    @Test
    fun theLineGoesByCalendarDay() {
        assertEquals(LastPrayed.Today, lastPrayedDay(NOW.toLocalDate().atStartOfDay(), NOW))
        assertEquals(LastPrayed.Yesterday, lastPrayedDay(LocalDateTime.of(2026, 12, 25, 23, 59), NOW))
        assertEquals(LastPrayed.Yesterday, lastPrayedDay(LocalDateTime.of(2026, 12, 25, 0, 0), NOW))
        assertEquals(
            LastPrayed.Yesterday,
            lastPrayedDay(LocalDateTime.of(2025, 12, 31, 20, 0), LocalDateTime.of(2026, 1, 1, 7, 0)),
        )
    }

    @Test
    fun anEarlierDayCarriesItsYearOnlyWhenTheYearIsAnotherOne() {
        assertEquals(
            LastPrayed.ThisYear(LocalDate.of(2026, 12, 3)),
            lastPrayedDay(LocalDateTime.of(2026, 12, 3, 9, 0), NOW),
        )
        assertEquals(
            LastPrayed.AnotherYear(LocalDate.of(2025, 12, 3)),
            lastPrayedDay(LocalDateTime.of(2025, 12, 3, 9, 0), NOW),
        )
    }
}
