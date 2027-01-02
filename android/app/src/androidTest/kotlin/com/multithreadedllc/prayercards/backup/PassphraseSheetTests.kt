package com.multithreadedllc.prayercards.backup

import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.EditorWindowProperties
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.assertUncut
import com.multithreadedllc.prayercards.imeHeight
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val SETTLE_MILLIS = 300L
private const val SHEET = "passphrase-sheet"
private const val RULE = "At least 12 characters. You'll need this passphrase to restore your protected cards. " +
    "We can't recover it for you."
private const val TOO_SHORT = "At least 12 characters."
private const val RESTORE_NOTE =
    "This backup includes protected cards. Enter its passphrase to restore everything."
private const val WRONG = "That passphrase isn't right. Nothing was replaced. Try again."
private const val RENAMES_NOTE = "Restoring this backup on an Apple device or in app version 1.7 renames each " +
    "Hidden collection, for example to \"Protected\"."
private const val WITHOUT ="Restore Without Protected Cards"
private const val WITHOUT_NOTE =
    "Replaces all your current data, including protected cards, with everything else in this backup."

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PassphraseSheetTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    private val passphrase = TextFieldState()
    private val confirmed = mutableListOf<String>()
    private var closes = 0
    private val said = mutableListOf<String>()

    private fun show(use: Use = Use.ProtectBackup, dark: Boolean = false, withKeyboard: Boolean = true) =
        compose.setContent {
            val sheet: @Composable () -> Unit = {
                PracticingPrayerTheme(darkTheme = dark) {
                    PassphraseSheet(
                        use,
                        passphrase,
                        onConfirm = { confirmed += it },
                        onClose = { closes++ },
                        modifier = Modifier.testTag(SHEET),
                        announce = { said += it },
                    )
                }
            }
            if (withKeyboard) sheet() else WithoutKeyboard(sheet)
        }

    private fun field() = compose.onNode(hasSetTextAction())

    private fun button(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private fun message(text: String) = compose.onNodeWithText(text, useUnmergedTree = true)

    private fun text() = compose.runOnIdle { passphrase.text.toString() }

    private fun awaitFocus() = compose.waitUntil(TIMEOUT_MILLIS) {
        compose.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().size == 1
    }

    /** The view of the sheet's own window. */
    private fun view(): View = (field().fetchSemanticsNode().root as ViewRootForTest).view

    private fun awaitKeyboard() {
        awaitFocus()
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(view()) > 0 }
    }

    private fun scrollToTheEnd() {
        // A keyboard that still opens resizes the list, which then scrolls back to the focused field.
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        val column = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
            hasAnyDescendant(hasSetTextAction())
        compose.onNode(column).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        compose.waitForIdle()
    }

    private fun assertKeyboardStays() {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        assertTrue("the keyboard closed", imeHeight(view()) > 0)
    }

    /** What the focused field tells the keyboard, and the line the keyboard types through. */
    private fun keyboard(): Pair<EditorInfo, InputConnection> {
        awaitFocus()
        compose.waitForIdle()
        val view = view()
        return compose.runOnUiThread {
            val info = EditorInfo()
            val connection = checkNotNull(view.onCreateInputConnection(info)) { "no field has the keyboard" }
            info to connection
        }
    }

    private fun type(typed: String) {
        val connection = keyboard().second
        compose.runOnUiThread { connection.commitText(typed, 1) }
        compose.waitForIdle()
    }

    private fun assertPlainPasswordKeyboard() {
        val info = keyboard().first
        assertEquals(InputType.TYPE_CLASS_TEXT, info.inputType and InputType.TYPE_MASK_CLASS)
        assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, info.inputType and InputType.TYPE_MASK_VARIATION)
        val altering = InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE or
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_CAP_WORDS or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        assertEquals(0, info.inputType and altering)
        assertEquals(EditorInfo.IME_ACTION_DONE, info.imeOptions and EditorInfo.IME_MASK_ACTION)
    }

    // A curly quote or a long dash changes the passphrase's UTF-8 bytes, so the derived key.
    private fun assertTypedQuotesAndDashesAreKept() {
        assertPlainPasswordKeyboard()
        type("'\"--")
        assertEquals("'\"--", text())

        compose.onNodeWithContentDescription("Show passphrase").performClick()

        assertPlainPasswordKeyboard()
        type(" '\"--")
        assertEquals("'\"-- '\"--", text())
    }

    private fun showForm(use: Use) = compose.setContent {
        PracticingPrayerTheme {
            var isShown by remember { mutableStateOf(false) }
            PassphraseForm(
                use = use,
                passphrase = passphrase,
                isShown = isShown,
                isRefused = false,
                onToggleShown = { isShown = !isShown },
                onConfirm = {},
                onClose = {},
            )
        }
    }

    private var isChecking by mutableStateOf(false)
    private var isWrong by mutableStateOf(false)
    private var refusals by mutableIntStateOf(0)
    private var withoutProtected = 0

    /** Enter Passphrase as a restore shows it, with the states that a test sets. */
    private fun showRestore(withKeyboard: Boolean = false) = compose.setContent {
        val sheet: @Composable () -> Unit = {
            PracticingPrayerTheme {
                PassphraseSheet(
                    Use.EnterPassphrase,
                    passphrase,
                    onConfirm = { confirmed += it },
                    onClose = { closes++ },
                    isChecking = isChecking,
                    isWrongPassphrase = isWrong,
                    refusals = refusals,
                    onRestoreWithoutProtected = { withoutProtected++ },
                    announce = { said += it },
                )
            }
        }
        if (withKeyboard) sheet() else WithoutKeyboard(sheet)
    }

    // By its label, so that a disabled field is found too.
    private fun passphraseField() = compose.onNode(
        hasText("Passphrase") and SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText),
    )

    private fun progress() = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))

    /** As the flow does when a check finds the passphrase wrong. */
    private fun refuse() {
        compose.runOnIdle { isChecking = true }
        compose.waitForIdle()
        compose.runOnIdle {
            passphrase.clearText()
            isChecking = false
            isWrong = true
            refusals++
        }
    }

    private fun assertRefused() {
        message(WRONG).assertIsDisplayed()
        message(RESTORE_NOTE).assertDoesNotExist()
        passphraseField().assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, WRONG))
        // The flow speaks it, so a message from the sheet too would be a second one.
        compose.runOnIdle { assertEquals(emptyList<String>(), said) }
    }

    @Test
    fun restoreWithoutProtectedCardsSitsUnderTheFieldAndOverItsNoteAndTakesAnyEntry() {
        showRestore()
        awaitFocus()

        val field = passphraseField().fetchSemanticsNode().boundsInRoot
        val without = button(WITHOUT).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val top = without.fetchSemanticsNode().boundsInRoot
        val note = message(WITHOUT_NOTE).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(top.top >= field.bottom - 1f)
        assertTrue(note.top >= top.bottom - 1f)

        without.performClick()
        field().performTextInput("abc")
        without.performClick()

        compose.runOnIdle {
            assertEquals(2, withoutProtected)
            assertTrue(confirmed.isEmpty())
        }
    }

    @Test
    fun protectBackupOffersNoRestoreWithoutProtectedCards() {
        show(Use.ProtectBackup, withKeyboard = false)

        compose.onNodeWithText(WITHOUT).assertDoesNotExist()
        compose.onNodeWithText(WITHOUT_NOTE).assertDoesNotExist()
        progress().assertDoesNotExist()
    }

    @Test
    fun protectBackupSaysWhereARestoreRenamesAHiddenCollection() {
        show(Use.ProtectBackup, withKeyboard = false)

        message(RENAMES_NOTE).assertIsDisplayed()
    }

    @Test
    fun enterPassphraseSaysNothingOfRenamedCollections() {
        showRestore()

        message(RENAMES_NOTE).assertDoesNotExist()
    }

    @Test
    fun whileThePassphraseIsCheckedOnlyCloseWorks() {
        showRestore()
        awaitFocus()
        field().performTextInput("abc")

        compose.runOnIdle { isChecking = true }

        progress().assertIsDisplayed()
        button("Restore").assertDoesNotExist()
        passphraseField().assertIsNotEnabled()
        compose.onNodeWithContentDescription("Show passphrase").assertIsNotEnabled()
        button(WITHOUT).assertIsNotEnabled()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
        compose.onNodeWithContentDescription("Close").performClick()
        compose.pressSystemBack()

        compose.waitUntil(TIMEOUT_MILLIS) { closes == 2 }
        compose.runOnIdle {
            assertTrue(confirmed.isEmpty())
            assertEquals(0, withoutProtected)
        }
    }

    @Test
    fun aWrongPassphraseSaysSoUnderTheFieldUntilTheNextCheck() {
        showRestore()
        awaitFocus()

        refuse()

        assertRefused()
        field().performTextInput("again")
        assertRefused()

        compose.runOnIdle {
            isChecking = true
            isWrong = false
        }

        message(WRONG).assertDoesNotExist()
        message(RESTORE_NOTE).assertIsDisplayed()

        refuse()

        assertRefused()
    }

    @Test
    fun afterEveryRefusalTheEmptyFieldHasTheFocusAndTheKeyboardAgain() {
        showRestore(withKeyboard = true)
        awaitKeyboard()

        repeat(2) {
            type("not it")

            refuse()

            awaitKeyboard()
            assertKeyboardStays()
            field().assertIsFocused()
            assertEquals("", text())
            assertRefused()
        }
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesRestoreWithoutProtectedCardsScrollsAboveTheKeyboard() {
        showRestore(withKeyboard = true)
        awaitKeyboard()

        scrollToTheEnd()

        val screen = compose.activity.windowManager.maximumWindowMetrics.bounds
        val note = message(WITHOUT_NOTE).fetchSemanticsNode()
        val bottom = note.positionInRoot.y + note.size.height
        assertTrue("$bottom", bottom <= screen.height() - imeHeight(view()))
        val layouts = mutableListOf<TextLayoutResult>()
        message(WITHOUT_NOTE).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        assertUncut(WITHOUT_NOTE, layouts.single())
    }

    @Test
    fun theShownFieldKeepsTypedQuotesAndDashesToProtect() {
        showForm(Use.ProtectBackup)

        assertTypedQuotesAndDashesAreKept()
    }

    @Test
    fun theShownFieldKeepsTypedQuotesAndDashesToRestore() {
        showForm(Use.EnterPassphrase)

        assertTypedQuotesAndDashesAreKept()
    }

    @Test
    fun aPresentedSheetKeepsTypedQuotesAndDashesToProtect() {
        show(Use.ProtectBackup)

        assertTypedQuotesAndDashesAreKept()
    }

    @Test
    fun aPresentedSheetKeepsTypedQuotesAndDashesToRestore() {
        show(Use.EnterPassphrase)

        assertTypedQuotesAndDashesAreKept()
    }

    @Test
    fun aPassphraseTooShortToProtectABackupIsRefusedWithAMessage() {
        listOf("", "abcdefghijk").forEach {
            val message = Use.ProtectBackup.refusalMessage(it, isChecking = false)
            assertEquals(R.string.passphrase_length_hint, message)
            assertEquals(TOO_SHORT, compose.activity.getString(checkNotNull(message)))
        }
    }

    @Test
    fun anEmptyEntryARunningCheckAndAnAcceptedPassphraseAreNotAnnounced() {
        assertNull(Use.EnterPassphrase.refusalMessage("", isChecking = false))
        assertNull(Use.ProtectBackup.refusalMessage("abcdefghijk", isChecking = true))
        assertNull(Use.ProtectBackup.refusalMessage("abcdefghijkl", isChecking = false))
    }

    @Test
    fun thePassphraseRuleGivesTheLengthAndSaysItCantBeRecovered() {
        assertEquals(RULE, compose.activity.getString(Use.ProtectBackup.supportingText))
    }

    // The form in a window of an editor's kind, because the sheet's own window is secure, which a screenshot
    // leaves out.
    private fun showFormInAnEditorWindow(dark: Boolean) = compose.setContent {
        PracticingPrayerTheme(darkTheme = dark) {
            Dialog(onDismissRequest = {}, properties = EditorWindowProperties) {
                PassphraseForm(
                    use = Use.ProtectBackup,
                    passphrase = passphrase,
                    isShown = false,
                    isRefused = false,
                    onToggleShown = {},
                    onConfirm = {},
                    onClose = {},
                    modifier = Modifier.testTag(SHEET),
                )
            }
        }
    }

    private fun assertThePageColorReachesTheKeyboard(dark: Boolean, page: Color) {
        showFormInAnEditorWindow(dark)
        awaitKeyboard()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)

        val screen = compose.activity.windowManager.maximumWindowMetrics.bounds
        // The window keeps its size, so its page color is what stands behind the keyboard. Sampled clear of
        // the shadow that the keyboard casts upward.
        assertEquals(screen.height(), compose.onNodeWithTag(SHEET).fetchSemanticsNode().size.height)
        val keyboard = imeHeight(view())
        val shot = instrumentation.uiAutomation.takeScreenshot()
        val clearOfTheShadow = with(compose.density) { 16.dp.roundToPx() }
        assertEquals(page.toArgb(), shot.getPixel(5, screen.height() - keyboard - clearOfTheShadow))
    }

    @Test
    fun thePageColorReachesBehindTheKeyboardInLight() {
        assertThePageColorReachesTheKeyboard(dark = false, page = Color(0xFFEBE4D3))
    }

    @Test
    fun thePageColorReachesBehindTheKeyboardInDark() {
        assertThePageColorReachesTheKeyboard(dark = true, page = Color(0xFF12110B))
    }

    private fun assertTheNextKeyKeepsTheTypedPassphrase(use: Use) {
        show(use)

        type("abcdef")
        field().performImeAction()
        type("g")
        assertEquals("abcdefg", text())

        compose.onNodeWithContentDescription("Show passphrase").performClick()
        type("hij")
        compose.onNodeWithContentDescription("Hide passphrase").performClick()
        type("k")

        assertEquals("abcdefghijk", text())
    }

    @Test
    fun theNextKeyAfterEditingBeginsAgainKeepsTheTypedPassphraseToProtect() {
        assertTheNextKeyKeepsTheTypedPassphrase(Use.ProtectBackup)
    }

    @Test
    fun theNextKeyAfterEditingBeginsAgainKeepsTheTypedPassphraseToRestore() {
        assertTheNextKeyKeepsTheTypedPassphrase(Use.EnterPassphrase)
    }

    @Test
    fun itOpensWithAnEmptyFocusedFieldTheKeyboardAndSaveOff() {
        show()

        awaitKeyboard()

        compose.onNodeWithText("Protect Backup").assertIsDisplayed()
        compose.onNodeWithContentDescription("Show passphrase").assertIsDisplayed()
        button("Save").assertIsNotEnabled()
        assertEquals("", text())
    }

    @Test
    fun saveIsOffBelowTwelveUtf16UnitsAndOnFromTwelve() {
        show(withKeyboard = false)
        awaitFocus()

        field().performTextInput("abcdefghijk")
        button("Save").assertIsNotEnabled()
        field().performTextInput("l")
        button("Save").assertIsEnabled()

        // Two units for each of these, as `PassphrasePolicy` counts them.
        compose.runOnIdle { passphrase.setTextAndPlaceCursorAtEnd("\uD83D\uDE4F".repeat(5) + "a") }
        button("Save").assertIsNotEnabled()
        compose.runOnIdle { passphrase.setTextAndPlaceCursorAtEnd("\uD83D\uDE4F".repeat(6)) }
        button("Save").assertIsEnabled()
    }

    @Test
    fun doneEnterAndSaveConfirmTheTextExactlyAsTyped() {
        show(withKeyboard = false)
        awaitFocus()
        field().performTextInput("  Twelve Plus  ")

        field().performImeAction()
        field().performKeyInput { pressKey(Key.Enter) }
        field().performKeyInput { pressKey(Key.NumPadEnter) }
        button("Save").performClick()

        compose.runOnIdle { assertEquals(List(4) { "  Twelve Plus  " }, confirmed) }
    }

    @Test
    fun aShortEntryFromEveryReturnKeyKeepsTheSheetTheFocusTheKeyboardAndTheText() {
        show()
        awaitKeyboard()
        field().performTextInput("abcdefghijk")

        listOf<() -> Unit>(
            { field().performImeAction() },
            { field().performKeyInput { pressKey(Key.Enter) } },
            { field().performKeyInput { pressKey(Key.NumPadEnter) } },
        ).forEach { send ->
            send()

            field().assertIsFocused()
            compose.onNodeWithText("Protect Backup").assertIsDisplayed()
            assertKeyboardStays()
            assertEquals("abcdefghijk", text())
        }
        compose.runOnIdle { assertTrue(confirmed.isEmpty()) }
    }

    @Test
    fun aRefusedEntryShowsTheShortMessageInPlaceOfTheRuleUntilTheTextChanges() {
        show(withKeyboard = false)
        awaitFocus()
        field().performTextInput("abc")
        message(RULE).assertIsDisplayed()
        field().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))

        field().performImeAction()

        message(RULE).assertDoesNotExist()
        message(TOO_SHORT).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(TOO_SHORT), said) }
        field().assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, TOO_SHORT))

        field().performTextInput("d")

        message(TOO_SHORT).assertDoesNotExist()
        message(RULE).assertIsDisplayed()
        field().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
    }

    @Test
    fun theShowButtonKeepsTheTextTheCursorTheFocusAndTheKeyboard() {
        show()
        awaitKeyboard()
        field().performTextInput("abcdef")
        compose.runOnIdle { passphrase.edit { selection = TextRange(2) } }

        fun assertKept() {
            field().assertIsFocused()
            assertKeyboardStays()
            compose.runOnIdle {
                assertEquals("abcdef", passphrase.text.toString())
                assertEquals(TextRange(2), passphrase.selection)
            }
        }

        compose.onNodeWithContentDescription("Show passphrase").performClick()
        assertKept()
        field().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("abcdef")),
        )
        compose.onNodeWithContentDescription("Show passphrase").assertDoesNotExist()

        compose.onNodeWithContentDescription("Hide passphrase").performClick()
        assertKept()
        compose.onNodeWithContentDescription("Show passphrase").assertIsDisplayed()
    }

    @Test
    fun enterPassphraseRestoresAnyEntryButAnEmptyOne() {
        show(Use.EnterPassphrase, withKeyboard = false)
        awaitFocus()

        compose.onNodeWithText("Enter Passphrase").assertIsDisplayed()
        message(RESTORE_NOTE).assertIsDisplayed()
        button("Restore").assertIsNotEnabled()
        compose.onNodeWithText("Save").assertDoesNotExist()

        field().performImeAction()
        field().performKeyInput { pressKey(Key.Enter) }

        field().assertIsFocused()
        field().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        message(RESTORE_NOTE).assertIsDisplayed()
        compose.runOnIdle { assertTrue(confirmed.isEmpty()) }

        field().performTextInput("a")
        button("Restore").assertIsEnabled()
        field().performImeAction()

        compose.runOnIdle { assertEquals(listOf("a"), confirmed) }
    }

    @Test
    fun aScreenReaderReadsCloseAndTheFieldWithTheTextUnderIt() {
        show(withKeyboard = false)

        compose.onNodeWithContentDescription("Close").assert(hasClickAction())
        field().assert(hasText("Passphrase")).assert(hasText(RULE))
    }

    @Test
    fun closeAndSystemBackLeaveWithNoDiscardQuestion() {
        show(withKeyboard = false)
        awaitFocus()
        field().performTextInput("abc")

        compose.onNodeWithContentDescription("Close").performClick()
        compose.runOnIdle { assertEquals(1, closes) }
        compose.pressSystemBack()

        compose.waitUntil(TIMEOUT_MILLIS) { closes == 2 }
        compose.onNodeWithText("Discard Changes").assertDoesNotExist()
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesTheProtectBackupTitleShowsInFullAndTheLabelStaysAbove() {
        show(withKeyboard = false)
        assertTitleUncut("Protect Backup")
        assertLabelAbove()

        field().performTextInput("Morning")
        assertLabelAbove()

        field().performImeAction()
        message(TOO_SHORT).assertExists()
        assertLabelAbove()
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesTheEnterPassphraseTitleShowsInFull() {
        show(Use.EnterPassphrase, withKeyboard = false)

        assertTitleUncut("Enter Passphrase")
        assertLabelAbove()
    }

    private fun assertTitleUncut(title: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        message(title).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        assertUncut(title, layouts.single())
    }

    private fun assertLabelAbove() {
        val box = field().fetchSemanticsNode()
        val label = compose.onNode(
            hasText("Passphrase") and hasAnyAncestor(hasSetTextAction()),
            useUnmergedTree = true,
        ).fetchSemanticsNode()
        // A label above the field starts 4 dp in, and one on the field's own line 16 dp in.
        val limit = with(box.layoutInfo.density) { 8.dp.toPx() }
        assertTrue("the label is not above its field", label.positionInRoot.x - box.positionInRoot.x < limit)
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesTheRuleWrapsAndScrollsIntoViewAndTheButtonsStay() {
        show()
        awaitKeyboard()
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        val layouts = mutableListOf<TextLayoutResult>()
        message(RULE).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        assertUncut(RULE, layouts.single())
        assertTrue(layouts.single().lineCount > 1)

        scrollToTheEnd()

        val screen = compose.activity.windowManager.maximumWindowMetrics.bounds
        val rule = message(RULE).fetchSemanticsNode()
        val bottom = rule.positionInRoot.y + rule.size.height
        assertTrue("$bottom", bottom <= screen.height() - imeHeight(view()))
        compose.assertOnScreen(compose.onNodeWithContentDescription("Close"))
        compose.assertOnScreen(button("Save"))
    }
}
