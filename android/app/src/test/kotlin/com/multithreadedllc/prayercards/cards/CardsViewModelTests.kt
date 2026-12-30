package com.multithreadedllc.prayercards.cards

import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListFilter
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private data class CardsRead(
    val searchText: String,
    val isSessionUnlocked: Boolean = false,
    val tagIds: Set<Long> = emptySet(),
)

private fun tag(id: Long) =
    PrayerTagRecord(id, "Tag $id", color = null, isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)

/** A list that tells which read gave it, with [count] cards as far as the screen asks. */
private fun listOfBox(boxId: Long, count: Int = 1) =
    CardList(listOf(CardSection(boxId, box = null, cards = emptyList())), totalMatchCount = count)

internal class MemoryKeyValueStore : KeyValueStore {
    val values = mutableMapOf<String, Any>()

    override fun get(key: String): Any? = values[key]

    override fun putBoolean(key: String, value: Boolean) {
        values[key] = value
    }

    override fun putInt(key: String, value: Int) {
        values[key] = value
    }

    override fun putString(key: String, value: String) {
        values[key] = value
    }
}

/** Stands for the database, and records each read of it. */
private class FakeCards {
    val reads = mutableListOf<CardsRead>()
    var lists: (String) -> CardList = { listOfBox(1) }
    var failure: Exception? = null

    /** Runs inside a read, before it returns. */
    var duringRead: (String) -> Unit = {}

    /** The session of each tag read. */
    val tagReads = mutableListOf<Boolean>()
    var tags = emptyList<PrayerTagRecord>()
    var tagFailure: Exception? = null

    fun readTags(isSessionUnlocked: Boolean): List<PrayerTagRecord> {
        tagReads += isSessionUnlocked
        tagFailure?.let { throw it }
        return tags
    }

    fun read(filter: CardListFilter, isSessionUnlocked: Boolean): CardList {
        val searchText = filter.searchText
        reads += CardsRead(searchText, isSessionUnlocked, filter.tagIds)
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

    /** What the owner check answers, held until it is completed. */
    private var owner = CompletableDeferred(DeviceOwnerAuthOutcome.Success)
    private val prompts = mutableListOf<Int>()
    private val session = ConfidentialSession(
        authenticator = { reason ->
            prompts += reason
            owner.await()
        },
        scope = CoroutineScope(main),
        announce = {},
    )

    private fun model(savedState: SavedStateHandle = SavedStateHandle()) =
        CardsViewModel(savedState, store::read, store::readTags, AppPreferences(MemoryKeyValueStore()), session, io)

    private fun TestScope.unlock() {
        session.toggle()
        advanceUntilIdle()
    }

    private fun TestScope.loaded(savedState: SavedStateHandle = SavedStateHandle()): CardsViewModel {
        val model = model(savedState)
        advanceUntilIdle()
        store.reads.clear()
        return model
    }

    private val CardsViewModel.shown: CardsState.Loaded
        get() = state.value.rows as CardsState.Loaded

    @Test
    fun theFirstReadHasNoSearchAndTheSessionLocked() = runTest(main) {
        val model = model()
        assertEquals(CardsState.Loading, model.state.value.rows)

        advanceUntilIdle()

        assertEquals(listOf(CardsRead("")), store.reads)
        assertEquals(CardsState.Loaded(listOfBox(1), query = ""), model.state.value.rows)
        assertFalse(model.shown.isSearch)
    }

    @Test
    fun aFailedReadGivesTheErrorStateAndRetryReadsTheTextInTheFieldAgain() = runTest(main) {
        store.failure = IllegalStateException("closed")
        val model = model()
        advanceUntilIdle()
        assertEquals(CardsState.Failed, model.state.value.rows)
        model.search("peace")
        advanceUntilIdle()
        store.reads.clear()

        store.failure = null
        model.reload()
        advanceUntilIdle()

        assertEquals(listOf(CardsRead("peace")), store.reads)
        assertEquals(CardsState.Loaded(listOfBox(1), query = "peace"), model.state.value.rows)
    }

    @Test
    fun aSearchWithAndWithoutAMatchCarriesTheQueryItAnswers() = runTest(main) {
        store.lists = { if (it == "zzz") listOfBox(1, count = 0) else listOfBox(2, count = 3) }
        val model = loaded()

        model.search("amy")
        advanceUntilIdle()
        assertEquals(CardsState.Loaded(listOfBox(2, count = 3), query = "amy"), model.state.value.rows)
        assertTrue(model.shown.isSearch)

        model.search("zzz")
        advanceUntilIdle()
        assertEquals(CardsState.Loaded(listOfBox(1, count = 0), query = "zzz"), model.state.value.rows)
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
        val seen = mutableListOf<CardsUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(seen) }
        // The person types while the read of the first letter is still running.
        store.duringRead = { if (it == "a") model.search("ab") }

        model.search("a")
        advanceUntilIdle()

        assertEquals(listOf("", "ab"), seen.map { (it.rows as CardsState.Loaded).query })
    }

    @Test
    fun anOlderReadThatFailsGivesNoErrorState() = runTest(main) {
        val model = loaded()
        val seen = mutableListOf<CardsUiState>()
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

        assertFalse(seen.any { it.rows == CardsState.Failed })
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

        assertEquals(CardsState.Loading, model.state.value.rows)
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

    @Test
    fun theChosenTagIdsArePassedToEachReadWithTheSearchText() = runTest(main) {
        store.tags = listOf(tag(1), tag(2))
        val model = loaded()

        model.selectTags(setOf(1))
        advanceUntilIdle()
        assertTrue(model.shown.isNarrowed)
        assertFalse(model.shown.isSearch)
        model.search("amy")
        advanceUntilIdle()
        model.selectTags(setOf(1, 2))
        advanceUntilIdle()

        assertEquals(
            listOf(
                CardsRead("", tagIds = setOf(1)),
                CardsRead("amy", tagIds = setOf(1)),
                CardsRead("amy", tagIds = setOf(1, 2)),
            ),
            store.reads,
        )
        assertEquals(CardsState.Loaded(listOfBox(1), "amy", setOf(1, 2)), model.state.value.rows)
        assertEquals(setOf(1L, 2L), model.state.value.selectedTagIds)
    }

    @Test
    fun clearingTheFilterReadsTheCollectionsAgain() = runTest(main) {
        store.tags = listOf(tag(1))
        val model = loaded()
        model.selectTags(setOf(1))
        advanceUntilIdle()
        store.reads.clear()

        model.selectTags(emptySet())
        advanceUntilIdle()

        assertEquals(listOf(CardsRead("")), store.reads)
        assertFalse(model.shown.isNarrowed)
    }

    @Test
    fun eachReloadReadsTheTagsLockedAndDropsADeletedOne() = runTest(main) {
        store.tags = listOf(tag(1), tag(2))
        val model = loaded()
        assertEquals(store.tags, model.state.value.tags)
        model.selectTags(setOf(1, 2))
        advanceUntilIdle()

        store.tags = listOf(tag(2))
        model.reload()
        advanceUntilIdle()

        assertEquals(listOf(false, false), store.tagReads)
        assertEquals(setOf(2L), model.state.value.selectedTagIds)
        assertEquals(CardsRead("", tagIds = setOf(2)), store.reads.last())

        store.tags = emptyList()
        model.reload()
        advanceUntilIdle()

        assertEquals(emptySet<Long>(), model.state.value.selectedTagIds)
        assertEquals(CardsRead(""), store.reads.last())
    }

    @Test
    fun restoredChoicesStayAndReadTheListBeforeTheFirstTagReadReturns() = runTest(main) {
        store.tags = listOf(tag(1), tag(2))
        val savedState = SavedStateHandle()
        loaded(savedState).selectTags(setOf(2))
        advanceUntilIdle()
        store.reads.clear()

        val restored = model(savedState)
        assertEquals(setOf(2L), restored.state.value.selectedTagIds)
        assertEquals(emptyList<PrayerTagRecord>(), restored.state.value.tags)
        advanceUntilIdle()

        assertEquals(listOf(CardsRead("", tagIds = setOf(2))), store.reads)
        assertEquals(setOf(2L), restored.state.value.selectedTagIds)
    }

    @Test
    fun aFailedTagReadDropsEveryChoiceAndShowsTheCollections() = runTest(main) {
        store.tags = listOf(tag(1))
        val model = loaded()
        model.selectTags(setOf(1))
        advanceUntilIdle()

        store.tagFailure = IllegalStateException()
        model.reload()
        advanceUntilIdle()

        assertEquals(emptyList<PrayerTagRecord>(), model.state.value.tags)
        assertEquals(emptySet<Long>(), model.state.value.selectedTagIds)
        assertFalse(model.shown.isNarrowed)
    }

    @Test
    fun aRetryOfAFailedFilteredReadUsesTheSameTags() = runTest(main) {
        store.tags = listOf(tag(1))
        val model = loaded()
        store.failure = IllegalStateException()
        model.selectTags(setOf(1))
        advanceUntilIdle()
        assertEquals(CardsState.Failed, model.state.value.rows)
        store.reads.clear()

        store.failure = null
        model.reload()
        advanceUntilIdle()

        assertEquals(listOf(CardsRead("", tagIds = setOf(1))), store.reads)
        assertEquals(setOf(1L), model.shown.tagIds)
    }

    @Test
    fun anUnlockReadsTheListAndTheTagsAgainWithTheSameSearchAndTags() = runTest(main) {
        store.tags = listOf(tag(1))
        val model = loaded()
        model.selectTags(setOf(1))
        model.search("amy")
        advanceUntilIdle()
        store.reads.clear()
        assertFalse(model.state.value.isSessionUnlocked)

        unlock()

        assertEquals(listOf(CardsRead("amy", isSessionUnlocked = true, tagIds = setOf(1))), store.reads)
        assertTrue(store.tagReads.last())
        assertTrue(model.state.value.isSessionUnlocked)
        assertTrue(model.shown.isSessionUnlocked)
        assertEquals("amy", model.searchText)
        assertEquals(setOf(1L), model.state.value.selectedTagIds)
    }

    @Test
    fun aLockDropsTheUnlockedRowsBeforeTheLockedReadReturns() = runTest(main) {
        val model = loaded()
        unlock()
        var duringLockedRead: CardsState? = null
        store.duringRead = { duringLockedRead = model.state.value.rows }

        session.relock()
        advanceUntilIdle()

        assertEquals(CardsState.Loading, duringLockedRead)
        assertFalse(model.shown.isSessionUnlocked)
        assertFalse(model.state.value.isSessionUnlocked)
    }

    @Test
    fun anUnlockedReadThatReturnsAfterALockIsDropped() = runTest(main) {
        val model = loaded()
        val seen = mutableListOf<CardsUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(seen) }
        store.duringRead = { if (store.reads.last().isSessionUnlocked) session.relock() }

        unlock()

        assertFalse(seen.any { (it.rows as? CardsState.Loaded)?.isSessionUnlocked == true })
        assertFalse(model.shown.isSessionUnlocked)
    }

    @Test
    fun aFailedReadAfterALockShowsTheErrorStateAndNoUnlockedRow() = runTest(main) {
        val model = loaded()
        unlock()
        store.failure = IllegalStateException("closed")

        session.relock()
        advanceUntilIdle()

        assertEquals(CardsState.Failed, model.state.value.rows)
    }

    @Test
    fun aTapOnALockedCollectionOpensItOnceAfterTheUnlock() = runTest(main) {
        val model = loaded()
        owner = CompletableDeferred()

        model.protectedOpen.ask(2, R.string.open_protected_collection)
        model.protectedOpen.ask(2, R.string.open_protected_collection)
        advanceUntilIdle()
        assertNull(model.protectedOpen.id.value)
        owner.complete(DeviceOwnerAuthOutcome.Success)
        advanceUntilIdle()

        assertEquals(listOf(R.string.open_protected_collection), prompts)
        assertEquals(2L, model.protectedOpen.id.value)
        model.protectedOpen.opened()
        assertNull(model.protectedOpen.id.value)
    }

    @Test
    fun aFailedUnlockOpensNothingAndKeepsTheRows() = runTest(main) {
        val model = loaded()
        model.search("amy")
        advanceUntilIdle()
        val before = model.state.value
        owner = CompletableDeferred(DeviceOwnerAuthOutcome.Failed)
        store.reads.clear()

        model.protectedOpen.ask(2, R.string.open_protected_collection)
        advanceUntilIdle()

        assertNull(model.protectedOpen.id.value)
        assertEquals(before, model.state.value)
        assertEquals("amy", model.searchText)
        assertEquals(emptyList<CardsRead>(), store.reads)
    }
}
