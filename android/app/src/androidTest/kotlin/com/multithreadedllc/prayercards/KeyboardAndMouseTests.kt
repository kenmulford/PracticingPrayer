package com.multithreadedllc.prayercards

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

private const val WAIT_MILLIS = 10_000L
private const val MOST_PRESSES = 60

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
abstract class HardwareInputTest {
    internal val foldable = FoldHelper()
    protected val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    protected val compose get() = app.compose

    protected fun string(id: Int) = app.string(id)

    protected val row get() = hasText(app.prayer) and hasClickAction()

    protected val addPrayer get() = hasContentDescription(string(R.string.new_prayer)) and hasClickAction()

    protected val editPrayer get() = hasContentDescription(string(R.string.edit_prayer)) and hasClickAction()

    protected val search get() = hasSetTextAction()

    protected val title get() = hasSetTextAction() and hasText(string(R.string.title))

    protected val details get() = hasSetTextAction() and hasText(string(R.string.details))

    protected val keepEditing get() = hasText(string(R.string.keep_editing))

    // Outside touch mode, where a row or a button can take focus, as it can once a key is pressed.
    @Before
    fun leaveTouchMode() = getInstrumentation().setInTouchMode(false)

    @After
    fun returnToTouchMode() = getInstrumentation().setInTouchMode(true)

    // Sent through the system, so that they reach the window that has the keyboard, as a real key does.
    protected fun press(keyCode: Int, meta: Int = 0) {
        compose.waitForIdle()
        val down = SystemClock.uptimeMillis()
        getInstrumentation().sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        getInstrumentation().sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_UP, keyCode, 0, meta))
        compose.waitForIdle()
    }

    protected fun tab() = press(KeyEvent.KEYCODE_TAB)

    protected fun shiftTab() = press(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)

    protected fun has(matcher: SemanticsMatcher) =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    protected fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, WAIT_MILLIS)

    protected fun awaitGone(matcher: SemanticsMatcher) = compose.waitUntilDoesNotExist(matcher, WAIT_MILLIS)

    protected fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
        compose.waitForIdle()
    }

    protected fun tabTo(matcher: SemanticsMatcher) {
        repeat(MOST_PRESSES) {
            tab()
            if (has(matcher and isFocused())) return
        }
        throw AssertionError("Tab never reached ${matcher.description}")
    }

    /** The order in which one round of Tab from the first of [targets] reaches them, by their places in that list. */
    protected fun orderOf(vararg targets: SemanticsMatcher): List<Int> {
        // Focus can be anywhere as the round begins.
        tabTo(targets[0])
        val reached = mutableListOf(0)
        repeat(MOST_PRESSES) {
            tab()
            val at = targets.indexOfFirst { has(it and isFocused()) }
            if (at >= 0) {
                if (at in reached) return reached
                reached += at
            }
        }
        return reached
    }

    protected fun startOnLargeScreen() {
        app.awaitHome()
        assumeTrue(compose.activity.resources.configuration.smallestScreenWidthDp >= 600)
    }

    protected fun openPrayers() {
        click(app.destination(R.string.prayers))
        await(row)
    }

    protected fun openEditorOfThePrayer() {
        openPrayers()
        click(row)
        click(editPrayer)
        await(title)
    }
}

/** A hardware keyboard and a mouse on a tablet. */
@OptIn(ExperimentalTestApi::class)
class KeyboardAndMouseTests : HardwareInputTest() {
    @Test
    fun tabGoesThroughTheRailAndThenThePrayersInReadingOrder() {
        startOnLargeScreen()
        openPrayers()
        val segment = hasText(string(R.string.active)) and hasClickAction()
        val targets = arrayOf(
            app.destination(R.string.home),
            app.destination(R.string.prayers),
            search,
            segment,
            row,
            addPrayer,
        )

        assertEquals(targets.indices.toList(), orderOf(*targets))

        tabTo(row)
        shiftTab()
        assertFalse(has(row and isFocused()))
        tab()
        compose.onNode(row).assertIsFocused()
    }

    @Test
    fun tabAndShiftTabLeaveDetailsWithoutTypingATab() {
        startOnLargeScreen()
        openPrayers()
        click(addPrayer)
        click(details)
        compose.onNode(details).assertIsFocused()

        tab()
        assertFalse(has(details and isFocused()))
        shiftTab()
        compose.onNode(details).assertIsFocused()

        val typed = compose.onNode(details).fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        assertFalse(typed.contains('\t'))
    }

    @Test
    fun anOpenDialogKeepsFocus() {
        startOnLargeScreen()
        openPrayers()
        click(addPrayer)
        await(title)
        val behind = SemanticsMatcher("is behind the dialog") {
            app.destination(R.string.home).matches(it) || addPrayer.matches(it) || row.matches(it)
        }
        // Keys go to the window behind until the dialog's own has the focus.
        compose.waitUntil(WAIT_MILLIS) { !compose.activity.hasWindowFocus() }
        getInstrumentation().uiAutomation.waitForIdle(300, WAIT_MILLIS)

        val reached = mutableListOf<String>()
        repeat(MOST_PRESSES / 2) {
            tab()
            assertFalse(has(behind and isFocused()))
            // The window behind can still mark a control that no key reaches.
            val inDialog = compose.onAllNodes(isFocused() and hasAnyAncestor(isDialog())).fetchSemanticsNodes()
            reached += inDialog.joinToString { node ->
                listOfNotNull(
                    node.config.getOrNull(SemanticsProperties.ContentDescription),
                    node.config.getOrNull(SemanticsProperties.Text),
                ).toString()
            }
            // The card field clears its children's semantics, so a Tab that lands on it marks no node.
            assertTrue("Focused in the dialog after each Tab: $reached", inDialog.size <= 1)
        }
        assertTrue("Tab did not wrap: $reached", reached.count { "Close" in it } > 1)
        assertFalse("Tab left the dialog: $reached", reached.zipWithNext().any { (one, next) -> one + next == "" })
    }

    @Test
    fun escapeOnAnEditedEditorAsksFirstWithAndWithoutAFocusedField() {
        startOnLargeScreen()
        openEditorOfThePrayer()
        // Changes the title without putting focus on any control.
        compose.onNode(title).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("Changed")) }
        compose.waitForIdle()

        press(KeyEvent.KEYCODE_ESCAPE)
        await(keepEditing)
        press(KeyEvent.KEYCODE_ESCAPE)
        awaitGone(keepEditing)

        click(title)
        press(KeyEvent.KEYCODE_ESCAPE)
        await(keepEditing)
        press(KeyEvent.KEYCODE_ESCAPE)
        awaitGone(keepEditing)
        compose.onNode(title).assertIsDisplayed()
    }

    @Test
    fun focusReturnsToWhatOpenedTheEditor() {
        startOnLargeScreen()
        openPrayers()
        tabTo(addPrayer)

        press(KeyEvent.KEYCODE_ENTER)
        await(title)
        press(KeyEvent.KEYCODE_ESCAPE)
        awaitGone(title)

        compose.onNode(addPrayer).assertIsFocused()
    }

    @Test
    fun enterDeletesNothingUnlessTheConfirmingButtonHasFocus() {
        startOnLargeScreen()
        openPrayers()
        click(row)
        val delete = hasText(string(R.string.delete_prayer)) and hasClickAction()
        await(delete)
        tabTo(delete)
        press(KeyEvent.KEYCODE_ENTER)
        val cancel = hasText(string(R.string.cancel))
        await(cancel)

        press(KeyEvent.KEYCODE_ENTER)
        // A deletion writes off the main thread, which idling does not wait for.
        SystemClock.sleep(1_000)
        compose.waitForIdle()

        compose.onNode(row).assertIsDisplayed()
    }

    @Test
    fun aRightClickOpensTheRowsMenuAndNotItsPage() {
        startOnLargeScreen()
        openPrayers()

        compose.onNode(row).performMouseInput { rightClick() }

        await(hasText(string(R.string.delete_prayer)) or hasText(string(R.string.delete)))
        compose.onNode(editPrayer).assertDoesNotExist()
    }
}

/** A hardware keyboard on an unfolded foldable. */
class KeyboardAndMouseFoldTests : HardwareInputTest() {
    @Test
    fun tabGoesThroughThePrayersListBeforeTheOpenPrayerOnAFoldable() {
        app.awaitHome()
        // A device with no fold states skips the test here.
        foldable.hold(Posture.Flat)
        app.awaitHome()
        openPrayers()
        click(row)
        await(editPrayer)

        val targets = arrayOf(row, addPrayer, editPrayer)

        assertEquals(targets.indices.toList(), orderOf(*targets))
    }
}
