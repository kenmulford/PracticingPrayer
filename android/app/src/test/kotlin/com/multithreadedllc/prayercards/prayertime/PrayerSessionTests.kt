package com.multithreadedllc.prayercards.prayertime

import com.multithreadedllc.prayercards.collections.collection
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayers.samplePrayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun prayer(id: Long, card: Long, cardTitle: String = "Card $card"): PrayerListItem {
    val item = samplePrayer(id, "Prayer $id", cardTitle)
    return item.copy(record = item.record.copy(prayerCardId = card))
}

private fun section(box: CardBoxRecord?, vararg cardIds: Long) = CardSection(
    boxId = box?.id ?: 0,
    box = box,
    cards = cardIds.map { id ->
        CardListItem(
            card = PrayerCardRecord(
                id = id,
                title = "Card $id",
                canNotify = false,
                prayerFrequency = PrayerFrequency.Weekly,
                isAnswered = false,
                isFavorite = false,
                isSystem = false,
                isImported = false,
                protectionMode = CardProtectionMode.Unprotected,
                boxId = box?.id ?: 0,
                preArchiveBoxId = null,
                systemKey = null,
                createdAtTicks = 0,
                updatedAtTicks = 0,
            ),
            activePrayerCount = null,
            previewTitles = emptyList(),
            hasAnsweredPrayers = null,
            isMasked = false,
        )
    },
)

private fun list(vararg sections: CardSection) = CardList(sections.toList(), sections.sumOf { it.cards.size })

/** Card 1 has two prayers and cards 2 and 3 have one each, all in Loose Cards. */
private val THREE_CARDS = listOf(prayer(11, 1), prayer(12, 1), prayer(21, 2), prayer(31, 3))

internal class PrayerSessionTests {
    private val dispatcher = StandardTestDispatcher()
    private val records = mutableListOf<List<Long>>()
    private var writeFailure: Exception? = null

    private fun session(
        items: List<PrayerListItem> = THREE_CARDS,
        cards: CardList = list(),
        keepsOrder: Boolean = false,
        restoring: PrayerSessionSnapshot? = null,
    ) = PrayerSession.of(
        items = items,
        cardList = cards,
        recordPrayed = { ids ->
            writeFailure?.let { throw it }
            records += ids
        },
        scope = CoroutineScope(dispatcher),
        ioDispatcher = dispatcher,
        keepsOrder = keepsOrder,
        restoring = restoring,
    )

    private fun idle() = dispatcher.scheduler.advanceUntilIdle()

    private fun PrayerSession.settle(action: PrayerSession.() -> Unit) {
        action()
        idle()
    }

    private val PrayerSession.now get() = state.value

    private val PrayerSession.cardIds get() = now.cards.map { it.id }

    @Test
    fun anEmptyListOpensNoSession() {
        assertNull(session(items = emptyList()))
    }

    @Test
    fun cardsFollowTheirFirstAppearanceAndKeepTheirPrayersInOrder() {
        val session = session(listOf(prayer(31, 3), prayer(11, 1), prayer(32, 3)), keepsOrder = true)!!

        assertEquals(listOf(3L, 1L), session.cardIds)
        assertEquals(listOf(31L, 32L), session.now.card!!.prayers.map { it.record.id })
    }

    @Test
    fun twoCardsWithTheSameNameStaySeparate() {
        val session = session(listOf(prayer(11, 1, "Same"), prayer(21, 2, "Same"), prayer(12, 1, "Same")))!!

        assertEquals(listOf(1L, 2L), session.cardIds)
        assertEquals(listOf(11L, 12L, 21L), session.items.map { it.record.id })
    }

    @Test
    fun cardsRunByCollectionInTheOrderOfTheListAndThenByName() {
        val church = collection(5, "Church")
        val system = collection(2, "System", isSystem = true)
        val cards = list(section(null, 3), section(church, 4, 1), section(system, 2))
        // By card name, as the launcher reads them.
        val items = listOf(prayer(11, 1, "Alpha"), prayer(21, 2, "Bravo"), prayer(31, 3, "Mike"), prayer(41, 4, "Zulu"))

        val session = session(items, cards)!!

        assertEquals(listOf(3L, 1L, 4L, 2L), session.cardIds)
        assertEquals(listOf(null, "Church", "Church", "System"), session.now.cards.map { it.collection?.name })
    }

    @Test
    fun aSessionThatKeepsItsOrderStillNamesEachCardsCollection() {
        val church = collection(5, "Church")
        val session = session(
            listOf(prayer(21, 2), prayer(11, 1)),
            list(section(church, 2)),
            keepsOrder = true,
        )!!

        assertEquals(listOf(2L, 1L), session.cardIds)
        assertEquals(listOf("Church", null), session.now.cards.map { it.collection?.name })
    }

    @Test
    fun nextRecordsEveryPrayerOfTheCardInOneWriteAndMoves() {
        val session = session()!!

        session.settle { next() }

        assertEquals(listOf(listOf(11L, 12L)), records)
        assertEquals(1, session.now.faceIndex)
        assertEquals(1, session.now.moves)
        assertTrue(session.now.isPrayed(session.now.cards[0]))
        assertFalse(session.now.isPrayed(session.now.cards[1]))
    }

    @Test
    fun aSecondTapWhileAWriteRunsDoesNothing() {
        val session = session()!!

        session.next()
        session.next()
        session.previous()
        session.goTo(2)
        idle()

        assertEquals(listOf(listOf(11L, 12L)), records)
        assertEquals(1, session.now.faceIndex)
    }

    @Test
    fun nextOnTheLastCardShowsTheEndAndThenDoesNothing() {
        val session = session()!!

        repeat(4) { session.settle { next() } }

        assertTrue(session.now.isComplete)
        assertNull(session.now.card)
        assertEquals(3, session.now.faceIndex)
        assertEquals(3, records.size)
        assertTrue(session.now.wasEveryCardShown)
    }

    @Test
    fun previousWritesNothingAndStopsAtTheFirstCard() {
        val session = session()!!
        session.settle { next() }

        session.settle { previous() }
        session.settle { previous() }

        assertEquals(1, records.size)
        assertEquals(0, session.now.faceIndex)
        assertTrue(session.now.isFirst)
        assertEquals(2, session.now.moves)
    }

    @Test
    fun previousFromTheEndGoesBackToTheLastCard() {
        val session = session()!!
        repeat(3) { session.settle { next() } }

        session.settle { previous() }

        assertEquals(3L, session.now.card!!.id)
    }

    @Test
    fun goingForwardRecordsTheCardLeftAndNoneOfThosePassedOver() {
        val session = session()!!

        session.settle { goTo(2) }

        assertEquals(listOf(listOf(11L, 12L)), records)
        assertEquals(3L, session.now.card!!.id)
        assertEquals(1, session.now.moves)
        assertFalse(session.now.isPrayed(session.now.cards[1]))
        assertFalse(session.now.wasEveryCardShown)
    }

    @Test
    fun goingBackToACardRecordsTheCardLeft() {
        val session = session()!!
        session.settle { goTo(2) }

        session.settle { goTo(0) }

        assertEquals(listOf(listOf(11L, 12L), listOf(31L)), records)
        assertEquals(1L, session.now.card!!.id)
    }

    @Test
    fun goingToTheCurrentCardRecordsNothing() {
        val session = session()!!

        session.settle { goTo(0) }

        assertEquals(emptyList<List<Long>>(), records)
        assertEquals(0, session.now.moves)
    }

    @Test
    fun theEndSaysItWasReachedUntilEveryCardHasBeenShown() {
        val session = session()!!
        session.settle { goTo(2) }
        session.settle { next() }
        assertTrue(session.now.isComplete)
        assertFalse(session.now.wasEveryCardShown)

        session.settle { previous() }
        session.settle { goTo(1) }
        session.settle { next() }
        session.settle { next() }

        assertTrue(session.now.isComplete)
        assertTrue(session.now.wasEveryCardShown)
    }

    @Test
    fun aFailedWriteKeepsTheCardAndItsMessage() {
        val session = session()!!
        writeFailure = IllegalStateException("The disk is full")

        session.settle { next() }

        assertEquals(RecordingFailure("The disk is full", target = 1), session.now.recordingFailure)
        assertEquals(0, session.now.faceIndex)
        assertEquals(0, session.now.moves)
        assertFalse(session.now.isPrayed(session.now.cards[0]))
    }

    @Test
    fun tryAgainAsksAgainUntilTheWriteWorksAndThenMovesOn() {
        val session = session()!!
        writeFailure = IllegalStateException("The disk is full")
        session.settle { next() }

        session.settle { tryAgain() }
        assertEquals("The disk is full", session.now.recordingFailure?.message)

        writeFailure = null
        session.settle { tryAgain() }

        assertNull(session.now.recordingFailure)
        assertEquals(listOf(listOf(11L, 12L)), records)
        assertEquals(1, session.now.faceIndex)
    }

    @Test
    fun aFailedWriteOnTheWayToACardGoesThereOnTryAgain() {
        val session = session()!!
        writeFailure = IllegalStateException()
        session.settle { goTo(2) }
        writeFailure = null

        session.settle { tryAgain() }

        assertEquals(3L, session.now.card!!.id)
    }

    @Test
    fun continueWithoutRecordingMakesTheFailedMoveAndWritesNothing() {
        val session = session()!!
        writeFailure = IllegalStateException()
        session.settle { goTo(2) }

        session.settle { continueWithoutRecording() }

        assertEquals(3L, session.now.card!!.id)
        assertEquals(1, session.now.moves)
        assertNull(session.now.recordingFailure)
        assertEquals(emptyList<List<Long>>(), records)
    }

    @Test
    fun dismissingTheFailureStaysOnTheCard() {
        val session = session()!!
        writeFailure = IllegalStateException()
        session.settle { next() }

        session.settle { dismissRecordingFailure() }

        assertNull(session.now.recordingFailure)
        assertEquals(0, session.now.faceIndex)
    }

    @Test
    fun aRestoredSessionShowsItsCardAndKeepsWhatWasShownAndPrayed() {
        val first = session()!!
        first.settle { goTo(2) }
        val snapshot = first.snapshot()
        records.clear()

        val restored = session(first.items, restoring = snapshot)!!

        assertEquals(3L, restored.now.card!!.id)
        assertTrue(restored.now.isPrayed(restored.now.cards[0]))
        restored.settle { next() }
        assertTrue(restored.now.isComplete)
        assertFalse(restored.now.wasEveryCardShown)
    }

    @Test
    fun aRestoredEndKeepsItsLineAndWritesNothing() {
        val first = session()!!
        repeat(3) { first.settle { next() } }
        val snapshot = first.snapshot()
        records.clear()

        val restored = session(first.items, restoring = snapshot)!!
        idle()

        assertTrue(restored.now.isComplete)
        assertTrue(restored.now.wasEveryCardShown)
        assertEquals(emptyList<List<Long>>(), records)
    }

    @Test
    fun aRestoredSessionWhoseCardIsGoneShowsTheFirstCard() {
        val snapshot = PrayerSessionSnapshot(
            prayerIds = listOf(11, 99),
            cardPrayerId = 99,
            shownCardIds = listOf(1),
            recordedIds = emptyList(),
        )

        val restored = session(listOf(prayer(11, 1)), restoring = snapshot)!!

        assertEquals(1L, restored.now.card!!.id)
    }
}
