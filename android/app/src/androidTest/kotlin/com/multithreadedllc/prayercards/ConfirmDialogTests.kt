package com.multithreadedllc.prayercards

import android.content.res.Configuration
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.collections.CollectionDeleteQuestion
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlin.math.abs
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

internal fun ComposeTestRule.pressSystemBack() {
    waitForIdle()
    InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
    waitForIdle()
}

/**
 * Shows [content] with no on-screen keyboard. A keyboard rises on the system's time, which a test does not
 * wait for. It can cover a row after the test has scrolled to it, so that the tap hits nothing, and a
 * search field, which holds its text by value, can have its older copy sent back over text that a test
 * set while the keyboard attached. A person types through the keyboard and sees it, so never meets either.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun WithoutKeyboard(content: @Composable () -> Unit) =
    InterceptPlatformTextInput({ _, _ -> awaitCancellation() }, content)

/**
 * [content] at the font scale [scale], for one that opens a dialog. A dialog is its own window and takes its
 * font scale from the context of the view under it, which `DeviceConfigurationOverride.FontScale` leaves alone.
 */
@Composable
internal fun WithFontScale(scale: Float, content: @Composable () -> Unit) {
    AndroidView(
        factory = { context ->
            val scaled = ContextThemeWrapper(context, context.theme)
            scaled.applyOverrideConfiguration(Configuration().apply { fontScale = scale })
            ComposeView(scaled).apply { setContent(content) }
        },
    )
}

/**
 * Taps low on the screen, clear of a dialog in the middle and of a menu at the top. A bottom sheet
 * takes a smaller [heightFraction], to be hit above it.
 */
internal fun ComposeTestRule.tapOutside(heightFraction: Float = 0.9f, widthFraction: Float = 0.5f) {
    waitForIdle()
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val screen = instrumentation.targetContext.resources.displayMetrics
    val downAt = SystemClock.uptimeMillis()
    listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
        val event = MotionEvent.obtain(
            downAt,
            SystemClock.uptimeMillis(),
            action,
            screen.widthPixels * widthFraction,
            screen.heightPixels * heightFraction,
            0,
        )
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        instrumentation.uiAutomation.injectInputEvent(event, true)
        event.recycle()
    }
    waitForIdle()
}

/** The one of [light] and [dark] that the app's theme draws, which follows the device's setting. */
private fun asThemed(light: Color, dark: Color): Color {
    val mode = InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration.uiMode
    return if (mode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) dark else light
}

internal val themedMenuColor: Color get() = asThemed(Color(0xFFF6F0DF), Color(0xFF27241A))

internal val themedAccentText: Color get() = asThemed(Color(0xFF4A5D3D), Color(0xFF9DB58A))

private fun Color.isNear(other: Color) =
    listOf(red - other.red, green - other.green, blue - other.blue).all { abs(it) <= 2f / 255f }

/** That some pixel of the node is [color]. */
internal fun SemanticsNodeInteraction.assertDrawnIn(color: Color, label: String) {
    val pixels = captureToImage().toPixelMap()
    val drawn = (0 until pixels.width).any { x ->
        (0 until pixels.height).any { y -> pixels[x, y].isNear(color) }
    }
    assertTrue("$label is not drawn in $color", drawn)
}

/**
 * That the menu behind this item is [color]. It is read at one point of the item's start, where the item
 * draws nothing, because the blended edges of light words on a dark menu pass close to its color.
 */
internal fun SemanticsNodeInteraction.assertOnMenu(color: Color = themedMenuColor) {
    val density = fetchSemanticsNode().layoutInfo.density.density
    val pixels = captureToImage().toPixelMap()
    val pixel = pixels[(6 * density).toInt(), pixels.height / 2]
    assertTrue("The menu is $pixel, not $color", pixel.isNear(color))
}

@RunWith(AndroidJUnit4::class)
class ConfirmDialogTests {
    @get:Rule
    val compose = createComposeRule()

    private var shown by mutableStateOf(true)
    private var fontScale by mutableFloatStateOf(1f)
    private val calls = mutableListOf<String>()

    @Test
    fun itNamesTheItemAndShowsItsDeleteButtonInTheErrorColor() {
        show()

        compose.onNodeWithText(TITLE).assertIsDisplayed()
        compose.onNodeWithText(MESSAGE).assertIsDisplayed()
        listOf("Delete", "Cancel").forEach {
            compose.onNodeWithText(it)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        }
        assertDrawnIn(ERROR, "Delete")
        assertDrawnIn(ACCENT_TEXT, "Cancel")
    }

    @Test
    fun aConfirmThatDoesNotDeleteUsesTheAccent() {
        show(destructive = false, message = null)

        compose.onNodeWithText(MESSAGE).assertDoesNotExist()
        assertDrawnIn(ACCENT_TEXT, "Delete")
    }

    @Test
    fun confirmCallsOnlyItsOwnAction() {
        show(second = true)

        compose.onNodeWithText("Delete").performClick()

        compose.runOnIdle { assertEquals(listOf("delete"), calls) }
    }

    @Test
    fun cancelClosesWithoutActing() {
        show()

        compose.onNodeWithText("Cancel").performClick()

        assertDismissed()
    }

    @Test
    fun systemBackClosesWithoutActing() {
        show()

        compose.pressSystemBack()

        assertDismissed()
    }

    @Test
    fun aTapOutsideClosesWithoutActing() {
        show()

        compose.tapOutside()

        assertDismissed()
    }

    @Test
    fun aSecondActionSitsBetweenDeleteAndCancel() {
        show(second = true)

        val order = listOf("Cancel", SECOND, "Delete").map {
            compose.onNodeWithText(it).fetchSemanticsNode().positionOnScreen
        }
        val row = order.zipWithNext().all { (first, next) -> first.x < next.x }
        val stack = order.zipWithNext().all { (lower, higher) -> lower.y > higher.y }
        assertTrue("$order", row || stack)

        compose.onNodeWithText(SECOND).performClick()
        compose.runOnIdle { assertEquals(listOf("second"), calls) }
    }

    @Test
    fun atTwoHundredPercentTheDeleteCollectionChoicesStand16dpApartAndEachActs() {
        val choices = listOf("Delete All Cards & Prayers", "Unassign Cards", "Cancel")
        compose.enableAccessibilityChecks()
        compose.setContent {
            WithFontScale(2f) {
                PracticingPrayerTheme(darkTheme = false) {
                    CollectionDeleteQuestion(
                        name = "Confirm Dialog Test",
                        onUnassign = { calls += "unassign" },
                        onDeleteAll = { calls += "delete all" },
                        onCancel = { calls += "cancel" },
                    )
                }
            }
        }

        val nodes = choices.map { compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode() }
        nodes.zipWithNext().forEach { (higher, lower) ->
            val gap = with(higher.layoutInfo.density) { 16.dp.toPx() }
            assertEquals("$choices", gap, lower.boundsInRoot.top - higher.boundsInRoot.bottom, 1f)
        }

        choices.forEach { compose.onNodeWithText(it).performClick() }
        compose.runOnIdle { assertEquals(listOf("delete all", "unassign", "cancel"), calls) }
    }

    @Test
    fun atTwoHundredPercentTheMessageScrollsAndEveryButtonStaysReachable() {
        fontScale = 2f
        val long = "Every confirm dialog test prayer on this card is deleted with it. ".repeat(40)
        show(second = true, message = long)

        val layouts = mutableListOf<TextLayoutResult>()
        val message = compose.onNodeWithText(long)
        message.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        assertEquals(2f, layouts.single().layoutInput.density.fontScale)
        assertScrolls(long)

        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText(SECOND).assertIsDisplayed()
        compose.onNodeWithText("Delete").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("delete"), calls) }
    }

    @Test
    fun atTwoHundredPercentALongTitleScrollsWithItsMessageAndEveryButtonStaysReachable() {
        fontScale = 2f
        val long = "Delete the confirm dialog test prayer for a neighbor before the winter? ".repeat(20)
        show(title = long)

        assertScrolls(long)
        compose.onNodeWithText(MESSAGE).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Delete").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("delete"), calls) }
    }

    private fun assertScrolls(held: String) {
        val scrollable = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val scroll = compose.onNode(scrollable and hasAnyDescendant(hasText(held)))
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue("${scroll.maxValue()}", scroll.maxValue() > 0f)
    }

    private fun assertDismissed() {
        compose.onNodeWithText(TITLE).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("dismiss"), calls) }
    }

    private fun assertDrawnIn(color: Color, label: String) {
        compose.onNodeWithText(label).assertDrawnIn(color, label)
    }

    private fun show(
        destructive: Boolean = true,
        message: String? = MESSAGE,
        second: Boolean = false,
        title: String = TITLE,
    ) {
        compose.enableAccessibilityChecks()
        compose.setContent {
            WithFontScale(fontScale) {
                PracticingPrayerTheme(darkTheme = false) {
                    if (shown) {
                        ConfirmDialog(
                            title = title,
                            confirm = DialogAction("Delete", { calls += "delete" }, destructive),
                            onDismiss = {
                                calls += "dismiss"
                                shown = false
                            },
                            message = message,
                            secondAction = if (second) DialogAction(SECOND, { calls += "second" }) else null,
                        )
                    }
                }
            }
        }
    }

    private companion object {
        const val TITLE = "Delete Confirm Dialog Test?"
        const val MESSAGE = "This can't be undone."
        const val SECOND = "Keep Prayers"
        val ERROR = Color(0xFFA2352D)
        val ACCENT_TEXT = Color(0xFF4A5D3D)
    }
}
