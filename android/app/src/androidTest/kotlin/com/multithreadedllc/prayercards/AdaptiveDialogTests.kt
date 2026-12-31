package com.multithreadedllc.prayercards

import android.graphics.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.prayers.prayerTestTag
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/**
 * The editors as dialogs on the app's own activity: their form in a wide and a narrow window, and which side of
 * a fold they, a confirmation, a sheet and a message keep to. A test of a display or a fold state that the
 * device does not have is skipped.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AdaptiveDialogTests {
    private val testName = TestName()
    private val foldable = FoldHelper()
    private val app = SeededAppRule()
    private val compose = app.compose

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(testName).around(foldable).around(app)

    private val typed get() = "Typed ${testName.methodName}"

    private val inDialog = hasAnyAncestor(isDialog())

    @Test
    fun aWideWindowShowsTheEditorAsADialog() {
        assumeWideWindow()

        openQuickAdd()

        val window = compose.onNode(isDialog()).fetchSemanticsNode().size
        val dialog = pane().fetchSemanticsNode().size
        val widest = 560 * compose.activity.resources.displayMetrics.density
        assertTrue("$dialog in $window", dialog.width <= widest + 1 && dialog.width < window.width)
        assertTrue("$dialog in $window", dialog.height < window.height)
    }

    @Test
    fun aTapOnTheScrimClosesAnUnchangedEditor() {
        assumeWideWindow()
        openQuickAdd()

        tapScrim()

        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
    }

    @Test
    fun aTapOnTheScrimAsksBeforeAChangedEditorCloses() {
        assumeWideWindow()
        openQuickAdd()
        typeTitle()

        tapScrim()

        click(hasText(app.string(R.string.keep_editing)) and hasClickAction())
        await(hasText(typed))
    }

    @Test
    fun aClosedFoldableShowsTheEditorFullScreen() {
        foldable.hold(Posture.Closed)

        openQuickAdd()

        val window = compose.onNode(isDialog()).fetchSemanticsNode().size
        assertEquals(window.width, pane().fetchSemanticsNode().size.width)
    }

    @Test
    fun anUprightFoldPutsTheDialogInTheHalfAtTheEnd() {
        val fold = hold(Posture.Upright)

        openQuickAdd()

        val left = pane().fetchSemanticsNode().positionOnScreen.x
        assertTrue("$left of $fold", left >= fold.right)
    }

    @Test
    fun aLevelHalfFoldPutsTheDialogAboveTheFold() {
        val fold = hold(Posture.Level)

        openQuickAdd()

        val node = pane().fetchSemanticsNode()
        val bottom = node.positionOnScreen.y + node.size.height
        assertTrue("$bottom of $fold", bottom <= fold.top)
    }

    @Test
    fun aConfirmationKeepsToOneSideOfTheFold() {
        val fold = hold(Posture.Upright)
        openQuickAdd()
        typeTitle()

        click(hasContentDescription(app.string(R.string.close)) and hasClickAction())

        awaitAtTheEnd(hasText(app.string(R.string.discard_changes)) and hasClickAction(), fold)
        awaitAtTheEnd(hasText(app.string(R.string.keep_editing)) and hasClickAction(), fold)
    }

    @Test
    fun aSheetKeepsToOneSideOfTheFold() {
        val fold = hold(Posture.Upright)
        app.awaitHome()

        click(hasText(app.string(R.string.prayer_time)) and hasClickAction())

        awaitAtTheEnd(hasText(app.string(R.string.all_prayers)) and hasClickAction(), fold)
    }

    @Test
    fun aMessageShowsOffTheFold() {
        val fold = hold(Posture.Upright)
        openQuickAdd()
        typeTitle()

        click(hasText(app.string(R.string.save)) and hasClickAction())

        val saved = hasText(app.string(R.string.prayer_saved))
        await(saved)
        val node = compose.onNode(saved).fetchSemanticsNode()
        val left = node.positionOnScreen.x
        val right = left + node.size.width
        assertTrue("$left..$right over $fold", right <= fold.left || left >= fold.right)
    }

    @Test
    fun aTypedValueAndItsFocusOutliveFolding() {
        foldable.hold(Posture.Closed)
        openQuickAdd()
        val field = titleField()
        compose.onNode(field).performClick()
        compose.onNode(field).performTextInput(typed)

        foldable.hold(Posture.Flat)

        await(hasSetTextAction() and hasText(typed) and isFocused())

        foldable.hold(Posture.Closed)

        await(hasSetTextAction() and hasText(typed) and isFocused())
    }

    @Test
    fun theCursorInQuickAddsDetailsOutlivesARebuiltActivity() {
        openQuickAdd()
        val details = shownField(R.string.details)
        compose.onNode(details).performClick()
        compose.waitForIdle()

        compose.activityRule.scenario.recreate()

        await(details and isFocused())
    }

    @Test
    fun addingAPrayerKeepsTheCursorInTheDetailsOfQuickAdd() {
        openQuickAdd()
        val details = shownField(R.string.details)
        compose.onNode(details).performClick()
        awaitDialogAboveKeyboard()

        val add = hasText(app.string(R.string.add_prayer)) and hasClickAction() and inDialog
        compose.onNode(hasScrollToNodeAction() and inDialog).performScrollToNode(add)
        // A tap that moves no focus, as a touch on the button does.
        compose.onNode(add).performSemanticsAction(SemanticsActions.OnClick)
        // The first prayer can be deleted only once a second one is there, which can be out of sight.
        await(hasContentDescription(compose.activity.getString(R.string.delete_prayer_number, 1)))

        compose.onNode(details and hasAnyAncestor(hasTestTag(prayerTestTag(0)))).assertIsFocused()
    }

    private val isWide get() = compose.activity.resources.configuration.screenWidthDp >= 600

    private fun assumeWideWindow() {
        assumeTrue(isWide)
    }

    /**
     * Waits until the dialog has made room for the keyboard. The keyboard rises on its own clock, which
     * waitForIdle does not wait for, and shortens the dialog's list from below, so that a row scrolled to before
     * then drops out of the tree.
     */
    private fun awaitDialogAboveKeyboard() {
        val window = compose.onNode(isDialog()).fetchSemanticsNode()
        val view = (window.root as ViewRootForTest).view
        // A centered dialog keeps a margin to the keyboard, and a full-screen one reaches it.
        val margin = if (isWide) (16 * compose.activity.resources.displayMetrics.density).roundToInt() else 0
        compose.waitUntil(TIMEOUT_MILLIS) {
            val keyboard = imeHeight(view)
            val dialog = pane().fetchSemanticsNode()
            keyboard > 0 && dialog.positionOnScreen.y + dialog.size.height <= window.size.height - keyboard - margin
        }
    }

    /** Returns where the fold lies, in the window of the app. */
    private fun hold(posture: Posture): Rect = checkNotNull(foldable.hold(posture).fold).bounds

    private fun openQuickAdd() {
        app.awaitHome()
        val quickAdd = app.string(R.string.quick_add)
        click((hasText(quickAdd) or hasContentDescription(quickAdd)) and hasClickAction())
        compose.waitUntilAtLeastOneExists(paneTitle(), TIMEOUT_MILLIS)
    }

    private fun paneTitle() =
        SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, app.string(R.string.quick_add))

    private fun pane() = compose.onNode(paneTitle())

    /** The title field of the first prayer, scrolled into view. */
    private fun titleField() = shownField(R.string.title)

    /** The field of the first prayer with [label], scrolled into view. */
    private fun shownField(label: Int): SemanticsMatcher {
        val field = hasSetTextAction() and hasText(app.string(label)) and inDialog
        val list = hasScrollToNodeAction() and inDialog
        await(list)
        compose.onNode(list).performScrollToNode(field)
        compose.waitForIdle()
        return field
    }

    /** Sets the text with no focus, so that no keyboard covers the screen. */
    private fun typeTitle() {
        val field = titleField()
        compose.onNode(field).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(typed)) }
        compose.waitForIdle()
    }

    // The dialog's window covers the screen, and the dialog itself stops short of its left edge.
    private fun tapScrim() {
        compose.onNode(isDialog()).performTouchInput { click(Offset(4f, height / 2f)) }
        compose.waitForIdle()
    }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
        compose.waitForIdle()
    }

    // Waits, because a window takes its bounds after its content is composed.
    private fun awaitAtTheEnd(matcher: SemanticsMatcher, fold: Rect) {
        await(matcher)
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.onNode(matcher).fetchSemanticsNode().positionOnScreen.x >= fold.right
        }
    }
}
