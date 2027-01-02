package com.multithreadedllc.prayercards.settings

import android.Manifest
import android.content.Context
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.LocalScreenReader
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ScreenReader
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.notifications.PermissionRequests
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.util.GregorianCalendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

private val KEYS = listOf(
    "AllowNotifications",
    "DefaultNotifyHour",
    "DefaultNotifyMinute",
    "OverdueDayThreshold",
    "PrayerTimeLandscape",
)

/** Stands in for TalkBack, which no test turns on. */
private class TalkBack : ScreenReader {
    override val isOn = true
    var focused: String? = null

    override fun focusedName(): String? = focused
}

/** App Settings over Settings, in the app's shell, reading and writing the app's own settings file. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AppSettingsViewTests {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val stored = context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)
    private val compose = createAndroidComposeRule<ComponentActivity>()

    // Every test starts with the five keys unset, and leaves them as it found them.
    private val savedSettings = object : ExternalResource() {
        private var before: Map<String, Any?> = emptyMap()

        override fun before() {
            before = stored.all.filterKeys { it in KEYS }
            clear()
        }

        override fun after() {
            clear()
            seed(before)
        }

        private fun clear() {
            val editor = stored.edit()
            KEYS.forEach(editor::remove)
            editor.commit()
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(savedSettings).around(compose)

    private val preferences = AppPreferences(SharedPreferencesKeyValueStore.defaultFile(context))

    private lateinit var navigator: Navigator

    /** The density inside a [DeviceConfigurationOverride], which is not the device's. */
    private var density = 1f

    private var smallestWidth by mutableStateOf(400)

    private var isDark by mutableStateOf(false)

    /** What was stored for Allow Notifications at each call for a rebuild. */
    private val notificationRebuilds = mutableListOf<Boolean>()

    private val notifications = FakeNotificationAuthorization()
    private val requests = PermissionRequests()

    private fun seed(values: Map<String, Any?>) {
        val editor = stored.edit()
        values.forEach { (key, value) ->
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
            }
        }
        editor.commit()
    }

    private fun settings() = stored.all.filterKeys { it in KEYS }

    @Composable
    private fun Shell() {
        density = LocalDensity.current.density
        // The app's own queue outlives a test, and one an earlier test left a message in shows no other.
        val snackbar = remember { AppSnackbar() }
        CompositionLocalProvider(
            LocalActivityResultRegistryOwner provides requests,
            LocalAppSnackbar provides snackbar,
        ) {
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
                            notifications,
                            rebuildReminders = { notificationRebuilds += preferences.allowNotifications },
                            turnNotificationsOff = {
                                preferences.allowNotifications = false
                                notificationRebuilds += preferences.allowNotifications
                            },
                            // So that the phone rule is the same on every destination.
                            displayWidthDp = { smallestWidth },
                        )
                    },
                )
            }
        }
    }

    private fun setShell(override: DeviceConfigurationOverride) = compose.setContent {
        DeviceConfigurationOverride(override) { Shell() }
    }

    private fun setPhone(height: Int = 800) =
        setShell(DeviceConfigurationOverride.WindowSize(DpSize(400.dp, height.dp)))

    private fun string(id: Int) = compose.activity.getString(id)

    private fun choose(destination: Int) {
        compose.onNode(hasText(string(destination)) and isSelectable()).performClick()
        compose.waitForIdle()
    }

    private fun openFromHome() {
        choose(R.string.settings)
        compose.onNodeWithText(string(R.string.app_settings)).performClick()
        compose.waitForIdle()
    }

    private fun show(height: Int = 800) {
        setPhone(height)
        openFromHome()
    }

    // A dialog takes keys only once its window has the focus, which the compose clock does not wait for.
    private fun pressBack() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.waitForIdle()
    }

    private fun shownKey() = compose.runOnIdle { navigator.stack(AppTab.Settings).last() }

    private fun switchRow(label: Int) = compose.onNode(hasText(string(label)) and isToggleable())

    private fun toggle(label: Int) {
        switchRow(label).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun timeRow() = compose.onNode(hasText(string(R.string.default_reminder_time)) and hasClickAction())

    private fun shown(hour: Int, minute: Int) =
        DateFormat.getTimeFormat(compose.activity).format(GregorianCalendar(2026, 0, 1, hour, minute).time)

    private fun countLabel(days: Int) =
        compose.activity.resources.getQuantityString(R.plurals.been_a_while_after_days, days, days)

    private fun fewer() = compose.onNodeWithContentDescription(string(R.string.fewer_days))

    private fun more() = compose.onNodeWithContentDescription(string(R.string.more_days))

    private fun step(button: () -> SemanticsNodeInteraction) {
        button().performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun top(text: Int) = compose.onNodeWithText(string(text)).fetchSemanticsNode().positionInRoot.y

    private fun pickTime() {
        val hour = if (DateFormat.is24HourFormat(compose.activity)) "3 hours" else "3 o'clock"
        compose.onNodeWithContentDescription(hour).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Select minutes").performClick()
        compose.onNodeWithContentDescription("15 minutes").performClick()
    }

    private fun assertWrapsInFull(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText(text) and !isSelectable(), useUnmergedTree = true)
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
    fun unsetKeysShowTheDefaultsAndOpeningStoresNone() {
        show()

        compose.onNodeWithContentDescription(string(R.string.navigate_up)).assertIsDisplayed()
        switchRow(R.string.allow_notifications).assertIsOn()
        timeRow().assertTextContains(shown(9, 0))
        compose.onNodeWithText(string(R.string.default_reminder_time_note)).assertIsDisplayed()
        compose.onNodeWithText(countLabel(30)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.been_a_while_days_note)).assertIsDisplayed()
        switchRow(R.string.landscape_mode).assertIsOn()
        compose.onNodeWithText(string(R.string.landscape_mode_description)).assertIsDisplayed()
        assertEquals(emptyMap<String, Any>(), settings())
    }

    @Test
    fun prestoredValuesShowWhenThePageFirstOpens() {
        seed(
            mapOf(
                "AllowNotifications" to true,
                "DefaultNotifyHour" to 7,
                "DefaultNotifyMinute" to 30,
                "OverdueDayThreshold" to 14,
                "PrayerTimeLandscape" to false,
            ),
        )

        show()

        switchRow(R.string.allow_notifications).assertIsOn()
        timeRow().assertTextContains(shown(7, 30))
        compose.onNodeWithText(countLabel(14)).assertIsDisplayed()
        switchRow(R.string.landscape_mode).assertIsOff()
    }

    @Test
    fun keysOfAnotherTypeShowTheDefaultsAndStayAsStored() {
        val wrong = mapOf<String, Any>(
            "AllowNotifications" to "no",
            "DefaultNotifyHour" to "7",
            "DefaultNotifyMinute" to true,
            "OverdueDayThreshold" to "14",
            "PrayerTimeLandscape" to 0,
        )
        seed(wrong)

        show()

        switchRow(R.string.allow_notifications).assertIsOn()
        timeRow().assertTextContains(shown(9, 0))
        compose.onNodeWithText(countLabel(30)).assertIsDisplayed()
        switchRow(R.string.landscape_mode).assertIsOn()
        assertEquals(wrong, settings())
    }

    @Test
    fun theNotificationsSwitchStoresItsStateAndHidesTheTimeWhileOff() {
        seed(mapOf("DefaultNotifyHour" to 7, "DefaultNotifyMinute" to 30))
        show()

        toggle(R.string.allow_notifications)

        switchRow(R.string.allow_notifications).assertIsOff()
        timeRow().assertDoesNotExist()
        compose.onNodeWithText(string(R.string.default_reminder_time_note)).assertDoesNotExist()
        assertEquals(false, settings()["AllowNotifications"])

        toggle(R.string.allow_notifications)

        timeRow().assertTextContains(shown(7, 30))
        compose.onNodeWithText(string(R.string.default_reminder_time_note)).assertIsDisplayed()
        assertEquals(true, settings()["AllowNotifications"])
        compose.runOnIdle { assertEquals(listOf(false, true), notificationRebuilds) }
        compose.runOnIdle { assertEquals(emptyList<String>(), requests.launched) }
    }

    private fun refusedNote() = compose.onNodeWithText(string(R.string.notifications_turned_off))

    private fun openSettings() = compose.onNode(hasText(string(R.string.open_settings)) and hasClickAction())

    /** The live regions that hold the refusal, which TalkBack speaks. */
    private fun said() = compose.onAllNodes(hasContentDescription(string(R.string.notifications_turned_off)))

    /** The note on the page is the one copy of the words that TalkBack reads, and the snackbar shows them too. */
    private fun assertSaidOnce() {
        val words = hasText(string(R.string.notifications_turned_off))
        said().assertCountEquals(1)
        compose.onAllNodes(words).assertCountEquals(1)
        compose.onAllNodes(words, useUnmergedTree = true).assertCountEquals(2)
    }

    private fun showAskingPermission() {
        seed(mapOf("AllowNotifications" to false))
        notifications.current = NotificationPermissionStatus.NotDetermined
    }

    private fun answer(granted: Boolean) = compose.runOnIdle {
        notifications.current =
            if (granted) NotificationPermissionStatus.Authorized else NotificationPermissionStatus.Denied
        requests.answer(granted)
    }

    @Test
    fun whileRefusedTheNoteAndOpenSettingsTakeTheDefaultTimeNotesPlace() {
        notifications.current = NotificationPermissionStatus.Denied
        show()

        said().assertCountEquals(0)
        refusedNote().assertIsDisplayed()
        compose.onNodeWithText(string(R.string.default_reminder_time_note)).assertDoesNotExist()
        openSettings().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))

        toggle(R.string.allow_notifications)

        refusedNote().assertIsDisplayed()
        openSettings().assertIsDisplayed()
    }

    @Test
    fun turningOnWhileUndecidedAsksAndAllowingStoresTrueAndRebuilds() {
        showAskingPermission()
        show()
        openSettings().assertDoesNotExist()

        toggle(R.string.allow_notifications)

        switchRow(R.string.allow_notifications).assertIsOn()
        compose.runOnIdle { assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), requests.launched) }
        assertEquals(false, settings()["AllowNotifications"])
        refusedNote().assertDoesNotExist()

        answer(granted = true)

        switchRow(R.string.allow_notifications).assertIsOn()
        assertEquals(true, settings()["AllowNotifications"])
        compose.onNodeWithText(string(R.string.default_reminder_time_note)).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(true), notificationRebuilds) }
        said().assertCountEquals(0)
    }

    @Test
    fun aSwitchTurnedOffBeforeARefusalArrivesSaysNothing() {
        showAskingPermission()
        show()
        toggle(R.string.allow_notifications)
        toggle(R.string.allow_notifications)

        answer(granted = false)

        switchRow(R.string.allow_notifications).assertIsOff()
        assertEquals(false, settings()["AllowNotifications"])
        said().assertCountEquals(0)
    }

    @Test
    fun turningOnWhileAlreadyRefusedSaysSoOnce() {
        seed(mapOf("AllowNotifications" to false))
        notifications.current = NotificationPermissionStatus.Denied
        show()
        said().assertCountEquals(0)

        toggle(R.string.allow_notifications)

        switchRow(R.string.allow_notifications).assertIsOff()
        assertSaidOnce()
        compose.runOnIdle { assertEquals(emptyList<String>(), requests.launched) }
    }

    @Test
    fun aRefusalTurnsTheSwitchBackOffStoresFalseAndSaysSo() {
        showAskingPermission()
        show()
        toggle(R.string.allow_notifications)

        answer(granted = false)

        switchRow(R.string.allow_notifications).assertIsOff()
        assertEquals(false, settings()["AllowNotifications"])
        assertSaidOnce()
        openSettings().assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<Boolean>(), notificationRebuilds) }
    }

    @Test
    fun theRefusalOfTheDialogIsSaidByThePageThatAskedAndNotByTheShellAroundIt() {
        showAskingPermission()
        compose.setContent {
            // Only the page's queue has a host here.
            val page = remember { AppSnackbar() }
            val shell = remember { AppSnackbar() }
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides requests,
                LocalAppSnackbar provides shell,
            ) {
                PracticingPrayerTheme {
                    val held = rememberAppSettingsHeld()
                    AppSettingsPresentation(held, preferences, notifications, rebuildReminders = {})
                    CompositionLocalProvider(LocalAppSnackbar provides page) {
                        AppSettingsView(
                            preferences,
                            notifications,
                            onNavigateUp = {},
                            rebuildReminders = {},
                            turnNotificationsOff = {},
                            held = held,
                        )
                    }
                }
            }
        }
        toggle(R.string.allow_notifications)

        answer(granted = false)

        // The note on the page and the page's message, which TalkBack does not read.
        val words = hasText(string(R.string.notifications_turned_off))
        compose.onAllNodes(words).assertCountEquals(1)
        compose.onAllNodes(words, useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun theAnswerReachesAPageBuiltAgain() {
        showAskingPermission()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(400.dp, 800.dp))) { Shell() }
        }
        openFromHome()
        toggle(R.string.allow_notifications)

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(SettingsRoute.AppSettings, shownKey())
        switchRow(R.string.allow_notifications).assertIsOn()
        answer(granted = true)
        assertEquals(true, settings()["AllowNotifications"])
        compose.runOnIdle { assertEquals(listOf(true), notificationRebuilds) }
    }

    @Test
    fun atTheLargestTextTheRefusedNoteAndOpenSettingsShowInFull() {
        notifications.current = NotificationPermissionStatus.Denied
        setShell(
            DeviceConfigurationOverride.WindowSize(DpSize(320.dp, 640.dp)) then
                DeviceConfigurationOverride.FontScale(2f),
        )
        openFromHome()

        listOf(false, true).forEach { dark ->
            compose.runOnIdle { isDark = dark }

            listOf(string(R.string.notifications_turned_off), string(R.string.open_settings))
                .forEach(::assertWrapsInFull)
            refusedNote().performScrollTo().assertIsDisplayed()
            openSettings().performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun theTimePickersOkStoresTheHourAndTheMinuteAndCancelAndBackKeepThem() {
        show()

        listOf<() -> Unit>({ compose.onNodeWithText(string(R.string.cancel)).performClick() }, ::pressBack)
            .forEach { leave ->
                timeRow().performClick()
                pickTime()
                leave()
                compose.waitUntil(TIMEOUT_MILLIS) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
            }
        timeRow().assertTextContains(shown(9, 0))
        assertEquals(emptyMap<String, Any>(), settings())

        timeRow().performClick()
        pickTime()
        compose.onNodeWithText(string(R.string.ok)).performClick()
        compose.waitForIdle()

        timeRow().assertTextContains(shown(3, 15))
        assertEquals(mapOf("DefaultNotifyHour" to 3, "DefaultNotifyMinute" to 15), settings())
    }

    private fun awaitNoDialog() =
        compose.waitUntil(TIMEOUT_MILLIS) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }

    @Test
    fun theDefaultReminderTimeIsARowWithItsTimeAtTheRightAtTheDefaultAndTheLargestText() {
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) { Shell() }
        }
        openFromHome()

        listOf(1f, 2f).forEach { scale ->
            compose.runOnIdle { fontScale = scale }
            compose.waitForIdle()
            val switch = switchRow(R.string.allow_notifications).performScrollTo().fetchSemanticsNode().boundsInRoot
            val row = timeRow().performScrollTo().fetchSemanticsNode().boundsInRoot
            assertEquals(switch.left, row.left, 1f)
            assertEquals(switch.right, row.right, 1f)
            val words = compose.onNodeWithText(string(R.string.default_reminder_time), useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            val time = compose.onNodeWithText(shown(9, 0), useUnmergedTree = true)
            val bounds = time.fetchSemanticsNode().boundsInRoot
            assertTrue("The time $bounds is not right of the words $words", bounds.left >= words.right)
            val layouts = mutableListOf<TextLayoutResult>()
            time.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(FontWeight.Medium, layouts.single().layoutInput.style.fontWeight)

            listOf(0.02f, 0.98f).forEach { x ->
                timeRow().performTouchInput { click(percentOffset(x, 0.5f)) }
                compose.onNodeWithText(string(R.string.ok)).assertIsDisplayed()
                compose.onNodeWithText(string(R.string.cancel)).performClick()
                awaitNoDialog()
            }
        }
    }

    @Test
    fun talkBackComesBackToTheTimeRowAfterTheTimePickerCloses() {
        val talkBack = TalkBack()
        compose.setContent {
            CompositionLocalProvider(LocalScreenReader provides talkBack) { Shell() }
        }
        openFromHome()
        val name = "reminder-time"

        talkBack.focused = name
        timeRow().performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
        talkBack.focused = null
        compose.onNodeWithText(string(R.string.cancel)).performClick()

        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.onAllNodes(hasTestTag(name) and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun enterOpensTheTimePickerFromTheRowThatHasTheFocus() {
        show()
        // A key takes the window out of touch mode, in which a row takes no focus.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
        compose.waitForIdle()

        timeRow().performSemanticsAction(SemanticsActions.RequestFocus)
        timeRow().assertIsFocused()
        timeRow().performKeyInput { pressKey(Key.Enter) }

        compose.onNodeWithText(string(R.string.ok)).assertIsDisplayed()
    }

    @Test
    fun theLandscapeSwitchStoresItsState() {
        show()

        toggle(R.string.landscape_mode)

        switchRow(R.string.landscape_mode).assertIsOff()
        assertEquals(mapOf("PrayerTimeLandscape" to false), settings())
    }

    @Test
    fun eachTapOnMinusOrPlusStoresTheCountOneAway() {
        show()

        step(::more)
        compose.onNodeWithText(countLabel(31)).assertIsDisplayed()
        assertEquals(mapOf("OverdueDayThreshold" to 31), settings())

        step(::fewer)
        step(::fewer)

        compose.onNodeWithText(countLabel(29)).assertIsDisplayed()
        assertEquals(mapOf("OverdueDayThreshold" to 29), settings())
    }

    @Test
    fun minusIsDisabledAtOneDay() {
        seed(mapOf("OverdueDayThreshold" to 2))
        show()

        step(::fewer)

        compose.onNodeWithText(countLabel(1)).assertIsDisplayed()
        fewer().assertIsNotEnabled()
        more().assertIsEnabled()
    }

    @Test
    fun plusIsDisabledAt365Days() {
        seed(mapOf("OverdueDayThreshold" to 364))
        show()

        step(::more)

        compose.onNodeWithText(countLabel(365)).assertIsDisplayed()
        more().assertIsNotEnabled()
        fewer().assertIsEnabled()
    }

    @Test
    fun aStoredCountAbove365StaysUntilATapOnMinusStores365() {
        seed(mapOf("OverdueDayThreshold" to 500))
        show()

        compose.onNodeWithText(countLabel(500)).assertIsDisplayed()
        more().assertIsNotEnabled()
        assertEquals(mapOf("OverdueDayThreshold" to 500), settings())

        step(::fewer)

        compose.onNodeWithText(countLabel(365)).assertIsDisplayed()
        assertEquals(mapOf("OverdueDayThreshold" to 365), settings())
    }

    @Test
    fun thePrayerTimeGroupShowsOnlyOnAPhone() {
        show()
        compose.onNodeWithText(string(R.string.prayer_time)).assertIsDisplayed()

        compose.runOnIdle { smallestWidth = 600 }
        compose.waitForIdle()

        compose.onNodeWithText(string(R.string.prayer_time)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.landscape_mode)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.landscape_mode_description)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.been_a_while_days_note)).assertIsDisplayed()

        compose.runOnIdle { smallestWidth = 599 }
        compose.waitForIdle()

        switchRow(R.string.landscape_mode).assertIsDisplayed()
    }

    @Test
    fun talkBackReadsTheGroupsAsHeadingsTheSwitchRowsAsOneItemAndTheNewCount() {
        show()

        val tops = listOf(R.string.notifications, R.string.been_a_while, R.string.prayer_time).map { title ->
            compose.onNodeWithText(string(title))
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            top(title)
        }
        assertEquals(tops.sorted(), tops)
        // One node for each row, and none for a switch itself.
        compose.onAllNodes(isToggleable()).assertCountEquals(2)
        listOf(R.string.allow_notifications, R.string.landscape_mode).forEach { label ->
            switchRow(label).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        }
        listOf(fewer(), more()).forEach { button ->
            val node = button.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .fetchSemanticsNode()
            assertTrue("${node.size}", node.size.width >= 48 * density - 1f)
            assertTrue("${node.size}", node.size.height >= 48 * density - 1f)
        }
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNodeWithText(countLabel(30), useUnmergedTree = true).assert(polite)
        // One item, which reads its label and its time.
        timeRow().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertTextContains(shown(9, 0))

        step(::more)

        compose.onNodeWithText(countLabel(31), useUnmergedTree = true).assert(polite)
    }

    @Test
    fun navigateUpAndSystemBackReturnToSettings() {
        show()

        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        compose.waitForIdle()
        assertEquals(AppTab.Settings, shownKey())

        compose.onNodeWithText(string(R.string.app_settings)).performClick()
        compose.waitForIdle()
        pressBack()
        assertEquals(AppTab.Settings, shownKey())
    }

    @Test
    fun aChangedSettingShowsOnThePageOpenedAgain() {
        show()
        toggle(R.string.landscape_mode)
        step(::more)
        pressBack()

        compose.onNodeWithText(string(R.string.app_settings)).performClick()
        compose.waitForIdle()

        switchRow(R.string.landscape_mode).assertIsOff()
        compose.onNodeWithText(countLabel(31)).assertIsDisplayed()
    }

    @Test
    fun thePageItsScrollAndAnOpenPickerSurviveADestinationChangeResizeAndRestoration() {
        var size by mutableStateOf(DpSize(360.dp, 480.dp))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Shell() }
        }
        openFromHome()
        compose.onNodeWithText(string(R.string.been_a_while_days_note)).performScrollTo()
        compose.waitForIdle()
        val scrolled = top(R.string.been_a_while)

        choose(R.string.home)
        choose(R.string.settings)

        assertEquals(SettingsRoute.AppSettings, shownKey())
        assertEquals(scrolled, top(R.string.been_a_while), 1f)

        restoration.emulateSavedInstanceStateRestore()

        assertEquals(scrolled, top(R.string.been_a_while), 1f)

        timeRow().performScrollTo().performClick()
        compose.waitForIdle()
        compose.runOnIdle { navigator.select(AppTab.Home) }
        compose.waitForIdle()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        compose.runOnIdle { navigator.select(AppTab.Settings) }
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.ok)).assertIsDisplayed()

        compose.runOnIdle { size = DpSize(700.dp, 500.dp) }
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.ok)).assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText(string(R.string.ok)).assertIsDisplayed()
        assertEquals(SettingsRoute.AppSettings, shownKey())
    }

    @Test
    fun atTheLargestTextEveryLabelWrapsAndEveryControlKeepsItsSizeOnScreen() {
        seed(mapOf("OverdueDayThreshold" to 365))
        setShell(
            DeviceConfigurationOverride.WindowSize(DpSize(320.dp, 640.dp)) then
                DeviceConfigurationOverride.FontScale(2f),
        )
        openFromHome()

        listOf(false, true).forEach { dark ->
            compose.runOnIdle { isDark = dark }
            assertEveryLabelAndControlOnScreen()
        }
    }

    private fun assertEveryLabelAndControlOnScreen() {
        val page = compose.onNodeWithTag("shell-content").fetchSemanticsNode().boundsInRoot

        listOf(
            string(R.string.app_settings),
            string(R.string.notifications),
            string(R.string.allow_notifications),
            string(R.string.default_reminder_time),
            shown(9, 0),
            string(R.string.default_reminder_time_note),
            string(R.string.been_a_while),
            countLabel(365),
            string(R.string.been_a_while_days_note),
            string(R.string.prayer_time),
            string(R.string.landscape_mode),
            string(R.string.landscape_mode_description),
        ).forEach(::assertWrapsInFull)

        listOf(R.string.allow_notifications, R.string.landscape_mode).forEach { label ->
            val row = switchRow(label).performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val text = compose.onNodeWithText(string(label), useUnmergedTree = true).fetchSemanticsNode()
            // The 52 dp switch and the row's 16 dp end padding keep their place after the label.
            assertTrue(text.positionInRoot.x + text.size.width <= row.right - 68 * density + 1f)
            assertTrue(row.right <= page.right + 1f)
        }
        timeRow().performScrollTo().assertIsDisplayed()
        listOf(fewer(), more()).forEach { button ->
            val node = button.performScrollTo().assertIsDisplayed().fetchSemanticsNode()
            assertTrue("${node.size}", node.size.width >= 48 * density - 1f)
            assertTrue("${node.size}", node.size.height >= 48 * density - 1f)
            assertTrue(node.positionInRoot.x >= page.left)
            assertTrue(node.positionInRoot.x + node.size.width <= page.right + 1f)
        }

        compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()

        val last = compose.onNodeWithText(string(R.string.landscape_mode_description))
            .assertIsDisplayed()
            .fetchSemanticsNode()
        assertTrue(last.positionInRoot.y + last.size.height <= page.bottom + 1f)
    }

    @Test
    fun aWideWindowCentersThePageAt600() {
        setShell(DeviceConfigurationOverride.WindowSize(DpSize(900.dp, 800.dp)))
        openFromHome()

        // The forced size can be a few pixels off the device window, so the page is measured by the
        // shell's content, which is the page's place.
        val page = compose.onNodeWithTag("shell-content").fetchSemanticsNode().boundsInRoot
        val row = switchRow(R.string.allow_notifications).fetchSemanticsNode()
        assertEquals(600 * density, row.size.width.toFloat(), 2f)
        assertEquals(page.center.x, row.boundsInRoot.center.x, 2f)
        val field = timeRow().fetchSemanticsNode()
        assertTrue(field.boundsInRoot.left >= row.boundsInRoot.left)
        assertTrue(field.boundsInRoot.right <= row.boundsInRoot.right)
    }

    private companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()

        const val SETTLE_MILLIS = 300L
        const val TIMEOUT_MILLIS = 10_000L
    }
}
