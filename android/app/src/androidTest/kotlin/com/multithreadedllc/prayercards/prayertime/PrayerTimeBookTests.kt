package com.multithreadedllc.prayercards.prayertime

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.FoldHelper
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Posture
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SeededAppRule
import com.multithreadedllc.prayercards.TestPracticingPrayerApplication
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** The room every card's place keeps under the card: 6 dp for each of the three sheets. */
private const val SHEET_ROOM_DP = 18

private val NextHalf = SemanticsMatcher("is the half of the next card") {
    it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("prayer-time-next-") == true
}

/**
 * Prayer Time half-folded like a book, in the app's own activity over a database of one test's own. A test
 * is skipped on a device that has no fold.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeBookTests {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @get:Rule
    val testName = TestName()

    private val compose get() = app.compose

    private val services
        get() = checkNotNull(
            (instrumentation.targetContext.applicationContext as TestPracticingPrayerApplication).replacement,
        )

    private val session get() = checkNotNull(services.prayerSession.value).state.value

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun awaitPrayerTime() {
        await(hasContentDescription(string(R.string.close_prayer_time)))
        compose.waitForIdle()
    }

    private fun startPrayerTime() {
        button(R.string.prayer_time).performClick()
        await(hasText(string(R.string.all_prayers)) and hasClickAction())
        button(R.string.all_prayers).performScrollTo().performClick()
        awaitPrayerTime()
    }

    /** A second card, of this test's own, which runs after the one the rule seeds. */
    private fun addSecondCard(): String {
        val database = checkNotNull(services.database)
        val now = LocalDateTime.now()
        val title = "Z second ${testName.methodName}"
        val card = CardMutations(database, AppPreferences(MemoryStore())).create(CardDraft(title), now).id
        PrayerStore(database).create(PrayerDraft(card, "Pray $title"), now)
        return "Pray $title"
    }

    /** The middle of the fold in pixels, after holding it upright and half-folded. */
    private fun holdUpright(): Float {
        val fold = checkNotNull(foldable.hold(Posture.Upright).fold)
        awaitPrayerTime()
        await(hasTestTag("prayer-time-card"))
        return fold.bounds.exactCenterX()
    }

    private fun bounds(matcher: SemanticsMatcher): Rect = compose.onNode(matcher).fetchSemanticsNode().boundsInRoot

    private val density get() = compose.activity.resources.displayMetrics.density

    private fun awaitFace(index: Int) {
        compose.waitUntil(TIMEOUT_MILLIS) { session.faceIndex == index }
        compose.waitForIdle()
    }

    @Test
    fun theNextFaceShowsOnTheOtherHalfClearOfTheFoldAndNotOnTheLastFace() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        addSecondCard()
        startPrayerTime()

        val middle = holdUpright()

        val next = hasTestTag("prayer-time-next-${session.faces[1].id}")
        await(next)
        val card = bounds(hasTestTag("prayer-time-card"))
        val other = bounds(next)
        val margin = 20 * density
        assertTrue("The card is at the fold: $card, $middle", card.right <= middle - margin + 1)
        assertTrue("The next card is at the fold: $other, $middle", other.left >= middle + margin - 1)
        assertEquals(card.top, other.top, 1f)
        assertEquals(card.bottom + SHEET_ROOM_DP * density, other.bottom, 2f)
        listOf(R.string.previous, R.string.next).forEach {
            val button = bounds(hasText(string(it)) and hasClickAction())
            assertTrue("A button is past the start half: $button", button.right <= middle - margin + 1)
        }
        assertEquals(emptySet<Long>(), session.recordedIds)

        button(R.string.next).performClick()
        awaitFace(1)

        compose.onNode(NextHalf).assertDoesNotExist()
    }

    @Test
    fun aSwipeThatStartsOnTheOtherHalfMovesTheCard() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        addSecondCard()
        startPrayerTime()
        holdUpright()

        compose.onNodeWithTag("prayer-time-faces").performTouchInput {
            swipe(Offset(width * 0.9f, centerY), Offset(width * 0.6f, centerY))
        }

        awaitFace(1)
    }

    @Test
    fun doneStaysOnTheStartHalfAndASwipeTowardTheEndShowsTheLastFace() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        val last = addSecondCard()
        startPrayerTime()
        val middle = holdUpright()

        button(R.string.next).performClick()
        awaitFace(1)
        button(R.string.next).performClick()
        await(hasText(string(R.string.done)) and hasClickAction())
        val recorded = session.recordedIds

        assertTrue(bounds(hasText(string(R.string.done)) and hasClickAction()).right < middle)
        compose.onNode(NextHalf).assertDoesNotExist()

        compose.onNodeWithTag("prayer-time-faces").performTouchInput { swipeRight() }

        await(hasText(last))
        compose.onNode(hasText(last)).assertIsDisplayed()
        assertEquals(session.faces.lastIndex, session.faceIndex)
        assertEquals(recorded, session.recordedIds)
    }

    @Test
    fun aMarkedPrayerAndAutoAdvanceAreKeptThroughFoldingAndOpeningFlat() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        startPrayerTime()
        val checkbox = hasContentDescription(string(R.string.i_prayed_for, app.prayer))
        val answered = hasText(string(R.string.answered)) and hasAnyAncestor(hasTestTag("prayer-time-card"))
        compose.onNode(checkbox).performClick()
        compose.onNodeWithContentDescription(string(R.string.more_options_for, app.prayer)).performClick()
        await(hasText(string(R.string.mark_answered)) and hasClickAction())
        button(R.string.mark_answered).performClick()
        await(answered)
        chooseInAutoAdvanceMenu(R.string.auto_advance)
        chooseInAutoAdvanceMenu(R.string.one_minute)
        button(R.string.pause).performClick()
        await(hasText(string(R.string.resume)) and hasClickAction())
        val before = session

        listOf(Posture.Upright, Posture.Flat).forEach { posture ->
            foldable.hold(posture)
            awaitPrayerTime()
            await(checkbox)

            compose.onNode(checkbox).assertIsOn()
            compose.onNode(answered).assertIsDisplayed()
            button(R.string.resume).assertIsDisplayed()
            assertEquals(before.faceIndex, session.faceIndex)
            assertEquals(before.checkedIds, session.checkedIds)
            assertEquals(before.answeredIds, session.answeredIds)
            assertEquals(before.recordedIds, session.recordedIds)
            assertTrue("Auto advance is off", session.isAuto)
            assertTrue("Auto advance is not paused", session.isPaused)
            assertEquals(60, session.interval)
            assertEquals(before.secondsRemaining, session.secondsRemaining)
        }
    }

    private fun chooseInAutoAdvanceMenu(row: Int) {
        compose.onNodeWithContentDescription(string(R.string.auto_advance_description)).performClick()
        await(hasText(string(R.string.thirty_seconds)))
        button(row).performClick()
        compose.waitUntilDoesNotExist(hasText(string(R.string.thirty_seconds)), TIMEOUT_MILLIS)
    }
}
