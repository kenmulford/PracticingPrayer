package com.multithreadedllc.prayercards

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.IntSize
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private const val RAIL_ITEM = "navigation-rail-item"

private const val BAR_ITEM = "navigation-bar-item"

/**
 * The rail from 600 dp and the bar below it, in the app's own activity over a database of one test's own.
 * A test is skipped on a device that lacks the screen or the fold it needs.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class NavigationRailTests {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @get:Rule
    val testName = TestName()

    private val compose get() = app.compose

    private val card get() = "Card ${testName.methodName}"

    private fun startOnHomeOfALargeScreen() {
        assumeTrue(compose.activity.resources.configuration.smallestScreenWidthDp >= 600)
        app.awaitHome().assertIsSelected()
        awaitItems(RAIL_ITEM)
    }

    /** Waits for the bar or the rail of [tag], because folding builds the activity again. */
    private fun awaitItems(tag: String) {
        compose.waitUntilAtLeastOneExists(hasTestTag(tag), TIMEOUT_MILLIS)
        compose.onAllNodesWithTag(tag).assertCountEquals(5)
        compose.onAllNodesWithTag(if (tag == RAIL_ITEM) BAR_ITEM else RAIL_ITEM).assertCountEquals(0)
    }

    private fun choose(label: Int) {
        compose.onNode(app.destination(label)).performClick()
        compose.waitForIdle()
    }

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private val looseCards get() = hasText(app.string(R.string.loose_cards)) and hasClickAction()

    private fun click(matcher: SemanticsMatcher) {
        compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)
        compose.onNode(matcher).performClick()
        compose.waitForIdle()
    }

    private fun openTheCard() {
        choose(R.string.cards)
        // Two panes show Loose Cards beside Collections already, and one pane waits for the tap.
        click(looseCards)
        click(cardOnPage(card))
        await(app.prayer)
    }

    @Test
    fun aLargeScreenShowsTheRail() {
        startOnHomeOfALargeScreen()

        choose(R.string.prayers)

        compose.onNode(app.destination(R.string.prayers)).assertIsSelected()
        await(app.prayer)
    }

    @Test
    fun theClosedFoldableShowsTheBarAndTheOpenOneTheRail() {
        app.awaitHome().assertIsSelected()

        foldable.hold(Posture.Closed)
        awaitItems(BAR_ITEM)

        foldable.hold(Posture.Flat)
        awaitItems(RAIL_ITEM)
    }

    @Test
    fun foldingAndUnfoldingKeepsTheDestinationAndEveryBackStack() {
        app.awaitHome().assertIsSelected()
        foldable.hold(Posture.Flat)
        awaitItems(RAIL_ITEM)
        openTheCard()
        choose(R.string.home)

        foldable.hold(Posture.Closed)
        awaitItems(BAR_ITEM)
        compose.onNode(app.destination(R.string.home)).assertIsSelected()
        choose(R.string.cards)
        await(app.prayer)

        foldable.hold(Posture.Flat)
        awaitItems(RAIL_ITEM)
        compose.onNode(app.destination(R.string.cards)).assertIsSelected()
        await(app.prayer)
    }

    @Test
    fun tappingTheChosenRailItemShowsItsFirstScreen() {
        startOnHomeOfALargeScreen()
        openTheCard()

        choose(R.string.cards)

        compose.onNode(looseCards).assertIsDisplayed()
        compose.onNodeWithText(app.prayer).assertDoesNotExist()
    }

    @Test
    fun prayerTimeCoversTheRail() {
        startOnHomeOfALargeScreen()
        openTheCard()
        val pray = compose.onNode(hasText(app.string(R.string.pray)) and hasClickAction())
        val window = compose.activity.window.decorView
        val systemArea = checkNotNull(ViewCompat.getRootWindowInsets(window))
            .getInsets(WindowInsetsCompat.Type.navigationBars())
            .bottom
        // The rail has no bar under the screen, so the pinned button keeps clear of the system's area itself.
        assertTrue(pray.fetchSemanticsNode().boundsInWindow.bottom <= window.height - systemArea)

        pray.performClick()
        compose.waitUntilAtLeastOneExists(
            hasContentDescription(app.string(R.string.close_prayer_time)),
            TIMEOUT_MILLIS,
        )

        assertEquals(IntSize(window.width, window.height), compose.onNode(isDialog()).fetchSemanticsNode().size)
        compose.onNodeWithContentDescription(app.string(R.string.close_prayer_time)).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
        awaitItems(RAIL_ITEM)
    }

    @Test
    fun welcomeHasNoRail() {
        startOnHomeOfALargeScreen()
        val application = compose.activity.application as TestPracticingPrayerApplication

        compose.runOnIdle { application.services.onboarding.replay() }
        await(app.string(R.string.welcome))

        compose.onAllNodesWithTag(RAIL_ITEM).assertCountEquals(0)
        compose.onNodeWithText(app.string(R.string.skip_tour)).performClick()
        awaitItems(RAIL_ITEM)
    }

    @Test
    fun everyRailItemSitsAboveALevelHalfFold() {
        app.awaitHome().assertIsSelected()

        val fold = checkNotNull(foldable.hold(Posture.Level).fold)
        awaitItems(RAIL_ITEM)

        val items = compose.onAllNodesWithTag(RAIL_ITEM).fetchSemanticsNodes()
        items.forEach { item ->
            val bottom = item.positionInWindow.y + item.size.height
            assertTrue("An item ends at $bottom, under the fold at ${fold.bounds.top}", bottom <= fold.bounds.top)
        }
    }
}
