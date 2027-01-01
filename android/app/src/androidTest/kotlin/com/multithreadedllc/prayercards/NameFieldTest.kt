package com.multithreadedllc.prayercards

import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class NameFieldTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val first = TextFieldState()
    private val last = TextFieldState()
    private lateinit var view: View

    // Out of touch mode, a field that gives up the focus leaves it to the first field, so Done would seem to
    // keep it.
    @Before
    fun enterTouchMode() = instrumentation.setInTouchMode(true)

    @Test
    fun aLongNameWrapsOntoMoreLines() {
        // Said over again, so that it is too long for one line of a tablet too.
        show("A name field test name that is far too long to fit on one line. ".repeat(4).trim())

        val layouts = mutableListOf<TextLayoutResult>()
        field(FIRST).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }

        assertTrue("${layouts.single().lineCount}", layouts.single().lineCount > 1)
    }

    @Test
    fun anEmptyFieldShowsItsLabel() {
        show()

        compose.onNodeWithText(FIRST_LABEL, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun theKeyboardStartsSentencesWithACapitalAndShowsNextOrDone() {
        show()

        field(FIRST).performClick()
        val next = keyboard().first
        field(LAST).performClick()
        val done = keyboard().first

        assertTrue(next.inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0)
        assertEquals(EditorInfo.IME_ACTION_NEXT, next.imeOptions and EditorInfo.IME_MASK_ACTION)
        assertEquals(EditorInfo.IME_ACTION_DONE, done.imeOptions and EditorInfo.IME_MASK_ACTION)
    }

    @Test
    fun theNextKeyMovesOnAndDoneClosesTheKeyboard() {
        show()
        field(FIRST).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(view) > 0 }

        field(FIRST).performImeAction()
        field(LAST).assertIsFocused()
        field(LAST).performImeAction()

        field(FIRST).assertIsNotFocused()
        field(LAST).assertIsNotFocused()
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(view) == 0 }
    }

    @Test
    fun returnOnAHardwareKeyboardAddsNoLineKeepsTheSelectionAndRunsTheAction() {
        show("Hello World")
        field(FIRST).performClick()
        select(6, 11)

        field(FIRST).performKeyInput { pressKey(Key.Enter) }

        field(LAST).assertIsFocused()
        compose.runOnIdle { assertEquals("Hello World", first.text.toString()) }

        field(LAST).performKeyInput { pressKey(Key.NumPadEnter) }

        field(LAST).assertIsNotFocused()
        compose.runOnIdle { assertEquals("", last.text.toString()) }
    }

    @Test
    fun returnOnTheOnScreenKeyboardAddsNoLineKeepsTheSelectionAndRunsTheAction() {
        show("Hello World")
        field(FIRST).performClick()
        select(6, 11)

        type { commitText("\n", 1) }

        field(LAST).assertIsFocused()
        compose.runOnIdle { assertEquals("Hello World", first.text.toString()) }
    }

    @Test
    fun aReturnThatArrivesWithACorrectionKeepsTheCorrection() {
        show("teh")
        field(FIRST).performClick()

        type {
            setComposingRegion(0, 3)
            commitText("the\n", 1)
        }

        field(LAST).assertIsFocused()
        compose.runOnIdle { assertEquals("the", first.text.toString()) }
    }

    @Test
    fun pastedLineBreaksBecomeOneSpaceForEachRun() {
        show()
        field(FIRST).performClick()

        field(FIRST).performTextInput("one\n\n\r\ntwo\u2028three")

        field(FIRST).assertIsFocused()
        compose.runOnIdle { assertEquals("one two three", first.text.toString()) }
    }

    @Test
    fun aPastedBreakThatIsOnlyTheLastCharacterIsDroppedAndRunsTheAction() {
        show()
        field(FIRST).performClick()

        field(FIRST).performTextInput("pasted name\r\n")

        field(LAST).assertIsFocused()
        compose.runOnIdle { assertEquals("pasted name", first.text.toString()) }
    }

    @Test
    fun openingAndFocusingAStoredNameWithALineBreakChangesNothing() {
        show("Stored\nname")
        compose.runOnIdle { assertEquals("Stored\nname", first.text.toString()) }

        field(FIRST).performClick()
        compose.runOnIdle { assertEquals("Stored\nname", first.text.toString()) }

        select(11, 11)
        field(FIRST).performTextInput("s")
        compose.runOnIdle { assertEquals("Stored\nnames", first.text.toString()) }
    }

    @Test
    fun aDisabledFieldShowsItsNameAndCannotBeTypedIn() {
        first.edit { append("Stored name") }
        compose.setContent {
            PracticingPrayerTheme {
                Surface { NameField(first, FIRST_LABEL, Modifier.testTag(FIRST), enabled = false) }
            }
        }

        field(FIRST).assertIsNotEnabled()
        field(FIRST).performClick()
        field(FIRST).assert(!isFocused())
        compose.onNodeWithText("Stored name").assertIsDisplayed()
    }

    private fun show(name: String = "") {
        if (name.isNotEmpty()) first.edit { append(name) }
        compose.setContent {
            val host = LocalView.current
            SideEffect { view = host }
            PracticingPrayerTheme {
                Surface {
                    Column {
                        NameField(first, FIRST_LABEL, Modifier.testTag(FIRST))
                        NameField(last, "Name field test last", Modifier.testTag(LAST), imeAction = ImeAction.Done)
                    }
                }
            }
        }
    }

    private fun field(tag: String) = compose.onNodeWithTag(tag)

    private fun select(start: Int, end: Int) {
        compose.runOnIdle { first.edit { selection = TextRange(start, end) } }
        compose.waitForIdle()
    }

    /** What the focused field tells the keyboard, and the line the keyboard types through. */
    private fun keyboard(): Pair<EditorInfo, InputConnection> {
        compose.waitForIdle()
        return compose.runOnUiThread {
            val info = EditorInfo()
            val connection = checkNotNull(view.onCreateInputConnection(info)) { "no field has the keyboard" }
            info to connection
        }
    }

    private fun type(edit: InputConnection.() -> Unit) {
        val connection = keyboard().second
        compose.runOnUiThread {
            connection.beginBatchEdit()
            connection.edit()
            connection.endBatchEdit()
        }
        compose.waitForIdle()
    }

    private companion object {
        const val FIRST = "name-first"
        const val LAST = "name-last"
        const val FIRST_LABEL = "Name field test first"
        const val TIMEOUT_MILLIS = 10_000L
    }
}
