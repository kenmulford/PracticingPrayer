package com.multithreadedllc.prayercards

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SegmentButtonsTests {
    @get:Rule
    val compose = createComposeRule()

    private var width by mutableStateOf(400.dp)
    private var fontScale by mutableFloatStateOf(1f)
    private var choices by mutableStateOf(listOf("Active", "Answered", "All"))
    private var selected by mutableStateOf("Active")
    private val reported = mutableListOf<String>()
    private var density = 1f

    private val isMenuButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList)
    private val isSegment = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    @Test
    fun theChoicesAreSegmentsWithTheChosenOneFilledAndNoCheckMark() {
        show()

        compose.onAllNodes(isSegment).assertCountEquals(3)
        listOf("Active", "Answered", "All").forEach {
            val segment = compose.onNodeWithText(it).assert(isSegment)
            val touch = segment.fetchSemanticsNode().touchBoundsInRoot
            assertTrue("$it ${touch.height}", touch.height >= 48 * density - 1)
        }
        compose.onNodeWithText("Active").assertIsSelected()
        compose.onNodeWithText("Answered").assertIsNotSelected()
        assertFill(PRIMARY, "Active")
        assertFill(SECONDARY_CONTAINER, "Answered")

        compose.onNodeWithText("Answered").performClick()
        compose.runOnIdle { assertEquals(listOf("Answered"), reported) }
        compose.onNodeWithText("Answered").assertIsSelected()
        assertFill(PRIMARY, "Answered")
    }

    @Test
    fun atLargeTextOneButtonOpensAMenuWithTheCurrentChoiceMarked() {
        fontScale = 1.65f
        show()

        compose.onAllNodes(isSegment).assertCountEquals(0)
        compose.onNodeWithText("Answered").assertDoesNotExist()
        compose.onNode(isMenuButton).assert(hasLabel("Active")).performClick()

        compose.onNode(isItem("Active")).assertIsSelected()
        compose.onNode(isItem("Answered")).assertIsNotSelected().assertOnMenu(MENU)
        compose.onNode(isItem("All")).assertIsNotSelected().performClick()

        compose.runOnIdle { assertEquals(listOf("All"), reported) }
        compose.onNodeWithText("Answered").assertDoesNotExist()
        compose.onNode(isMenuButton).assert(hasLabel("All"))
    }

    @Test
    fun systemBackClosesTheMenuWithTheChoiceUnchanged() {
        fontScale = 2f
        show()
        compose.onNode(isMenuButton).performClick()
        compose.onNodeWithText("Answered").assertIsDisplayed()

        compose.pressSystemBack()

        compose.onNodeWithText("Answered").assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<String>(), reported) }
    }

    @Test
    fun aTapOutsideClosesTheMenuWithTheChoiceUnchanged() {
        fontScale = 2f
        show()
        compose.onNode(isMenuButton).performClick()
        compose.onNodeWithText("Answered").assertIsDisplayed()

        compose.tapOutside()

        compose.onNodeWithText("Answered").assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<String>(), reported) }
    }

    @Test
    fun twoChoicesLookAndBehaveTheSameWay() {
        choices = listOf("New Card", "Existing Card")
        selected = "New Card"
        show()

        compose.onAllNodes(isSegment).assertCountEquals(2)
        assertFill(PRIMARY, "New Card")
        compose.onNodeWithText("Existing Card").performClick()
        compose.runOnIdle { assertEquals(listOf("Existing Card"), reported) }

        fontScale = 2f
        compose.onNode(isMenuButton).assert(hasLabel("Existing Card")).performClick()
        compose.onNode(isItem("New Card")).performClick()
        compose.runOnIdle { assertEquals(listOf("Existing Card", "New Card"), reported) }
    }

    @Test
    fun noLabelIsCutOffOrBrokenInsideAWordAtAnyWidthOrTextSize() {
        show()

        listOf(240.dp, 280.dp, 320.dp, 360.dp, 400.dp).forEach { forced ->
            listOf(1f, 1.15f, 1.3f, 1.5f, 1.64f, 1.65f, 2f).forEach { scale ->
                listOf(listOf("Active", "Answered", "All"), listOf("New Card", "Existing Card")).forEach {
                    width = forced
                    fontScale = scale
                    choices = it
                    selected = it[1]
                    compose.waitForIdle()
                    val segments = compose.onAllNodes(isSegment).fetchSemanticsNodes().size
                    val shown = if (segments == 0) listOf(it[1]) else it
                    shown.forEach { label ->
                        val case = "$label at $forced and $scale"
                        val lines = assertWhole(label, case)
                        if (segments > 0) assertEquals(case, 1, lines)
                    }
                }
            }
        }
    }

    @Test
    fun labelsTooWideForTheirSegmentsBecomeTheMenu() {
        width = 240.dp
        fontScale = 1.3f
        show()

        compose.onAllNodes(isSegment).assertCountEquals(0)
        compose.onNode(isMenuButton).assert(hasLabel("Active"))
    }

    private fun hasLabel(label: String) = SemanticsMatcher("has the label $label") { node ->
        node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { it.text == label }
    }

    private fun isItem(label: String) = hasLabel(label) and
        SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    /** The number of lines the label takes, each of which is whole. */
    private fun assertWhole(label: String, case: String): Int {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        val layout = layouts.single()
        assertFalse(case, layout.didOverflowHeight)
        // Each line's own width, because this result can report a paragraph as wide as the space
        // offered when the text under it is narrower.
        (0 until layout.lineCount).forEach {
            val width = layout.getLineRight(it) - layout.getLineLeft(it)
            assertTrue("$case: line $width in ${layout.size.width}", width <= layout.size.width + 1)
        }
        (1 until layout.lineCount).forEach {
            assertTrue(case, label[layout.getLineStart(it) - 1].isWhitespace())
        }
        return layout.lineCount
    }

    /** The color inside the segment's start edge, which its words do not reach. */
    private fun assertFill(color: Color, label: String) {
        val pixels = compose.onNodeWithText(label).captureToImage().toPixelMap()
        assertEquals(label, color.toArgb(), pixels[(6 * density).toInt(), pixels.height / 2].toArgb())
    }

    private fun show() {
        compose.enableAccessibilityChecks()
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(width, 600.dp)) then
                    DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                density = LocalDensity.current.density
                PracticingPrayerTheme(darkTheme = false) {
                    Surface {
                        SegmentButtons(
                            choices = choices,
                            selected = selected,
                            onSelect = {
                                reported += it
                                selected = it
                            },
                            label = { it },
                        )
                    }
                }
            }
        }
    }

    private companion object {
        val PRIMARY = Color(0xFF5A6E4B)
        val SECONDARY_CONTAINER = Color(0xFFCBD9BD)
        val MENU = Color(0xFFF6F0DF)
    }
}
