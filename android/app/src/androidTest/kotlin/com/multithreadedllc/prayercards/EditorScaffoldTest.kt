package com.multithreadedllc.prayercards

import android.content.res.Resources
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDate
import java.time.LocalTime
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/** In memory, so that no test writes the app's settings. */
internal class MemoryStore(vararg stored: Pair<String, Any>) : KeyValueStore {
    val values = mutableMapOf(*stored)

    override fun get(key: String): Any? = values[key]

    override fun putBoolean(key: String, value: Boolean) {
        values[key] = value
    }

    override fun putInt(key: String, value: Int) {
        values[key] = value
    }

    override fun putString(key: String, value: String) {
        values[key] = value
    }
}

/** A card on a collection's page, which is read as one sentence that starts with its name and has no text. */
internal fun cardOnPage(title: String) = hasContentDescription("$title, ", substring = true) and hasClickAction()

/** Not `hasVisualOverflow`, which compares the node with the width it was offered. */
internal fun assertUncut(text: String, layout: TextLayoutResult) {
    assertFalse(text, layout.didOverflowHeight)
    (0 until layout.lineCount).forEach { line ->
        assertFalse(text, layout.isLineEllipsized(line))
        val width = layout.getLineRight(line) - layout.getLineLeft(line)
        assertTrue("$text: $width px in ${layout.size.width}", width <= layout.size.width + 1f)
    }
    assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
}

/** So that no test sets an alarm. */
internal object NoReminders : ReminderCenter {
    override fun shownReminders(): List<ShownReminder> = emptyList()

    override fun removeShown(prayerId: Long) = Unit

    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

@RunWith(AndroidJUnit4::class)
class EditorScaffoldTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    private val editor = EditorProbe()

    @Test
    fun fillsTheDialogWindowWithATopBarOverItsFields() {
        show()

        val screen = compose.activity.windowManager.maximumWindowMetrics.bounds
        val frame = node(compose.onNodeWithTag(EDITOR))
        assertEquals(screen.width(), frame.size.width)
        assertEquals(screen.height(), frame.size.height)
        assertEquals(Offset.Zero, frame.positionOnScreen)

        val close = node(close()).boundsInRoot
        val title = node(compose.onNodeWithText(TITLE)).boundsInRoot
        val save = node(save()).boundsInRoot
        val field = node(field(1)).boundsInRoot
        assertTrue("Close, then the title", close.right <= title.left)
        assertTrue("the title, then Save", title.right <= save.left)
        assertTrue("the fields are under the bar", field.top >= save.bottom)

        // The host's navigation bar would be here if the editor did not cover it.
        val insets = compose.activity.window.decorView.rootWindowInsets
        val row = screen.height() - insets.getInsets(WindowInsets.Type.navigationBars()).bottom - 20
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        val shot = instrumentation.uiAutomation.takeScreenshot()
        assertEquals(PAGE.toArgb(), shot.getPixel(screen.width() / 2, row))
    }

    @Test
    fun saveCallsTheSaveActionOncePerTap() {
        show()

        save().performClick()
        compose.runOnIdle { assertEquals(1, editor.saves) }
        save().performClick()
        compose.runOnIdle { assertEquals(2, editor.saves) }
    }

    @Test
    fun saveIsDimmedAndDoesNothingWhenOffOrSaving() {
        editor.saveEnabled = false
        show()

        save().assertIsNotEnabled().performClick()
        compose.runOnIdle {
            editor.saveEnabled = true
            editor.saving = true
        }
        save().assertIsNotEnabled().performClick()
        compose.runOnIdle {
            assertEquals(0, editor.saves)
            editor.saving = false
        }
        save().assertIsEnabled()
    }

    @Test
    fun closeLeavesAnUnchangedEditorAtOnce() {
        show()

        close().performClick()

        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        compose.onNodeWithTag(EDITOR).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, editor.closes) }
    }

    @Test
    fun systemBackOnAnUnchangedEditorGoesToTheDialogsOwnDismissRequest() {
        show()

        pressBack()

        compose.waitUntil(TIMEOUT_MILLIS) { editor.dismisses == 1 }
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        compose.onNodeWithTag(EDITOR).assertDoesNotExist()
        assertEquals(0, editor.closes)
    }

    @Test
    fun whileASaveRunsAnUnchangedEditorStillLeavesAtOnce() {
        editor.saving = true
        show()

        close().performClick()

        compose.onNodeWithTag(EDITOR).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, editor.closes) }
    }

    @Test
    fun closeOnAChangedEditorAsksWithTwoButtonsOnlyAndKeepEditingKeepsIt() {
        show()
        change()

        close().performClick()

        assertEquals(setOf(DISCARD, KEEP), textsOfTheQuestion())
        compose.onNodeWithText(KEEP).performClick()
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(TYPED, editor.name.text.toString())
            assertEquals(0, editor.closes + editor.dismisses + editor.saves)
        }
    }

    @Test
    fun discardChangesLeavesWithoutSaving() {
        show()
        change()

        close().performClick()
        compose.onNodeWithText(DISCARD).performClick()

        compose.onNodeWithTag(EDITOR).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, editor.closes)
            assertEquals(0, editor.saves)
        }
    }

    @Test
    fun systemBackAsksOnceAndThenClosesTheQuestion() {
        show()
        change()

        pressBack()
        compose.onAllNodesWithText(DISCARD).assertCountEquals(1)
        pressBack()

        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        compose.onNodeWithTag(EDITOR).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, editor.closes + editor.dismisses) }
    }

    @Test
    fun aTapOutsideClosesTheQuestion() {
        show()
        change()
        close().performClick()
        compose.onNodeWithText(DISCARD).assertIsDisplayed()

        tapNearTheTop()

        compose.waitUntil(TIMEOUT_MILLIS) { compose.onAllNodesWithText(DISCARD).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag(EDITOR).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, editor.closes + editor.dismisses) }
    }

    @Test
    fun aSaveThatEndsWithTheEditorOpenGivesTheControlsBack() {
        show()
        change()
        save().performClick()
        compose.runOnIdle { editor.saving = true }

        close().performClick()
        compose.onNodeWithText(KEEP).performClick()
        pressBack()
        compose.onNodeWithText(KEEP).performClick()

        compose.runOnIdle { editor.saving = false }
        save().performClick()
        compose.runOnIdle {
            assertEquals(2, editor.saves)
            assertEquals(TYPED, editor.name.text.toString())
        }
        pressBack()
        compose.onNodeWithText(KEEP).performClick()
        close().performClick()
        compose.onNodeWithText(DISCARD).performClick()
        compose.runOnIdle { assertEquals(1, editor.closes) }
    }

    @Test
    fun theSystemBarIconsAreDarkOnTheLightPage() {
        show()

        assertEquals(true to true, lightSystemBars())
    }

    @Test
    fun theSystemBarIconsAreLightOnTheDarkPage() {
        show(dark = true)

        assertEquals(false to false, lightSystemBars())
    }

    @Test
    fun theLastFieldOfALongEditorStaysAboveTheKeyboard() {
        show(fields = 12)
        val screen = node(compose.onNodeWithTag(EDITOR)).size

        field(12).performScrollTo().performClick()

        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(editor.view) > 0 }
        compose.waitUntil(TIMEOUT_MILLIS) {
            val field = node(field(12))
            val bottom = field.positionInRoot.y + field.size.height
            bottom <= screen.height - imeHeight(editor.view) && field.boundsInRoot.height >= field.size.height - 1
        }
        // The window keeps its size, so the page color stays behind the keyboard.
        assertEquals(screen, node(compose.onNodeWithTag(EDITOR)).size)

        // A keyboard left up would take the next test's Back.
        field(12).performImeAction()
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(editor.view) == 0 }
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
    }

    @Test
    fun aHardwareKeyboardReachesEveryControlAndEnterOpensAField() {
        show(pickers = true)
        field(1).performClick()

        val reached = mutableSetOf<String?>()
        repeat(12) {
            pressKey(KeyEvent.KEYCODE_TAB)
            reached += focused()
        }
        assertEquals(setOf("Close", "Save", name(1), name(2), DAY_LABEL, TIME_LABEL), reached)
        compose.runOnIdle { assertEquals("", editor.name.text.toString()) }

        var steps = 0
        while (focused() != DAY_LABEL && steps++ < 12) pressKey(KeyEvent.KEYCODE_TAB)
        pressKey(KeyEvent.KEYCODE_ENTER)

        compose.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun typedTextAndAnOpenQuestionSurviveRecreation() {
        val content: @Composable () -> Unit = { TestEditor() }
        compose.activityRule.scenario.onActivity { it.setContent(content = content) }
        change()
        close().performClick()

        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { it.setContent(content = content) }

        compose.onNodeWithText(DISCARD).assertIsDisplayed()
        compose.onNodeWithText(KEEP).performClick()
        compose.runOnIdle { assertEquals(TYPED, editor.name.text.toString()) }
    }

    @Test
    fun typedTextAndAnOpenQuestionSurviveProcessDeath() {
        val restoration = StateRestorationTester(compose)
        // With no dialog, because a dialog saves its state where the tester cannot reach.
        restoration.setContent { TestEditor(inDialog = false) }
        change()
        close().performClick()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText(DISCARD).assertIsDisplayed()
        compose.onNodeWithText(KEEP).performClick()
        compose.runOnIdle { assertEquals(TYPED, editor.name.text.toString()) }
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryControlCanBeReached() {
        val title = "Editor title far too long to fit on one line of any phone"
        show(title = title, fields = 8)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(title, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        assertEquals(1, layouts.single().lineCount)
        assertTrue("the title ends in an ellipsis", layouts.single().isLineEllipsized(0))
        compose.assertOnScreen(close())
        compose.assertOnScreen(save())
        (1..8).forEach { field(it).performScrollTo().assertIsDisplayed() }

        change()
        close().performClick()
        compose.assertOnScreen(compose.onNodeWithText(DISCARD))
        compose.assertOnScreen(compose.onNodeWithText(KEEP))
    }

    private fun show(
        title: String = TITLE,
        dark: Boolean = false,
        fields: Int = 2,
        pickers: Boolean = false,
    ) = compose.setContent { TestEditor(title, dark, fields, pickers) }

    @Composable
    private fun TestEditor(
        title: String = TITLE,
        dark: Boolean = false,
        fields: Int = 2,
        pickers: Boolean = false,
        inDialog: Boolean = true,
    ) {
        var open by rememberSaveable { mutableStateOf(true) }
        val frame: @Composable () -> Unit = {
            val name = rememberTextFieldState()
            val others = List(fields - 1) { rememberTextFieldState() }
            val view = LocalView.current
            SideEffect {
                editor.name = name
                editor.view = view
            }
            EditorScaffold(
                title = title,
                isChanged = name.text.isNotEmpty(),
                saveEnabled = editor.saveEnabled,
                isSaving = editor.saving,
                onSave = { editor.saves++ },
                onClose = {
                    editor.closes++
                    open = false
                },
                modifier = Modifier.testTag(EDITOR),
            ) {
                NameField(name, name(1), Modifier.testTag("field-1"))
                others.forEachIndexed { index, state ->
                    val number = index + 2
                    NameField(
                        state = state,
                        label = name(number),
                        modifier = Modifier.testTag("field-$number"),
                        imeAction = if (number == fields) ImeAction.Done else ImeAction.Next,
                    )
                }
                if (pickers) {
                    DateField(DAY_LABEL, LocalDate.of(2026, 3, 10), onDateChange = {})
                    TimeField(TIME_LABEL, LocalTime.of(14, 30), onTimeChange = {})
                }
            }
        }
        if (inDialog) {
            EditorHost(
                open = open,
                dark = dark,
                onDismiss = {
                    editor.dismisses++
                    open = false
                },
                content = frame,
            )
        } else {
            PracticingPrayerTheme(darkTheme = dark) { if (open) frame() }
        }
    }

    private fun name(number: Int) = "Editor frame name $number"

    private fun field(number: Int) = compose.onNodeWithTag("field-$number")

    private fun close() = compose.onNodeWithContentDescription("Close")

    private fun save() = compose.onNodeWithText("Save")

    private fun node(interaction: SemanticsNodeInteraction): SemanticsNode = interaction.fetchSemanticsNode()

    /** A change made without focusing a field, so no keyboard takes the next Back. */
    private fun change() {
        compose.runOnIdle { editor.name.setTextAndPlaceCursorAtEnd(TYPED) }
        compose.waitForIdle()
    }

    private fun pressBack() = pressKey(KeyEvent.KEYCODE_BACK)

    /** Through the system, as a key on a real keyboard or the back button goes. */
    private fun pressKey(code: Int) {
        compose.waitForIdle()
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        instrumentation.sendKeyDownUpSync(code)
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.waitForIdle()
    }

    private fun tapNearTheTop() {
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        val screen = compose.activity.windowManager.maximumWindowMetrics.bounds
        val down = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, screen.width() / 2f, screen.height() / 8f, 0)
            instrumentation.sendPointerSync(event)
            event.recycle()
        }
    }

    /** The name of the control that has the focus. */
    private fun focused(): String? {
        // The screen under the dialog keeps a focus of its own.
        val inEditor = isFocused() and hasAnyAncestor(isDialog())
        val config = compose.onAllNodes(inEditor).fetchSemanticsNodes().singleOrNull()?.config ?: return null
        return config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
    }

    private fun textsOfTheQuestion(): Set<String> {
        var root = node(compose.onNodeWithText(DISCARD, useUnmergedTree = true))
        while (true) root = root.parent ?: break
        fun texts(node: SemanticsNode): List<String> =
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                node.children.flatMap(::texts)
        return texts(root).toSet()
    }

    private fun lightSystemBars(): Pair<Boolean, Boolean> {
        compose.waitForIdle()
        return compose.runOnUiThread {
            val window = (editor.view.parent as DialogWindowProvider).window
            val controller = WindowCompat.getInsetsController(window, editor.view)
            controller.isAppearanceLightStatusBars to controller.isAppearanceLightNavigationBars
        }
    }

    private class EditorProbe {
        var saves = 0
        var closes = 0
        var dismisses = 0
        var saveEnabled by mutableStateOf(true)
        var saving by mutableStateOf(false)
        lateinit var name: TextFieldState
        lateinit var view: View
    }

    private companion object {
        const val EDITOR = "editor"
        const val TITLE = "Editor frame test"
        const val TYPED = "Typed in the editor frame test"
        const val DAY_LABEL = "Editor frame day"
        const val TIME_LABEL = "Editor frame time"
        const val DISCARD = "Discard Changes"
        const val KEEP = "Keep Editing"
        const val SETTLE_MILLIS = 300L
        const val TIMEOUT_MILLIS = 10_000L
        val PAGE = Color(0xFFEBE4D3)
    }
}

/** Hosts [content] as an editor route does: a full-screen dialog over a screen with a navigation bar. */
@Composable
internal fun EditorHost(open: Boolean, dark: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    PracticingPrayerTheme(darkTheme = dark) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(selected = true, onClick = {}, icon = {}, label = { Text("Home") })
                }
            },
        ) { padding -> Box(Modifier.padding(padding)) }
        if (open) {
            Dialog(
                onDismissRequest = onDismiss,
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
                content = content,
            )
        }
    }
}

/** A test at 200% text and the largest display size. */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
internal annotation class LargestSizes

/** A test in a low window, [heightDp] high. */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
internal annotation class ShortWindow(val heightDp: Int = 280)

/** A test in a tablet's window, held wide. */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
internal annotation class WideWindow

/** Sets the device up as a test asks before its activity launches, and puts it back. */
internal class DeviceSettingsRule : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            val largest = description.getAnnotation(LargestSizes::class.java) != null
            val short = description.getAnnotation(ShortWindow::class.java)
            val wide = description.getAnnotation(WideWindow::class.java) != null
            if (!largest && short == null && !wide) return base.evaluate()

            // A class's phone window is a size and density that this keeps, and puts back.
            val sizeSet = overridden("size")
            val densitySet = overridden("density")
            val (width, height) = (sizeSet ?: physical("size")).split("x").map { it.toInt() }
            val density = (densitySet ?: physical("density")).toInt()
            val fontScale = textSizeSetting()
            try {
                if (largest) {
                    setTextSize("2.0")
                    // The largest step Settings offers: 1.5 times the default, but never under 320 dp wide.
                    shell("wm density ${minOf(density * 3 / 2, minOf(width, height) / 2)}")
                }
                if (short != null) shell("wm size ${width}x${short.heightDp * density / 160}")
                // 1280 by 800 dp.
                if (wide) {
                    shell("wm size 2560x1600")
                    shell("wm density 320")
                }
                base.evaluate()
            } finally {
                if (largest || wide) shell("wm density ${densitySet ?: "reset"}")
                if (short != null || wide) shell("wm size ${sizeSet ?: "reset"}")
                // Last, because a change of size or density stores the text size that is in use at that moment.
                if (largest) setTextSize(fontScale)
            }
        }
    }
}

private fun physical(what: String): String =
    shell("wm $what").lineSequence().first { it.startsWith("Physical") }.substringAfter(": ").trim()

private fun overridden(what: String): String? =
    shell("wm $what").lineSequence().firstOrNull { it.startsWith("Override") }?.substringAfter(": ")?.trim()

/** Whether the screen is a phone's, whatever size and density a test has set. */
internal fun isPhoneScreen(): Boolean =
    physical("size").split("x").minOf { it.toInt() } * 160 / physical("density").toInt() < 600

internal val instrumentation get() = InstrumentationRegistry.getInstrumentation()

/** Returns once the command has ended. */
internal fun shell(command: String): String =
    ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
        .use { it.readBytes().decodeToString() }

/** The stored text size: a number, or `null` where none is set. */
internal fun textSizeSetting(): String = shell("settings get system font_scale").trim()

/** Stores [setting], as [textSizeSetting] reads it, and returns once the configuration shows it. */
internal fun setTextSize(setting: String) {
    val store = {
        shell(
            if (setting == "null") "settings delete system font_scale"
            else "settings put system font_scale $setting",
        )
        Unit
    }
    store()
    // Stored again until it shows, because Android writes each new size back to the setting after the app
    // has heard of it, and that late write can undo a size stored right after another.
    awaitTextSize(setting, again = store)
}

/** The system applies the setting after the command that stores it has ended. */
internal fun awaitTextSize(setting: String = textSizeSetting(), again: () -> Unit = {}) {
    val scale = setting.toFloatOrNull() ?: 1f
    val deadline = SystemClock.elapsedRealtime() + 10_000
    var asked = SystemClock.elapsedRealtime()
    while (Resources.getSystem().configuration.fontScale != scale) {
        check(SystemClock.elapsedRealtime() < deadline) { "The text size did not become $scale" }
        if (SystemClock.elapsedRealtime() - asked >= 1_000) {
            asked = SystemClock.elapsedRealtime()
            again()
        }
        SystemClock.sleep(100)
    }
}

internal fun imeHeight(view: View): Int {
    var height = 0
    instrumentation.runOnMainSync {
        height = ViewCompat.getRootWindowInsets(view)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
    }
    return height
}

/** Runs inline, as `Dispatchers.Unconfined` does, which refuses `limitedParallelism`. */
internal object InlineDispatcher : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
}

/** Fails unless all of the node is on the screen, which `assertIsDisplayed` does not ask. */
internal fun ComposeTestRule.assertOnScreen(interaction: SemanticsNodeInteraction) {
    interaction.assertIsDisplayed()
    val node = interaction.fetchSemanticsNode()
    // The node's own bounds, because those of what a node scrolls reach past the screen.
    val (start, end) = runOnUiThread {
        node.positionOnScreen to node.positionOnScreen + Offset(node.size.width.toFloat(), node.size.height.toFloat())
    }
    val screen = instrumentation.uiAutomation.takeScreenshot()
    assertTrue(
        "$start to $end on a ${screen.width} by ${screen.height} screen",
        start.x >= -1f && start.y >= -1f && end.x <= screen.width + 1f && end.y <= screen.height + 1f,
    )
}
