package com.multithreadedllc.prayercards

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.intl.LocaleList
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
class CountRowTests {
    @get:Rule
    val compose = createComposeRule()

    private var fontScale by mutableFloatStateOf(1f)
    private var density = 1f

    @Test
    fun atUsualTextTheCountIsAtTheEndOfTheRow() {
        show { CountRow(NAME, onClick = {}, secondLine = SECOND, count = cards(5)) }

        val name = text(NAME)
        val count = text("5")
        assertTrue("${count.left} ${name.right}", count.left >= name.right)
        assertEquals(row().center.y, count.center.y, 1f)
        compose.onNodeWithText("5 cards", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aCountOver999IsGroupedAsTheLocaleGroupsIt() {
        show {
            DeviceConfigurationOverride(DeviceConfigurationOverride.Locales(LocaleList("en-US"))) {
                CountRow(NAME, onClick = {}, count = cards(1200))
            }
        }

        assertTrue(text("1,200").left >= text(NAME).right)
        compose.onNode(hasContentDescription("1,200 cards")).assertIsDisplayed()
    }

    @Test
    fun atLargeTextTheCountIsUnderTheSecondLineWithItsUnit() {
        fontScale = 1.65f
        show { CountRow(NAME, onClick = {}, secondLine = SECOND, count = cards(5)) }

        listOf(1.65f, 1.8f, 2f).forEach { scale ->
            fontScale = scale
            compose.waitForIdle()
            val second = text(SECOND)
            val count = text("5 cards")
            assertTrue("$scale", count.top >= second.bottom)
            assertEquals("$scale", text(NAME).left, count.left, 1f)
            compose.onNodeWithText("5", useUnmergedTree = true).assertDoesNotExist()
        }
    }

    @Test
    fun justUnderTheLargeSizeTheCountStaysAtTheEnd() {
        fontScale = 1.64f
        show { CountRow(NAME, onClick = {}, count = cards(5)) }

        compose.onNodeWithText("5", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("5 cards", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun oneIsCountedInTheSingularAtBothSizes() {
        show { CountRow(NAME, onClick = {}, count = cards(1)) }
        compose.onNode(hasContentDescription("1 card")).assertIsDisplayed()

        fontScale = 2f
        compose.onNodeWithText("1 card", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aRowIsAtLeast56HighAnd64WithASecondLine() {
        show {
            CountRow("Count one line test", onClick = {})
            CountRow(NAME, onClick = {}, secondLine = SECOND)
        }

        assertEquals(56f, bounds(compose.onNodeWithText("Count one line test")).height, 0.6f)
        assertEquals(64f, bounds(compose.onNodeWithText(NAME)).height, 0.6f)
    }

    @Test
    fun aRowWithNoCountShowsItsEndMarkAndNoNumber() {
        show { CountRow(NAME, onClick = {}, leading = { Text("lead") }, trailing = { Text("end mark") }) }

        val name = text(NAME)
        assertTrue(text("lead").right <= name.left)
        assertTrue(text("end mark").left >= name.right)
        compose.onNodeWithText("0", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aLongNameWrapsAndIsNotCutOff() {
        val name = "Count wrap test with a collection name that is far too long for one line of a narrow screen"
        fontScale = 2f
        show { CountRow(name, onClick = {}, count = cards(5)) }

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(name, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        val layout = layouts.single()
        assertTrue("${layout.lineCount}", layout.lineCount > 1)
        assertFalse(layout.hasVisualOverflow)
        assertTrue(text(name).bottom <= bounds(compose.onNodeWithText(name)).bottom)
    }

    @Test
    fun aTapAndALongPressCallTheirOwnActions() {
        var taps = 0
        var presses = 0
        show { CountRow(NAME, onClick = { taps++ }, onLongClick = { presses++ }) }

        compose.onNodeWithText(NAME).performClick()
        compose.runOnIdle { assertEquals(1 to 0, taps to presses) }

        compose.onNodeWithText(NAME).performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(1 to 1, taps to presses) }
    }

    @Test
    fun theRowIsReadAsOneItemAtEverySize() {
        show { CountRow(NAME, onClick = {}, secondLine = SECOND, count = cards(5)) }
        val oneItem = hasClickAction() and hasText(NAME) and hasText(SECOND)

        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        compose.onNode(oneItem and hasContentDescription("5 cards")).assertIsDisplayed()

        fontScale = 2f
        compose.onNode(oneItem and hasText("5 cards")).assertIsDisplayed()
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
    }

    private fun cards(count: Int) = RowCount(count, R.plurals.card_count)

    private fun row() = bounds(compose.onNodeWithText(NAME))

    private fun text(text: String) = bounds(compose.onNodeWithText(text, useUnmergedTree = true))

    private fun show(content: @Composable () -> Unit) {
        compose.enableAccessibilityChecks()
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 600.dp)) then
                    DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                density = LocalDensity.current.density
                PracticingPrayerTheme(darkTheme = false) {
                    Surface(Modifier.fillMaxSize()) { Column { content() } }
                }
            }
        }
    }

    /** In dp of the forced size, which `getUnclippedBoundsInRoot` does not use. */
    private fun bounds(node: SemanticsNodeInteraction): Rect {
        val px = node.fetchSemanticsNode().boundsInRoot
        return Rect(px.left / density, px.top / density, px.right / density, px.bottom / density)
    }

    private companion object {
        const val NAME = "Count row test"
        const val SECOND = "Second line"
    }
}
