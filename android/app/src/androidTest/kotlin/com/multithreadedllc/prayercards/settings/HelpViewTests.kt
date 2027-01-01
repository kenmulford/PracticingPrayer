package com.multithreadedllc.prayercards.settings

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasNoClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private val FAQ = listOf(
    R.string.faq_1_question to R.string.faq_1_answer,
    R.string.faq_2_question to R.string.faq_2_answer,
    R.string.faq_3_question to R.string.faq_3_answer,
    R.string.faq_4_question to R.string.faq_4_answer,
    R.string.faq_5_question to R.string.faq_5_answer,
    R.string.faq_14_question to R.string.faq_14_answer,
    R.string.faq_6_question to R.string.faq_6_answer,
    R.string.faq_7_question to R.string.faq_7_answer,
    R.string.faq_8_question to R.string.faq_8_answer,
    R.string.faq_9_question to R.string.faq_9_answer,
    R.string.faq_10_question to R.string.faq_10_answer,
    R.string.faq_11_question to R.string.faq_11_answer,
    R.string.faq_12_question to R.string.faq_12_answer,
    R.string.faq_13_question to R.string.faq_13_answer,
)

/** The Help page over Settings, in the app's shell. No screen here reads any data, so none is seeded. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class HelpViewTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navigator: Navigator

    /** The density inside a [DeviceConfigurationOverride], which is not the device's. */
    private var density = 1f

    private var isDark by mutableStateOf(false)

    @Composable
    private fun Shell() {
        density = LocalDensity.current.density
        // The app's own queue outlives a test, and a message an earlier test left in it would cover the
        // rows at the bottom of the page.
        val snackbar = remember { AppSnackbar() }
        CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
            PracticingPrayerTheme(darkTheme = isDark) {
                AppShell(
                    phase = AppServices.Phase.Open,
                    databaseGeneration = 0,
                    onTryAgain = {},
                    entries = { current ->
                        navigator = current
                        helpEntry(current, onReplayTour = {})
                    },
                )
            }
        }
    }

    private fun setShell(override: DeviceConfigurationOverride) = compose.setContent {
        DeviceConfigurationOverride(override) { Shell() }
    }

    private fun setPhone() = setShell(DeviceConfigurationOverride.WindowSize(DpSize(400.dp, 700.dp)))

    private fun string(id: Int) = compose.activity.getString(id)

    private fun choose(destination: Int) {
        compose.onNode(hasText(string(destination)) and isSelectable()).performClick()
        compose.waitForIdle()
    }

    private fun pushHelp() {
        compose.runOnIdle { navigator.open(SettingsRoute.Help) }
        compose.waitForIdle()
    }

    private fun openHelpFromHome() {
        choose(R.string.settings)
        pushHelp()
    }

    private fun pressBack() {
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }

    private fun navigateUp() {
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        compose.waitForIdle()
    }

    private fun assertOnSettings() {
        compose.onNode(hasText(string(R.string.settings)) and !isSelectable()).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.help)).assertDoesNotExist()
    }

    private fun list() = compose.onNode(hasScrollToIndexAction())

    private fun rowNow(question: Int) = compose.onNode(hasText(string(question)) and hasClickAction())

    private fun row(question: Int): SemanticsNodeInteraction {
        list().performScrollToNode(hasText(string(question)))
        return rowNow(question)
    }

    private fun toggle(question: Int) {
        row(question).performClick()
        compose.waitForIdle()
    }

    private fun answer(id: Int) = compose.onNodeWithText(string(id))

    private fun spoken(state: Int) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(state))

    private fun top(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().positionInRoot.y

    private fun assertWrapsInFull(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertFalse(text, layout.didOverflowHeight)
        (0 until layout.lineCount).forEach { line ->
            assertFalse(text, layout.isLineEllipsized(line))
            val width = layout.getLineRight(line) - layout.getLineLeft(line)
            assertTrue("$text: $width px in ${layout.size.width}", width <= layout.size.width + 1f)
        }
        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
    }

    @Test
    fun theHelpKeyOpensFourteenCollapsedQuestionsInOrder() {
        setShell(DeviceConfigurationOverride.WindowSize(DpSize(400.dp, 1600.dp)))
        openHelpFromHome()

        compose.onNodeWithText(string(R.string.help)).assertIsDisplayed()
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).assertIsDisplayed()
        // One button, which says nothing for its icon.
        compose.onNode(hasText(string(R.string.take_the_tour_again)) and hasClickAction())
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        val tops = FAQ.map { (question, answer) ->
            rowNow(question)
                .assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                .assert(spoken(R.string.collapsed))
            answer(answer).assertDoesNotExist()
            top(rowNow(question))
        }
        assertEquals(tops.sorted(), tops)
        compose.onAllNodes(isNotEnabled()).assertCountEquals(0)
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertDoesNotExist()
    }

    @Test
    fun aTapOnARowOpensItsAnswerUnderItAndASecondTapClosesIt() {
        setPhone()
        openHelpFromHome()
        val (question, answerId) = FAQ[0]

        toggle(question)

        rowNow(question).assert(spoken(R.string.expanded))
        answer(answerId).assertIsDisplayed().assert(hasNoClickAction())
        val questionText = compose.onNodeWithText(string(question), useUnmergedTree = true)
            .fetchSemanticsNode()
        val answerText = answer(answerId).fetchSemanticsNode()
        val row = rowNow(question).fetchSemanticsNode()
        assertEquals(questionText.positionInRoot.x, answerText.positionInRoot.x, 1f)
        assertTrue(answerText.positionInRoot.y >= row.positionInRoot.y + row.size.height - 1f)

        // TalkBack reads in the order of the tree.
        val spokenOrder = compose.onAllNodes(
            hasText(string(question)) or hasText(string(answerId)) or hasText(string(FAQ[1].first)),
        ).fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.Text)?.single()?.text }
        assertEquals(listOf(question, answerId, FAQ[1].first).map(::string), spokenOrder)

        answer(answerId).performClick()
        compose.waitForIdle()
        answer(answerId).assertIsDisplayed()
        rowNow(question).assert(spoken(R.string.expanded))

        toggle(question)

        rowNow(question).assert(spoken(R.string.collapsed))
        answer(answerId).assertDoesNotExist()
    }

    @Test
    fun answersOpenAndCloseApartFromEachOther() {
        setPhone()
        openHelpFromHome()

        toggle(FAQ[0].first)
        toggle(FAQ[1].first)
        answer(FAQ[0].second).assertExists()
        answer(FAQ[1].second).assertExists()

        toggle(FAQ[0].first)
        answer(FAQ[0].second).assertDoesNotExist()
        answer(FAQ[1].second).assertExists()
        row(FAQ[1].first).assert(spoken(R.string.expanded))
    }

    @Test
    fun aPageLeftAndOpenedAgainStartsCollapsed() {
        setPhone()
        openHelpFromHome()
        val (question, answerId) = FAQ[0]

        toggle(question)
        navigateUp()
        assertOnSettings()
        pushHelp()
        rowNow(question).assert(spoken(R.string.collapsed))
        answer(answerId).assertDoesNotExist()

        toggle(question)
        pressBack()
        assertOnSettings()
        pushHelp()
        rowNow(question).assert(spoken(R.string.collapsed))
        answer(answerId).assertDoesNotExist()
    }

    @Test
    fun openAnswersAndTheScrollSurviveADestinationChangeResizeAndRestoration() {
        var size by mutableStateOf(DpSize(360.dp, 640.dp))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Shell() }
        }
        openHelpFromHome()
        val (early, earlyAnswer) = FAQ[2]
        val (late, lateAnswer) = FAQ[11]
        toggle(early)
        toggle(late)
        val scrolled = top(rowNow(late))

        choose(R.string.home)
        choose(R.string.settings)

        assertEquals(scrolled, top(rowNow(late)), 1f)
        answer(lateAnswer).assertExists()

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(scrolled, top(rowNow(late)), 1f)
        rowNow(late).assert(spoken(R.string.expanded))
        answer(lateAnswer).assertExists()

        compose.runOnIdle { size = DpSize(700.dp, 500.dp) }
        compose.waitForIdle()

        row(late).assert(spoken(R.string.expanded))
        row(early).assert(spoken(R.string.expanded))
        answer(earlyAnswer).assertExists()
    }

    @Test
    fun atTheLargestTextEveryQuestionAndAnswerWrapsInFullAndTheLastScrollsClear() {
        val navigationArea = with(compose.density) { 48.dp.roundToPx() }
        setShell(
            DeviceConfigurationOverride.WindowSize(DpSize(320.dp, 640.dp)) then
                DeviceConfigurationOverride.FontScale(2f) then
                DeviceConfigurationOverride.WindowInsets(
                    WindowInsetsCompat.Builder()
                        .setInsets(
                            WindowInsetsCompat.Type.navigationBars(),
                            Insets.of(0, 0, 0, navigationArea),
                        )
                        .build(),
                ),
        )
        openHelpFromHome()

        // The answers that the light pass opens stay open for the dark one.
        listOf(false, true).forEach { dark ->
            compose.runOnIdle { isDark = dark }
            assertWrapsInFull(string(R.string.help))
            list().performScrollToNode(hasText(string(R.string.take_the_tour_again)))
            assertWrapsInFull(string(R.string.take_the_tour_again))

            FAQ.forEach { (question, answerId) ->
                val row = row(question).fetchSemanticsNode()
                assertTrue("${row.size.height} px", row.size.height >= 56 * density - 1f)
                assertWrapsInFull(string(question))
                val text = compose.onNodeWithText(string(question), useUnmergedTree = true)
                    .fetchSemanticsNode()
                val textEnd = text.positionInRoot.x + text.size.width
                // The 24 dp arrow keeps its place after the text.
                assertTrue(textEnd <= row.positionInRoot.x + row.size.width - 24 * density)
                if (!dark) toggle(question)
                assertWrapsInFull(string(answerId))
            }

            list().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
            compose.waitForIdle()

            val last = answer(FAQ.last().second).fetchSemanticsNode()
            val page = compose.onNodeWithTag("shell-content").fetchSemanticsNode().boundsInRoot
            assertTrue(last.positionInRoot.y + last.size.height <= page.bottom + 1f)
        }
    }

    @Test
    fun aWideWindowCentersTheQuestionsAndAnswersAt600() {
        setShell(DeviceConfigurationOverride.WindowSize(DpSize(900.dp, 700.dp)))
        openHelpFromHome()
        toggle(FAQ[0].first)

        // The forced size can be a few pixels off the device window, so the page is measured by the
        // shell's content, which is the page's place.
        val page = compose.onNodeWithTag("shell-content").fetchSemanticsNode().boundsInRoot
        val row = rowNow(FAQ[0].first).fetchSemanticsNode()
        assertEquals(600 * density, row.size.width.toFloat(), 2f)
        assertEquals(page.center.x, row.boundsInRoot.center.x, 2f)
        val answer = answer(FAQ[0].second).fetchSemanticsNode()
        assertTrue(answer.boundsInRoot.left >= row.boundsInRoot.left)
        assertTrue(answer.boundsInRoot.right <= row.boundsInRoot.right)
    }
}
