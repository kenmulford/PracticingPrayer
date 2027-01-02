package com.multithreadedllc.prayercards.prayers

import android.Manifest
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.notifications.PermissionRequests
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val SETTLE_MILLIS = 300L
private const val HOME = "Reminder test home"

private val FIRST_DAY = LocalDate.of(2026, 3, 5)
private val VALUE_DAY = LocalDate.of(2026, 3, 10)

/** Midnight, so that a Never reminder of today has always passed. */
private class MidnightSettings : KeyValueStore {
    override fun get(key: String): Any? =
        if (key == "DefaultNotifyHour" || key == "DefaultNotifyMinute") 0 else null

    override fun putBoolean(key: String, value: Boolean) = Unit

    override fun putInt(key: String, value: Int) = Unit

    override fun putString(key: String, value: String) = Unit
}

/**
 * [ReminderSection] with values each test names, and the editor's reminder over a Home that stands in
 * for the real one, with a database, a card and prayers of the test's own.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ReminderSectionTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    private val testName = TestName()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(testName).around(DeviceSettingsRule()).around(compose)

    private val folder by lazy {
        instrumentation.targetContext.cacheDir.resolve("ReminderSectionTests-${testName.methodName}")
    }
    private lateinit var database: PrayerDatabase
    private lateinit var navigator: Navigator
    private val prayers by lazy { PrayerStore(database) }
    private val preferences = AppPreferences(MidnightSettings())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 1, 5, 9, 0)

    private var reminder by mutableStateOf(
        ReminderValues(
            isOn = true,
            frequency = PrayerFrequency.Weekly,
            minuteOfDay = 9 * 60,
            epochDay = VALUE_DAY.toEpochDay(),
            weekday = 1,
            dayOfMonth = 10,
        ),
    )
    private var enabled by mutableStateOf(true)
    private var fontScale by mutableFloatStateOf(1f)
    private var isRefused by mutableStateOf(false)
    private var settingsOpens = 0
    private val notifications = FakeNotificationAuthorization()
    private val requests = PermissionRequests()

    @Before
    fun createDatabase() {
        folder.deleteRecursively()
        database = PrayerDatabase.openOrCreate(folder.resolve("prayer_app.db").path)
        SchemaUpkeep.runAtLaunch(database)
    }

    @After
    fun removeDatabase() {
        database.close()
        folder.deleteRecursively()
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun named(name: String) = "$name ${testName.methodName}"

    private fun show() {
        compose.enableAccessibilityChecks()
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
                PracticingPrayerTheme {
                    Surface {
                        ReminderSection(
                            reminder = reminder,
                            firstDay = FIRST_DAY,
                            enabled = enabled,
                            onChange = { reminder = it },
                            // The side padding of the editor's fields, which the row reaches over.
                            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                            areNotificationsRefused = isRefused,
                            onOpenSettings = { settingsOpens++ },
                        )
                    }
                }
            }
        }
    }

    private fun remindRow() = compose.onNode(hasText(string(R.string.remind_me)) and isToggleable())

    private fun field(label: Int) = compose.onNodeWithText(string(label))

    /** An item of the open menu, apart from the field that shows the same words. */
    private fun item(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isPopup()))

    private fun items() = compose.onAllNodes(hasClickAction() and hasAnyAncestor(isPopup()))

    private fun dayName(index: Int) =
        DayOfWeek.SUNDAY.plus(index.toLong()).getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())

    private val fieldLabels =
        listOf(R.string.repeat, R.string.date, R.string.day, R.string.day_of_month, R.string.time)

    private fun assertFields(vararg shown: Int) = fieldLabels.forEach {
        if (it in shown) field(it).assertIsDisplayed() else field(it).assertDoesNotExist()
    }

    @Test
    fun withRemindMeOffNoFieldShows() {
        reminder = reminder.copy(isOn = false)
        show()

        remindRow().assertIsOff()
        assertFields()
    }

    @Test
    fun aTapAnywhereOnTheRowTurnsTheOneSwitchOnAndOff() {
        reminder = reminder.copy(isOn = false)
        show()

        compose.onAllNodes(isToggleable()).assertCountEquals(1)
        remindRow().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertHeightIsAtLeast(48.dp)
        remindRow().performTouchInput { click(centerLeft + Offset(4f, 0f)) }
        remindRow().assertIsOn()
        remindRow().performClick()
        remindRow().assertIsOff()
    }

    @Test
    fun eachRepeatShowsItsFields() {
        show()

        mapOf(
            PrayerFrequency.OneTime to intArrayOf(R.string.repeat, R.string.date, R.string.time),
            PrayerFrequency.Daily to intArrayOf(R.string.repeat, R.string.time),
            PrayerFrequency.Weekly to intArrayOf(R.string.repeat, R.string.day, R.string.time),
            PrayerFrequency.Monthly to intArrayOf(R.string.repeat, R.string.day_of_month, R.string.time),
            PrayerFrequency.Yearly to intArrayOf(R.string.repeat, R.string.date, R.string.time),
        ).forEach { (frequency, shown) ->
            compose.runOnIdle { reminder = reminder.copy(frequency = frequency) }
            assertFields(*shown)
            shown.forEach { field(it).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp) }
        }
    }

    @Test
    fun theRepeatMenuOffersTheFiveChoices() {
        show()
        field(R.string.repeat).assertTextContains(string(R.string.weekly)).performClick()

        items().assertCountEquals(5)
        listOf(R.string.never, R.string.daily, R.string.weekly, R.string.monthly, R.string.yearly)
            .forEach { item(string(it)).assertIsDisplayed() }
        item(string(R.string.never)).performClick()

        field(R.string.repeat).assertTextContains(string(R.string.never))
        compose.runOnIdle { assertEquals(PrayerFrequency.OneTime, reminder.frequency) }
    }

    @Test
    fun theDayMenuRunsFromSundayToSaturday() {
        show()
        field(R.string.day).assertTextContains(dayName(1)).performClick()

        items().assertCountEquals(7)
        val tops = (0..6).map { item(dayName(it)).getUnclippedBoundsInRoot().top.value }
        assertEquals(tops.sorted(), tops)
        item(dayName(6)).performScrollTo().performClick()

        compose.runOnIdle { assertEquals(6, reminder.weekday) }
    }

    @Test
    fun theDayOfMonthMenuRunsFrom1To31() {
        reminder = reminder.copy(frequency = PrayerFrequency.Monthly)
        show()
        field(R.string.day_of_month).assertTextContains("10").performClick()

        items().assertCountEquals(31)
        item("31").performScrollTo().performClick()

        compose.runOnIdle { assertEquals(31, reminder.dayOfMonth) }
    }

    @Test
    fun aNeverDatePickerRefusesDaysBeforeTheFirstAllowed() {
        reminder = reminder.copy(frequency = PrayerFrequency.OneTime)
        show()

        field(R.string.date).performClick()

        dayCell("March 4, 2026").assertIsNotEnabled()
        dayCell("March 5, 2026").assertIsEnabled()
    }

    @Test
    fun aYearlyDatePickerAllowsAnyDay() {
        reminder = reminder.copy(frequency = PrayerFrequency.Yearly)
        show()

        field(R.string.date).performClick()

        dayCell("March 4, 2026").assertIsEnabled()
    }

    @Test
    fun aDisabledSectionTakesNoInput() {
        enabled = false
        show()

        remindRow().assertIsNotEnabled()
        listOf(R.string.repeat, R.string.day, R.string.time).forEach {
            field(it).assertIsNotEnabled().performClick()
        }
        compose.onAllNodes(isPopup()).assertCountEquals(0)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test
    fun atLargeTextEachReminderLabelSitsAboveItsFieldAndBelowItStaysOnTheOutline() {
        show()

        listOf(
            PrayerFrequency.OneTime to R.string.date,
            PrayerFrequency.Weekly to R.string.day,
            PrayerFrequency.Monthly to R.string.day_of_month,
        ).forEach { (frequency, dayOrDate) ->
            listOf(1.64f, 1.65f).forEach { scale ->
                compose.runOnIdle {
                    reminder = reminder.copy(frequency = frequency)
                    fontScale = scale
                }
                listOf(R.string.repeat, dayOrDate, R.string.time).forEach { label ->
                    field(label)
                        .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Role))
                        .assertHasClickAction()
                    val box = field(label).fetchSemanticsNode()
                    val words = compose.onNodeWithText(string(label), useUnmergedTree = true).fetchSemanticsNode()
                    val inset = with(box.layoutInfo.density) {
                        (words.boundsInRoot.left - box.boundsInRoot.left).toDp()
                    }
                    // A label above the field starts 4 dp in, and one on the outline 16 dp in.
                    assert((inset < 8.dp) == (scale >= 1.65f)) { "${string(label)} at $scale starts $inset in" }
                }
            }
        }
    }

    @Test
    fun atLargeTextTheDayOrDateSitsAboveTheTimeAtFullWidth() {
        show()

        listOf(
            PrayerFrequency.OneTime to R.string.date,
            PrayerFrequency.Weekly to R.string.day,
            PrayerFrequency.Monthly to R.string.day_of_month,
        ).forEach { (frequency, label) ->
            compose.runOnIdle {
                reminder = reminder.copy(frequency = frequency)
                fontScale = 1.64f
            }
            val beside = field(label).getUnclippedBoundsInRoot()
            val time = field(R.string.time).getUnclippedBoundsInRoot()
            // Their sides alone, because a date that wraps makes one field taller than the other.
            assert(beside.right <= time.left) { "$label ends at ${beside.right}, Time starts at ${time.left}" }

            compose.runOnIdle { fontScale = 1.65f }
            val above = field(label).getUnclippedBoundsInRoot()
            val below = field(R.string.time).getUnclippedBoundsInRoot()
            val width = field(R.string.repeat).getUnclippedBoundsInRoot().let { it.right - it.left }
            assert(above.bottom <= below.top) { "$label ends at ${above.bottom}, Time starts at ${below.top}" }
            assertEquals(width.value, (above.right - above.left).value, 1f)
            assertEquals(width.value, (below.right - below.left).value, 1f)
        }
    }

    @Test
    fun aPastNeverReminderIsRefusedAndNothingIsWritten() {
        val cardId = card()
        open(cardId = cardId)
        awaitCardField(named("Card"))
        editorField(R.string.title).performTextInput(named("Refused"))
        remindRow().performScrollTo().performClick()
        field(R.string.repeat).assertTextContains(string(R.string.never))

        save().performClick()
        refusal().assertIsDisplayed()
        compose.onNodeWithText(string(R.string.reminder)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.ok)).performClick()
        refusal().assertDoesNotExist()

        compose.onNodeWithText(string(R.string.save_and_add_another)).performScrollTo().performClick()
        refusal().assertIsDisplayed()
        pressBack()
        refusal().assertDoesNotExist()

        save().performClick()
        refusal().assertIsDisplayed()
        tapBesideTheDialog()
        compose.waitUntilDoesNotExist(hasText(string(R.string.pick_future_reminder_time)), TIMEOUT_MILLIS)

        editorField(R.string.title).assertTextContains(named("Refused"))
        remindRow().assertIsOn()
        field(R.string.repeat).assertTextContains(string(R.string.never))
        assertEquals(emptyList<PrayerRequestRecord>(), stored(cardId))
    }

    @Test
    fun aDailyReminderSavesAndSaysItIsOn() {
        val cardId = card()
        open(cardId = cardId)
        awaitCardField(named("Card"))
        editorField(R.string.title).performTextInput(named("Daily"))
        remindRow().performScrollTo().performClick()
        field(R.string.repeat).performScrollTo().performClick()
        item(string(R.string.daily)).performClick()

        save().performClick()

        awaitClosed(R.string.new_prayer)
        await(string(R.string.prayer_saved_reminder_on))
        val record = stored(cardId).single()
        assertEquals(true, record.canNotify)
        assertEquals(PrayerFrequency.Daily, record.prayerFrequency)
        assertEquals(0L, record.notifyHour)
        assertEquals(-1L, record.notifyDayOfWeek)
        assertEquals(null, record.notifyDateTicks)
    }

    @Test
    fun anUntouchedReminderKeepsWhatWasStored() {
        val cardId = card()
        val weekly = PrayerReminder(canNotify = true, PrayerFrequency.Weekly, hour = 7, minute = 30)
        val id = prayers.create(PrayerDraft(cardId, named("Prayer"), reminder = weekly), now)
        open(prayerId = id)
        await(named("Prayer"))
        remindRow().performScrollTo().assertIsOn()

        editorField(R.string.title).performScrollTo().performTextReplacement(named("Edited"))
        save().performClick()

        awaitClosed(R.string.edit_prayer)
        await(string(R.string.prayer_saved))
        val record = stored(cardId).single()
        assertEquals(named("Edited"), record.title)
        assertEquals(-1L, record.notifyDayOfWeek)
        assertEquals(7L, record.notifyHour)
        assertEquals(30L, record.notifyMinute)
    }

    @Test
    fun aRecreatedEditorKeepsItsReminderAndItsRefusal() {
        val cardId = card()
        val content: @Composable () -> Unit = { App() }
        compose.activityRule.scenario.onActivity { it.setContent(content = content) }
        compose.runOnIdle { navigator.open(EditorRoute.PrayerEditor(null, cardId)) }
        awaitCardField(named("Card"))
        editorField(R.string.title).performTextInput(named("Kept"))
        remindRow().performScrollTo().performClick()
        save().performClick()
        refusal().assertIsDisplayed()

        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { it.setContent(content = content) }

        await(string(R.string.pick_future_reminder_time))
        compose.onNodeWithText(string(R.string.ok)).performClick()
        remindRow().performScrollTo().assertIsOn()
        field(R.string.repeat).assertTextContains(string(R.string.never))
    }

    @LargestSizes
    @Test
    fun theRefusalCanBeReadAndClosedAtTheLargestSizes() {
        val cardId = card()
        open(cardId = cardId)
        awaitCardField(named("Card"))
        editorField(R.string.title).performTextInput(named("Large"))
        remindRow().performScrollTo().performClick()

        save().performClick()

        compose.assertOnScreen(refusal())
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.ok)))
    }

    private fun refusedNote() = compose.onNodeWithText(string(R.string.notifications_turned_off))

    private fun openSettings() = compose.onNode(hasText(string(R.string.open_settings)) and hasClickAction())

    @Test
    fun whileRefusedTheNoteAndItsButtonShowWithTheSwitchOnOrOff() {
        show()
        refusedNote().assertDoesNotExist()
        openSettings().assertDoesNotExist()

        compose.runOnIdle { isRefused = true }
        listOf(true, false).forEach { isOn ->
            compose.runOnIdle { reminder = reminder.copy(isOn = isOn) }
            refusedNote().performScrollTo().assertIsDisplayed()
            openSettings().performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        }

        openSettings().performClick()
        compose.runOnIdle { assertEquals(1, settingsOpens) }
    }

    @LargestSizes
    @Test
    fun theRefusedNoteAndItsButtonShowInFullAtTheLargestSizes() {
        isRefused = true
        show()

        refusedNote().performScrollTo()
        compose.assertOnScreen(refusedNote())
        openSettings().performScrollTo()
        compose.assertOnScreen(openSettings())
    }

    private fun openNewReminder(status: NotificationPermissionStatus, title: String) {
        notifications.current = status
        open(cardId = card())
        awaitCardField(named("Card"))
        editorField(R.string.title).performTextInput(named(title))
    }

    private fun answer(granted: Boolean) = compose.runOnIdle {
        notifications.current =
            if (granted) NotificationPermissionStatus.Authorized else NotificationPermissionStatus.Denied
        requests.answer(granted)
    }

    @Test
    fun theControlsAreDisabledWhileTheDialogIsUpAndAllowingLeavesTheSwitchOn() {
        openNewReminder(NotificationPermissionStatus.NotDetermined, "Asked")

        remindRow().performScrollTo().performClick()

        compose.runOnIdle { assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), requests.launched) }
        remindRow().assertIsOn().assertIsNotEnabled()
        listOf(R.string.repeat, R.string.date, R.string.time).forEach { field(it).assertIsNotEnabled() }
        refusedNote().assertDoesNotExist()

        answer(granted = true)

        remindRow().assertIsOn().assertIsEnabled()
        field(R.string.repeat).assertIsEnabled()
        refusedNote().assertDoesNotExist()
    }

    @Test
    fun refusingTheDialogTurnsRemindMeOffKeepsTheTextAndShowsTheNote() {
        openNewReminder(NotificationPermissionStatus.NotDetermined, "Refused")
        remindRow().performScrollTo().performClick()

        answer(granted = false)

        remindRow().assertIsOff().assertIsEnabled()
        field(R.string.repeat).assertDoesNotExist()
        refusedNote().performScrollTo().assertIsDisplayed()
        openSettings().performScrollTo().assertIsDisplayed()
        editorField(R.string.title).assertTextContains(named("Refused"))
    }

    @Test
    fun whileRefusedTurningRemindMeOnShowsNoDialogAndStaysOff() {
        openNewReminder(NotificationPermissionStatus.Denied, "Denied")

        remindRow().performScrollTo().performClick()

        remindRow().assertIsOff()
        refusedNote().performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<String>(), requests.launched) }
    }

    @Test
    fun withNotificationsAllowedTheSwitchTurnsOnAndOffWithNoDialogOrNote() {
        openNewReminder(NotificationPermissionStatus.Authorized, "Allowed")

        remindRow().performScrollTo().performClick()
        remindRow().assertIsOn()
        remindRow().performClick()
        remindRow().assertIsOff()

        refusedNote().assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<String>(), requests.launched) }
    }

    private fun dayCell(date: String) = compose.onNode(hasText(date, substring = true))

    private fun card(): Long =
        CardMutations(database, preferences).create(CardDraft(named("Card")), now).id

    private fun stored(cardId: Long) = prayers.prayers(cardId).map { it.record }

    private val session =
        ConfidentialSession({ DeviceOwnerAuthOutcome.Success }, CoroutineScope(Dispatchers.Main), announce = {})

    private val entries: EntryProviderScope<NavKey>.(Navigator) -> Unit = { current ->
        navigator = current
        entry(AppTab.Home) { HomeStandIn() }
        prayerEditorEntry(current, reconcile = {}, removeShownReminder = {}, session, preferences, notifications) {
            database
        }
    }

    @Composable
    private fun HomeStandIn() {
        Scaffold(snackbarHost = { AppSnackbarHost() }) { padding -> Text(HOME, Modifier.padding(padding)) }
    }

    @Composable
    private fun App() {
        WithoutKeyboard {
            PracticingPrayerTheme {
                CompositionLocalProvider(
                    LocalAppSnackbar provides snackbar,
                    LocalActivityResultRegistryOwner provides requests,
                ) {
                    AppShell(
                        phase = AppServices.Phase.Open,
                        databaseGeneration = 0,
                        onTryAgain = {},
                        entries = entries,
                    )
                }
            }
        }
    }

    private fun open(prayerId: Long? = null, cardId: Long? = null) {
        compose.setContent { App() }
        compose.runOnIdle { navigator.open(EditorRoute.PrayerEditor(prayerId, cardId)) }
        compose.waitForIdle()
    }

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun awaitClosed(title: Int) = compose.waitUntilDoesNotExist(hasText(string(title)), TIMEOUT_MILLIS)

    // The Card field speaks its label and value as one, and holds no text of its own.
    private fun awaitCardField(name: String) = compose.waitUntilAtLeastOneExists(
        hasContentDescription(compose.activity.getString(R.string.label_and_value, string(R.string.card), name)),
        TIMEOUT_MILLIS,
    )

    private fun editorField(label: Int) = compose.onNode(hasSetTextAction() and hasText(string(label)))

    private fun save() = compose.onNodeWithText(string(R.string.save))

    private fun refusal(): SemanticsNodeInteraction =
        compose.onNodeWithText(string(R.string.pick_future_reminder_time))

    /** Through the system, as the back button goes. A window that just opened takes keys once focused. */
    private fun pressBack() {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.waitForIdle()
    }

    /** Once the dialog's window has the focus, without which a tap beside it can be lost. */
    private fun tapBesideTheDialog() {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.tapOutside()
    }
}
