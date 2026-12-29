package com.multithreadedllc.prayercards

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.prayerkit.data.RowCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseCountsScreenTests {
    @get:Rule
    val compose = createComposeRule()

    private var phase by mutableStateOf<AppServices.Phase>(AppServices.Phase.Opening)
    private var tries = 0

    private val progress = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

    private fun showScreen() = compose.setContent {
        DatabaseCountsScreen(phase = phase, onTryAgain = { tries++ }, modifier = Modifier.testTag(SCREEN))
    }

    @Test
    fun openingShowsOnlyACenteredProgressIndicator() {
        showScreen()

        val indicator = compose.onNode(progress)
        indicator.assertIsDisplayed()
        val screen = compose.onNodeWithTag(SCREEN).fetchSemanticsNode().boundsInRoot
        val bounds = indicator.fetchSemanticsNode().boundsInRoot
        // The system bars differ in height, so the center of the safe area sits a little off.
        assertEquals(screen.center.x, bounds.center.x, screen.width / 20)
        assertEquals(screen.center.y, bounds.center.y, screen.height / 20)
        compose.onNodeWithText("Try Again").assertDoesNotExist()
        compose.onNodeWithText("Can't Open Your Prayers").assertDoesNotExist()
    }

    @Test
    fun openShowsOneTextForEachCountWithItsUnit() {
        showScreen()

        phase = AppServices.Phase.Open(RowCounts(cards = 1, prayers = 0, tags = 5, collections = 2))
        listOf("1 card", "0 prayers", "5 tags", "2 collections").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        compose.onNode(progress).assertDoesNotExist()

        phase = AppServices.Phase.Open(RowCounts(cards = 5, prayers = 1, tags = 1, collections = 1))
        listOf("5 cards", "1 prayer", "1 tag", "1 collection").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun failedShowsTheMessageAndATryAgainButton() {
        showScreen()

        phase = AppServices.Phase.Failed

        compose.onNodeWithText("Can't Open Your Prayers").assertIsDisplayed()
        compose.onNode(progress).assertDoesNotExist()
        compose.onNodeWithText("Try Again")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        compose.runOnIdle { assertEquals(1, tries) }
    }

    @Test
    fun everyCountAndTryAgainScrollClearOfTheBarsAtLargestTextInLandscape() {
        val left = 48
        val top = 40
        val bottom = 48
        var density = 0f
        val insets = { value: Int -> (value * density).toInt() }
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(640.dp, 240.dp)) then
                    DeviceConfigurationOverride.FontScale(2f),
            ) {
                val scaled = LocalDensity.current.density
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.WindowInsets(
                        WindowInsetsCompat.Builder()
                            .setInsets(
                                WindowInsetsCompat.Type.systemBars(),
                                Insets.of(0, (top * scaled).toInt(), 0, (bottom * scaled).toInt()),
                            )
                            .setInsets(
                                WindowInsetsCompat.Type.displayCutout(),
                                Insets.of((left * scaled).toInt(), 0, 0, 0),
                            )
                            .build(),
                    ),
                ) {
                    density = LocalDensity.current.density
                    DatabaseCountsScreen(phase = phase, onTryAgain = {}, modifier = Modifier.testTag(SCREEN))
                }
            }
        }

        fun assertReachable(text: String) {
            val node = compose.onNodeWithText(text)
            node.performScrollTo().assertIsDisplayed()
            val screen = compose.onNodeWithTag(SCREEN).fetchSemanticsNode().boundsInRoot
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue("$text left of the cutout", bounds.left >= screen.left + insets(left))
            assertTrue("$text under the top bar", bounds.top >= screen.top + insets(top))
            assertTrue("$text under the bottom bar", bounds.bottom <= screen.bottom - insets(bottom))
        }

        phase = AppServices.Phase.Open(RowCounts(cards = 4, prayers = 7, tags = 6, collections = 2))
        listOf("4 cards", "7 prayers", "6 tags", "2 collections", "4 cards").forEach(::assertReachable)

        phase = AppServices.Phase.Failed
        assertReachable("Try Again")
    }

    private companion object {
        const val SCREEN = "screen"
    }
}
