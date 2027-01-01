package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DarkMode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IndexCardTests {
    @get:Rule
    val compose = createComposeRule()

    private var density = 1f

    @Test
    fun textIsEighteenFromTheSides() {
        showCardWithFullWidthText(fontScale = 1f)

        assertTextInset(18f)
    }

    @Test
    fun textIsEighteenFromTheSidesJustBelowOneSixtyFive() {
        showCardWithFullWidthText(fontScale = 1.64f)

        assertTextInset(18f)
    }

    @Test
    fun textIsTenFromTheSidesFromOneSixtyFive() {
        showCardWithFullWidthText(fontScale = 1.65f)

        assertTextInset(10f)
    }

    @Test
    fun textIsTenFromTheSidesAtTwoHundredPercent() {
        showCardWithFullWidthText(fontScale = 2f)

        assertTextInset(10f)
    }

    @Test
    fun aCardIsSixHundredWideAtMostAndCentered() {
        show(width = 900.dp) {
            IndexCard(header = { Text("Wide card test") }) {
                line(Modifier.testTag(LINE)) { Text("Wide card test line") }
            }
        }

        val space = bounds(SPACE)
        val line = bounds(LINE)
        assertEquals(600f, line.width, TOLERANCE)
        assertEquals(space.center.x, line.center.x, TOLERANCE)
    }

    @Test
    fun aRedRuleIsUnderTheNameAndABlueRuleBetweenLinesWithNoneUnderTheLast() {
        show {
            IndexCard(modifier = Modifier.testTag(CARD), header = { Spacer(Modifier.height(30.dp)) }) {
                repeat(3) { line { Spacer(Modifier.height(20.dp)) } }
            }
        }

        assertEquals(
            listOf("border", "paper", "red", "paper", "blue", "paper", "blue", "paper", "border"),
            colorsDownTheMiddle(),
        )
    }

    @Test
    fun aCardWithNoLinesShowsItsNameAndTheRedRuleOnly() {
        show {
            IndexCard(modifier = Modifier.testTag(CARD), header = { Spacer(Modifier.height(30.dp)) })
        }

        assertEquals(listOf("border", "paper", "red", "border"), colorsDownTheMiddle())
    }

    @Test
    fun aTappableLineIsAtLeast48HighAndRespondsAcrossAllOfIt() {
        var taps = 0
        show {
            IndexCard(modifier = Modifier.testTag(CARD), header = { Text("Tap card test") }) {
                line(Modifier.testTag(LINE).clickable { taps++ }) { Text("a") }
            }
        }

        val line = bounds(LINE)
        assertTrue("${line.height}", line.height >= 48f - TOLERANCE)
        assertEquals(bounds(CARD).width, line.width, TOLERANCE)

        // Each point is in the padding, and clear of the card's rounded bottom corners.
        compose.onNodeWithTag(LINE).performTouchInput { click(topLeft + Offset(2f, 2f)) }
        compose.onNodeWithTag(LINE).performTouchInput { click(centerRight - Offset(2f, 0f)) }
        compose.onNodeWithTag(LINE).performTouchInput { click(bottomCenter - Offset(0f, 2f)) }
        compose.runOnIdle { assertEquals(3, taps) }
    }

    @Test
    fun aStackShowsTwoSheetsUnderItsLevelCard() {
        show {
            Box(Modifier.padding(horizontal = 10.dp)) {
                IndexCardStack(Modifier.testTag(STACK)) {
                    IndexCard(modifier = Modifier.testTag(CARD), header = { Spacer(Modifier.height(60.dp)) })
                }
            }
        }

        val stack = bounds(STACK)
        val card = bounds(CARD)
        assertEquals(card.height + 12f, stack.height, TOLERANCE)
        assertEquals(card.topLeft, stack.topLeft)
        assertEquals(card.width, stack.width, TOLERANCE)

        val pixels = compose.onNodeWithTag(STACK).captureToImage().toPixelMap()
        val cardBottom = ((card.bottom - stack.top) * density).toInt()
        val step = (6 * density).toInt()
        listOf(6f to cardBottom + 1, 12f to cardBottom + step + 2).forEach { (inset, row) ->
            val drawn = (0 until pixels.width).filterNot { pixels[it, row].isNear(PAGE) }
            assertEquals("left of the sheet inset $inset", inset, drawn.first() / density, 1f)
            assertEquals("right of the sheet inset $inset", inset, (pixels.width - 1 - drawn.last()) / density, 1f)
        }
        listOf(cardBottom + step / 2, cardBottom + step + step / 2).forEach { row ->
            assertEquals("fill", names[SHEET], names[pixels.nearest(pixels.width / 2, row)])
        }
        assertEquals("border", names[pixels.nearest(pixels.width / 2, pixels.height - 1)])
    }

    @Test
    fun rulesAndSheetsSayNothing() {
        show {
            IndexCardStack(Modifier.testTag(STACK)) {
                IndexCard(modifier = Modifier.testTag(CARD), header = { Text("Quiet card test") }) {
                    line { Text("Quiet line one") }
                    line { Text("Quiet line two") }
                }
            }
        }

        val spoken = SemanticsMatcher("is read or acted on") { node ->
            listOf(SemanticsProperties.Text, SemanticsProperties.ContentDescription, SemanticsActions.OnClick)
                .any { it in node.config }
        }
        // The three texts, and no node for a rule or a sheet.
        compose.onAllNodes(spoken, useUnmergedTree = true).assertCountEquals(3)
    }

    @Test
    fun theThemeFollowsTheSystemIntoDark() {
        show(dark = true) {
            IndexCard(modifier = Modifier.testTag(CARD), header = { Spacer(Modifier.height(30.dp)) })
        }

        val pixels = compose.onNodeWithTag(CARD).captureToImage().toPixelMap()
        assertTrue(pixels[pixels.width / 2, pixels.height / 4].isNear(Color(0xFF322C1F)))
    }

    private fun showCardWithFullWidthText(fontScale: Float) = show(fontScale = fontScale) {
        IndexCard(
            modifier = Modifier.testTag(CARD),
            header = { Box(Modifier.fillMaxWidth().testTag(NAME)) { Text("Inset card test") } },
        ) {
            line { Box(Modifier.weight(1f).testTag(LINE)) { Text("Inset card test line") } }
        }
    }

    private fun assertTextInset(inset: Float) {
        val card = bounds(CARD)
        listOf(NAME, LINE).forEach {
            val text = bounds(it)
            assertEquals("$it left", inset, text.left - card.left, TOLERANCE)
            assertEquals("$it right", inset, card.right - text.right, TOLERANCE)
        }
    }

    private fun show(
        width: Dp = 320.dp,
        fontScale: Float = 1f,
        dark: Boolean = false,
        content: @Composable () -> Unit,
    ) = compose.setContent {
        DeviceConfigurationOverride(
            DeviceConfigurationOverride.ForcedSize(DpSize(width, 600.dp)) then
                DeviceConfigurationOverride.FontScale(fontScale) then
                DeviceConfigurationOverride.DarkMode(dark),
        ) {
            density = LocalDensity.current.density
            PracticingPrayerTheme {
                Surface(Modifier.fillMaxSize().testTag(SPACE)) {
                    Box { content() }
                }
            }
        }
    }

    /** In dp of the forced size, which `getUnclippedBoundsInRoot` does not use. */
    private fun bounds(tag: String): Rect {
        val px = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        return Rect(px.left / density, px.top / density, px.right / density, px.bottom / density)
    }

    /** The card's colors from top to bottom, each run once. Pixels blended at an edge are left out. */
    private fun colorsDownTheMiddle(): List<String> {
        val pixels = compose.onNodeWithTag(CARD).captureToImage().toPixelMap()
        return (0 until pixels.height)
            .mapNotNull { names[pixels.nearest(pixels.width / 2, it)] }
            .fold(emptyList()) { runs, name -> if (runs.lastOrNull() == name) runs else runs + name }
    }

    private fun PixelMap.nearest(x: Int, y: Int): Color? = names.keys.firstOrNull { this[x, y].isNear(it) }

    private fun Color.isNear(other: Color): Boolean =
        listOf(red - other.red, green - other.green, blue - other.blue).all { abs(it) <= 2f / 255f }

    private companion object {
        const val SPACE = "space"
        const val STACK = "stack"
        const val CARD = "card"
        const val NAME = "name"
        const val LINE = "line"
        const val TOLERANCE = 0.6f
        val PAGE = Color(0xFFEBE4D3)
        val SHEET = Color(0xFFF6F0DF)
        val names = mapOf(
            Color(0xFFFFFDF5) to "paper",
            Color(0xFFCFC5AC) to "border",
            Color(0xFFCF5A52) to "red",
            Color(0xFFA9C4DC) to "blue",
            SHEET to "sheet",
        )
    }
}
