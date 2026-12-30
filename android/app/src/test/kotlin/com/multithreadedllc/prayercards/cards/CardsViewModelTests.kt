package com.multithreadedllc.prayercards.cards

import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private data class CardsRead(val searchText: String, val isSessionUnlocked: Boolean = false)

/** A list that tells which read gave it, with [count] cards as far as the screen asks. */
private fun listOfBox(boxId: Long, count: Int = 1) =
    CardList(listOf(CardSection(boxId, box = null, cards = emptyList())), totalMatchCount = count)

/** Stands for the database, and records each read of it. */
private class FakeCards {
    val reads = mutableListOf<CardsRead>()
    var lists: (String) -> CardList = { listOfBox(1) }
    var failure: Exception? = null

    /** Runs inside a read, before it returns. */
    var duringRead: (String) -> Unit = {}

    fun read(searchText: String, isSessionUnlocked: Boolean): CardList {
        reads += CardsRead(searchText, isSessionUnlocked)
        val result = lists(searchText)
        val error = failure
        duringRead(searchText)
        error?.let { throw it }
        return result
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CardsViewModelTests {
    private val main = StandardTestDispatcher()

    // A second dispatcher on the same clock, so that a move to it is a real dispatch.
    private val io = StandardTestDispatcher(main.scheduler)
    private val store = FakeCards()

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    private fun model(savedState: SavedStateHandle = SavedStateHandle()) =
        CardsViewModel(savedState, store::read, io)

    private fun TestScope.loaded(): CardsViewModel {
        val model = model()
        advanceUntilIdle()
        store.reads.clear()
        return model
    }

    private val CardsViewModel.shown: CardsState.Loaded
        get() = state.value as CardsState.Loaded

    @Test
    fun theFirstReadHasNoSearchAndTheSessionLocked() = runTest(main) {
        val model = model()
        assertEquals(CardsState.Loading, model.state.value)

        advanceUntilIdle()

        assertEquals(listOf(CardsRead("")), store.reads)
        assertEquals(CardsState.Loaded(listOfBox(1), query = ""), model.state.value)
        assertFalse(model.shown.isSearch)
    }

    @Test
    fun aFailedReadGivesTheErrorStateAndRetryReadsTheTextInTheFieldAgain() = runTest(main) {
        store.failure = IllegalStateException("closed")
        val model = model()
        advanceUntilIdle()
        assertEquals(CardsState.Failed, model.state.value)
        model.search("peace")
        advanceUntilIdle()
        store.reads.clear()

        store.failure = null
        model.reload()
        advanceUntilIdle()

        assertEquals(listOf(CardsRead("peace")), store.reads)
        assertEquals(CardsState.Loaded(listOfBox(1), query = "peace"), model.state.value)
    }

    @Test
    fun aSearchWithAndWithoutAMatchCarriesTheQueryItAnswers() = runTest(main) {
        store.lists = { if (it == "zzz") listOfBox(1, count = 0) else listOfBox(2, count = 3) }
        val model = loaded()

        model.search("amy")
        advanceUntilIdle()
        assertEquals(CardsState.Loaded(listOfBox(2, count = 3), query = "amy"), model.state.value)
        assertTrue(model.shown.isSearch)

        model.search("zzz")
        advanceUntilIdle()
        assertEquals(CardsState.Loaded(listOfBox(1, count = 0), query = "zzz"), model.state.value)
        assertTrue(model.shown.isSearch)
        assertEquals("zzz", model.searchText)
    }

    @Test
    fun textOfOnlySpacesIsNoSearch() = runTest(main) {
        val model = loaded()

        for (blank in listOf("   ", "\u00A0\u2003", "")) {
            model.search(blank)
            advanceUntilIdle()
            assertFalse(model.shown.isSearch)
        }
    }

    @Test
    fun aNewerSearchReplacesAnOlderOne() = runTest(main) {
        val model = loaded()
        val seen = mutableListOf<CardsState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(seen) }
        // The person types while the read of the first letter is still running.
        store.duringRead = { if (it == "a") model.search("ab") }

        model.search("a")
        advanceUntilIdle()

        assertEquals(listOf("", "ab"), seen.map { (it as CardsState.Loaded).query })
    }

    @Test
    fun anOlderReadThatFailsGivesNoErrorState() = runTest(main) {
        val model = loaded()
        val seen = mutableListOf<CardsState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(seen) }
        store.failure = IllegalStateException("late")
        store.duringRead = {
            if (it == "a") {
                store.failure = null
                model.search("ab")
            }
        }

        model.search("a")
        advanceUntilIdle()

        assertFalse(CardsState.Failed in seen)
        assertEquals("ab", model.shown.query)
    }

    @Test
    fun aLaterReadKeepsTheShownRowsUntilItsResultArrives() = runTest(main) {
        val model = loaded()
        store.lists = { listOfBox(2) }

        model.reload()
        assertEquals(listOfBox(1), model.shown.list)
        advanceUntilIdle()

        assertEquals(listOfBox(2), model.shown.list)
    }

    @Test
    fun aCancelledReadIsNotAnError() = runTest(main) {
        store.failure = CancellationException("left")
        val model = model()

        advanceUntilIdle()

        assertEquals(CardsState.Loading, model.state.value)
    }

    @Test
    fun theSearchTextSurvivesProcessDeath() = runTest(main) {
        val savedState = SavedStateHandle()
        model(savedState).search("amy")
        advanceUntilIdle()
        store.reads.clear()

        val restored = model(savedState)
        advanceUntilIdle()

        assertEquals("amy", restored.searchText)
        assertEquals("amy", restored.shown.query)
        assertEquals(listOf(CardsRead("amy")), store.reads)
    }
}
