package com.multithreadedllc.prayercards.settings

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private val ROWS = listOf(
    R.string.app_settings to SettingsRoute.AppSettings,
    R.string.collections to SettingsRoute.Collections,
    R.string.backup_and_restore to SettingsRoute.Backup,
    R.string.help to SettingsRoute.Help,
    R.string.about to SettingsRoute.About,
)

/**
 * The Settings list in the app's shell. Collections, Backup and About register no page here, so a tap on
 * any of them shows the shell's empty page. No test reads data or changes a setting.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SettingsViewTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val preferences = AppPreferences(
        SharedPreferencesKeyValueStore.defaultFile(InstrumentationRegistry.getInstrumentation().targetContext),
    )

    private lateinit var navigator: Navigator

    /** The density inside a [DeviceConfigurationOverride], which is not the device's. */
    private var density = 1f

    private var isDark by mutableStateOf(false)

    @Composable
    private fun Shell() {
        density = LocalDensity.current.density
        PracticingPrayerTheme(darkTheme = isDark) {
            AppShell(
                phase = AppServices.Phase.Open,
                databaseGeneration = 0,
                onTryAgain = {},
                entries = { current ->
                    navigator = current
                    settingsEntry(current)
                    appSettingsEntry(
                        preferences,
                        current,
                        FakeNotificationAuthorization(),
                        rebuildReminders = {},
                        turnNotificationsOff = {},
                    )
                    helpEntry(current, onReplayTour = {})
                },
            )
        }
    }

    private fun setShell(override: DeviceConfigurationOverride) = compose.setContent {
        DeviceConfigurationOverride(override) { Shell() }
    }

    private fun setPhone(height: Int = 700) =
        setShell(DeviceConfigurationOverride.WindowSize(DpSize(400.dp, height.dp)))

    private fun string(id: Int) = compose.activity.getString(id)

    private fun choose(destination: Int) {
        compose.onNode(hasText(string(destination)) and isSelectable()).performClick()
        compose.waitForIdle()
    }

    private fun openSettingsFromHome() = choose(R.string.settings)

    private fun row(title: Int) = compose.onNode(hasText(string(title)) and hasClickAction() and !isSelectable())

    private fun top(title: Int) = row(title).fetchSemanticsNode().positionInRoot.y

    private fun list() = compose.onNode(hasScrollToIndexAction())

    private fun tap(title: Int) {
        row(title).performClick()
        compose.waitForIdle()
    }

    private fun pressBack() {
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }

    private fun shownKey() = compose.runOnIdle { navigator.stack(AppTab.Settings).last() }

    private fun assertWrapsInFull(text: String, useUnmergedTree: Boolean = true) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText(text) and !isSelectable(), useUnmergedTree = useUnmergedTree)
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
    fun theListHasFiveRowsInOrderUnderAMediumBar() {
        setPhone()
        openSettingsFromHome()

        val tops = ROWS.map { (title, _) ->
            val node = row(title)
                .assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                .fetchSemanticsNode()
            assertTrue("${node.size.height} px", node.size.height >= 56 * density - 1f)
            node.positionInRoot.y
        }

        assertEquals(tops.sorted(), tops)
        // A medium bar is 112 dp high, and a small one 64 dp.
        assertTrue("first row at ${tops.first()}", tops.first() >= 112 * density - 1f)
        compose.onAllNodes(hasClickAction() and !isSelectable()).assertCountEquals(ROWS.size)
    }

    @Test
    fun aTapOnARowOpensItsPageWithTheNavigationBarAndBackReturns() {
        setPhone()
        openSettingsFromHome()

        ROWS.forEach { (title, route) ->
            tap(title)

            assertEquals(route, shownKey())
            compose.onNode(hasText(string(R.string.home)) and isSelectable()).assertIsDisplayed()
            if (route != SettingsRoute.AppSettings && route != SettingsRoute.Help) {
                ROWS.forEach { row(it.first).assertDoesNotExist() }
            }

            pressBack()

            assertEquals(AppTab.Settings, shownKey())
            row(title).assertIsDisplayed()
        }
    }

    @Test
    fun aTapOnTheCurrentDestinationReturnsToTheTopOfTheListWithItsBarExpanded() {
        setPhone(height = 360)
        openSettingsFromHome()
        val expanded = top(R.string.app_settings)
        fun listTop() = list().fetchSemanticsNode().positionInRoot.y
        val underTheExpandedBar = listTop()
        fun scrollDown() {
            list().performTouchInput { swipeUp() }
            compose.waitForIdle()
            assertTrue(listTop() < underTheExpandedBar)
            list().performScrollToNode(hasText(string(R.string.about)))
        }

        scrollDown()
        choose(R.string.settings)

        assertEquals(expanded, top(R.string.app_settings), 1f)

        scrollDown()
        tap(R.string.about)
        choose(R.string.settings)

        assertEquals(AppTab.Settings, shownKey())
        assertEquals(expanded, top(R.string.app_settings), 1f)
    }

    @Test
    fun appSettingsGoesBackToTheListByItsNavigateUpButton() {
        setPhone()
        openSettingsFromHome()
        tap(R.string.app_settings)

        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        compose.waitForIdle()

        assertEquals(AppTab.Settings, shownKey())
        row(R.string.app_settings).assertIsDisplayed()
    }

    @Test
    fun atTheLargestTextTheTitleAndEveryRowWrapInFullAndTheLastScrollsIntoView() {
        setShell(
            DeviceConfigurationOverride.WindowSize(DpSize(320.dp, 480.dp)) then
                DeviceConfigurationOverride.FontScale(2f),
        )
        openSettingsFromHome()

        listOf(false, true).forEach { dark ->
            compose.runOnIdle { isDark = dark }
            // The medium bar holds a second title, which only the merged tree leaves out.
            assertWrapsInFull(string(R.string.settings), useUnmergedTree = false)
            ROWS.forEach { (title, _) ->
                list().performScrollToNode(hasText(string(title)))
                assertWrapsInFull(string(title))
            }

            list().performTouchInput { swipeUp() }
            compose.waitForIdle()
            val last = row(R.string.about).assertIsDisplayed().fetchSemanticsNode()
            val page = compose.onNodeWithTag("shell-content").fetchSemanticsNode().boundsInRoot
            assertTrue(last.positionInRoot.y + last.size.height <= page.bottom + 1f)
        }
    }

    @Test
    fun aWideWindowCentersTheRowsAt600() {
        setShell(DeviceConfigurationOverride.WindowSize(DpSize(900.dp, 700.dp)))
        openSettingsFromHome()

        // The forced size can be a few pixels off the device window, so the page is measured by the
        // shell's content, which is the page's place.
        val page = compose.onNodeWithTag("shell-content").fetchSemanticsNode().boundsInRoot
        ROWS.forEach { (title, _) ->
            val row = row(title).fetchSemanticsNode()
            assertEquals(600 * density, row.size.width.toFloat(), 2f)
            assertEquals(page.center.x, row.boundsInRoot.center.x, 2f)
        }
    }
}
