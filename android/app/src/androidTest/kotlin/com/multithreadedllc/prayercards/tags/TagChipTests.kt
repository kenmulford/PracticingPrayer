package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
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
class TagChipTests {
    @get:Rule
    val compose = createComposeRule()

    private var density = 1f

    @Test
    fun aChipIsAButtonAtLeast48HighThatCallsItsAction() {
        compose.enableAccessibilityChecks()
        var taps = 0
        show { TagChip("Chip tap test", "#2E5A9A", onClick = { taps++ }) }

        compose.onNodeWithText("Chip tap test")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.runOnIdle { assertEquals(1, taps) }
    }

    @Test
    fun aChipWithAOneLetterNameIsAtLeast48Wide() {
        show { TagChip("I", "#2E5A9A", onClick = {}) }

        compose.onNodeWithText("I").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun aLongNameWrapsAndGrowsTheChip() {
        val name = "Chip wrap test with a tag name that is far too long for one line of a narrow screen"
        show { TagChip(name, "#2E5A9A", onClick = {}) }

        val text = compose.onNodeWithText(name, useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        val layout = layouts.single()
        assertTrue("${layout.lineCount}", layout.lineCount > 1)
        assertFalse(layout.hasVisualOverflow)

        val label = text.fetchSemanticsNode()
        val chip = compose.onNodeWithText(name).fetchSemanticsNode()
        assertTrue(label.positionInRoot.x + label.size.width <= chip.positionInRoot.x + chip.size.width)
        assertTrue(label.positionInRoot.y >= chip.positionInRoot.y)
        assertTrue(label.positionInRoot.y + label.size.height <= chip.positionInRoot.y + chip.size.height)
    }

    @Test
    fun aDotShowsItsColorInsideARingAndSaysNothing() {
        val dots = listOf(
            "saved" to ("#2E5A9A" to Color(0xFF2E5A9A)),
            "missing" to (null to Color(0xFFB84040)),
            "unreadable" to ("#12" to Color(0xFFB84040)),
        )
        show {
            Row {
                dots.forEach { (tag, dot) -> Box(Modifier.testTag(tag)) { TagDot(dot.first) } }
            }
        }

        dots.forEach { (tag, dot) ->
            val node = compose.onNodeWithTag(tag, useUnmergedTree = true)
            node.onChildren().assertCountEquals(0)
            val pixels = node.captureToImage().toPixelMap()
            val middle = pixels.height / 2
            assertEquals(tag, dot.second.toArgb(), pixels[pixels.width / 2, middle].toArgb())
            assertEquals("$tag ring", RING.toArgb(), pixels[(0.5f * density).toInt(), middle].toArgb())
            assertEquals("$tag gap", PAGE.toArgb(), pixels[(1.5f * density).toInt(), middle].toArgb())
        }
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        density = LocalDensity.current.density
        PracticingPrayerTheme(darkTheme = false) {
            Surface {
                Box(Modifier.width(240.dp).padding(8.dp)) { content() }
            }
        }
    }

    private companion object {
        val PAGE = Color(0xFFEBE4D3)
        val RING = Color(0xFF857E6B)
    }
}
