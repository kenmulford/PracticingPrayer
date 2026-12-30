package com.multithreadedllc.prayercards.prayertime

import com.multithreadedllc.prayercards.cards.listItem
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayers.samplePrayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

private fun prayer(id: Long, cardId: Long): PrayerListItem {
    val sample = samplePrayer(id, "Prayer $id", "Card $cardId")
    return sample.copy(record = sample.record.copy(prayerCardId = cardId))
}

private val COLLECTIONS = CardList(
    listOf(
        CardSection(boxId = 1, box = null, cards = listOf(listItem("Card 1", id = 1))),
        CardSection(boxId = 2, box = null, cards = listOf(listItem("Card 2", id = 2))),
    ),
    totalMatchCount = 2,
)

// The second collection's prayer is ahead of the first's, so that the listed and collection orders differ.
private val LISTED = listOf(prayer(2, cardId = 2), prayer(1, cardId = 1))

@OptIn(ExperimentalCoroutinesApi::class)
class PrayerTimeStartTests {
    private val main = StandardTestDispatcher()

    // A second dispatcher on the same clock, so that a move to it is a real dispatch.
    private val io = StandardTestDispatcher(main.scheduler)

    private var found = LISTED
    private var failure: Exception? = null
    private val reads = mutableListOf<Pair<PrayerTimeScope, ConfidentialSession>>()
    private val confidential =
        ConfidentialSession({ DeviceOwnerAuthOutcome.Failed }, CoroutineScope(main)) {}
    private val sessions = mutableListOf<PrayerSession>()

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    private fun model() = PrayerTimeStartModel(
        session = confidential,
        items = { scope, session, _ ->
            reads += scope to session
            failure?.let { throw it }
            found
        },
        startSession = { items, keepsOrder ->
            sessions += checkNotNull(
                PrayerSession.of(
                    items = items,
                    cardList = COLLECTIONS,
                    recordPrayed = {},
                    markAnswered = {},
                    markActive = {},
                    reconcile = {},
                    scope = CoroutineScope(io),
                    ioDispatcher = io,
                    keepsOrder = keepsOrder,
                ),
            )
        },
        dispatcher = io,
    )

    private fun prayed() = sessions.single().items.map { it.record.id }

    @Test
    fun aStartAsksWithTheSessionForItsScopeAndOpensASessionOnWhatItFinds() = runTest(main) {
        val model = model()

        model.start(PrayerTimeScope.Collection(7))
        advanceUntilIdle()

        assertEquals(listOf(PrayerTimeScope.Collection(7) to confidential), reads)
        assertEquals(1, sessions.size)
        assertNull(model.failure.value)
    }

    @Test
    fun aSessionFromItsBeenAWhileKeepsTheListsOrder() = runTest(main) {
        model().start(PrayerTimeScope.Overdue(listOf(2, 1)))
        advanceUntilIdle()

        assertEquals(listOf(2L, 1L), prayed())
    }

    @Test
    fun aSessionFromPrayersRunsByCollection() = runTest(main) {
        model().start(PrayerTimeScope.Prayers(listOf(2, 1)))
        advanceUntilIdle()

        assertEquals(listOf(1L, 2L), prayed())
    }

    @Test
    fun aReadThatFindsNoPrayerOpensNothingAndReportsNothing() = runTest(main) {
        found = emptyList()
        val model = model()

        model.start(PrayerTimeScope.All)
        advanceUntilIdle()

        assertEquals(emptyList<PrayerSession>(), sessions)
        assertNull(model.failure.value)
    }

    @Test
    fun aFailedReadGivesItsMessageUntilItIsDismissed() = runTest(main) {
        failure = IllegalStateException("The disk is full")
        val model = model()

        model.start(PrayerTimeScope.All)
        advanceUntilIdle()

        assertEquals(PrayerTimeFailure.ReadFailed("The disk is full"), model.failure.value)
        assertEquals(emptyList<PrayerSession>(), sessions)

        model.dismissFailure()
        assertNull(model.failure.value)
    }

    @Test
    fun anErrorWithNoMessageIsStillReported() = runTest(main) {
        failure = IllegalStateException()
        val model = model()

        model.start(PrayerTimeScope.All)
        advanceUntilIdle()

        assertEquals(PrayerTimeFailure.ReadFailed(null), model.failure.value)
    }

    @Test
    fun aCheckThatRevealsNothingSaysThereIsNothingToPray() = runTest(main) {
        failure = PrayerTimeLauncherError.NoActivePrayers()
        val model = model()

        model.start(PrayerTimeScope.Collection(7))
        advanceUntilIdle()

        assertEquals(PrayerTimeFailure.NothingToPray, model.failure.value)
        assertEquals(emptyList<PrayerSession>(), sessions)
    }

    @Test
    fun aSecondStartWhileOneReadsIsIgnored() = runTest(main) {
        val model = model()

        model.start(PrayerTimeScope.All)
        model.start(PrayerTimeScope.All)
        advanceUntilIdle()

        assertEquals(1, reads.size)
        assertEquals(1, sessions.size)
    }

    @Test
    fun aStartAfterOneHasFinishedReadsAgain() = runTest(main) {
        val model = model()

        model.start(PrayerTimeScope.All)
        advanceUntilIdle()
        model.start(PrayerTimeScope.All)
        advanceUntilIdle()

        assertEquals(2, reads.size)
    }
}
