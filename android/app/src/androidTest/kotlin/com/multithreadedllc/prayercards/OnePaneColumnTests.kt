package com.multithreadedllc.prayercards

import android.graphics.Rect as FoldBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.layout.FoldingFeature
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import java.time.LocalDateTime
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val ROW = "Row "

/**
 * The column of the one-pane screens and their move off a half-fold, in the app's own activity over a
 * database of one test's own. A test is skipped on a device that lacks the screen or the fold it needs.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class OnePaneColumnTests {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @get:Rule
    val testName = TestName()

    private val compose get() = app.compose

    private val database: PrayerDatabase get() = app.database

    private val title get() = words(R.string.home) and !isSelectable()

    // The line fills Home's column, and shows once the counts are read.
    private val line get() = words(R.string.not_prayed_yet)

    private val quickAdd get() = hasContentDescription(app.string(R.string.quick_add)) and hasClickAction()

    private val homeButtons
        get() = listOf(R.string.prayer_time, R.string.been_a_while, R.string.unanswered, R.string.active_cards)
            .map(::button)

    private fun words(id: Int) = hasText(app.string(id))

    private fun button(id: Int) = words(id) and hasClickAction()

    private fun px(dp: Int): Float = dp * compose.activity.resources.displayMetrics.density

    /**
     * Where the upper half of a level fold ends. A row scrolled into view can stop there, because the screen's
     * 16 dp margin, which makes 20 dp from the middle at rest, scrolls with the list.
     */
    private fun upperHalfEnd(fold: FoldBounds): Float = fold.exactCenterY() - px(4)

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun bounds(matcher: SemanticsMatcher): Rect = compose.onNode(matcher).fetchSemanticsNode().boundsInWindow

    private fun content(): Rect = bounds(hasTestTag("shell-content"))

    private fun systemBars(): Insets =
        checkNotNull(ViewCompat.getRootWindowInsets(compose.activity.window.decorView))
            .getInsets(WindowInsetsCompat.Type.systemBars())

    private fun awaitHome() {
        app.awaitHome().assertIsSelected()
        await(line)
    }

    private fun startOnHomeOfALargeScreen() {
        assumeTrue(compose.activity.resources.configuration.smallestScreenWidthDp >= 600)
        awaitHome()
    }

    /** [column] is centered beside the rail, [widest] dp wide or what is left inside [margins] dp. */
    private fun assertColumn(column: Rect, widest: Int, margins: Int = 0) {
        val content = content()
        val end = content.right - systemBars().right
        assertEquals(min(px(widest), end - content.left - px(margins)), column.width, 2f)
        assertEquals(column.left - content.left, end - column.right, 2f)
    }

    /** Scrolls to the node of [matcher] and fails unless all of it is over [limit]. */
    private fun assertReachableOver(matcher: SemanticsMatcher, limit: Float) {
        val node = compose.onNode(matcher).performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val shown = node.boundsInWindow
        assertEquals("cut off", node.size.height.toFloat(), shown.height, 2f)
        assertTrue("ends at ${shown.bottom}, past $limit", shown.bottom <= limit + 1f)
    }

    @Test
    fun aLargeScreenCentersHomeInAColumnBesideTheRail() {
        startOnHomeOfALargeScreen()

        assertColumn(bounds(line), widest = 600, margins = 32)
        val content = content()
        val bars = systemBars()
        assertEquals(content.left + px(16), bounds(title).left, 2f)
        assertEquals(content.right - bars.right - px(16), bounds(quickAdd).right, 2f)
        assertEquals(content.bottom - bars.bottom - px(16), bounds(quickAdd).bottom, 2f)
    }

    @Test
    fun theListsAndPagesOpenedFromHomeKeepToTheColumn() {
        startOnHomeOfALargeScreen()

        compose.onNode(button(R.string.unanswered)).performClick()
        val prayer = hasText(app.prayer) and hasClickAction()
        await(prayer)
        compose.waitForIdle()
        assertColumn(bounds(prayer), widest = 632)

        compose.onNode(prayer).performClick()
        val card = hasText("Card ${testName.methodName}") and hasClickAction()
        await(card)
        compose.waitForIdle()
        assertColumn(bounds(card), widest = 632)
        // The back arrow stays at the edge of the content area.
        val back = bounds(hasContentDescription(app.string(R.string.navigate_up)))
        assertTrue("${back.left}", back.left <= content().left + px(16))
    }

    @Test
    fun theFlatFoldableCentersTheColumnAcrossItsCrease() {
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Flat).fold)
        await(line)

        val column = bounds(line)
        assertColumn(column, widest = 600, margins = 32)
        if (fold.orientation == FoldingFeature.Orientation.VERTICAL) {
            assertTrue("$column, fold ${fold.bounds}", column.left < fold.bounds.left)
            assertTrue("$column, fold ${fold.bounds}", column.right > fold.bounds.right)
        }
    }

    @Test
    fun anUprightHalfFoldMovesHomeIntoTheStartHalf() {
        awaitHome()

        val fold = checkNotNull(foldable.hold(Posture.Upright).fold).bounds
        val limit = fold.exactCenterX() - px(20)
        await(line)
        compose.waitUntil(TIMEOUT_MILLIS) { bounds(line).right <= limit + 1f }

        (homeButtons + title + line + words(R.string.today)).forEach {
            compose.onNode(it).assertIsDisplayed()
            val end = bounds(it).right
            assertTrue("ends at $end, past $limit", end <= limit + 1f)
        }
        compose.onNode(quickAdd).assertIsDisplayed()
        assertTrue(bounds(quickAdd).right <= fold.left - px(16) + 1f)
    }

    @Test
    fun aLevelHalfFoldMovesHomeIntoTheUpperHalf() {
        awaitHome()

        val fold = checkNotNull(foldable.hold(Posture.Level).fold).bounds
        val limit = upperHalfEnd(fold)
        await(line)
        compose.waitUntil(TIMEOUT_MILLIS) { bounds(quickAdd).bottom <= fold.top - px(16) + 1f }

        compose.onNode(title).assertIsDisplayed()
        (homeButtons + line + words(R.string.today)).forEach { assertReachableOver(it, limit) }
    }

    @Test
    fun atTwiceTheTextSizeTheUpperHalfReachesEveryRowAndButton() {
        awaitHome()
        val scale = shell("settings get system font_scale").trim()
        try {
            shell("settings put system font_scale 2.0")
            val fold = checkNotNull(foldable.hold(Posture.Level).fold).bounds
            val limit = upperHalfEnd(fold)
            compose.waitUntil(TIMEOUT_MILLIS) { compose.activity.resources.configuration.fontScale == 2f }
            await(line)
            compose.waitUntil(TIMEOUT_MILLIS) { bounds(quickAdd).bottom <= fold.top - px(16) + 1f }

            (homeButtons + line + words(R.string.today)).forEach { assertReachableOver(it, limit) }
        } finally {
            shell(
                if (scale == "null") "settings delete system font_scale"
                else "settings put system font_scale $scale",
            )
        }
    }

    @Test
    fun foldingAndUnfoldingKeepsTheOpenPageAndItsScrollPosition() {
        val store = PrayerStore(database)
        val now = LocalDateTime.now()
        val card = CardMutations(database, AppPreferences(MemoryStore()))
            .create(CardDraft("Rows ${testName.methodName}"), now)
        repeat(40) { store.create(PrayerDraft(card.id, "$ROW%02d ${testName.methodName}".format(it)), now) }
        app.awaitHome()
        foldable.hold(Posture.Flat)
        await(button(R.string.unanswered))
        compose.onNode(button(R.string.unanswered)).performClick()
        await(hasText(ROW, substring = true))
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        compose.waitForIdle()
        val row = compose.onAllNodes(hasText(ROW, substring = true) and hasClickAction())
            .fetchSemanticsNodes()
            .minBy { it.boundsInRoot.top }
            .config[SemanticsProperties.Text]
            .first { it.text.startsWith(ROW) }
            .text

        listOf(Posture.Upright, Posture.Flat, Posture.Level, Posture.Flat).forEach { posture ->
            foldable.hold(posture)
            await(hasText(row))
            compose.onNodeWithText(row).assertIsDisplayed()
            compose.onNode(words(R.string.unanswered)).assertIsDisplayed()
        }
    }
}
