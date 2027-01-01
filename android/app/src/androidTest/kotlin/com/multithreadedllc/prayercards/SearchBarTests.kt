package com.multithreadedllc.prayercards

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchBarTests {
    @get:Rule
    val compose = createComposeRule()

    private var text by mutableStateOf("")
    private val changes = mutableListOf<String>()

    // Out of touch mode, a field that gives up the focus takes it straight back as the first one.
    @Before
    fun enterTouchMode() = instrumentation.setInTouchMode(true)

    private val field = hasSetTextAction()

    @Test
    fun anEmptyBarShowsItsPlaceholderAndNoClearButton() {
        show()

        compose.onNodeWithText(PLACEHOLDER).assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear text").assertDoesNotExist()
    }

    @Test
    fun everyChangeIsReportedAsItIsTyped() {
        show()

        compose.onNode(field).performClick()
        compose.onNode(field).performTextInput("pe")
        compose.onNode(field).performTextInput("ace")

        compose.runOnIdle { assertEquals(listOf("pe", "peace"), changes) }
        compose.onNode(field).assertTextContains("peace").assertIsFocused()
    }

    @Test
    fun theClearButtonEmptiesTheText() {
        text = "peace"
        show()

        compose.onNodeWithContentDescription("Clear text")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()

        compose.runOnIdle { assertEquals(listOf(""), changes) }
        compose.onNodeWithContentDescription("Clear text").assertDoesNotExist()
        compose.onNodeWithText(PLACEHOLDER).assertIsDisplayed()
    }

    @Test
    fun theSearchKeyClosesTheKeyboardAndKeepsTheText() {
        show()
        compose.onNode(field).performClick()
        compose.onNode(field).performTextInput("peace")

        compose.onNode(field).performImeAction()

        compose.onNode(field).assertIsNotFocused().assertTextContains("peace")
        compose.runOnIdle { assertEquals("peace", text) }
    }

    private fun show() {
        compose.enableAccessibilityChecks()
        compose.setContent {
            PracticingPrayerTheme(darkTheme = false) {
                Surface {
                    SearchBar(
                        text = text,
                        onTextChange = {
                            changes += it
                            text = it
                        },
                        placeholder = PLACEHOLDER,
                    )
                }
            }
        }
    }

    private companion object {
        const val PLACEHOLDER = "Search Bar Test"
    }
}
