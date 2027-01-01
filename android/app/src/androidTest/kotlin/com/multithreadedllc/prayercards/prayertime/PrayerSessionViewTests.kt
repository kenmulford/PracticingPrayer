package com.multithreadedllc.prayercards.prayertime

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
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
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cardOnPage
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val FIRST_CARD = "Sarah Mitchell"

private val PHONE = DpSize(400.dp, 800.dp)
private val LANDSCAPE_PHONE = DpSize(891.dp, 411.dp)

/**
 * Prayer Time's window with states that a test names, and its flow from a card page through the app
 * over a database of the test's own, whose card and prayers carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerSessionViewTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val calls = mutableListOf<String>()
    private val actions = PrayerSessionActions(
        onClose = { calls += "close" },
        onNext = { calls += "next" },
        onPrevious = { calls += "previous" },
        onGoTo = { card, _ -> calls += "goTo $card" },
        onTryAgain = { calls += "tryAgain" },
        onContinueWithoutRecording = { calls += "continue" },
        onDismissFailure = { calls += "dismissFailure" },
    )
    private var state by mutableStateOf(sampleSessionState())

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val opened = mutableListOf<AppServices>()

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PrayerSessionViewTests-${testName.methodName}")

    @After
    fun closeDatabases() {
        scope.cancel()
        opened.forEach { it.database?.close() }
        directory.deleteRecursively()
    }

    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val snackbar = remember { AppSnackbar() }
        PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content) }
    }

    @Composable
    private fun Session() {
        DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(PHONE)) {
            Themed { PrayerSessionContent(state, actions) }
        }
    }

    private fun show(initial: PrayerSessionState) {
        state = initial
        compose.setContent { Session() }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun closeButton() = compose.onNodeWithContentDescription(string(R.string.close_prayer_time))

    private fun row(title: String) = compose.onNode(hasText(title) and isSelectable())

    private fun openCardList() {
        button(R.string.loose_cards).performClick()
        compose.waitForIdle()
    }

    private fun awaitNoCardList() =
        compose.waitUntilDoesNotExist(hasText("Missionaries") and isSelectable(), TIMEOUT_MILLIS)

    // A window that just opened takes keys only once it has the focus.
    private fun back() {
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
    }

    @Test
    fun theFirstCardShowsItsNameAndPrayersAndOnlyNextMovesOn() {
        show(sampleSessionState())

        compose.onNodeWithTag("prayer-time-card").assertIsDisplayed()
        compose.onNodeWithText(FIRST_CARD).assertIsDisplayed()
        compose.onNodeWithText("Healing after knee surgery").assertIsDisplayed()
        compose.onNodeWithText("Peace for Eli").assertIsDisplayed()
        button(R.string.previous).assertIsNotEnabled()
        button(R.string.next).assertIsEnabled().performClick()
        closeButton().performClick()

        assertEquals(listOf("next", "close"), calls)
    }

    @Test
    fun inALandscapePhoneWindowAtLargeTextEveryControlStaysInsideTheInsets() {
        // The density that ForcedSize draws this width at on a narrower screen.
        val density = compose.density.density
        val forced = minOf(density, compose.activity.resources.displayMetrics.widthPixels / LANDSCAPE_PHONE.width.value)
        val top = (24 * forced).roundToInt()
        val side = (48 * forced).roundToInt()
        state = sampleSessionState(faceIndex = 1)
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(LANDSCAPE_PHONE) then
                    DeviceConfigurationOverride.FontScale(2f) then
                    DeviceConfigurationOverride.WindowInsets(
                        WindowInsetsCompat.Builder()
                            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, top, 0, 0))
                            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, side, top))
                            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(side, 0, 0, 0))
                            .build(),
                    ),
            ) {
                Themed { PrayerSessionContent(state, actions, Modifier.testTag("session")) }
            }
        }

        val window = compose.onNodeWithTag("session").fetchSemanticsNode().boundsInRoot
        val card = compose.onNodeWithTag("prayer-time-card").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val controls = listOf(closeButton(), button(R.string.previous), button(R.string.next))
            .map { it.assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        (controls + card).forEach {
            assertTrue("$it in $window", it.left >= window.left + side && it.right <= window.right - side)
            assertTrue("$it in $window", it.top >= window.top + top && it.bottom <= window.bottom - top)
        }
        val (close, previous, next) = controls
        assertTrue("$card under $close", card.top >= close.bottom)
        assertTrue("$card over $previous and $next", card.bottom <= minOf(previous.top, next.top))
    }

    @Test
    fun aLaterCardGoesBackUnderItsCollectionName() {
        show(sampleSessionState(faceIndex = 1))

        compose.onNode(hasText("Church") and hasClickAction()).assertIsDisplayed()
        button(R.string.previous).assertIsEnabled().performClick()

        assertEquals(listOf("previous"), calls)
    }

    @Test
    fun theNameStaysAndTheButtonsStayWhileThePrayersScroll() {
        val sample = sampleSessionState()
        val prayers = (1..30).map { samplePrayer(it.toLong(), "Prayer $it", FIRST_CARD) }
        // Not a copy of the sample, which would keep the faces of the sample's own prayers.
        show(PrayerSessionState(cards = listOf(sample.cards.first().copy(prayers = prayers))))

        compose.onNodeWithText("Prayer 30").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText(FIRST_CARD).assertIsDisplayed()
        button(R.string.next).assertIsDisplayed()
        button(R.string.previous).assertIsDisplayed()
    }

    @Test
    fun oneCardShowsItsCollectionNameWithNoList() {
        val sample = sampleSessionState()
        show(sample.copy(cards = sample.cards.take(1)))

        compose.onNodeWithText(string(R.string.loose_cards)).assertIsDisplayed()
        button(R.string.loose_cards).assertDoesNotExist()
    }

    @Test
    fun theCardListMarksTheCurrentAndThePrayedCardsAndATapGoesToOne() {
        show(sampleSessionState())

        openCardList()

        compose.onNodeWithText(string(R.string.cards)).assertIsDisplayed()
        compose.onNodeWithText("Church").assertIsDisplayed()
        row(FIRST_CARD).assertIsSelected()
        compose.onNode(hasText(FIRST_CARD) and hasText(string(R.string.prayed)) and isSelectable()).assertExists()
        row("Missionaries").assertIsNotSelected()
        compose.onNode(hasText("Missionaries") and hasText(string(R.string.prayed))).assertDoesNotExist()

        row("Missionaries").performClick()

        awaitNoCardList()
        assertEquals(listOf("goTo 2"), calls)
    }

    @Test
    fun theNameOverEachGroupInTheCardListIsAHeadingInTheAccentTextColor() {
        var dark by mutableStateOf(false)
        var accent = Color.Unspecified
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(PHONE)) {
                val snackbar = remember { AppSnackbar() }
                PracticingPrayerTheme(darkTheme = dark) {
                    val color = PracticingPrayerTheme.colors.accentText
                    SideEffect { accent = color }
                    CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                        PrayerSessionContent(state, actions)
                    }
                }
            }
        }
        openCardList()

        listOf(false, true).forEach { isDark ->
            dark = isDark
            compose.waitForIdle()
            listOf(string(R.string.loose_cards), "Church").forEach { name ->
                // The top row has the first card's collection too, which is not a heading.
                val heading = compose.onNode(
                    hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
                )
                heading.assertIsDisplayed()
                val pixels = heading.captureToImage().toPixelMap()
                val isDrawn = (0 until pixels.width).any { x ->
                    (0 until pixels.height).any { y ->
                        val pixel = pixels[x, y]
                        listOf(pixel.red - accent.red, pixel.green - accent.green, pixel.blue - accent.blue)
                            .all { abs(it) <= 2f / 255f }
                    }
                }
                assertTrue("$name is not drawn in $accent, dark $isDark", isDrawn)
            }
        }
    }

    @Test
    fun theCardListStaysOpenOverARestoreAndBackClosesOnlyIt() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Session() }
        openCardList()

        restoration.emulateSavedInstanceStateRestore()

        compose.waitUntilAtLeastOneExists(hasText("Missionaries") and isSelectable(), TIMEOUT_MILLIS)
        back()
        awaitNoCardList()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aFailedWriteOffersAnotherTryOrMovingOnAndBackOrATapOutsideDismisses() {
        val failure = RecordingFailure("The disk is full", card = null)
        show(sampleSessionState(failure = failure))

        compose.onNodeWithText(string(R.string.couldnt_record_prayer)).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        button(R.string.try_again).performClick()
        button(R.string.continue_without_recording).performClick()
        compose.tapOutside()
        back()

        assertEquals(listOf("tryAgain", "continue", "dismissFailure", "dismissFailure"), calls)
    }

    @Test
    fun theEndSaysWhetherEveryCardWasShownAndDoneCloses() {
        show(sampleSessionState(faceIndex = 3).copy(shownCardIds = setOf(1, 2, 3)))

        compose.onNodeWithText(string(R.string.prayed_through_all_cards)).assertIsDisplayed()
        compose.onNodeWithTag("prayer-time-card").assertDoesNotExist()
        button(R.string.next).assertDoesNotExist()
        button(R.string.previous).assertDoesNotExist()
        compose.onNodeWithText("Church").assertDoesNotExist()
        button(R.string.done).performClick()
        closeButton().performClick()
        compose.runOnIdle { state = state.copy(shownCardIds = setOf(3)) }

        compose.onNodeWithText(string(R.string.reached_end_of_cards)).assertIsDisplayed()
        assertEquals(listOf("close", "close"), calls)
    }

    private fun openServices(): AppServices {
        directory.deleteRecursively()
        directory.mkdirs()
        return reopenServices()
    }

    /** Over the database as it stands, which is what the app holds after the system ends its process. */
    private fun reopenServices(): AppServices {
        val services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
        )
        opened += services
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        return services
    }

    private fun AppServices.addCard(title: String) =
        CardMutations(checkNotNull(database), preferences).create(CardDraft(title), LocalDateTime.now()).id

    private fun AppServices.addPrayer(cardId: Long, title: String) =
        PrayerStore(checkNotNull(database)).create(PrayerDraft(cardId, title), LocalDateTime.now())

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun openCardFromHome(title: String) {
        compose.onNode(destination(R.string.home)).assertIsSelected()
        compose.onNode(destination(R.string.cards)).performClick()
        listOf(hasText(string(R.string.loose_cards)) and hasClickAction(), cardOnPage(title)).forEach {
            compose.waitUntilAtLeastOneExists(it, TIMEOUT_MILLIS)
            compose.onNode(it).performClick()
        }
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.pray)) and hasClickAction(), TIMEOUT_MILLIS)
    }

    private fun pray() {
        button(R.string.pray).performClick()
        awaitPrayerTime()
    }

    private fun awaitPrayerTime() = compose.waitUntilAtLeastOneExists(
        hasContentDescription(string(R.string.close_prayer_time)),
        TIMEOUT_MILLIS,
    )

    private fun awaitNoPrayerTime() = compose.waitUntilDoesNotExist(
        hasContentDescription(string(R.string.close_prayer_time)),
        TIMEOUT_MILLIS,
    )

    private fun awaitHeader(line: Int) = compose.waitUntilAtLeastOneExists(
        hasContentDescription(string(line), substring = true),
        TIMEOUT_MILLIS,
    )

    private fun awaitEnd() = compose.waitUntilAtLeastOneExists(
        hasText(string(R.string.prayed_through_all_cards)),
        TIMEOUT_MILLIS,
    )

    @Test
    fun prayOnACardPageRunsAPrayerTimeToItsEndAndRecordsTheCard() {
        val services = openServices()
        val name = testName.methodName
        services.addPrayer(services.addCard("Card $name"), "Pray $name")
        compose.setContent { Themed { AppShell(services) } }
        openCardFromHome("Card $name")
        awaitHeader(R.string.not_prayed_yet)

        pray()
        compose.onNodeWithTag("prayer-time-card").assertIsDisplayed()
        button(R.string.next).performClick()
        awaitEnd()
        button(R.string.done).performClick()

        awaitNoPrayerTime()
        // The card's page names the day, also when it is today.
        compose.waitUntilAtLeastOneExists(
            hasContentDescription(compose.activity.getString(R.string.last_prayed_date, ""), substring = true),
            TIMEOUT_MILLIS,
        )
    }

    @Test
    fun aLongCardSplitsFromItsPageAndNextShowsItsSecondFace() {
        val services = openServices()
        val name = testName.methodName
        val card = services.addCard("Card $name")
        repeat(30) { services.addPrayer(card, "Pray $it $name") }
        compose.setContent { Themed { AppShell(services) } }
        openCardFromHome("Card $name")

        pray()

        val session = checkNotNull(services.prayerSession.value)
        compose.waitUntil(TIMEOUT_MILLIS) { session.state.value.faces.size > 1 }
        val faces = session.state.value.faces.size
        fun position(number: Int) = hasText(compose.activity.getString(R.string.position_of_total, number, faces))
        compose.waitUntilAtLeastOneExists(position(1), TIMEOUT_MILLIS)
        button(R.string.next).performClick()
        compose.waitUntilAtLeastOneExists(position(2), TIMEOUT_MILLIS)
    }

    @Test
    fun closeAndBackReturnToTheCardPageAndRecordNothing() {
        val services = openServices()
        val name = testName.methodName
        services.addPrayer(services.addCard("Card $name"), "Pray $name")
        compose.setContent { Themed { AppShell(services) } }
        openCardFromHome("Card $name")

        listOf<() -> Unit>({ closeButton().performClick() }, { back() }).forEach { leave ->
            pray()
            leave()
            awaitNoPrayerTime()
            button(R.string.pray).assertIsDisplayed()
            awaitHeader(R.string.not_prayed_yet)
        }
    }

    @Test
    fun aPrayerTimeComesBackAfterARestoreAndAfterTheProcessEnds() {
        var services = openServices()
        val name = testName.methodName
        services.addPrayer(services.addCard("Card $name"), "Pray $name")
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { AppShell(services) } }
        openCardFromHome("Card $name")
        pray()
        val session = services.prayerSession.value

        restoration.emulateSavedInstanceStateRestore()
        awaitPrayerTime()
        assertSame(session, services.prayerSession.value)

        services = reopenServices()
        restoration.emulateSavedInstanceStateRestore()
        awaitPrayerTime()
        compose.onNodeWithTag("prayer-time-card").assertIsDisplayed()
        assertNotSame(session, services.prayerSession.value)

        button(R.string.next).performClick()
        awaitEnd()
        services = reopenServices()
        restoration.emulateSavedInstanceStateRestore()
        awaitPrayerTime()
        awaitEnd()

        closeButton().performClick()
        awaitNoPrayerTime()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.pray)) and hasClickAction(), TIMEOUT_MILLIS)
        closeButton().assertDoesNotExist()
    }

    @Test
    fun aCardWithNoPrayersCannotStartAPrayerTime() {
        val services = openServices()
        val name = testName.methodName
        services.addCard("Card $name")
        compose.setContent { Themed { AppShell(services) } }

        openCardFromHome("Card $name")

        button(R.string.pray).assertIsNotEnabled()
    }
}
