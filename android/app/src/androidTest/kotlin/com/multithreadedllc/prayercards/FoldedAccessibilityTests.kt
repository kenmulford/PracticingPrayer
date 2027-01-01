package com.multithreadedllc.prayercards

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inspector.WindowInspector
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.layout.FoldingFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

// Longer than the app holds an element before it lets it go.
private const val SETTLED_FOCUS_MILLIS = 2_000L

/**
 * What a screen reader reads and focuses in two panes and beside a fold, in the app's own activity over a
 * database of one test's own. A test is skipped on a device that lacks the fold it needs.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FoldedAccessibilityTests : SeededAppTest {
    private val foldable = FoldHelper()
    override val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(DeviceSettingsRule()).around(app)

    @get:Rule
    val testName = TestName()

    @Test
    fun panesSideBySideAreReadTheRailThenEachPaneWhole() = assertEachPaneIsReadWhole(Posture.Upright)

    @Test
    fun panesAboveAndBelowAreReadTheUpperWholeBeforeTheLower() = assertEachPaneIsReadWhole(Posture.Level)

    @Test
    fun aRowInTwoPanesTitlesItsPageAndKeepsTheFocus() = exploringByTouch {
        openPrayers(Posture.Upright)
        val title = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, app.prayer)
        compose.onNode(title).assertDoesNotExist()
        focusByScreenReader(app.prayer)

        assertTrue(node(app.prayer).performAction(AccessibilityNodeInfo.ACTION_CLICK))

        await(title)
        awaitScreenReaderFocus(app.prayer)
    }

    @Test
    fun aScreenOfOnePaneTitlesNoPane() {
        openPrayers(Posture.Closed)

        click(row(app.prayer))

        await(pageTitle(app.prayer))
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, app.prayer)).assertDoesNotExist()
    }

    @Test
    fun theSecondHalfOfABookHasNothingToRead() {
        app.awaitHome()
        app.addCard("Z second ${testName.methodName}")
        app.startPrayerTime()

        val fold = checkNotNull(foldable.hold(Posture.Upright).fold).bounds
        app.awaitPrayerTime()

        val spoken = spokenNodes()
        assertTrue("No Next button", spoken.any { it.spokenWords == string(R.string.next) })
        spoken.forEach { assertTrue("${it.spokenWords} is past the fold", bounds(it).left < fold.right) }
    }

    @Test
    fun onATableTheTopRowAndCardAreReadBeforeTheLargeButtons() {
        app.awaitHome()
        foldable.hold(Posture.Level)
        app.startPrayerTime()

        compose.onNode(hasText(string(R.string.previous)) and hasClickAction()).assertIsNotEnabled()
        assertReadInOrder(
            string(R.string.close_prayer_time),
            app.prayer,
            string(R.string.previous),
            string(R.string.next),
        )
    }

    @Test
    fun foldingAndOpeningKeepTheFocusOnTheSameDestination() = exploringByTouch {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        focusByScreenReader(string(R.string.settings))

        listOf(Posture.Closed, Posture.Flat, Posture.Level, Posture.Flat).forEach {
            foldable.hold(it)
            awaitScreenReaderFocus(string(R.string.settings))
        }
    }

    @Test
    fun foldingAndOpeningKeepTheFocusOnTheSameItemOfAPage() = exploringByTouch {
        openPrayers(Posture.Upright)
        click(row(app.prayer))
        await(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, app.prayer))
        focusByScreenReader(string(R.string.edit_prayer))

        listOf(Posture.Closed, Posture.Flat, Posture.Upright).forEach {
            foldable.hold(it)
            awaitScreenReaderFocus(string(R.string.edit_prayer))
        }
    }

    @Test
    fun foldingAndOpeningKeepTheFocusInADialog() = exploringByTouch {
        openPrayers(Posture.Flat)
        compose.onNode(hasDescription(R.string.new_prayer)).performClick()
        focusByScreenReader(string(R.string.close))

        listOf(Posture.Closed, Posture.Flat).forEach {
            foldable.hold(it)
            awaitScreenReaderFocus(string(R.string.close))
        }
    }

    @Test
    fun anItemThatLeavesTheScreenGetsNoFocusBack() = exploringByTouch {
        openPrayers(Posture.Upright)
        focusByScreenReader(string(R.string.select_a_prayer))

        foldable.hold(Posture.Closed)
        await(row(app.prayer))
        compose.mainClock.advanceTimeBy(SETTLED_FOCUS_MILLIS)

        assertEquals(emptyList<String>(), focusedWords())
    }

    @LargestSizes
    @Test
    fun atTheLargestSizesNothingBesideAFoldCrossesItInLightAndDark() {
        app.awaitHome()
        foldable.hold(Posture.Upright)
        // The rail scrolls at these sizes and the bar does not, and which shows depends on the window's width.
        val scrolled = app.destination(R.string.prayers) and hasAnyAncestor(hasScrollAction())
        if (compose.onAllNodes(scrolled).fetchSemanticsNodes().isNotEmpty()) compose.onNode(scrolled).performScrollTo()
        compose.onNode(app.destination(R.string.prayers)).performClick()

        inLightAndDark {
            listOf(Posture.Upright, Posture.Level).forEach { posture ->
                val fold = checkNotNull(foldable.hold(posture).fold)
                await(row(app.prayer))
                compose.waitForIdle()
                assertNothingCrosses(fold)
                // The largest display size takes the foldable under 600 dp, where the bar shows beside the fold.
                if (posture == Posture.Upright) assertPanesReadWhole()
            }
        }
    }

    @LargestSizes
    @Test
    fun atTheLargestSizesTheCardOfAHalfFoldedPrayerTimeScrollsIntoViewInLightAndDark() {
        app.awaitHome()
        app.startPrayerTime()

        inLightAndDark {
            listOf(Posture.Level, Posture.Upright).forEach { posture ->
                val fold = checkNotNull(foldable.hold(posture).fold)
                app.awaitPrayerTime()
                compose.onNode(hasText(app.prayer)).performScrollTo().assertIsDisplayed()
                assertNothingCrosses(fold)
            }
        }
    }

    private fun assertEachPaneIsReadWhole(posture: Posture) {
        openPrayers(posture)
        assertPanesReadWhole()
    }

    // The rail is read before the panes, and the bar after them.
    private fun assertPanesReadWhole() {
        val rail = compose.onAllNodes(isNavigationItem(onRail = true)).fetchSemanticsNodes().isNotEmpty()
        val panes = listOf(app.prayer, string(R.string.new_prayer), string(R.string.select_a_prayer))
        val settings = listOf(string(R.string.settings))

        assertReadInOrder(*(if (rail) settings + panes else panes + settings).toTypedArray())
    }

    private fun openPrayers(posture: Posture) {
        app.awaitHome()
        foldable.hold(posture)
        click(app.destination(R.string.prayers))
        await(row(app.prayer))
    }

    private fun hasDescription(label: Int) =
        SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(string(label)))

    private fun assertReadInOrder(vararg expected: String) {
        var spoken = emptyList<String>()
        fun positions() = expected.map { words -> spoken.indexOfFirst { words in it } }
        try {
            compose.waitUntil(TIMEOUT_MILLIS) {
                spoken = spokenNodes().map { it.spokenWords }
                positions().let { it.all { at -> at >= 0 } && it == it.sorted() }
            }
        } catch (_: ComposeTimeoutException) {
            // The assertion says what was read instead.
        }
        assertTrue("Read as $spoken", positions().all { it >= 0 } && positions() == positions().sorted())
    }

    // Touch exploration is what lets a screen reader's focus be given at all.
    private fun exploringByTouch(test: () -> Unit) {
        val automation = instrumentation.uiAutomation
        val before = automation.serviceInfo.flags
        fun ask(flags: Int) {
            automation.serviceInfo = automation.serviceInfo.apply { this.flags = flags }
        }
        ask(before or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE)
        try {
            test()
        } finally {
            ask(before)
        }
    }

    /** The visible nodes that have words, in the order a screen reader moves through them. */
    private fun spokenNodes(): List<AccessibilityNodeInfo> =
        compose.screenNodes().inReadingOrder().filter { it.isVisibleToUser && it.spokenWords.isNotEmpty() }

    /** The element that says [words], or the clickable one around them. */
    private fun node(words: String): AccessibilityNodeInfo {
        var found: AccessibilityNodeInfo? = null
        compose.waitUntil(TIMEOUT_MILLIS) {
            val nodes = compose.screenNodes()
            found = nodes.firstOrNull { node -> node.isClickable && node.subtree().any { it.words == words } }
                ?: nodes.firstOrNull { it.words == words }
            found != null
        }
        return checkNotNull(found)
    }

    private fun focusByScreenReader(words: String) {
        assertTrue(node(words).performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS))
        awaitScreenReaderFocus(words)
    }

    private fun focusedWords(): List<String> {
        val automation = instrumentation.uiAutomation
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val focused = automation.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) ?: return emptyList()
        return focused.subtree().map { it.words }.filter { it.isNotEmpty() }
    }

    private fun awaitScreenReaderFocus(words: String) {
        try {
            compose.waitUntil(TIMEOUT_MILLIS) {
                // Before each frame, because a fold builds windows that answer no service yet, as `screenNodes`
                // says, and the app gives the focus back only once.
                instrumentation.runOnMainSync { WindowInspector.getGlobalWindowViews().forEach(::answerScreenReader) }
                words in focusedWords()
            }
        } catch (_: ComposeTimeoutException) {
            // The assertion says where the focus is instead.
        }
        val focused = focusedWords()
        assertTrue("The focus is on $focused, not on $words", words in focused)
    }

    private fun answerScreenReader(view: View) {
        (view as? RootForTest)?.forceAccessibilityForTesting(true)
        if (view is ViewGroup) repeat(view.childCount) { answerScreenReader(view.getChildAt(it)) }
    }

    private fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)

    private fun assertNothingCrosses(fold: FoldingFeature) {
        val at = fold.bounds
        spokenNodes().forEach {
            val own = bounds(it)
            val crosses = if (fold.orientation == FoldingFeature.Orientation.VERTICAL) {
                own.left < at.left && own.right > at.right
            } else {
                own.top < at.top && own.bottom > at.bottom
            }
            assertTrue("${it.spokenWords} at $own crosses the fold at $at", !crosses)
        }
    }

    private fun inLightAndDark(check: () -> Unit) {
        val before = shell("cmd uimode night").substringAfter(": ").trim()
        try {
            listOf("no", "yes").forEach {
                shell("cmd uimode night $it")
                awaitSettledActivity()
                check()
            }
        } finally {
            shell("cmd uimode night $before")
        }
    }
}
