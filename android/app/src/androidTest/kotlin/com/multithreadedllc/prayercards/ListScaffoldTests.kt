package com.multithreadedllc.prayercards

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
class ListScaffoldTests {
    @get:Rule
    val compose = createComposeRule()

    private var state by mutableStateOf<ListContentState>(ListContentState.Loading)
    private var density = 1f
    private var added = 0
    private var retried = 0

    @Test
    fun loadingShowsOnlyACenteredProgressIndicator() {
        show()

        val indicator = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
        indicator.assertIsDisplayed()
        val screen = bounds(compose.onNodeWithTag(SCREEN))
        val header = bounds(compose.onNodeWithText(HEADER))
        val spinner = bounds(indicator)
        assertEquals(screen.center.x, spinner.center.x, 1f)
        assertEquals((header.bottom + HEADER_PADDING + screen.bottom) / 2, spinner.center.y, 1f)
        compose.onNodeWithText(row(1)).assertDoesNotExist()
    }

    @Test
    fun emptyShowsItsWordsCenteredAndATonalButtonThatCallsItsAction() {
        state = empty()
        show()

        val screen = bounds(compose.onNodeWithTag(SCREEN))
        listOf(EMPTY_TITLE, EMPTY_DESCRIPTION).forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
            assertEquals(it, screen.center.x, bounds(compose.onNodeWithText(it)).center.x, 1f)
        }
        compose.onNodeWithContentDescription(ADD).assertIsDisplayed()
        val button = compose.onNodeWithText(EMPTY_ACTION)
        assertFill(SECONDARY_CONTAINER, button)
        button.assert(isButton).performClick()
        compose.runOnIdle { assertEquals(1, added) }
    }

    @Test
    fun emptyWithATitleAloneShowsNoButton() {
        state = ListContentState.Empty(EMPTY_TITLE)
        show()

        compose.onNodeWithText(EMPTY_TITLE).assertIsDisplayed()
        compose.onNodeWithText(EMPTY_DESCRIPTION).assertDoesNotExist()
        compose.onNodeWithText(EMPTY_ACTION).assertDoesNotExist()
    }

    @Test
    fun noResultsQuotesTheTypedTextUnlessItIsBlank() {
        state = ListContentState.NoResults("peace")
        show()

        compose.onNodeWithText("No Results for “peace”").assertIsDisplayed()
        compose.onNodeWithText("Check the spelling or try a new search.").assertIsDisplayed()

        state = ListContentState.NoResults("   ")
        compose.onNodeWithText("No Results").assertIsDisplayed()
        compose.onNodeWithText("Check the spelling or try a new search.").assertIsDisplayed()

        state = ListContentState.NoResults("\u200B")
        compose.onNodeWithText("No Results").assertIsDisplayed()
    }

    @Test
    fun errorShowsItsMessageAndAFilledRetryButton() {
        state = error()
        show()

        compose.onNodeWithText(ERROR).assertIsDisplayed()
        val button = compose.onNodeWithText("Retry")
        assertFill(PRIMARY, button)
        button.assert(isButton).performClick()
        compose.runOnIdle { assertEquals(1, retried) }
    }

    @Test
    fun theBarHeaderAndFloatingButtonStayInPlaceInEveryState() {
        show()
        fun places() = listOf(
            compose.onNodeWithText(TITLE),
            compose.onNodeWithText(HEADER),
            compose.onNodeWithContentDescription(ADD),
        ).map {
            it.assertIsDisplayed()
            bounds(it)
        }
        val loading = places()

        listOf(empty(), ListContentState.NoResults("x"), error(), ListContentState.Content).forEach {
            state = it
            compose.waitForIdle()
            assertEquals("$it", loading, places())
        }
        compose.onNodeWithText(row(1)).assertIsDisplayed()
    }

    @Test
    fun theLastRowScrollsClearOfTheFloatingButton() {
        state = ListContentState.Content
        show()

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(ROWS - 1)

        val last = bounds(compose.onNodeWithText(row(ROWS)))
        val button = bounds(compose.onNodeWithContentDescription(ADD))
        assertTrue("${last.bottom} ${button.top}", last.bottom <= button.top)
    }

    @Test
    fun withTheKeyboardOpenTheLastRowAndTheStateWordsComeAboveIt() {
        state = ListContentState.Content
        show(keyboard = 300.dp)
        fun assertAboveKeyboard(node: SemanticsNodeInteraction) {
            val screen = bounds(compose.onNodeWithTag(SCREEN))
            val bottom = bounds(node).bottom
            assertTrue("$bottom", bottom <= screen.bottom - 300f)
        }

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(ROWS - 1)
        assertAboveKeyboard(compose.onNodeWithText(row(ROWS)))

        state = empty()
        listOf(EMPTY_TITLE, EMPTY_DESCRIPTION, EMPTY_ACTION).forEach {
            val node = compose.onNodeWithText(it).performScrollTo()
            node.assertIsDisplayed()
            assertAboveKeyboard(node)
        }
    }

    @Test
    fun everyStatesWordsAndButtonAreReachableAtTwoHundredPercentInLandscape() {
        state = empty()
        // This window is wider than the screen, so it is drawn at a lower density. The accessibility
        // check measures in the screen's own, and would call every button too small.
        show(width = 640.dp, height = 320.dp, fontScale = 2f, checkAccessibility = false)
        fun reach(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

        reach(EMPTY_TITLE)
        reach(EMPTY_DESCRIPTION)
        reach(EMPTY_ACTION).performClick()

        state = ListContentState.NoResults("peace")
        reach("No Results for “peace”")
        reach("Check the spelling or try a new search.")

        state = error()
        reach(ERROR)
        reach("Retry").performClick()

        compose.runOnIdle { assertEquals(1 to 1, added to retried) }
    }

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun empty() =
        ListContentState.Empty(EMPTY_TITLE, EMPTY_DESCRIPTION, StateAction(EMPTY_ACTION) { added++ })

    private fun error() = ListContentState.Error(ERROR) { retried++ }

    private fun show(
        width: Dp = 400.dp,
        height: Dp = 700.dp,
        fontScale: Float = 1f,
        keyboard: Dp = 0.dp,
        checkAccessibility: Boolean = true,
    ) {
        if (checkAccessibility) compose.enableAccessibilityChecks()
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(width, height)) then
                    DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                val scaled = LocalDensity.current.density
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.WindowInsets(
                        WindowInsetsCompat.Builder()
                            .setInsets(
                                WindowInsetsCompat.Type.ime(),
                                Insets.of(0, 0, 0, (keyboard.value * scaled).toInt()),
                            )
                            .build(),
                    ),
                ) {
                    density = LocalDensity.current.density
                    PracticingPrayerTheme(darkTheme = false) {
                        ListScaffold(
                            state = state,
                            modifier = Modifier.fillMaxSize().testTag(SCREEN),
                            topBar = { TopAppBar(title = { Text(TITLE) }) },
                            header = { Text(HEADER, Modifier.padding(HEADER_PADDING.dp)) },
                            floatingActionButton = {
                                FloatingActionButton(onClick = {}) {
                                    Icon(painterResource(R.drawable.ic_add), contentDescription = ADD)
                                }
                            },
                        ) { contentPadding ->
                            LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
                                items(ROWS) { Text(row(it + 1), Modifier.fillMaxWidth().height(48.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun row(number: Int) = "Scaffold row test $number"

    /** In dp of the forced size, which `getUnclippedBoundsInRoot` does not use. */
    private fun bounds(node: SemanticsNodeInteraction): Rect {
        val px = node.fetchSemanticsNode().boundsInRoot
        return Rect(px.left / density, px.top / density, px.right / density, px.bottom / density)
    }

    /** The color inside the button's start edge, which its words do not reach. */
    private fun assertFill(color: Color, button: SemanticsNodeInteraction) {
        val pixels = button.captureToImage().toPixelMap()
        assertEquals(color.toArgb(), pixels[pixels.height / 4, pixels.height / 2].toArgb())
    }

    private companion object {
        const val SCREEN = "screen"
        const val TITLE = "Scaffold title test"
        const val HEADER = "Scaffold header test"
        const val HEADER_PADDING = 16
        const val ADD = "Scaffold add test"
        const val EMPTY_TITLE = "No Scaffold Test Prayers"
        const val EMPTY_DESCRIPTION = "Scaffold test description."
        const val EMPTY_ACTION = "Add Scaffold Test Prayer"
        const val ERROR = "Can't Load Scaffold Test"
        const val ROWS = 30
        val PRIMARY = Color(0xFF5A6E4B)
        val SECONDARY_CONTAINER = Color(0xFFCBD9BD)
    }
}
