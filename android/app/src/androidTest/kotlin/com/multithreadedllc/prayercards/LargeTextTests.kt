package com.multithreadedllc.prayercards

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.prayertime.PrayerSessionActions
import com.multithreadedllc.prayercards.prayertime.PrayerSessionContent
import com.multithreadedllc.prayercards.prayertime.sampleSessionState
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app-wide large-text size, and the two button rows that also reflow by whether their words fit. */
@RunWith(AndroidJUnit4::class)
class LargeTextTests {
    @get:Rule
    val compose = createComposeRule()

    private var width by mutableStateOf(412.dp)
    private var fontScale by mutableFloatStateOf(1f)

    private val isSegment = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    @Test
    fun textIsLargeFromTheFirstAccessibilitySizeOn() {
        val seen = mutableMapOf<Float, Boolean>()
        show { seen[fontScale] = isLargeText() }

        listOf(1f, 1.5f, 1.64f, 1.65f, 1.8f, 2f).forEach { scale ->
            fontScale = scale
            compose.waitForIdle()
        }

        assertEquals(mapOf(1f to false, 1.5f to false, 1.64f to false, 1.65f to true, 1.8f to true, 2f to true), seen)
    }

    @Test
    fun theCountMovesUnderTheNameAtTheLargeSizeAndNotBelowIt() {
        fontScale = 1.64f
        show { Column { CountRow("Large text count test", onClick = {}, count = RowCount(5, R.plurals.card_count)) } }

        compose.onNodeWithText("5", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("5 cards", useUnmergedTree = true).assertDoesNotExist()

        fontScale = 1.65f
        compose.onNodeWithText("5 cards", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("5", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun segmentsStayWhileEachLabelFitsOnOneLineAndBecomeTheMenuWhereOneCannot() {
        width = 400.dp
        fontScale = 1.5f
        show {
            SegmentButtons(
                choices = listOf("New Card", "Existing Card"),
                selected = "New Card",
                onSelect = {},
                label = { it },
            )
        }

        compose.onAllNodes(isSegment).assertCountEquals(2)
        assertEquals(1, lineCount("Existing Card"))

        // Each word still fits its segment here, and the two words together do not.
        width = 240.dp
        compose.waitForIdle()
        compose.onAllNodes(isSegment).assertCountEquals(0)
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList)).assertExists()
    }

    @Test
    fun pauseStaysBetweenPreviousAndNextWhileTheThreeWordsFit() {
        fontScale = 1.5f
        width = 480.dp
        showSession()

        val previous = bounds(R.string.previous)
        val pause = bounds(R.string.pause)
        val next = bounds(R.string.next)
        assertEquals(previous.top, pause.top, 1f)
        assertTrue("$pause between $previous and $next", pause.left > previous.right && pause.right < next.left)
        listOf(R.string.previous, R.string.pause, R.string.next).forEach { assertEquals(1, lineCount(string(it))) }
    }

    @Test
    fun pauseTakesItsOwnRowBelowTheLargeSizeWhereAWordCannotFit() {
        fontScale = 1.5f
        width = 280.dp
        showSession()

        assertPauseAbove()
    }

    @Test
    fun pauseTakesItsOwnRowAtTheLargeSizeWhereTheWordsWouldFit() {
        fontScale = 1.65f
        width = 600.dp
        showSession()

        assertPauseAbove()
    }

    private fun assertPauseAbove() {
        val previous = bounds(R.string.previous)
        val pause = bounds(R.string.pause)
        val next = bounds(R.string.next)
        assertTrue("$pause is not above $previous", pause.bottom <= previous.top)
        assertEquals(previous.left, pause.left, 1f)
        assertEquals(next.right, pause.right, 1f)
    }

    private fun string(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun bounds(label: Int) =
        compose.onNode(hasText(string(label)) and hasClickAction()).fetchSemanticsNode().boundsInRoot

    private fun lineCount(label: String): Int {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        return layouts.single().lineCount
    }

    /** Auto advance on, which is when the bar has Pause. */
    private fun showSession() = show {
        val snackbar = remember { AppSnackbar() }
        CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
            PrayerSessionContent(
                state = sampleSessionState(faceIndex = 1).copy(isAuto = true),
                actions = PrayerSessionActions(),
                windowWidth = width,
            )
        }
    }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(width, 800.dp)) then
                    DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                PracticingPrayerTheme(darkTheme = false) {
                    Surface(Modifier.fillMaxSize()) { content() }
                }
            }
        }
    }
}
