package com.multithreadedllc.prayercards.prayertime

import android.graphics.Rect as FoldBounds
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.FoldHelper
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Posture
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SeededAppRule
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** How near the middle of the fold either half comes. */
private const val CLEARANCE_DP = 20

/** Prayer Time in the app's own activity on a foldable held on a table, over a database of one test's own. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeTabletopTests {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @get:Rule
    val testName = TestName()

    private val compose get() = app.compose

    private val database: PrayerDatabase get() = app.database

    private val session get() = app.session

    private val density get() = compose.activity.resources.displayMetrics.density

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    /** Holds the device half-folded on a table, and returns where its fold lies in the window. */
    private fun holdOnATable(): FoldBounds = checkNotNull(foldable.hold(Posture.Level).fold).bounds

    private fun bounds(matcher: SemanticsMatcher): Rect = compose.onNode(matcher).fetchSemanticsNode().boundsInWindow

    private fun buttonBounds(label: Int) = bounds(hasText(string(label)) and hasClickAction())

    private fun assertDp(expected: Int, pixels: Float) = assertEquals(expected.toFloat(), pixels / density, 1f)

    private fun assertUnderTheFold(control: Rect, fold: FoldBounds) {
        val floor = maxOf(fold.exactCenterY() + CLEARANCE_DP * density, fold.bottom.toFloat())
        assertTrue("$control starts above $floor", control.top >= floor - 1)
    }

    private fun assertCardAboveTheFold(fold: FoldBounds) {
        val ceiling = minOf(fold.exactCenterY() - CLEARANCE_DP * density, fold.top.toFloat())
        val card = bounds(hasTestTag("prayer-time-card"))
        assertTrue("$card ends under $ceiling", card.bottom <= ceiling + 1)
    }

    private fun chooseInAutoAdvanceMenu(row: Int) {
        compose.onNodeWithContentDescription(string(R.string.auto_advance_description)).performClick()
        await(hasText(string(R.string.thirty_seconds)))
        button(row).performClick()
        compose.waitUntilDoesNotExist(hasText(string(R.string.thirty_seconds)), TIMEOUT_MILLIS)
    }

    @Test
    fun theLargeButtonsShowUnderTheFoldAndPreviousIsDisabledOnTheFirstFace() {
        app.awaitHome()
        app.addCard("Z second ${testName.methodName}")
        val fold = holdOnATable()

        app.startPrayerTime()

        button(R.string.previous).assertIsNotEnabled()
        button(R.string.next).assertIsEnabled()
        button(R.string.pause).assertDoesNotExist()
        assertCardAboveTheFold(fold)
        val previous = buttonBounds(R.string.previous)
        val next = buttonBounds(R.string.next)
        assertUnderTheFold(previous, fold)
        assertUnderTheFold(next, fold)
        assertEquals(previous.width, next.width, 1f)
        assertDp(96, previous.height)
        assertDp(96, next.height)
        val panel = bounds(hasTestTag("prayer-time-panel"))
        val window = compose.activity.window.decorView
        assertEquals(0f, panel.left, 1f)
        assertEquals(window.width.toFloat(), panel.right, 1f)
        assertEquals(window.height.toFloat(), panel.bottom, 1f)
        assertEquals(fold.bottom.toFloat(), panel.top, 1f)
        val margin = if (compose.activity.resources.configuration.screenWidthDp >= 600) 24 else 16
        val place = bounds(hasTestTag("prayer-time-faces"))
        assertDp(margin, bounds(hasTestTag("prayer-time-card")).left - place.left)

        button(R.string.next).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { session.faceIndex == 1 }
        compose.waitForIdle()

        button(R.string.previous).assertIsEnabled()
        assertTrue("Next recorded nothing", session.recordedIds.isNotEmpty())
    }

    @Test
    fun pauseAndResumeSitBetweenPreviousAndNext() {
        app.awaitHome()
        holdOnATable()
        app.startPrayerTime()
        chooseInAutoAdvanceMenu(R.string.auto_advance)

        val previous = buttonBounds(R.string.previous)
        val pause = buttonBounds(R.string.pause)
        val next = buttonBounds(R.string.next)
        assertTrue("$pause between $previous and $next", pause.left > previous.right && pause.right < next.left)
        assertEquals(previous.width, pause.width, 1f)
        assertEquals(previous.height, pause.height, 1f)

        button(R.string.pause).performClick()
        await(hasText(string(R.string.resume)) and hasClickAction())
        assertTrue(session.isPaused)
        button(R.string.resume).performClick()
        await(hasText(string(R.string.pause)) and hasClickAction())
        assertFalse(session.isPaused)
    }

    @Test
    fun theEndShowsDoneUnderTheFold() {
        app.awaitHome()
        val fold = holdOnATable()
        app.startPrayerTime()

        button(R.string.next).performClick()
        await(hasText(string(R.string.prayed_through_all_cards)))
        compose.waitForIdle()

        assertUnderTheFold(buttonBounds(R.string.done), fold)
        val message = bounds(hasText(string(R.string.prayed_through_all_cards)))
        assertTrue("$message under the fold", message.bottom <= fold.top)
        button(R.string.previous).assertDoesNotExist()
        button(R.string.next).assertDoesNotExist()
        compose.onNodeWithContentDescription(string(R.string.auto_advance_description)).assertDoesNotExist()
        button(R.string.loose_cards).assertDoesNotExist()

        compose.onNodeWithTag("prayer-time-faces").performTouchInput { swipeRight() }
        await(hasTestTag("prayer-time-card"))
        button(R.string.next).performClick()
        await(hasText(string(R.string.done)) and hasClickAction())
        button(R.string.done).performClick()

        compose.waitUntilDoesNotExist(hasContentDescription(string(R.string.close_prayer_time)), TIMEOUT_MILLIS)
    }

    @Test
    fun aLongCardSplitsIntoMoreFacesAboveTheFold() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        // Named to run first, and long enough for several faces in either posture.
        app.addCard("A long ${testName.methodName}", count = 30, details = "Pray for patience and rest. ".repeat(6))
        app.startPrayerTime()
        compose.waitUntil(TIMEOUT_MILLIS) { session.faces.size > 2 }
        val flat = session.faces.size

        val fold = holdOnATable()
        compose.waitUntil(TIMEOUT_MILLIS) { session.faces.size > flat }
        app.awaitPrayerTime()

        val face = checkNotNull(session.face)
        await(hasText(string(R.string.position_of_total, face.number, face.count)))
        assertCardAboveTheFold(fold)
        assertEquals(emptySet<Long>(), session.recordedIds)
    }

    @Test
    fun foldingAndOpeningFlatKeepTheCardTheMarkAndAutoAdvance() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        app.startPrayerTime()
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

        listOf(Posture.Level, Posture.Flat).forEach { posture ->
            foldable.hold(posture)
            app.awaitPrayerTime()

            compose.onNodeWithText(app.prayer).assertIsDisplayed()
            compose.onNode(checkbox).performScrollTo().assertIsOn()
            compose.onNode(answered).assertExists()
            button(R.string.resume).assertIsDisplayed()
            assertEquals(before.checkedIds, session.checkedIds)
            assertEquals(before.answeredIds, session.answeredIds)
            assertTrue("Auto advance is off", session.isAuto)
            assertTrue("Auto advance is not paused", session.isPaused)
            assertEquals(60, session.interval)
            assertEquals(before.secondsRemaining, session.secondsRemaining)
            assertEquals(emptySet<Long>(), session.recordedIds)
        }
    }
}

/** The large buttons in a window of a size and a fold that each test gives, on any device. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeLargeControlsTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = compose.activity.getString(id)

    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val snackbar = remember { AppSnackbar() }
        PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content) }
    }

    /** Auto advance on, in a window [width] wide with a level fold across its middle. */
    private fun show(width: Dp, fontScale: Float = 1f) {
        val state = sampleSessionState(faceIndex = 1).copy(isAuto = true)
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(width, 800.dp)) then
                    DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                Themed {
                    PrayerSessionContent(
                        state = state,
                        actions = PrayerSessionActions(),
                        layout = PrayerTimeLayout.HalfFoldedTall,
                        windowWidth = width,
                        fold = DpRect(left = 0.dp, top = 400.dp, right = width, bottom = 400.dp),
                    )
                }
            }
        }
    }

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun bounds(label: Int): Rect = button(label).fetchSemanticsNode().boundsInRoot

    private fun icon(label: Int): Rect = compose.onNode(
        hasTestTag("large-button-icon") and
            hasAnyAncestor(hasClickAction() and hasAnyDescendant(hasText(string(label)))),
        useUnmergedTree = true,
    ).fetchSemanticsNode().boundsInRoot

    private fun word(label: Int): Rect =
        compose.onNodeWithText(string(label), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun aLabelThatDoesNotFitBesideItsIconGoesUnderItAndPauseStaysBetween() {
        show(412.dp)

        assertTrue("Previous is not under its icon", word(R.string.previous).top >= icon(R.string.previous).bottom)
        assertTrue("Next is not beside its icon", word(R.string.next).right <= icon(R.string.next).left)
        val previous = bounds(R.string.previous)
        val pause = bounds(R.string.pause)
        val next = bounds(R.string.next)
        assertEquals(previous.top, pause.top, 1f)
        assertEquals(previous.height, pause.height, 1f)
        assertTrue("$pause between $previous and $next", pause.left > previous.right && pause.right < next.left)
    }

    @Test
    fun pauseTakesItsOwnRowWhereThreeLabelsDoNotFitInOne() {
        show(320.dp)

        val previous = bounds(R.string.previous)
        val pause = bounds(R.string.pause)
        val next = bounds(R.string.next)
        assertTrue("$pause is not above $previous", pause.bottom <= previous.top)
        assertEquals(previous.top, next.top, 1f)
        assertEquals(previous.left, pause.left, 1f)
        assertEquals(next.right, pause.right, 1f)
    }

    @Test
    fun atTheLargestTextInANarrowWindowNoLabelBreaksAndTheButtonsScroll() {
        show(320.dp, fontScale = 2f)

        listOf(R.string.previous, R.string.pause, R.string.next).forEach { label ->
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(string(label), useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            assertEquals("${string(label)} breaks", 1, results.single().lineCount)
            val text = results.single()
            // By its line, not hasVisualOverflow, which also reports a centered label that is narrower than the
            // width it was offered.
            val fits = text.getLineRight(0) - text.getLineLeft(0) <= text.size.width &&
                text.multiParagraph.height <= text.size.height
            assertTrue("${string(label)} is cut off", fits)
            button(label).performScrollTo().assertIsDisplayed()
        }
    }
}
