package com.multithreadedllc.prayercards

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppSnackbarTests {
    @get:Rule
    val compose = createComposeRule()

    private val snackbar = AppSnackbar()
    private var editing by mutableStateOf(false)
    private var fontScale by mutableFloatStateOf(1f)

    @Test
    fun aMessageSitsAboveTheNavigationBarAndMovesTheFloatingButtonUp() {
        show()
        val before = bounds(compose.onNodeWithContentDescription(ADD).fetchSemanticsNode())

        send(FIRST)

        compose.onNodeWithText(FIRST).assertIsDisplayed()
        val message = bounds(compose.onNodeWithText(FIRST).fetchSemanticsNode())
        val bar = bounds(compose.onNodeWithTag(BAR).fetchSemanticsNode())
        val button = bounds(compose.onNodeWithContentDescription(ADD).fetchSemanticsNode())
        assertTrue("message ${message.bottom} bar ${bar.top}", message.bottom <= bar.top)
        assertTrue("button ${button.bottom} message ${message.top}", button.bottom <= message.top)
        assertTrue("button ${button.top} was ${before.top}", button.top < before.top)

        passTheMessage()

        compose.onNodeWithText(FIRST).assertDoesNotExist()
        assertEquals(before, bounds(compose.onNodeWithContentDescription(ADD).fetchSemanticsNode()))
    }

    @Test
    fun aMessageHasNoActionAndIsAnnounced() {
        show()
        val actions = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size

        send(FIRST)

        val liveRegion = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNode(hasText(FIRST) and hasAnyAncestor(liveRegion), useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodes(hasClickAction()).assertCountEquals(actions)
        compose.runOnIdle { assertNull(snackbar.hostState.currentSnackbarData?.visuals?.actionLabel) }
    }

    @Test
    fun aSecondMessageWaitsForTheFirstToGo() {
        show()

        send(FIRST)
        send(SECOND)

        compose.onNodeWithText(FIRST).assertIsDisplayed()
        compose.onNodeWithText(SECOND).assertDoesNotExist()

        passTheMessage()

        compose.onNodeWithText(SECOND).assertIsDisplayed()
        compose.onNodeWithText(FIRST).assertDoesNotExist()
    }

    @Test
    fun aMessageSentAsAnEditorClosesShowsOnTheScreenThatComesBack() {
        editing = true
        show()

        compose.onNodeWithText(SAVE).performClick()

        compose.onNodeWithText(SAVE).assertDoesNotExist()
        compose.onNodeWithText(FIRST).assertIsDisplayed()
    }

    @Test
    fun aLongMessageIsWholeAtTheLargestText() {
        fontScale = 2f
        show()

        send(LONG)

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(LONG, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        val layout = layouts.single()
        assertTrue("lines ${layout.lineCount}", layout.lineCount > 2)
        assertFalse("paragraph ${layout.multiParagraph.height} in ${layout.size.height}", layout.didOverflowHeight)
    }

    private fun send(message: String) {
        compose.runOnIdle { snackbar.show(message) }
        compose.waitForIdle()
    }

    /** Longer than a short snackbar stays, with time for the next one to come in. */
    private fun passTheMessage() {
        compose.mainClock.advanceTimeBy(4_500)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    private fun bounds(node: androidx.compose.ui.semantics.SemanticsNode) = node.boundsInRoot

    private fun show() {
        compose.enableAccessibilityChecks()
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
                PracticingPrayerTheme(darkTheme = false) {
                    CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                        Scaffold(
                            bottomBar = {
                                NavigationBar(Modifier.testTag(BAR)) {
                                    NavigationBarItem(
                                        selected = true,
                                        onClick = {},
                                        icon = { Icon(painterResource(R.drawable.ic_home), contentDescription = null) },
                                        label = { Text("Snackbar bar test") },
                                    )
                                }
                            },
                        ) { padding ->
                            if (editing) {
                                Button(
                                    onClick = {
                                        snackbar.show(FIRST)
                                        editing = false
                                    },
                                    modifier = Modifier.padding(padding),
                                ) { Text(SAVE) }
                            } else {
                                ListScaffold(
                                    state = ListContentState.Content,
                                    modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                                    floatingActionButton = {
                                        FloatingActionButton(onClick = {}) {
                                            Icon(painterResource(R.drawable.ic_add), contentDescription = ADD)
                                        }
                                    },
                                ) {}
                            }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val FIRST = "Archived 2 snackbar test cards"
        const val SECOND = "Moved 2 snackbar test cards to Family"
        // Three lines or more even at a snackbar's full width on a tablet.
        const val LONG = "Moved 2 snackbar test cards to a collection with a name long enough to take several lines, " +
            "which also names the people it is for and the week that they asked for prayer"
        const val ADD = "Snackbar add test"
        const val SAVE = "Save snackbar test"
        const val BAR = "bar"
    }
}
