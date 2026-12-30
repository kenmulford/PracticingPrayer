package com.multithreadedllc.prayercards.prayertime

import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayers.samplePrayer
import kotlinx.coroutines.CoroutineDispatcher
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

private val TAGS = listOf(
    PrayerTimeOption(1, "Family", "#B84040", activeCount = 2),
    PrayerTimeOption(2, "Work", "#2E5A9A", activeCount = 1),
)

private val COLLECTIONS = listOf(
    PrayerTimeOption(5, "Church", color = null, activeCount = 3),
    PrayerTimeOption(6, "Friends", color = null, activeCount = 1),
)

/** Stands for the database and the app's session, and records each call. */
private class FakeLauncherCalls {
    var active = PRAYERS
    var found = PRAYERS
    var tags = TAGS
    var collections = COLLECTIONS
    var tagFailure: Exception? = null
    var collectionFailure: Exception? = null
    var tagReads = 0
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

    fun tagOptions(): List<PrayerTimeOption> {
        tagReads++
        tagFailure?.let { throw it }
        return tags
    }

    fun collectionOptions(): List<PrayerTimeOption> {
        collectionFailure?.let { throw it }
        return collections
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

    private fun model(
        savedState: SavedStateHandle = SavedStateHandle(),
        dispatcher: CoroutineDispatcher = io,
    ) = PrayerTimeLauncherModel(
        savedState,
        calls::activePrayers,
        calls::tagOptions,
        calls::collectionOptions,
        calls::items,
        calls::start,
        dispatcher,
    )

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
        val model = model(dispatcher = held)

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

    @Test
    fun theSheetHoldsARowForEachListThatHasSomething() = runTest(main) {
        val both = model()
        both.openChoices()
        advanceUntilIdle()
        assertEquals(PrayerTimeRows(byTags = true, byCollection = true), both.rows.value)

        calls.tags = emptyList()
        val collectionsOnly = model()
        collectionsOnly.openChoices()
        advanceUntilIdle()
        assertEquals(PrayerTimeRows(byTags = false, byCollection = true), collectionsOnly.rows.value)

        calls.tags = TAGS
        calls.collections = emptyList()
        val tagsOnly = model()
        tagsOnly.openChoices()
        advanceUntilIdle()
        assertEquals(PrayerTimeRows(byTags = true, byCollection = false), tagsOnly.rows.value)
    }

    @Test
    fun aRestoredSheetHoldsTheSameRows() = runTest(main) {
        calls.collections = emptyList()
        val savedState = SavedStateHandle()
        model(savedState).openChoices()
        advanceUntilIdle()

        assertEquals(PrayerTimeRows(byTags = true, byCollection = false), model(savedState).rows.value)
    }

    @Test
    fun aFailedTagOrCollectionReadFromTheButtonOpensNoSheet() = runTest(main) {
        calls.tagFailure = IllegalStateException("No tags")
        val tags = model()
        tags.openChoices()
        advanceUntilIdle()
        assertEquals(PrayerTimeFailure.ReadFailed("No tags"), tags.failure.value)
        assertNull(tags.sheet.value)

        calls.tagFailure = null
        calls.collectionFailure = IllegalStateException("No collections")
        val collections = model()
        collections.openChoices()
        advanceUntilIdle()
        assertEquals(PrayerTimeFailure.ReadFailed("No collections"), collections.failure.value)
        assertNull(collections.sheet.value)
    }

    @Test
    fun openingAScreenLoadsItsListAndShowsAFailureThatRetryClears() = runTest(main) {
        calls.tagFailure = IllegalStateException("The disk is full")
        val model = model()

        model.openScreen(PrayerTimeSheet.Tags)
        assertEquals(PrayerTimeSheet.Tags, model.sheet.value)
        assertEquals(ScopeLoad.Loading, model.tags)
        advanceUntilIdle()
        assertEquals(ScopeLoad.Failed("The disk is full"), model.tags)

        calls.tagFailure = null
        model.load(PrayerTimeSheet.Tags)
        advanceUntilIdle()
        assertEquals(ScopeLoad.Loaded(TAGS), model.tags)

        model.openScreen(PrayerTimeSheet.Collection)
        advanceUntilIdle()
        assertEquals(ScopeLoad.Loaded(COLLECTIONS), model.collections)
    }

    @Test
    fun aChoiceThatIsNoLongerListedIsCleared() = runTest(main) {
        val model = model()
        model.openScreen(PrayerTimeSheet.Tags)
        advanceUntilIdle()
        model.toggleTag(1)
        model.toggleTag(2)

        calls.tags = TAGS.drop(1)
        model.load(PrayerTimeSheet.Tags)
        advanceUntilIdle()
        assertEquals(setOf(2L), model.selectedTagIds.value)

        model.openScreen(PrayerTimeSheet.Collection)
        advanceUntilIdle()
        model.chooseCollection(5)
        model.load(PrayerTimeSheet.Collection)
        advanceUntilIdle()
        assertEquals(5L, model.selectedCollectionId.value)

        calls.collections = COLLECTIONS.drop(1)
        model.load(PrayerTimeSheet.Collection)
        advanceUntilIdle()
        assertNull(model.selectedCollectionId.value)
    }

    @Test
    fun aRestoredScreenLoadsItsListAgainAndKeepsTheChoice() = runTest(main) {
        val savedState = SavedStateHandle()
        val first = model(savedState)
        first.openScreen(PrayerTimeSheet.Tags)
        advanceUntilIdle()
        first.toggleTag(2)
        calls.tagReads = 0

        val restored = model(savedState)
        advanceUntilIdle()

        assertEquals(1, calls.tagReads)
        assertEquals(ScopeLoad.Loaded(TAGS), restored.tags)
        assertEquals(setOf(2L), restored.selectedTagIds.value)
    }

    @Test
    fun closingAScreenForgetsWhatWasChosen() = runTest(main) {
        val model = model()
        model.openScreen(PrayerTimeSheet.Tags)
        advanceUntilIdle()
        model.toggleTag(1)
        model.toggleTag(2)
        model.toggleTag(1)
        assertEquals(setOf(2L), model.selectedTagIds.value)
        model.chooseCollection(5)

        model.dismissSheet()

        assertNull(model.sheet.value)
        assertEquals(emptySet<Long>(), model.selectedTagIds.value)
        assertNull(model.selectedCollectionId.value)
    }

    @Test
    fun startByTagsAndByCollectionClosesTheScreenAndStartsOneSession() = runTest(main) {
        val scopes = listOf(PrayerTimeScope.Tags(setOf(1L, 2L)), PrayerTimeScope.Collection(5))
        val model = model()

        scopes.forEach {
            model.openScreen(PrayerTimeSheet.Tags)
            model.start(it)
            model.start(it)
            advanceUntilIdle()
            assertNull(model.sheet.value)
        }

        assertEquals(scopes, calls.scopes)
        assertEquals(listOf(PRAYERS, PRAYERS), calls.sessions)
    }

    @Test
    fun aFailedReadAfterStartGivesItsMessageAndStartsNothing() = runTest(main) {
        val model = model()
        model.openScreen(PrayerTimeSheet.Collection)
        advanceUntilIdle()
        calls.failure = IllegalStateException("The disk is full")

        model.start(PrayerTimeScope.Collection(5))
        advanceUntilIdle()

        assertEquals(PrayerTimeFailure.ReadFailed("The disk is full"), model.failure.value)
        assertNull(model.sheet.value)
        assertEquals(emptyList<List<PrayerListItem>>(), calls.sessions)
    }
}
