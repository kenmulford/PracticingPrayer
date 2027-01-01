package com.multithreadedllc.prayercards.onboarding

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PracticingPrayerApplication
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingStage
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val STEP = "OnboardingStep"
private const val COMPLETE = "OnboardingComplete"
private const val TIMEOUT_MILLIS = 10_000L

/** Welcome in the app's shell, each case over its own database and settings unless it says otherwise. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class WelcomeSheetTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val scope = CoroutineScope(SupervisorJob())
    private val opened = mutableListOf<AppServices>()
    private var shown by mutableStateOf<AppServices?>(null)
    private var isDark by mutableStateOf(false)

    /** The density inside a [DeviceConfigurationOverride], which is not the device's. */
    private var density = 1f

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("WelcomeSheetTests-${testName.methodName}")

    @Before
    fun createDirectory() {
        // Welcome waits for the clipboard check, which waits for the window's focus.
        compose.waitUntil(TIMEOUT_MILLIS) { compose.activity.hasWindowFocus() }
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
    }

    @After
    fun closeDatabases() {
        scope.cancel()
        opened.forEach { it.database?.close() }
        directory.deleteRecursively()
    }

    private fun services(
        store: MemoryStore = MemoryStore(),
        suppressed: Boolean = false,
        open: Boolean = true,
    ): AppServices {
        val services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = AppPreferences(store),
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = suppressed,
        )
        if (open) runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        opened += services
        return services
    }

    @Composable
    private fun App() {
        density = LocalDensity.current.density
        PracticingPrayerTheme(darkTheme = isDark) {
            shown?.let { services -> key(services) { AppShell(services) } }
        }
    }

    private fun show(services: AppServices, override: DeviceConfigurationOverride? = null) {
        shown = services
        compose.setContent {
            if (override == null) App() else DeviceConfigurationOverride(override) { App() }
        }
    }

    private fun showNext(services: AppServices) {
        compose.runOnIdle { shown = services }
        compose.waitForIdle()
    }

    // Not from the rule's activity, which a second activity launched by a test destroys.
    private fun string(id: Int) = instrumentation.targetContext.getString(id)

    private fun text(id: Int) = compose.onNodeWithText(string(id))

    private fun tap(id: Int) {
        text(id).performClick()
        compose.waitForIdle()
    }

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    /** Home's item of the navigation bar or rail. */
    private fun homeItem() = compose.onNode(destination(R.string.home))

    private fun assertWelcome() {
        text(R.string.welcome).assertIsDisplayed()
        text(R.string.get_started).assertIsDisplayed()
        text(R.string.skip_tour).assertIsDisplayed()
        homeItem().assertDoesNotExist()
    }

    private fun assertNoWelcome() {
        text(R.string.welcome).assertDoesNotExist()
        homeItem().assertIsDisplayed()
    }

    @Test
    fun aNewInstallOpensOnWelcomeWithNoNavigationBar() {
        val store = MemoryStore()
        show(services(store))

        assertWelcome()
        text(R.string.welcome).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        text(R.string.set_up_first_card).assertIsDisplayed()
        text(R.string.shared_prayer_tap_again).assertIsDisplayed()
        listOf(R.string.get_started, R.string.skip_tour).forEach {
            text(it).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        }
        // Neither the app icon nor a row's symbol is read.
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription))
            .assertCountEquals(0)
        assertEquals("Welcome", store.values[STEP])
        assertFalse(store.values.containsKey(COMPLETE))
        assertFalse(store.values.containsKey("OnboardingTourRun"))
    }

    @Test
    fun getStartedOpensCardsAndASecondTapDoesNothing() {
        val store = MemoryStore()
        show(services(store))
        val click = text(R.string.get_started).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!

        // Both before the next frame, while the button is still there.
        compose.runOnIdle {
            click()
            click()
        }
        compose.waitForIdle()

        assertNoWelcome()
        compose.onNode(destination(R.string.cards)).assertIsSelected()
        assertEquals("CreateCard", store.values[STEP])
        assertFalse(store.values.containsKey(COMPLETE))
        assertFalse(store.values.containsKey("OnboardingTourRun"))
    }

    @Test
    fun skipTourEndsTheTourAndShowsHome() {
        val store = MemoryStore()
        show(services(store))

        tap(R.string.skip_tour)

        assertNoWelcome()
        compose.onNode(destination(R.string.home)).assertIsSelected()
        assertEquals("Complete", store.values[STEP])
        assertEquals(true, store.values[COMPLETE])
        assertFalse(store.values.containsKey("OnboardingTourRun"))
    }

    @Test
    fun aStoredStepOfNoneOrWelcomeShowsWelcomeAgain() {
        show(services(MemoryStore(STEP to "None")))
        assertWelcome()

        showNext(services(MemoryStore(STEP to "Welcome", COMPLETE to false)))
        assertWelcome()
    }

    @Test
    fun aFinishedTourNeverShowsWelcome() {
        val finished = listOf(
            arrayOf<Pair<String, Any>>(COMPLETE to true),
            arrayOf<Pair<String, Any>>(COMPLETE to true, STEP to "Welcome"),
            arrayOf<Pair<String, Any>>(STEP to "Complete"),
        )
        val stores = finished.map { MemoryStore(*it) }
        show(services(stores[0]))

        stores.forEachIndexed { index, store ->
            if (index > 0) showNext(services(store))
            assertNoWelcome()
            finished[index].forEach { (key, value) -> assertEquals(value, store.values[key]) }
        }
    }

    @Test
    fun aPartwayTourShowsNoWelcomeAndResumesAtItsStage() {
        val steps = mapOf(
            "CreateCard" to OnboardingStage.AddCard,
            "NameCard" to OnboardingStage.AddCard,
            "AddRequest" to OnboardingStage.AddPrayer,
            "NameRequest" to OnboardingStage.AddPrayer,
            "PrayerTimeHighlight" to OnboardingStage.PrayerTime,
            "PrayerTimeActive" to OnboardingStage.PrayerTime,
            "ShareIntro" to OnboardingStage.PrayerTime,
            "SharePrayer" to OnboardingStage.PrayerTime,
        )
        var first = true

        steps.forEach { (step, stage) ->
            val store = MemoryStore(STEP to step)
            val services = services(store)
            if (first) show(services) else showNext(services)
            first = false

            assertNoWelcome()
            assertEquals(step, stage, services.onboarding.stage)
            assertEquals(step, stage.persistedStep, store.values[STEP])
        }
    }

    @Test
    fun aSuppressedTourShowsNoWelcomeAndWritesNothing() {
        val store = MemoryStore()

        show(services(store, suppressed = true))

        assertNoWelcome()
        assertNull(store.values[STEP])
        assertNull(store.values[COMPLETE])
    }

    @Test
    fun anOpeningOrFailedDatabaseShowsNoWelcome() {
        show(services(open = false))
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        text(R.string.welcome).assertDoesNotExist()

        directory.resolve("prayer_app.db").writeBytes(ByteArray(4096) { 0x41 })
        showNext(services())

        text(R.string.cant_open_title).assertIsDisplayed()
        text(R.string.welcome).assertDoesNotExist()
    }

    @Test
    fun systemBackLeavesTheAppAndTheNextLaunchShowsWelcomeAgain() {
        val store = MemoryStore()
        val services = services(store)
        show(services)
        assertWelcome()

        compose.pressSystemBack()
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.activityRule.scenario.state != Lifecycle.State.RESUMED
        }

        assertEquals("Welcome", store.values[STEP])
        assertFalse(store.values.containsKey(COMPLETE))
        assertTrue(services(store).onboarding.showsWelcome)
    }

    @Test
    fun welcomeStaysUpThroughAResizeAndARestoration() {
        var size by mutableStateOf(DpSize(360.dp, 640.dp))
        val restoration = StateRestorationTester(compose)
        shown = services()
        restoration.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) { App() }
        }
        assertWelcome()

        compose.runOnIdle { size = DpSize(700.dp, 500.dp) }
        compose.waitForIdle()
        assertWelcome()

        restoration.emulateSavedInstanceStateRestore()
        assertWelcome()
    }

    @Test
    fun atTheLargestTextTheIconShrinksAndTheWordsScrollAboveBothButtons() {
        var fontScale by mutableFloatStateOf(1f)
        shown = services()
        compose.setContent {
            DeviceConfigurationOverride(
                // 320 dp wide, which the largest display size leaves.
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                    DeviceConfigurationOverride.FontScale(fontScale),
            ) { App() }
        }
        // The padding, the icon and the gap above the title.
        fun aboveTitle() = text(R.string.welcome).fetchSemanticsNode().positionInRoot.y -
            compose.onNode(hasScrollAction()).fetchSemanticsNode().positionInRoot.y

        assertEquals((72 + 96 + 28) * density, aboveTitle(), 2f)

        compose.runOnIdle { fontScale = 2f }
        compose.waitForIdle()

        assertEquals((24 + 64 + 16) * density, aboveTitle(), 2f)
        val buttons = listOf(R.string.get_started, R.string.skip_tour)
        val words = listOf(R.string.welcome, R.string.set_up_first_card, R.string.shared_prayer_tap_again) + buttons

        listOf(false, true).forEach { dark ->
            compose.runOnIdle { isDark = dark }
            words.forEach { assertWrapsInFull(string(it)) }
            buttons.forEach { text(it).assertIsDisplayed().assertHeightIsAtLeast(56.dp) }

            val last = text(R.string.shared_prayer_tap_again).performScrollTo().assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot

            buttons.forEach { text(it).assertIsDisplayed() }
            assertTrue(last.bottom <= text(R.string.get_started).fetchSemanticsNode().boundsInRoot.top)
        }
    }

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
    fun nothingSitsUnderASystemBarOrACutout() {
        val status = with(compose.density) { 40.dp.roundToPx() }
        val navigation = with(compose.density) { 48.dp.roundToPx() }
        val cutout = with(compose.density) { 60.dp.roundToPx() }
        show(
            services(),
            DeviceConfigurationOverride.WindowInsets(
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, status, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navigation))
                    .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(cutout, 0, 0, 0))
                    .build(),
            ),
        )

        val words = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        assertTrue("words at ${words.top}", words.top >= status)
        assertTrue("words at ${words.left}", words.left >= cutout)
        val window = compose.activity.window.decorView
        val skip = text(R.string.skip_tour).fetchSemanticsNode().boundsInRoot
        assertTrue("Skip Tour ends at ${skip.bottom}", skip.bottom <= window.height - navigation)
        assertTrue("Skip Tour at ${skip.left}", skip.left >= cutout)
    }

    @Test
    fun aWideWindowCentersTheButtonsNoWiderThanTheColumn() {
        show(services(), DeviceConfigurationOverride.ForcedSize(DpSize(900.dp, 700.dp)))

        val page = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        listOf(R.string.get_started, R.string.skip_tour).forEach {
            val button = text(it).fetchSemanticsNode().boundsInRoot
            // The 480 dp column less its 24 dp sides.
            assertEquals(432 * density, button.width, 2f)
            assertEquals(page.center.x, button.center.x, 2f)
        }
    }

    // The app's own activity and settings, because only the app wires Help to the tour.
    @Test
    fun takeTheTourAgainShowsWelcomeAtOnceFromHelp() {
        val application = instrumentation.targetContext.applicationContext as PracticingPrayerApplication

        ActivityScenario.launch(MainActivity::class.java).use {
            try {
                compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
                compose.onNode(destination(R.string.home)).assertIsSelected()
                compose.onNode(destination(R.string.settings)).performClick()
                compose.waitForIdle()
                tap(R.string.help)
                fun top(id: Int) = text(id).fetchSemanticsNode().positionInRoot.y
                assertTrue(top(R.string.take_the_tour_again) < top(R.string.faq_1_question))
                tap(R.string.faq_1_question)

                tap(R.string.take_the_tour_again)
                assertWelcome()
                tap(R.string.skip_tour)

                text(R.string.take_the_tour_again).assertIsDisplayed()
                text(R.string.faq_1_answer).assertIsDisplayed()
                compose.onNode(destination(R.string.settings)).assertIsSelected()

                tap(R.string.take_the_tour_again)
                tap(R.string.get_started)

                compose.onNode(destination(R.string.cards)).assertIsSelected()
                assertEquals(OnboardingStage.AddCard, application.services.onboarding.stage)
            } finally {
                // Or every later test in this process would start on Welcome.
                instrumentation.runOnMainSync { application.services.onboarding.skip() }
            }
        }
    }
}
