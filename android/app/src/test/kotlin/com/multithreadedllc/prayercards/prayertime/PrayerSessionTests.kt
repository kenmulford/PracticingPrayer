package com.multithreadedllc.prayercards.prayertime

import androidx.compose.ui.unit.IntSize
import com.multithreadedllc.prayercards.R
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
import com.multithreadedllc.prayercards.prayertime.PrayerSession.BarControl
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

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

/** A card for each count of prayers, numbered from 1, each prayer with the card's number as its tens. */
private fun cardsOf(vararg counts: Int): List<PrayerListItem> = counts.flatMapIndexed { card, count ->
    (1..count).map { prayer((card + 1) * 10L + it, card + 1L) }
}

/** Heights as the screen reports them: with the defaults, a face under its name has `faceHeight - 60`. */
private fun PrayerSession.measured(faceHeight: Int, numberedName: Int = 50) = PrayerSession.FaceMeasurements(
    faceSize = IntSize(440, faceHeight),
    spacing = 10,
    nameHeights = items.associate { it.record.prayerCardId to 50 },
    numberedNameHeights = items.associate { it.record.prayerCardId to numberedName },
    prayerHeights = items.associate { it.record.id to 100 },
)

private fun PrayerSession.regroup(faceHeight: Int) = regroup(measured(faceHeight))

private val PrayerSession.faceIds get() = state.value.faces.map { face -> face.items.map { it.record.id } }

private val PrayerSession.idsOnScreen get() = state.value.face?.items?.map { it.record.id }

/** Card 1 has two prayers and cards 2 and 3 have one each, all in Loose Cards. */
private val THREE_CARDS = listOf(prayer(11, 1), prayer(12, 1), prayer(21, 2), prayer(31, 3))

@OptIn(ExperimentalCoroutinesApi::class)
internal class PrayerSessionTests {
    private val dispatcher = StandardTestDispatcher()
    private val records = mutableListOf<List<Long>>()
    private var writeFailure: Exception? = null
    private var writes = 0
    private val marks = mutableListOf<String>()
    private var markFailure: Exception? = null
    private var rebuilds = 0

    private fun mark(what: String) {
        markFailure?.let { throw it }
        marks += what
    }

    private fun session(
        items: List<PrayerListItem> = THREE_CARDS,
        cards: CardList = list(),
        keepsOrder: Boolean = false,
        restoring: PrayerSessionSnapshot? = null,
        // Apart from the scope's, so that a mark waits as it does off the main thread.
        io: CoroutineDispatcher = dispatcher,
    ) = PrayerSession.of(
        items = items,
        cardList = cards,
        recordPrayed = { ids ->
            writes++
            writeFailure?.let { throw it }
            records += ids
        },
        markAnswered = { mark("answered $it") },
        markActive = { mark("active $it") },
        reconcile = { rebuilds++ },
        scope = CoroutineScope(dispatcher),
        ioDispatcher = io,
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

    private fun pass(seconds: Int) {
        dispatcher.scheduler.advanceTimeBy(seconds * 1_000L)
        dispatcher.scheduler.runCurrent()
    }

    // What the screen runs while the countdown does.
    private fun PrayerSession.runCountdown() {
        CoroutineScope(dispatcher).launch { countDown() }
        dispatcher.scheduler.runCurrent()
    }

    private fun PrayerSession.startAuto() {
        setAuto(true)
        runCountdown()
    }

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
    fun theFaceNextBringsUpIsReadWithNoWriteAndTheLastFaceHasNone() {
        val session = session()!!
        val before = session.now

        assertEquals(session.now.faces[1], session.now.nextFace)
        assertEquals(before, session.now)

        repeat(2) { session.settle { next() } }
        assertNull(session.now.nextFace)

        session.settle { next() }
        assertNull(session.now.nextFace)
        assertEquals(3, writes)

        assertNull(session(listOf(prayer(11, 1)))!!.now.nextFace)
        assertEquals(3, writes)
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

        assertEquals(RecordingFailure("The disk is full", card = null), session.now.recordingFailure)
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
    fun aRestoredSessionKeepsWhetherItHoldsLandscape() {
        val first = session()!!
        assertNull(first.holdsLandscape)

        for (holds in listOf(true, false, null)) {
            first.holdsLandscape = holds
            assertEquals(holds, session(first.items, restoring = first.snapshot())!!.holdsLandscape)
        }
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
            movedToId = 99,
            showsEnd = false,
            shownCardIds = listOf(1),
            recordedIds = emptyList(),
            checkedIds = emptyList(),
        )

        val restored = session(listOf(prayer(11, 1)), restoring = snapshot)!!

        assertEquals(1L, restored.now.card!!.id)
    }

    @Test
    fun aFaceHoldsAsManyWholePrayersAsItsHeightAllows() {
        fun ranges(available: Int) =
            PrayerSession.faceRanges(listOf(100, 100, 100), spacing = 10, available, isAccessibilitySize = false)

        assertEquals(listOf(0 until 3), ranges(320))
        assertEquals(listOf(0 until 2, 2 until 3), ranges(319))
        assertEquals(listOf(0 until 1, 1 until 2, 2 until 3), ranges(100))
    }

    @Test
    fun aPrayerTallerThanAFaceHasOneToItself() {
        assertEquals(
            listOf(0 until 1, 1 until 2, 2 until 3),
            PrayerSession.faceRanges(listOf(50, 500, 50), spacing = 10, available = 200, isAccessibilitySize = false),
        )
    }

    @Test
    fun atAccessibilitySizesAFaceHoldsOnePrayer() {
        assertEquals(
            listOf(0 until 1, 1 until 2),
            PrayerSession.faceRanges(listOf(10, 10), spacing = 10, available = 1000, isAccessibilitySize = true),
        )
    }

    @Test
    fun aCardOnSeveralFacesNumbersThemUnderANameThatHoldsTheNumber() {
        val session = session(cardsOf(3, 2))!!

        session.regroup(session.measured(270, numberedName = 80))

        assertEquals(listOf(listOf(11L), listOf(12L), listOf(13L), listOf(21L, 22L)), session.faceIds)
        assertEquals(listOf(1, 2, 3, 1), session.now.faces.map { it.number })
        assertEquals(listOf(3, 3, 3, 1), session.now.faces.map { it.count })
        assertEquals(listOf(0, 0, 0, 1), session.now.faces.map { it.cardIndex })
        assertEquals(2, session.now.cardCount)
    }

    @Test
    fun eachCardIsOneFaceUntilItsSpaceAndEveryHeightAreIn() {
        val session = session(cardsOf(2))!!
        val all = session.measured(170)

        session.regroup(all.copy(prayerHeights = all.prayerHeights - 12L))
        session.regroup(all.copy(nameHeights = emptyMap()))
        session.regroup(all.copy(numberedNameHeights = emptyMap()))
        session.regroup(0)

        assertEquals(listOf(listOf(11L, 12L)), session.faceIds)
    }

    @Test
    fun nextAndPreviousGoOneFaceAcrossCardsAndRecordOnlyTheFaceLeft() {
        val session = session(cardsOf(2, 1))!!
        session.regroup(170)

        session.settle { next() }
        assertEquals(listOf(12L), session.idsOnScreen)
        session.settle { next() }
        assertEquals(listOf(21L), session.idsOnScreen)
        session.settle { previous() }

        assertEquals(listOf(12L), session.idsOnScreen)
        assertEquals(listOf(listOf(11L), listOf(12L)), records)
        assertEquals(3, session.now.moves)
    }

    @Test
    fun aRegroupingKeepsTheFirstPrayerOnScreenRecordsNothingAndIsNoMove() {
        val session = session(cardsOf(5))!!
        session.regroup(270)
        session.settle { next() }

        session.regroup(160)
        assertEquals(listOf(13L), session.idsOnScreen)
        session.regroup(600)

        assertEquals(0, session.now.faceIndex)
        assertEquals(1, session.now.moves)
        assertEquals(listOf(listOf(11L, 12L)), records)
    }

    @Test
    fun aGrowAndThenAShrinkComeBackToTheFaceTheLastMoveShowed() {
        val session = session(cardsOf(6))!!
        session.regroup(380)
        session.settle { next() }

        session.regroup(720)
        assertEquals(1, session.now.faces.size)
        session.regroup(380)

        assertEquals(listOf(14L, 15L, 16L), session.idsOnScreen)
    }

    @Test
    fun aRegroupingBeforeAnyMoveShowsTheFirstFace() {
        val session = session(cardsOf(3))!!

        session.regroup(160)
        session.regroup(270)

        assertEquals(0, session.now.faceIndex)
    }

    @Test
    fun aRegroupingWhileAWriteRunsStillGoesOnToTheFirstPrayerNotRecorded() {
        val session = session(cardsOf(3))!!
        session.regroup(270)

        session.next()
        session.regroup(160)
        idle()

        assertEquals(listOf(listOf(11L, 12L)), records)
        assertEquals(listOf(13L), session.idsOnScreen)
    }

    @Test
    fun aRegroupingOnTheCompletionScreenStaysThere() {
        val session = session(cardsOf(3))!!
        session.settle { next() }

        session.regroup(160)

        assertTrue(session.now.isComplete)
        assertEquals(3, session.now.faceIndex)
        assertEquals(1, session.now.moves)
        assertEquals(listOf(listOf(11L, 12L, 13L)), records)
    }

    @Test
    fun goingBackAfterAChangeOnTheCompletionScreenShowsTheLastFaceUntilTheNextMove() {
        val session = session(cardsOf(5))!!
        session.settle { next() }
        session.regroup(370)

        session.settle { previous() }
        session.regroup(270)
        assertEquals(listOf(15L), session.idsOnScreen)
        session.regroup(720)
        session.regroup(160)
        assertEquals(listOf(15L), session.idsOnScreen)

        session.settle { previous() }
        session.regroup(270)
        assertEquals(listOf(13L, 14L), session.idsOnScreen)
    }

    @Test
    fun aRegroupingUnderTheFailureLeavesTryAgainTheFaceThenOnScreen() {
        val session = session(cardsOf(3))!!
        writeFailure = IllegalStateException()
        session.settle { next() }

        session.regroup(160)
        assertEquals(RecordingFailure(null, card = null), session.now.recordingFailure)
        writeFailure = null
        session.settle { tryAgain() }

        assertEquals(listOf(listOf(11L)), records)
        assertEquals(1, session.now.faceIndex)
    }

    @Test
    fun continueWithoutRecordingGoesOnOneFace() {
        val session = session(cardsOf(3))!!
        session.regroup(160)
        writeFailure = IllegalStateException()
        session.settle { next() }

        session.settle { continueWithoutRecording() }

        assertEquals(listOf(12L), session.idsOnScreen)
        assertEquals(emptyList<List<Long>>(), records)
    }

    @Test
    fun goingToACardShowsItsFirstFaceForwardOrBack() {
        val session = session(cardsOf(2, 2))!!
        session.regroup(170)

        session.settle { goTo(1) }
        assertEquals(listOf(21L), session.idsOnScreen)
        session.settle { next() }
        session.settle { goTo(0) }

        assertEquals(listOf(11L), session.idsOnScreen)
        assertEquals(listOf(listOf(11L), listOf(21L), listOf(22L)), records)
        session.regroup(600)
        assertEquals(0, session.now.faceIndex)
    }

    @Test
    fun goingToTheCurrentCardStaysOnItsFaceAndRecordsNothing() {
        val session = session(cardsOf(2, 1))!!
        session.regroup(170)
        session.settle { next() }

        session.settle { goTo(0) }

        assertEquals(1, session.now.faceIndex)
        assertEquals(1, session.now.moves)
        assertEquals(listOf(listOf(11L)), records)
    }

    @Test
    fun aCardReadsPrayedOnceEveryFaceOfItIsRecorded() {
        val session = session(cardsOf(2, 1))!!
        session.regroup(170)

        session.settle { next() }
        assertFalse(session.now.isPrayed(session.now.cards[0]))
        session.settle { next() }

        assertTrue(session.now.isPrayed(session.now.cards[0]))
        assertFalse(session.now.isPrayed(session.now.cards[1]))
    }

    @Test
    fun theCollectionNameHoldsAcrossACardsFacesAndLeavesOnCompletion() {
        val family = collection(5, "Family")
        val session = session(cardsOf(2, 1), list(section(family, 2)))!!
        session.regroup(170)
        fun name() = session.now.card?.let { it.collection?.name ?: "Loose Cards" }

        assertEquals("Loose Cards", name())
        session.settle { next() }
        assertEquals("Loose Cards", name())
        session.settle { next() }
        assertEquals("Family", name())
        session.settle { next() }

        assertNull(name())
    }

    @Test
    fun aRestoredSessionShowsTheFaceThatHoldsThePrayerLastMovedTo() {
        val first = session(cardsOf(5))!!
        first.regroup(270)
        first.settle { next() }
        first.regroup(720)
        val snapshot = first.snapshot()

        val restored = session(first.items, restoring = snapshot)!!
        assertEquals(1, restored.now.faces.size)
        restored.regroup(270)

        assertEquals(listOf(13L, 14L), restored.idsOnScreen)
    }

    @Test
    fun aRestoredEndStaysAndGoingBackShowsTheLastFace() {
        val first = session(cardsOf(3))!!
        first.settle { next() }
        val restored = session(first.items, restoring = first.snapshot())!!

        restored.regroup(0)
        restored.settle { previous() }
        restored.regroup(160)

        assertEquals(listOf(13L), restored.idsOnScreen)
    }

    @Test
    fun aStoredIntervalThatIsNotOfferedReadsAs30() {
        listOf(30, 60, 120).forEach { assertEquals(it, PrayerSession.autoInterval(stored = it)) }
        listOf(0, 45, 300).forEach { assertEquals(30, PrayerSession.autoInterval(stored = it)) }
    }

    @Test
    fun aFailurePausesAutoAdvanceOnlyWhileItRuns() {
        assertTrue(PrayerSession.isPaused(isPaused = false, isAuto = true, recordingFailed = true))
        assertFalse(PrayerSession.isPaused(isPaused = false, isAuto = false, recordingFailed = true))
        assertFalse(PrayerSession.isPaused(isPaused = false, isAuto = true, recordingFailed = false))
        assertTrue(PrayerSession.isPaused(isPaused = true, isAuto = true, recordingFailed = false))
    }

    @Test
    fun theBottomRowHoldsPauseOnlyWhileAutoAdvanceIsOn() {
        val session = session()!!

        assertEquals(listOf(BarControl.Previous, BarControl.Next), session.now.barControls(isAuto = false))
        assertEquals(
            listOf(BarControl.Previous, BarControl.PauseResume, BarControl.Next),
            session.now.barControls(isAuto = true),
        )
    }

    @Test
    fun aSessionStartsWithAutoAdvanceOffAndRunsNoCountdown() {
        val session = session()!!

        session.runCountdown()
        pass(600)

        assertFalse(session.now.isAuto)
        assertEquals(30, session.now.interval)
        assertEquals(0, writes)
    }

    @Test
    fun aPassedIntervalRecordsTheCardAndMovesAsNextDoes() {
        val session = session()!!
        session.startAuto()

        pass(29)
        assertEquals(0, session.now.faceIndex)
        pass(1)

        assertEquals(listOf(listOf(11L, 12L)), records)
        assertEquals(1, session.now.faceIndex)
        assertEquals(30, session.now.secondsRemaining)
        assertTrue(session.now.isAuto)
        assertFalse(session.now.isPaused)
    }

    @Test
    fun aMoveStartsAFullInterval() {
        val session = session()!!
        session.settle { next() }
        session.startAuto()
        pass(20)

        session.previous()

        assertEquals(30, session.now.secondsRemaining)
        pass(29)
        assertEquals(0, session.now.faceIndex)
        pass(1)
        assertEquals(1, session.now.faceIndex)
    }

    @Test
    fun aNewIntervalStartsInFullAndTheOneItHasChangesNothing() {
        val session = session()!!
        session.startAuto()
        pass(20)

        session.setInterval(30)
        assertEquals(10, session.now.secondsRemaining)
        session.setInterval(60)

        assertEquals(60, session.now.secondsRemaining)
        pass(59)
        assertEquals(0, session.now.faceIndex)
        pass(1)
        assertEquals(1, session.now.faceIndex)
    }

    @Test
    fun pauseStopsTheCountdownAndResumeStartsAFullInterval() {
        val session = session()!!
        session.startAuto()
        pass(20)

        session.pause()
        pass(600)

        assertTrue(session.now.isPaused)
        assertEquals(0, writes)

        session.resume()
        session.runCountdown()
        pass(29)
        assertEquals(0, session.now.faceIndex)
        pass(1)
        assertEquals(1, session.now.faceIndex)
    }

    @Test
    fun whilePausedPreviousNextAndANewIntervalWorkAndItStaysPaused() {
        val session = session()!!
        session.startAuto()
        session.pause()

        session.settle { next() }
        session.settle { previous() }
        session.setInterval(120)

        assertEquals(0, session.now.faceIndex)
        assertEquals(120, session.now.interval)
        assertTrue(session.now.isAuto)
        assertTrue(session.now.isPaused)
    }

    @Test
    fun turningItOffStopsTheCountdownAndClearsThePause() {
        val session = session()!!
        session.startAuto()
        session.pause()

        session.setAuto(false)
        pass(600)

        assertFalse(session.now.isAuto)
        assertFalse(session.now.isPaused)
        assertEquals(0, writes)
    }

    @Test
    fun pauseWhileAutoAdvanceIsOffChangesNothing() {
        val session = session()!!

        session.pause()

        assertFalse(session.now.isPaused)
    }

    @Test
    fun aFailedRecordingFromTheTimerPausesAndTheTimerMakesNoSecondTry() {
        val session = session()!!
        writeFailure = IllegalStateException("The disk is full")
        session.startAuto()

        pass(30)
        pass(600)

        assertEquals(1, writes)
        assertTrue(session.now.isPaused)
        assertEquals("The disk is full", session.now.recordingFailure?.message)

        writeFailure = null
        session.settle { tryAgain() }

        assertEquals(1, session.now.faceIndex)
        assertTrue(session.now.isAuto)
        assertTrue(session.now.isPaused)
    }

    @Test
    fun aFailedRecordingFromNextPausesAndStaysPausedAfterContinuingWithoutIt() {
        val session = session()!!
        writeFailure = IllegalStateException()
        session.startAuto()

        session.settle { next() }
        session.settle { continueWithoutRecording() }

        assertEquals(1, session.now.faceIndex)
        assertTrue(session.now.isPaused)
    }

    @Test
    fun aFailedRecordingWhileOffLeavesItOffAndTurningItOnThenRuns() {
        val session = session()!!
        writeFailure = IllegalStateException()
        session.settle { next() }
        session.settle { dismissRecordingFailure() }
        assertFalse(session.now.isAuto)
        assertFalse(session.now.isPaused)

        writeFailure = null
        session.startAuto()
        pass(30)

        assertEquals(1, session.now.faceIndex)
    }

    @Test
    fun theEndTurnsAutoAdvanceOffAndGoingBackShowsTheFaceWithItOff() {
        val session = session()!!
        session.settle { goTo(2) }
        session.startAuto()

        pass(30)

        assertTrue(session.now.isComplete)
        assertFalse(session.now.isAuto)
        assertFalse(session.now.isPaused)
        assertFalse(session.now.canAutoAdvance)
        assertEquals(emptyList<BarControl>(), session.now.barControls(isAuto = true))
        session.setAuto(true)
        assertFalse(session.now.isAuto)

        session.settle { previous() }

        assertFalse(session.now.isAuto)
        assertTrue(session.now.canAutoAdvance)
        assertEquals(listOf(BarControl.Previous, BarControl.Next), session.now.barControls(isAuto = false))
    }

    @Test
    fun aRestoredSessionThatWasAdvancingIsOnAndPaused() {
        val first = session()!!
        first.setAuto(true)

        val restored = session(first.items, restoring = first.snapshot())!!

        assertTrue(restored.now.isAuto)
        assertTrue(restored.now.isPaused)
    }

    @Test
    fun aRestoredSessionThatWasNotAdvancingStaysOff() {
        val first = session()!!

        val restored = session(first.items, restoring = first.snapshot())!!

        assertFalse(restored.now.isAuto)
        assertFalse(restored.now.isPaused)
    }

    private fun PrayerSession.checkBoxes(vararg ids: Long) = ids.forEach { setChecked(it, checked = true) }

    private fun PrayerSession.item(id: Long) = items.first { it.record.id == id }

    private fun PrayerSession.toggle(id: Long) = settle { toggleAnswered(item(id)) }

    @Test
    fun aFaceWithNoneCheckedRecordsEveryPrayerOnIt() {
        val session = session(cardsOf(3))!!
        session.checkBoxes(11)
        session.setChecked(11, checked = false)

        session.settle { next() }

        assertEquals(listOf(listOf(11L, 12L, 13L)), records)
    }

    @Test
    fun aFaceWithSomeCheckedRecordsOnlyThoseInOneWrite() {
        val session = session(cardsOf(3))!!
        session.checkBoxes(11, 13)

        session.settle { next() }

        assertEquals(listOf(listOf(11L, 13L)), records)
        assertEquals(setOf(11L, 13L), session.now.recordedIds)
        assertFalse(session.now.isPrayed(session.now.cards[0]))
    }

    @Test
    fun aFaceWithAllCheckedRecordsAllOfThem() {
        val session = session(cardsOf(3))!!
        session.checkBoxes(11, 12, 13)

        session.settle { next() }

        assertEquals(listOf(listOf(11L, 12L, 13L)), records)
    }

    @Test
    fun goingToACardRecordsOnlyTheCheckedPrayersOfTheFaceLeft() {
        val session = session()!!
        session.checkBoxes(12)

        session.settle { goTo(2) }

        assertEquals(listOf(listOf(12L)), records)
    }

    @Test
    fun aBoxStaysCheckedAfterPreviousAndALaterChangeRemovesNothingRecorded() {
        val session = session()!!
        session.checkBoxes(11)
        session.settle { next() }

        session.settle { previous() }
        assertEquals(setOf(11L), session.now.checkedIds)
        session.setChecked(11, checked = false)
        session.checkBoxes(12)
        session.settle { next() }

        assertEquals(listOf(listOf(11L), listOf(12L)), records)
        assertEquals(setOf(11L, 12L), session.now.recordedIds)
    }

    @Test
    fun aBoxStaysCheckedThroughARegroupingAndTheRuleFollowsTheFaceOnScreen() {
        val session = session(cardsOf(4))!!
        session.checkBoxes(12)

        session.regroup(270)
        session.settle { next() }
        session.settle { next() }

        assertEquals(setOf(12L), session.now.checkedIds)
        assertEquals(listOf(listOf(12L), listOf(13L, 14L)), records)
    }

    @Test
    fun aRestoredSessionKeepsItsCheckedBoxes() {
        val first = session()!!
        first.checkBoxes(12)

        val restored = session(first.items, restoring = first.snapshot())!!
        restored.settle { next() }

        assertEquals(listOf(listOf(12L)), records)
    }

    @Test
    fun tryAgainWritesTheSameCheckedPrayers() {
        val session = session(cardsOf(3))!!
        session.checkBoxes(12)
        writeFailure = IllegalStateException("The disk is full")
        session.settle { next() }
        writeFailure = null

        session.settle { tryAgain() }

        assertEquals(listOf(listOf(12L)), records)
    }

    @Test
    fun theRoomOfTheCheckedLineIsKeptInEveryFaceSplit() {
        val session = session(cardsOf(2))!!

        session.regroup(session.measured(270))
        assertEquals(listOf(listOf(11L, 12L)), session.faceIds)
        session.regroup(session.measured(270).copy(checkedLineHeight = 1))

        assertEquals(listOf(listOf(11L), listOf(12L)), session.faceIds)
    }

    @Test
    fun theResultOfAProtectedPrayerSaysThatItIsProtected() {
        val loose = section(null, 1, 2, 3)
        val locked = loose.copy(
            cards = loose.cards.map { item ->
                if (item.card.id != 1L) return@map item
                item.copy(card = item.card.copy(protectionMode = CardProtectionMode.LockedVisible))
            },
        )
        val session = session(cards = list(locked))!!

        session.toggle(11)
        assertEquals(MarkResult("Prayer 11", isAnswered = true, isProtected = true), session.now.markResult)

        session.toggle(21)
        assertEquals(MarkResult("Prayer 21", isAnswered = true), session.now.markResult)
    }

    @Test
    fun aPrayerIsMarkedAnsweredAndThenActiveOnTheSameFace() {
        val session = session()!!
        session.checkBoxes(11)

        session.toggle(11)

        assertEquals(setOf(11L), session.now.answeredIds)
        assertEquals(MarkResult("Prayer 11", isAnswered = true), session.now.markResult)
        session.onResultShown()
        assertNull(session.now.markResult)

        session.toggle(11)

        assertEquals(emptySet<Long>(), session.now.answeredIds)
        assertEquals(MarkResult("Prayer 11", isAnswered = false), session.now.markResult)
        assertEquals(listOf("answered 11", "active 11"), marks)
        assertEquals(2, rebuilds)
        assertEquals(0, session.now.faceIndex)
        assertEquals(0, session.now.moves)
        assertEquals(setOf(11L), session.now.checkedIds)
        assertEquals(emptyList<List<Long>>(), records)
    }

    @Test
    fun nextStillRecordsAPrayerMarkedAnswered() {
        val session = session()!!
        session.toggle(11)

        session.settle { next() }

        assertEquals(listOf(listOf(11L, 12L)), records)
    }

    @Test
    fun aMarkIsStillThereAfterPrevious() {
        val session = session()!!
        session.toggle(11)
        session.settle { next() }

        session.settle { previous() }

        assertEquals(setOf(11L), session.now.answeredIds)
    }

    @Test
    fun aPrayerThatArrivesAnsweredStartsWithItsMark() {
        val answered = prayer(11, 1).let { it.copy(record = it.record.copy(isAnswered = true)) }
        val session = session(listOf(answered, prayer(12, 1)))!!

        assertEquals(setOf(11L), session.now.answeredIds)
        session.toggle(11)

        assertEquals(listOf("active 11"), marks)
    }

    private fun aFailedChangeKeepsTheOldState(session: PrayerSession, answered: Set<Long>) {
        markFailure = IllegalStateException("The disk is full")

        session.toggle(11)

        assertEquals("The disk is full", session.now.errorMessage)
        assertEquals(answered, session.now.answeredIds)
        assertNull(session.now.markResult)
        assertNull(session.now.recordingFailure)
        assertEquals(0, rebuilds)
        session.dismissError()
        assertNull(session.now.errorMessage)
        assertEquals(0, session.now.faceIndex)
    }

    @Test
    fun aFailedMarkShowsItsMessageAndChangesNothing() {
        aFailedChangeKeepsTheOldState(session()!!, answered = emptySet())
    }

    @Test
    fun aFailedUnmarkShowsItsMessageAndChangesNothing() {
        val answered = prayer(11, 1).let { it.copy(record = it.record.copy(isAnswered = true)) }

        aFailedChangeKeepsTheOldState(session(listOf(answered))!!, answered = setOf(11))
    }

    @Test
    fun theTwoFailureMessagesStayApartAndAnErrorWithNoMessageStillShows() {
        val session = session()!!
        writeFailure = IllegalStateException("The disk is full")
        markFailure = IllegalStateException()

        session.settle { next() }
        session.toggle(11)

        assertEquals("The disk is full", session.now.recordingFailure?.message)
        assertEquals("", session.now.errorMessage)
    }

    @Test
    fun aCanceledMarkIsNoFailure() {
        val session = session()!!
        markFailure = CancellationException()

        session.toggle(11)

        assertNull(session.now.errorMessage)
        assertEquals(emptySet<Long>(), session.now.answeredIds)
    }

    @Test
    fun twoQuickChangesRunInOrder() {
        val session = session(io = StandardTestDispatcher(dispatcher.scheduler))!!

        session.toggleAnswered(session.item(11))
        session.toggleAnswered(session.item(11))
        idle()

        assertEquals(listOf("answered 11", "active 11"), marks)
        assertEquals(emptySet<Long>(), session.now.answeredIds)
        assertEquals(2, rebuilds)
    }

    private fun position(card: Int, count: Int, title: String) =
        SpokenWords(R.string.card_position_description, listOf(card, count, title))

    @Test
    fun aMoveSaysTheCardsPlaceAndNameAndTheEndSaysItIsComplete() {
        val session = session()!!

        session.settle { next() }
        assertEquals(position(2, 3, "Card 2"), session.now.positionAnnouncement)
        session.settle { previous() }
        assertEquals(position(1, 3, "Card 1"), session.now.positionAnnouncement)
        session.settle { goTo(2) }
        assertEquals(position(3, 3, "Card 3"), session.now.positionAnnouncement)
        session.settle { next() }

        assertEquals(SpokenWords(R.string.prayer_session_complete), session.now.positionAnnouncement)
    }

    @Test
    fun aCardOnSeveralFacesSaysWhichFaceToo() {
        val session = session(cardsOf(1, 3))!!
        session.regroup(160)

        session.settle { goTo(1) }
        session.settle { next() }

        assertEquals(
            SpokenWords(R.string.card_position_face_description, listOf(2, 2, "Card 2", 2, 3)),
            session.now.positionAnnouncement,
        )
    }

    @Test
    fun theWordsOfAPositionReadAsTheyAreSpoken() {
        val strings = strings()

        assertEquals(
            "Card 2 of 6. Sarah Mitchell",
            strings.getValue("card_position_description").format(2, 6, "Sarah Mitchell"),
        )
        assertEquals(
            "Card 2 of 6. Sarah Mitchell. 1 of 2",
            strings.getValue("card_position_face_description").format(2, 6, "Sarah Mitchell", 1, 2),
        )
        assertEquals("Prayer session complete", strings.getValue("prayer_session_complete"))
        assertEquals("Auto-advance started", strings.getValue("auto_advance_started"))
        assertEquals("Paused", strings.getValue("paused"))
        assertEquals("Resumed", strings.getValue("resumed"))
    }

    @Test
    fun eachMoveIsToldOfOnceWithWhereFocusWasAsItWasAskedFor() {
        val session = session()!!

        session.settle { next(PrayerCardFocus.Next) }
        assertEquals(MoveResult(1, PrayerCardFocus.Next), session.now.moveResult)
        session.onMoveShown()
        assertNull(session.now.moveResult)
        session.settle { previous(PrayerCardFocus.Title(21)) }
        assertEquals(MoveResult(2, PrayerCardFocus.Title(21)), session.now.moveResult)
        session.settle { goTo(2, PrayerCardFocus.Name(11)) }

        assertEquals(MoveResult(3, PrayerCardFocus.Name(11)), session.now.moveResult)
    }

    @Test
    fun theTimerAsksWhereFocusIsAsItMakesItsMove() {
        val session = session()!!
        var held: PrayerCardFocus = PrayerCardFocus.Name(11)
        session.setAuto(true)
        CoroutineScope(dispatcher).launch { session.countDown { held } }
        pass(29)

        held = PrayerCardFocus.PauseResume
        pass(1)

        assertEquals(MoveResult(1, PrayerCardFocus.PauseResume), session.now.moveResult)
    }

    @Test
    fun openingRestoringAndSplittingTheFacesAgainTellOfNoMove() {
        val session = session(cardsOf(3))!!
        assertNull(session.now.moveResult)
        session.regroup(160)
        assertNull(session.now.moveResult)
        session.settle { next() }
        session.onMoveShown()

        session.regroup(270)
        assertNull(session.now.moveResult)
        assertNull(session(session.items, restoring = session.snapshot())!!.now.moveResult)
    }

    @Test
    fun aFailedWriteTellsOfNoMoveAndTryAgainTellsOfItAsFirstAskedFor() {
        val session = session()!!
        writeFailure = IllegalStateException()

        session.settle { next(PrayerCardFocus.Next) }
        assertNull(session.now.moveResult)
        session.settle { tryAgain() }
        assertNull(session.now.moveResult)
        writeFailure = null
        session.settle { tryAgain() }

        assertEquals(MoveResult(1, PrayerCardFocus.Next), session.now.moveResult)
    }

    @Test
    fun continueWithoutRecordingTellsOfTheMoveAsFirstAskedFor() {
        val session = session()!!
        writeFailure = IllegalStateException()
        session.settle { goTo(2, PrayerCardFocus.Name(11)) }

        session.settle { continueWithoutRecording() }

        assertEquals(MoveResult(1, PrayerCardFocus.Name(11)), session.now.moveResult)
    }

    private val onTheCard = listOf(
        PrayerCardFocus.Name(11), PrayerCardFocus.FaceNumber(11), PrayerCardFocus.Title(11),
        PrayerCardFocus.Details(11), PrayerCardFocus.Checkbox(11), PrayerCardFocus.More(11),
        PrayerCardFocus.AnsweredMark(11), PrayerCardFocus.CheckedLine(11), PrayerCardFocus.CompletionTitle,
        PrayerCardFocus.Done,
    )

    private val onTheBars = listOf(
        PrayerCardFocus.Previous, PrayerCardFocus.PauseResume, PrayerCardFocus.Next, PrayerCardFocus.AutoAdvance,
    )

    @Test
    fun onACardFocusGoesToTheNewNameFromTheCardAndStaysOnAButtonAndNowhere() {
        val session = session()!!
        session.settle { next() }
        val name = PrayerCardFocus.Name(session.now.face!!.id)

        onTheCard.forEach { assertEquals("$it", name, session.now.focus(afterMoveFrom = it)) }
        onTheBars.forEach { assertNull("$it", session.now.focus(afterMoveFrom = it)) }
        assertNull(session.now.focus(afterMoveFrom = null))
    }

    @Test
    fun atTheEndFocusGoesToTheSentenceFromEveryPlaceAndStaysNowhere() {
        val session = session()!!
        repeat(3) { session.settle { next() } }

        (onTheCard + onTheBars).forEach {
            assertEquals("$it", PrayerCardFocus.CompletionTitle, session.now.focus(afterMoveFrom = it))
        }
        assertNull(session.now.focus(afterMoveFrom = null))
    }

    @Test
    fun eachPlaceIsKnownByItsTagAndNoOtherTagNamesOne() {
        (onTheCard + onTheBars).forEach { assertEquals(it, PrayerCardFocus.of(it.tag)) }

        listOf(null, "", "prayer-time-faces", "prayer-time-left", "focus-name-", "focus-next-11", "11").forEach {
            assertNull("$it", PrayerCardFocus.of(it))
        }
    }

    private fun strings(): Map<String, String> {
        val document = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(File("src/main/res/values/strings.xml"))
        val nodes = document.getElementsByTagName("string")
        return (0 until nodes.length).associate {
            val element = nodes.item(it) as Element
            element.getAttribute("name") to element.textContent
        }
    }

    @Test
    fun theCheckboxAndTheMoreButtonAreNamedForTheirPrayer() {
        val strings = strings()

        assertEquals("I Prayed, Peace for Eli", strings.getValue("i_prayed_for").format("Peace for Eli"))
        assertEquals("More options, Peace for Eli", strings.getValue("more_options_for").format("Peace for Eli"))
    }
}
