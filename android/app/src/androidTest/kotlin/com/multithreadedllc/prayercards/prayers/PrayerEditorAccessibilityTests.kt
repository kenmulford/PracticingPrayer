package com.multithreadedllc.prayercards.prayers

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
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
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.imeHeight
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.isPhoneScreen
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val HOME = "Prayer editor accessibility test home"

private val IS_HEADING = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

/** What TalkBack reads as an edit box. */
private val IS_EDIT_BOX = SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)

private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

/**
 * What TalkBack is told of the prayer editor, and its layout at the largest sizes. Each test has a database of
 * its own, with a card, prayers and tags named for it, starts on a stand-in Home and pushes the editor's key.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerEditorAccessibilityTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    private val testName = TestName()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(testName).around(compose)

    private val folder by lazy {
        instrumentation.targetContext.cacheDir.resolve("PrayerEditorAccessibilityTests-${testName.methodName}")
    }
    private lateinit var database: PrayerDatabase
    private lateinit var navigator: Navigator
    private val prayers by lazy { PrayerStore(database) }
    private val preferences = AppPreferences(MemoryStore())
    private val notifications = FakeNotificationAuthorization()
    private val snackbar = AppSnackbar()
    private val session =
        ConfidentialSession({ DeviceOwnerAuthOutcome.Success }, CoroutineScope(Dispatchers.Main), announce = {})
    private val now = LocalDateTime.of(2026, 1, 5, 9, 0)

    private var isDark by mutableStateOf(false)
    private var showsKeyboard = false

    private val entries: EntryProviderScope<NavKey>.(Navigator) -> Unit = { current ->
        navigator = current
        entry(AppTab.Home) { HomeStandIn() }
        prayerEditorEntry(current, reconcile = {}, removeShownReminder = {}, session, preferences, notifications) {
            database
        }
    }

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

    private fun named(name: String) = "$name ${testName.methodName}"

    private fun card(title: String = named("Card")): Long =
        CardMutations(database, preferences).create(CardDraft(title), now).id

    private fun prayer(
        cardId: Long = card(),
        tagIds: List<Long> = emptyList(),
        reminder: PrayerReminder? = null,
    ): Long = prayers.create(PrayerDraft(cardId, named("Prayer"), tagIds = tagIds, reminder = reminder), now)

    private fun weekly() = PrayerReminder(canNotify = true, PrayerFrequency.Weekly, hour = 7, minute = 30, dayOfWeek = 1)

    @Composable
    private fun HomeStandIn() {
        Scaffold(snackbarHost = { AppSnackbarHost() }) { padding -> Text(HOME, Modifier.padding(padding)) }
    }

    @Composable
    private fun App() {
        val app: @Composable () -> Unit = {
            PracticingPrayerTheme(darkTheme = isDark) {
                CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                    AppShell(
                        phase = AppServices.Phase.Open,
                        databaseGeneration = 0,
                        onTryAgain = {},
                        entries = entries,
                    )
                }
            }
        }
        if (showsKeyboard) app() else WithoutKeyboard(app)
    }

    private fun open(prayerId: Long? = null, cardId: Long? = null) {
        compose.setContent { App() }
        compose.runOnIdle { navigator.open(EditorRoute.PrayerEditor(prayerId, cardId)) }
        compose.waitForIdle()
    }

    private fun string(id: Int, vararg arguments: Any) = compose.activity.getString(id, *arguments)

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun field(label: Int) = compose.onNode(hasSetTextAction() and hasText(string(label)))

    /** The title bar shows while the editor is still loading, so the Title field is what says it is ready. */
    private fun awaitReady() = compose.waitUntilAtLeastOneExists(
        hasSetTextAction() and hasText(string(R.string.title)),
        TIMEOUT_MILLIS,
    )

    /** A control that is one button or drop-down under the label [label]. */
    private fun control(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun switchRow(label: Int) = compose.onNode(hasText(string(label)) and isToggleable())

    private fun cardField(name: String) = compose.onNode(
        hasContentDescription(string(R.string.label_and_value, string(R.string.card), name)) and hasRole(Role.Button),
    )

    private fun choose(choice: Int) =
        compose.onNode(hasText(string(choice)) and hasAnyAncestor(isPopup())).performClick()

    /** Title and Details are the only edit boxes the editor may have. */
    private fun assertOnlyTitleAndDetailsTakeText() {
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
        compose.onAllNodes(IS_EDIT_BOX).assertCountEquals(2)
    }

    private fun assertPicker(label: Int, role: Role, value: String? = null) {
        val control = control(label).performScrollTo()
        control.assert(hasRole(role))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
        if (value != null) control.assertTextContains(value)
    }

    @Test
    fun talkBackReadsTitleAndDetailsByTheirLabelsEmptyAndHoldingText() {
        open()
        awaitReady()
        val noDescription = SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)
        field(R.string.title).assert(noDescription)
        field(R.string.details).assert(noDescription)

        field(R.string.title).performTextInput(named("Title"))
        field(R.string.details).performTextInput(named("Details"))

        field(R.string.title).assert(noDescription).assertTextContains(named("Title"))
        field(R.string.details).assert(noDescription).assertTextContains(named("Details"))
    }

    @Test
    fun theCardFieldAndTheUnchangedSaveButtonsReadAsTheyShow() {
        val cardId = card()
        open(cardId = cardId)
        awaitReady()

        compose.waitUntilAtLeastOneExists(
            hasContentDescription(string(R.string.label_and_value, string(R.string.card), named("Card"))),
            TIMEOUT_MILLIS,
        )
        cardField(named("Card")).assertHasClickAction()
        compose.onNodeWithText(string(R.string.save)).assertIsNotEnabled()
        compose.onNodeWithText(string(R.string.save_and_add_another)).assertIsNotEnabled()
    }

    @Test
    fun theTagsRowIsAHeadingThatStaysOneButton() {
        val tag = TagStore(database).createTag(named("Family"), "#2E5A9A", now)
        open(prayerId = prayer(tagIds = listOf(tag.id)))
        await(named("Prayer"))

        compose.onNode(hasText(string(R.string.tags)) and IS_HEADING)
            .performScrollTo()
            .assert(hasRole(Role.Button))
            .assertHasClickAction()
            .assertTextContains(named("Family"))
    }

    @Test
    fun eachReminderFieldIsOneElementWithItsValueAndNeverAnEditBox() {
        open(prayerId = prayer(reminder = weekly()))
        await(named("Prayer"))
        val monday = DayOfWeek.MONDAY.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())

        assertPicker(R.string.repeat, Role.DropdownList, string(R.string.weekly))
        assertPicker(R.string.day, Role.DropdownList, monday)
        assertPicker(R.string.time, Role.Button)
        assertOnlyTitleAndDetailsTakeText()

        control(R.string.repeat).performScrollTo().performClick()
        choose(R.string.monthly)
        assertPicker(R.string.day_of_month, Role.DropdownList)
        assertOnlyTitleAndDetailsTakeText()

        control(R.string.repeat).performScrollTo().performClick()
        choose(R.string.never)
        assertPicker(R.string.date, Role.Button)
        assertOnlyTitleAndDetailsTakeText()
    }

    @Test
    fun remindMeAndAnsweredAreSwitchesAndAnsweredOnIsAButton() {
        open(prayerId = prayer(reminder = weekly()))
        await(named("Prayer"))

        switchRow(R.string.remind_me).assert(hasRole(Role.Switch)).assertIsOn()
        switchRow(R.string.answered).performScrollTo().assert(hasRole(Role.Switch)).assertIsOff().performClick()

        switchRow(R.string.answered).assertIsOn()
        compose.onAllNodes(isToggleable()).assertCountEquals(2)
        assertPicker(R.string.answered_on, Role.Button)
        assertOnlyTitleAndDetailsTakeText()
    }

    @Test
    fun whileNotificationsAreRefusedTheNoteAndOpenSettingsFollowRemindMe() {
        notifications.current = NotificationPermissionStatus.Denied
        open(prayerId = prayer(reminder = weekly()))
        await(named("Prayer"))

        val note = compose.onNodeWithText(string(R.string.notifications_turned_off)).performScrollTo()
        assertTrue(
            note.getUnclippedBoundsInRoot().top >= switchRow(R.string.remind_me).getUnclippedBoundsInRoot().bottom,
        )
        compose.onNodeWithText(string(R.string.open_settings)).performScrollTo().assert(hasRole(Role.Button))
    }

    @LargestSizes
    @Test
    fun atTheLargestSizesTheFieldsKeepTheirNamesAndTheDaySitsAboveTheTime() {
        val reminder = PrayerReminder(canNotify = true, PrayerFrequency.Monthly, hour = 9, minute = 0, dayOfMonth = 10)
        val cardName = named("A card with a name that has to wrap onto more than one line")
        open(prayerId = prayer(cardId = card(cardName), reminder = reminder))
        await(named("Prayer"))

        cardField(cardName).assertHasClickAction()
        field(R.string.title).assertTextContains(named("Prayer"))
        field(R.string.details).performScrollTo()
        control(R.string.time).performScrollTo()
        val day = control(R.string.day_of_month).getUnclippedBoundsInRoot()
        val time = control(R.string.time).getUnclippedBoundsInRoot()
        val repeat = control(R.string.repeat).getUnclippedBoundsInRoot()
        assertTrue("$day above $time", day.bottom <= time.top)
        assertEquals((repeat.right - repeat.left).value, (day.right - day.left).value, 1f)
        assertEquals((repeat.right - repeat.left).value, (time.right - time.left).value, 1f)
        compose.onNode(hasText(string(R.string.tags)) and IS_HEADING).performScrollTo().assertHasClickAction()
    }

    @LargestSizes
    @Test
    fun atTheLargestSizesEachDialogOfTheEditorKeepsItsButtonsOnTheScreen() {
        open(prayerId = prayer())
        await(named("Prayer"))

        compose.onNodeWithText(string(R.string.delete_prayer)).performScrollTo().performClick()
        val question = isDialog() and hasAnyDescendant(hasText(string(R.string.cancel)))
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.cancel)))
        compose.assertOnScreen(
            compose.onNode(hasText(string(R.string.delete_prayer)) and hasClickAction() and hasAnyAncestor(question)),
        )
        compose.onNodeWithText(string(R.string.cancel)).performClick()

        switchRow(R.string.answered).performScrollTo().performClick()
        compose.onNodeWithContentDescription(string(R.string.close)).performClick()
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.discard_changes)))
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.keep_editing)))
    }

    @LargestSizes
    @Test
    fun atTheLargestSizesTheRefusedReminderAndFailedSaveQuestionsCanBeClosed() {
        var state by mutableStateOf(PrayerEditorState(answeredOn = LocalDate.of(2026, 3, 9), isRefused = true))
        compose.setContent { Content(state) }

        compose.onNodeWithText(string(R.string.pick_future_reminder_time)).performScrollTo()
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.ok)))

        val message = List(30) { named("The disk is full") }.joinToString(" ")
        state = state.copy(isRefused = false, failure = ChangeFailure(message))

        compose.onNodeWithText(string(R.string.couldnt_save)).assertExists()
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.ok)))
    }

    @LargestSizes
    @Test
    fun atTheLargestSizesTheLoadingAndNotFoundStatesShow() {
        var state by mutableStateOf(
            PrayerEditorState(answeredOn = LocalDate.of(2026, 3, 9), phase = PrayerEditorPhase.Loading),
        )
        compose.setContent { Content(state) }

        compose.assertOnScreen(compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)))

        state = state.copy(phase = PrayerEditorPhase.NotFound)

        compose.assertOnScreen(compose.onNodeWithText(string(R.string.prayer_not_found)).performScrollTo())
    }

    @Composable
    private fun Content(state: PrayerEditorState) {
        PracticingPrayerTheme {
            PrayerEditorContent(
                state = state,
                title = rememberTextFieldState(),
                details = rememberTextFieldState(),
                isNew = false,
                onPickCard = {},
                onPickTags = {},
                onAnsweredChange = {},
                onAnsweredOnChange = {},
                onReminderChange = {},
                onSave = {},
                onSaveAndAddAnother = {},
                onDelete = {},
                onDismissRefusal = {},
                onDismissFailure = {},
                onClose = {},
            )
        }
    }

    @LargestSizes
    @Test
    fun atTheLargestSizesTheFocusedFieldStaysAboveTheKeyboardInLightAndDark() {
        // A larger screen at this density leaves the keyboard less room than one field takes.
        assumeTrue(isPhoneScreen())
        showsKeyboard = true
        open()
        awaitReady()
        // More lines than the space over the keyboard holds.
        field(R.string.details).performTextInput(List(20) { "Line $it" }.joinToString("\n"))

        var view: View? = null
        listOf(false, true).forEach { dark ->
            isDark = dark
            compose.waitForIdle()
            assertStaysAboveTheKeyboard(R.string.title)
            view = assertStaysAboveTheKeyboard(R.string.details)
        }

        // A keyboard left up would take the next test's Back.
        val shown = checkNotNull(view)
        compose.runOnUiThread {
            val window = (shown.parent as DialogWindowProvider).window
            WindowCompat.getInsetsController(window, shown).hide(WindowInsetsCompat.Type.ime())
        }
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(shown) == 0 }
    }

    /** Puts the cursor in the field [label] and waits for all of its box to be over the keyboard. */
    private fun assertStaysAboveTheKeyboard(label: Int): View {
        field(label).performScrollTo().performClick()
        val view = (field(label).fetchSemanticsNode().root as ViewRootForTest).view
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(view) > 0 }
        compose.waitUntil(TIMEOUT_MILLIS) {
            val node = field(label).fetchSemanticsNode()
            node.positionInRoot.y + node.size.height <= view.height - imeHeight(view) &&
                node.boundsInRoot.height >= node.size.height - 1
        }
        return view
    }
}
