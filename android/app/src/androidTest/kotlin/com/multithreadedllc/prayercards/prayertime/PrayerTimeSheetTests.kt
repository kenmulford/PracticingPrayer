package com.multithreadedllc.prayercards.prayertime

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.home.HomeActions
import com.multithreadedllc.prayercards.home.HomeContent
import com.multithreadedllc.prayercards.home.HomeUiState
import com.multithreadedllc.prayercards.home.HomeValues
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private val PHONE = DpSize(400.dp, 800.dp)

private val READ_AT = LocalDateTime.of(2026, 12, 26, 9, 0)

/** In memory, so that no test writes the app's settings. */
internal class SheetMemoryStore : KeyValueStore {
    private val values = mutableMapOf<String, Any>()

    override fun get(key: String): Any? = values[key]

    override fun putBoolean(key: String, value: Boolean) {
        values[key] = value
    }

    override fun putInt(key: String, value: Int) {
        values[key] = value
    }

    override fun putString(key: String, value: String) {
        values[key] = value
    }
}

/** So that no test sets an alarm. */
internal object SheetNoReminders : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

/**
 * The button, the sheet and the dialog with values that a test names, and the way from Home into a
 * session over a database of the test's own, whose cards and prayers carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeSheetTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private var sheet by mutableStateOf<PrayerTimeSheet?>(null)
    private var failure by mutableStateOf<PrayerTimeFailure?>(null)
    private var values by mutableStateOf<HomeValues>(HomeValues.Loading)
    private var size by mutableStateOf(PHONE)
    private val started = mutableListOf<PrayerTimeScope>()
    private var cardChoices = 0
    private var sheetDismissals = 0
    private var failureDismissals = 0
    private var taps = 0

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(SheetMemoryStore())
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PrayerTimeSheetTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    // A queue of its own, so that no message of an earlier test is shown first.
    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val snackbar = remember { AppSnackbar() }
        PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content) }
    }

    private fun showLauncher() = compose.setContent {
        Themed {
            PrayerTimeLauncherContent(
                sheet = sheet,
                failure = failure,
                onStart = {
                    started += it
                    sheet = null
                },
                onChooseCards = {
                    cardChoices++
                    sheet = null
                },
                eligibleCards = { emptyList() },
                onDismissSheet = {
                    sheetDismissals++
                    sheet = null
                },
                onDismissFailure = {
                    failureDismissals++
                    failure = null
                },
            )
        }
    }

    private fun showHome() = compose.setContent {
        DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
            Themed {
                HomeContent(
                    HomeUiState(READ_AT, values),
                    HomeActions(),
                    prayerTime = { PrayerTimeButton(onClick = { taps++ }) },
                )
            }
        }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun button() = compose.onNode(hasText(string(R.string.prayer_time)) and hasClickAction())

    private val sheetTitle
        get() = hasText(string(R.string.prayer_time)) and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun allPrayers() = compose.onNode(hasText(string(R.string.all_prayers)) and hasClickAction())

    private fun closeButton() = compose.onNodeWithContentDescription(string(R.string.close_prayer_time))

    private val asButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    /** A screen reader then names the node by its visible text, and hears nothing of its icon. */
    private val namedByItsText = SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)

    private fun bounds(interaction: SemanticsNodeInteraction): Rect = interaction.fetchSemanticsNode().boundsInRoot

    // The node's own density, because a forced size can lower the one the window has.
    private fun SemanticsNodeInteraction.px(dp: Int) = dp * fetchSemanticsNode().layoutInfo.density.density

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun awaitGone(text: String) = compose.waitUntilDoesNotExist(hasText(text), TIMEOUT_MILLIS)

    private fun awaitSheet() = compose.waitUntilAtLeastOneExists(sheetTitle, TIMEOUT_MILLIS)

    private fun awaitNoSheet() = compose.waitUntilDoesNotExist(sheetTitle, TIMEOUT_MILLIS)

    /** A window that just opened takes keys and touches only once it has settled. */
    private fun settleWindow() {
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
    }

    @Test
    fun theButtonIsAboveTheLastPrayedLineAndWorksBeforeTheFirstRead() {
        showHome()

        button().assertIsDisplayed().assertIsEnabled().assertHeightIsAtLeast(56.dp)
            .assert(asButton)
            .assert(namedByItsText)
            .performClick()
        compose.runOnIdle { assertEquals(1, taps) }

        values = HomeValues.Loaded(
            overdue = 0,
            unanswered = 0,
            activeCards = 0,
            answeredOnThisDay = 0,
            lastPrayed = null,
        )
        val line = bounds(compose.onNodeWithText(string(R.string.not_prayed_yet)))
        assertTrue(bounds(button()).bottom <= line.top)
        button().assertIsEnabled()

        values = HomeValues.Failed
        button().assertDoesNotExist()
    }

    @Test
    fun theButtonFillsThePageUpTo600Wide() {
        showHome()
        assertEquals(button().px(368), bounds(button()).width, 2f)

        size = DpSize(1000.dp, 800.dp)

        assertEquals(button().px(600), bounds(button()).width, 2f)
    }

    @Test
    fun theSheetHasItsTitleAsAHeadingAndAllPrayersAsAButton() {
        sheet = PrayerTimeSheet.Choice
        showLauncher()
        awaitSheet()

        compose.onNode(sheetTitle).assertIsDisplayed()
        allPrayers().assertIsDisplayed().assertHeightIsAtLeast(56.dp)
            .assert(asButton)
            .assert(namedByItsText)
    }

    @Test
    fun chooseCardsIsAButtonDirectlyUnderAllPrayersThatClosesTheSheet() {
        sheet = PrayerTimeSheet.Choice
        showLauncher()
        awaitSheet()
        val row = compose.onNode(hasText(string(R.string.choose_cards_ellipsis)) and hasClickAction())
        row.assertIsDisplayed().assertHeightIsAtLeast(56.dp).assert(asButton).assert(namedByItsText)
        assertEquals(bounds(allPrayers()).bottom, bounds(row).top, 1f)

        row.performClick()

        awaitNoSheet()
        compose.runOnIdle {
            assertEquals(1, cardChoices)
            assertEquals(0, sheetDismissals)
            assertEquals(emptyList<PrayerTimeScope>(), started)
        }
    }

    @Test
    fun allPrayersClosesTheSheetAndThenStarts() {
        sheet = PrayerTimeSheet.Choice
        showLauncher()
        awaitSheet()

        allPrayers().performClick()

        awaitNoSheet()
        compose.runOnIdle {
            assertEquals(listOf<PrayerTimeScope>(PrayerTimeScope.All), started)
            assertEquals(0, sheetDismissals)
        }
    }

    @Test
    fun systemBackATapOutsideAndASwipeDownCloseTheSheetAndStartNothing() {
        showLauncher()
        val leaves = listOf<() -> Unit>(
            {
                settleWindow()
                compose.pressSystemBack()
            },
            {
                settleWindow()
                compose.tapOutside(heightFraction = 0.12f)
            },
            {
                compose.onNode(sheetTitle).performTouchInput {
                    swipe(center, center + Offset(0f, 2_000f), durationMillis = 200)
                }
            },
        )

        leaves.forEachIndexed { index, leave ->
            sheet = PrayerTimeSheet.Choice
            awaitSheet()
            leave()
            awaitNoSheet()
            compose.runOnIdle { assertEquals(index + 1, sheetDismissals) }
        }
        compose.runOnIdle { assertEquals(emptyList<PrayerTimeScope>(), started) }
    }

    @Test
    fun theDialogGivesItsMessageAndOkBackAndATapOutsideCloseIt() {
        showLauncher()
        val leaves = listOf<() -> Unit>(
            { compose.onNodeWithText(string(R.string.ok)).assert(asButton).performClick() },
            {
                settleWindow()
                compose.pressSystemBack()
            },
            {
                settleWindow()
                compose.tapOutside()
            },
        )

        leaves.forEachIndexed { index, leave ->
            failure = PrayerTimeFailure.NothingToPray
            await(string(R.string.couldnt_start_prayer_time))
            compose.onNodeWithText(string(R.string.no_active_prayers_to_pray)).assertIsDisplayed()
            leave()
            awaitGone(string(R.string.couldnt_start_prayer_time))
            compose.runOnIdle { assertEquals(index + 1, failureDismissals) }
        }

        failure = PrayerTimeFailure.ReadFailed("The disk is full")
        await("The disk is full")
        compose.onNodeWithText(string(R.string.couldnt_start_prayer_time)).assertIsDisplayed()
    }

    private fun openServices(): AppServices {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { SheetNoReminders },
            isOnboardingSuppressed = true,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        services = opened
        return opened
    }

    private fun AppServices.addCard(
        title: String,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ) = CardMutations(checkNotNull(database), preferences)
        .create(CardDraft(title, protectionMode = protection), LocalDateTime.now())
        .id

    private fun AppServices.addPrayer(cardId: Long, title: String): Long =
        PrayerStore(checkNotNull(database)).create(PrayerDraft(cardId, title), LocalDateTime.now())

    private fun startOnHome(services: AppServices) {
        compose.setContent { Themed { AppShell(services) } }
        compose.onNode(hasText(string(R.string.home)) and isSelectable()).assertIsSelected()
    }

    private fun openChoices() {
        button().performClick()
        awaitSheet()
    }

    @Test
    fun allPrayersFromHomeStartsPrayerTimeAndHomeComesBackWithNoSheet() {
        val services = openServices()
        val name = testName.methodName
        services.addPrayer(services.addCard("Card $name"), "Praying $name")
        startOnHome(services)

        openChoices()
        allPrayers().performClick()

        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.close_prayer_time)), TIMEOUT_MILLIS)
        assertEquals(listOf("Praying $name"), services.prayerSession.value?.items?.map { it.record.title })
        closeButton().performClick()

        compose.waitUntil(TIMEOUT_MILLIS) { services.prayerSession.value == null }
        awaitNoSheet()
        button().assertIsDisplayed()
    }

    @Test
    fun prayersOnlyOnProtectedAndArchivedCardsGiveTheDialogAndNoSheet() {
        val services = openServices()
        val name = testName.methodName
        val archived = services.addCard("Archived $name")
        services.addPrayer(archived, "Archived prayer $name")
        CardMutations(checkNotNull(services.database), preferences)
            .archive(archived, LocalDateTime.now(), ownerVerified = true)
        services.addPrayer(services.addCard("Locked $name", CardProtectionMode.LockedVisible), "Locked $name")
        startOnHome(services)

        button().performClick()

        await(string(R.string.no_active_prayers_to_pray))
        compose.onNode(sheetTitle).assertDoesNotExist()
    }

    @Test
    fun theOpenDialogAndTheOpenSheetSurviveARestore() {
        val services = openServices()
        val name = testName.methodName
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { AppShell(services) } }

        button().performClick()
        await(string(R.string.no_active_prayers_to_pray))
        restoration.emulateSavedInstanceStateRestore()
        await(string(R.string.no_active_prayers_to_pray))
        compose.onNodeWithText(string(R.string.ok)).performClick()
        awaitGone(string(R.string.no_active_prayers_to_pray))

        services.addPrayer(services.addCard("Card $name"), "Praying $name")
        openChoices()
        restoration.emulateSavedInstanceStateRestore()

        awaitSheet()
        allPrayers().assertIsDisplayed()
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesTheButtonKeepsItsIconAndLabelAndTheRowCanBeReached() {
        val services = openServices()
        val name = testName.methodName
        services.addPrayer(services.addCard("Card $name"), "Praying $name")
        startOnHome(services)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        compose.assertOnScreen(button())
        val label = compose.onNodeWithText(string(R.string.prayer_time), useUnmergedTree = true)
        // The icon and the label are centered as one, so the 24 dp icon and the 8 dp after it put the label
        // 16 dp past the middle.
        assertEquals(button().px(16), bounds(label).center.x - bounds(button()).center.x, 2f)
        assertTrue(bounds(label).right <= bounds(button()).right)
        assertTrue(bounds(label).bottom <= bounds(button()).bottom)
        val layouts = mutableListOf<TextLayoutResult>()
        label.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertFalse(layout.didOverflowHeight)
        assertEquals(string(R.string.prayer_time).length, layout.getLineEnd(layout.lineCount - 1))

        openChoices()
        allPrayers().performScrollTo()
        compose.assertOnScreen(allPrayers())
    }
}
