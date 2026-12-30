package com.multithreadedllc.prayercards.prayertime

import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayers.samplePrayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

private val PRAYERS = listOf(samplePrayer(1, "Healing", "Sarah"), samplePrayer(2, "Rest", "Tom"))

/** Stands for the database and the app's session, and records each call. */
private class FakeLauncherCalls {
    var active = PRAYERS
    var found = PRAYERS
    var failure: Exception? = null
    var startFailure: Exception? = null
    var activeReads = 0
    val scopes = mutableListOf<PrayerTimeScope>()
    val sessions = mutableListOf<List<PrayerListItem>>()

    fun activePrayers(): List<PrayerListItem> {
        activeReads++
        failure?.let { throw it }
        return active
    }

    fun items(scope: PrayerTimeScope): List<PrayerListItem> {
        scopes += scope
        failure?.let { throw it }
        return found
    }

    fun start(items: List<PrayerListItem>) {
        startFailure?.let { throw it }
        sessions += items
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PrayerTimeLauncherModelTests {
    private val main = StandardTestDispatcher()

    // A second dispatcher on the same clock, so that a move to it is a real dispatch.
    private val io = StandardTestDispatcher(main.scheduler)
    private val calls = FakeLauncherCalls()

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    private fun model(savedState: SavedStateHandle = SavedStateHandle()) =
        PrayerTimeLauncherModel(savedState, calls::activePrayers, calls::items, calls::start, io)

    @Test
    fun theButtonOpensTheChoicesWhenAPrayerIsActive() = runTest(main) {
        val model = model()

        model.openChoices()
        advanceUntilIdle()

        assertEquals(PrayerTimeSheet.Choice, model.sheet.value)
        assertNull(model.failure.value)
        assertEquals(1, calls.activeReads)
    }

    @Test
    fun theButtonSaysThereIsNothingToPrayAndOpensNoSheet() = runTest(main) {
        calls.active = emptyList()
        val model = model()

        model.openChoices()
        advanceUntilIdle()

        assertEquals(PrayerTimeFailure.NothingToPray, model.failure.value)
        assertNull(model.sheet.value)

        model.dismissFailure()
        assertNull(model.failure.value)
    }

    @Test
    fun aReadThatFailsFromTheButtonGivesItsMessage() = runTest(main) {
        calls.failure = IllegalStateException("The disk is full")
        val model = model()

        model.openChoices()
        advanceUntilIdle()

        assertEquals(PrayerTimeFailure.ReadFailed("The disk is full"), model.failure.value)
        assertNull(model.sheet.value)
    }

    @Test
    fun allPrayersClosesTheSheetAndStartsASessionOverThem() = runTest(main) {
        val model = model()
        model.openChoices()
        advanceUntilIdle()

        model.start(PrayerTimeScope.All)
        advanceUntilIdle()

        assertNull(model.sheet.value)
        assertNull(model.failure.value)
        assertEquals(listOf<PrayerTimeScope>(PrayerTimeScope.All), calls.scopes)
        assertEquals(listOf(PRAYERS), calls.sessions)
    }

    @Test
    fun allPrayersWithNoneStartsNothing() = runTest(main) {
        calls.found = emptyList()
        val model = model()

        model.start(PrayerTimeScope.All)
        advanceUntilIdle()

        assertEquals(emptyList<List<PrayerListItem>>(), calls.sessions)
        assertNull(model.failure.value)
    }

    @Test
    fun aReadThatFailsFromAllPrayersGivesItsMessageAndStartsNothing() = runTest(main) {
        val model = model()
        model.openChoices()
        advanceUntilIdle()
        calls.failure = IllegalStateException("The disk is full")

        model.start(PrayerTimeScope.All)
        advanceUntilIdle()

        assertEquals(PrayerTimeFailure.ReadFailed("The disk is full"), model.failure.value)
        assertNull(model.sheet.value)
        assertEquals(emptyList<List<PrayerListItem>>(), calls.sessions)
    }

    @Test
    fun aSessionThatCannotBeMadeGivesItsMessage() = runTest(main) {
        calls.startFailure = IllegalStateException("The database is closed")
        val model = model()

        model.start(PrayerTimeScope.All)
        advanceUntilIdle()

        assertEquals(PrayerTimeFailure.ReadFailed("The database is closed"), model.failure.value)
    }

    @Test
    fun aSecondTapWhileTheButtonReadsReadsOnce() = runTest(main) {
        val model = model()

        model.openChoices()
        model.openChoices()
        advanceUntilIdle()

        assertEquals(1, calls.activeReads)
        assertEquals(PrayerTimeSheet.Choice, model.sheet.value)
    }

    @Test
    fun aSecondTapWhileAllPrayersReadsStartsOneSession() = runTest(main) {
        val model = model()

        model.start(PrayerTimeScope.All)
        model.start(PrayerTimeScope.All)
        advanceUntilIdle()

        assertEquals(1, calls.scopes.size)
        assertEquals(1, calls.sessions.size)
    }

    @Test
    fun theReadsRunOnTheInjectedDispatcher() = runTest(main) {
        // A clock of its own, so that nothing on it runs with the main dispatcher's work.
        val held = StandardTestDispatcher(TestCoroutineScheduler())
        val model = PrayerTimeLauncherModel(SavedStateHandle(), calls::activePrayers, calls::items, calls::start, held)

        model.openChoices()
        advanceUntilIdle()

        assertEquals(0, calls.activeReads)
        held.scheduler.advanceUntilIdle()
        advanceUntilIdle()
        assertEquals(PrayerTimeSheet.Choice, model.sheet.value)
    }

    @Test
    fun chooseCardsComesBackFromTheSavedStateAndStartClosesIt() = runTest(main) {
        val savedState = SavedStateHandle()
        model(savedState).chooseCards()
        val restored = model(savedState)

        assertEquals(PrayerTimeSheet.ChooseCards, restored.sheet.value)

        restored.start(PrayerTimeScope.Cards(setOf(1L)))
        advanceUntilIdle()

        assertNull(restored.sheet.value)
        assertEquals(listOf<PrayerTimeScope>(PrayerTimeScope.Cards(setOf(1L))), calls.scopes)
        assertEquals(listOf(PRAYERS), calls.sessions)
    }

    @Test
    fun theOpenSheetAndTheMessageComeBackFromTheSavedState() = runTest(main) {
        val sheetState = SavedStateHandle()
        model(sheetState).openChoices()
        advanceUntilIdle()

        val restored = model(sheetState)

        assertEquals(PrayerTimeSheet.Choice, restored.sheet.value)
        restored.dismissSheet()
        assertNull(model(sheetState).sheet.value)

        val failureState = SavedStateHandle()
        calls.failure = IllegalStateException("The disk is full")
        model(failureState).openChoices()
        advanceUntilIdle()

        assertEquals(PrayerTimeFailure.ReadFailed("The disk is full"), model(failureState).failure.value)
    }
}
