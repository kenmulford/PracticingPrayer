package com.multithreadedllc.prayercards.collections

import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private fun item(id: Long, mode: CardProtectionMode) = CardListItem(
    card = PrayerCardRecord(
        id = id,
        title = "Card $id",
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        isFavorite = false,
        isSystem = false,
        isImported = false,
        protectionMode = mode,
        boxId = null,
        preArchiveBoxId = null,
        systemKey = null,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    activePrayerCount = 0,
    previewTitles = emptyList(),
    hasAnsweredPrayers = false,
    isMasked = mode != CardProtectionMode.Unprotected,
)

private val church = collection(1, "church")
private val family = collection(2, "Family")
private val system = collection(3, "System", isSystem = true)
private val barred = collection(4, "Barred", protectAllCards = true, mode = CardProtectionMode.LockedVisible)
private val unseen = collection(5, "Unseen", protectAllCards = true, mode = CardProtectionMode.Hidden)

/** Stands for the database, and records each read of it. */
private class FakeCollectionList {
    var collections = listOf(church, family, system)

    /** The protection of each card, by the collection it is in. Zero is Loose Cards. */
    var cards = mapOf<Long, List<CardProtectionMode>>()
    var collectionsFailure: Exception? = null
    var cardsFailure: Exception? = null
    var reads = 0

    /** The session flag of each read of the cards. */
    val sessions = mutableListOf<Boolean>()

    /** Runs inside a read, before it returns or fails. */
    var duringRead: () -> Unit = {}

    fun readCollections(): List<CardBoxRecord> {
        reads++
        collectionsFailure?.let { throw it }
        return collections
    }

    /** As `cardList` does while locked, a Hidden card is left out and a Locked one is listed masked. */
    fun readCards(isSessionUnlocked: Boolean): CardList {
        sessions += isSessionUnlocked
        val failure = cardsFailure
        val sections = cards.map { (boxId, modes) ->
            val listed = modes.filter { isSessionUnlocked || it != CardProtectionMode.Hidden }
            CardSection(boxId, box = null, cards = listed.mapIndexed { index, mode -> item(index + 1L, mode) })
        }
        duringRead()
        failure?.let { throw it }
        return CardList(sections, totalMatchCount = sections.sumOf { it.cards.size })
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionsViewModelTests {
    @get:Rule
    internal val main = MainDispatcherRule()

    private val store = FakeCollectionList()

    // A second dispatcher on the same clock, so that a move to it is a real dispatch.
    private val io by lazy { StandardTestDispatcher(main.dispatcher.scheduler) }

    private val owner by lazy { TestSession(main) }
    private val session get() = owner.session

    private fun model(dispatcher: CoroutineDispatcher = io) =
        CollectionsViewModel(store::readCollections, store::readCards, session, dispatcher)

    private fun TestScope.loaded(): CollectionsViewModel = model().also { advanceUntilIdle() }

    private val CollectionsViewModel.shown: CollectionsState.Loaded
        get() = state.value as CollectionsState.Loaded

    private val CollectionsViewModel.names: List<String>
        get() = shown.collections.map { it.name }

    private fun TestScope.record(model: CollectionsViewModel): List<CollectionsState> {
        val seen = mutableListOf<CollectionsState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.toList(seen) }
        return seen
    }

    @Test
    fun theFirstReadIsMadeWithTheSessionLockedAndShowsLoadingUntilItReturns() = runTest(main.dispatcher) {
        val model = model()
        assertEquals(CollectionsState.Loading, model.state.value)

        advanceUntilIdle()

        assertEquals(listOf(false), store.sessions)
        assertEquals(listOf("church", "Family", "System"), model.names)
    }

    @Test
    fun theRowsKeepTheOrderOfTheStoreAndLooseCardsHasNone() = runTest(main.dispatcher) {
        store.collections = listOf(family, church, system)
        store.cards = mapOf(0L to listOf(CardProtectionMode.Unprotected))

        val model = loaded()

        assertEquals(listOf("Family", "church", "System"), model.names)
    }

    @Test
    fun aCountHoldsLockedCardsAndNoHiddenOnes() = runTest(main.dispatcher) {
        store.cards = mapOf(
            church.id to listOf(
                CardProtectionMode.Unprotected,
                CardProtectionMode.LockedVisible,
                CardProtectionMode.Hidden,
            ),
        )

        val model = loaded()

        assertEquals(2, model.shown.counts[church.id])
        assertEquals(null, model.shown.counts[family.id])
    }

    @Test
    fun aLockedCollectionIsMarkedWithItsCountAndAHiddenOneIsLeftOut() = runTest(main.dispatcher) {
        store.collections = listOf(barred, church, unseen, system)
        store.cards = mapOf(barred.id to listOf(CardProtectionMode.Unprotected))

        val model = loaded()

        assertEquals(listOf("Barred", "church", "System"), model.names)
        assertEquals(listOf(true, false, false), model.shown.collections.map { it.isLocked })
        assertEquals(1, model.shown.counts[barred.id])
    }

    @Test
    fun aPersonWhoseOnlyCollectionIsHiddenHasNoneListed() = runTest(main.dispatcher) {
        store.collections = listOf(unseen, system)

        val model = loaded()

        assertEquals(listOf("System"), model.names)
        assertTrue(model.shown.collections.all { it.box.isSystem })
    }

    @Test
    fun aFailedReadOfTheCollectionsShowsNoListAndARetryReadsAgain() = runTest(main.dispatcher) {
        store.collectionsFailure = IllegalStateException()
        val model = loaded()
        assertEquals(CollectionsState.Failed, model.state.value)

        store.collectionsFailure = null
        model.reload()
        advanceUntilIdle()

        assertEquals(listOf("church", "Family", "System"), model.names)
    }

    @Test
    fun aFailedReadOfTheCardsShowsNoPartialList() = runTest(main.dispatcher) {
        store.cardsFailure = IllegalStateException()
        val model = loaded()
        assertEquals(CollectionsState.Failed, model.state.value)

        store.cardsFailure = null
        model.reload()
        advanceUntilIdle()

        assertEquals(listOf("church", "Family", "System"), model.names)
    }

    @Test
    fun aLaterReadKeepsTheShownRowsUntilItReturns() = runTest(main.dispatcher) {
        val model = loaded()
        store.collections = listOf(family)

        model.reload()
        assertEquals(listOf("church", "Family", "System"), model.names)
        advanceUntilIdle()

        assertEquals(listOf("Family"), model.names)
        assertEquals(2, store.reads)
    }

    @Test
    fun theReadRunsOnTheInjectedDispatcher() = runTest(main.dispatcher) {
        // A clock of its own, so that nothing on it runs with the main dispatcher's work.
        val other = StandardTestDispatcher(TestCoroutineScheduler())
        val model = model(other)
        advanceUntilIdle()
        assertEquals(0, store.reads)

        other.scheduler.advanceUntilIdle()
        advanceUntilIdle()

        assertEquals(listOf("church", "Family", "System"), model.names)
    }

    @Test
    fun theRowsOfAnOlderReadNeverReplaceTheNewerOnes() = runTest(main.dispatcher) {
        val model = loaded()
        val seen = record(model)
        val older = listOf(collection(8, "Older"))
        val newer = listOf(collection(9, "Newer"))
        store.collections = older
        // A second read is asked for while the first of the two is still running.
        store.duringRead = {
            if (store.collections == older) {
                store.collections = newer
                model.reload()
            }
        }

        model.reload()
        advanceUntilIdle()

        assertTrue(
            "$seen",
            seen.filterIsInstance<CollectionsState.Loaded>().none { state -> state.collections.any { it.id == 8L } },
        )
        assertEquals(listOf("Newer"), model.names)
    }

    @Test
    fun anOlderReadThatFailsSaysNothing() = runTest(main.dispatcher) {
        val model = loaded()
        val seen = record(model)
        store.cardsFailure = IllegalStateException()
        store.duringRead = {
            if (store.cardsFailure != null) {
                store.cardsFailure = null
                model.reload()
            }
        }

        model.reload()
        advanceUntilIdle()

        assertTrue("$seen", seen.none { it == CollectionsState.Failed })
    }

    private val everything = listOf(barred, church, unseen, system)

    private fun seedProtected() {
        store.collections = everything
        store.cards = mapOf(
            barred.id to listOf(CardProtectionMode.Unprotected),
            church.id to listOf(CardProtectionMode.Unprotected, CardProtectionMode.Hidden),
            unseen.id to listOf(CardProtectionMode.Unprotected),
        )
    }

    @Test
    fun whileUnlockedEveryCollectionIsListedWithNoLockAndHiddenCardsCounted() = runTest(main.dispatcher) {
        seedProtected()
        owner.unlock()

        val model = loaded()

        assertEquals(listOf("Barred", "church", "Unseen", "System"), model.names)
        assertTrue(model.shown.collections.none { it.isLocked })
        assertEquals(2, model.shown.counts[church.id])
        assertEquals(listOf(true), store.sessions)
    }

    @Test
    fun aLockAndAnUnlockEachReadAgain() = runTest(main.dispatcher) {
        seedProtected()
        val model = loaded()

        owner.unlock()
        advanceUntilIdle()
        assertEquals(listOf("Barred", "church", "Unseen", "System"), model.names)
        session.relock()
        advanceUntilIdle()

        assertEquals(listOf("Barred", "church", "System"), model.names)
        assertEquals(1, model.shown.counts[church.id])
        assertEquals(listOf(false, true, false), store.sessions)
    }

    @Test
    fun aLockDropsTheUnlockedRowsBeforeTheLockedReadReturns() = runTest(main.dispatcher) {
        seedProtected()
        owner.unlock()
        // A clock of its own, so that the locked read waits.
        val slow = StandardTestDispatcher(TestCoroutineScheduler())
        val model = model(slow)
        advanceUntilIdle()
        slow.scheduler.advanceUntilIdle()
        advanceUntilIdle()
        assertEquals(listOf("Barred", "church", "Unseen", "System"), model.names)

        session.relock()
        advanceUntilIdle()

        assertEquals(CollectionsState.Loading, model.state.value)
    }

    @Test
    fun aLockedReadThatFailsShowsNothingReadUnlocked() = runTest(main.dispatcher) {
        seedProtected()
        owner.unlock()
        val model = loaded()
        store.cardsFailure = IllegalStateException()

        session.relock()
        advanceUntilIdle()

        assertEquals(CollectionsState.Failed, model.state.value)
    }

    @Test
    fun anUnlockedReadThatReturnsLateIsDropped() = runTest(main.dispatcher) {
        seedProtected()
        val model = loaded()
        val seen = record(model)
        store.duringRead = {
            if (store.sessions.last()) session.relock()
        }

        owner.unlock()
        advanceUntilIdle()

        assertTrue(
            "$seen",
            seen.filterIsInstance<CollectionsState.Loaded>()
                .none { state -> state.collections.any { it.id == unseen.id } },
        )
        assertEquals(listOf("Barred", "church", "System"), model.names)
    }
}
