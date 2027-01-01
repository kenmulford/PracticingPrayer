package com.multithreadedllc.prayercards.prayertime

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.assertUncut
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.pressSystemBack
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

/**
 * Auto advance in a Prayer Time started from Home, over a database of the test's own whose three cards
 * carry the test's name. The countdown runs on the test clock, and each pass leaves a few seconds to
 * spare for the time that menus and ripples take.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AutoAdvanceTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("AutoAdvanceTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        scope.cancel()
        if (::services.isInitialized) services.database?.close()
        directory.deleteRecursively()
    }

    private val app: @Composable () -> Unit = {
        val snackbar = remember { AppSnackbar() }
        PracticingPrayerTheme {
            CompositionLocalProvider(LocalAppSnackbar provides snackbar) { AppShell(services) }
        }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun autoButton() = compose.onNodeWithContentDescription(string(R.string.auto_advance_description))

    private fun openMenu() {
        autoButton().performClick()
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.thirty_seconds)), TIMEOUT_MILLIS)
    }

    private fun choose(row: Int) {
        openMenu()
        button(row).performClick()
        awaitNoMenu()
    }

    private fun awaitNoMenu() =
        compose.waitUntilDoesNotExist(hasText(string(R.string.thirty_seconds)), TIMEOUT_MILLIS)

    private val on = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On")

    private val noState = SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)

    private fun role(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private fun start() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        val database = checkNotNull(services.database)
        listOf("A", "B", "C").forEach { letter ->
            val title = "$letter ${testName.methodName}"
            val card = CardMutations(database, preferences).create(CardDraft(title), LocalDateTime.now()).id
            PrayerStore(database).create(PrayerDraft(card, "Pray $title"), LocalDateTime.now())
        }
        compose.setContent(app)
        compose.onNode(hasText(string(R.string.home)) and isSelectable()).assertIsSelected()
        startPrayerTime()
    }

    private fun startPrayerTime() {
        button(R.string.prayer_time).performClick()
        compose.waitUntilAtLeastOneExists(
            hasText(string(R.string.all_prayers)) and hasClickAction(),
            TIMEOUT_MILLIS,
        )
        button(R.string.all_prayers).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(
            hasContentDescription(string(R.string.close_prayer_time)),
            TIMEOUT_MILLIS,
        )
    }

    private val session get() = checkNotNull(services.prayerSession.value).state.value

    private fun pass(seconds: Int) = compose.mainClock.advanceTimeBy(seconds * 1_000L)

    // The write runs off the test clock.
    private fun awaitFace(index: Int) {
        // Asked before any wait, which would run the test clock on and let a late countdown get there.
        assertTrue("no move to face $index began", session.isRecording || session.faceIndex == index)
        compose.waitUntil(TIMEOUT_MILLIS) { session.faceIndex == index }
        compose.waitForIdle()
    }

    private fun assertStaysOn(index: Int) {
        compose.waitForIdle()
        assertEquals(index, session.faceIndex)
        assertFalse(session.isRecording)
    }

    @Test
    fun theMenuListsItsFourRowsAndALeaveChangesNothing() {
        start()
        autoButton().assert(role(Role.Button)).assert(noState)

        openMenu()
        val rows = listOf(R.string.auto_advance, R.string.thirty_seconds, R.string.one_minute, R.string.two_minutes)
        val tops = rows.map { button(it).fetchSemanticsNode().boundsInRoot.top }
        assertEquals(tops.sorted(), tops)
        button(R.string.auto_advance).assert(role(Role.Switch)).assertIsOff()
        button(R.string.thirty_seconds).assert(role(Role.RadioButton)).assertIsSelected()
        button(R.string.one_minute).assertIsNotSelected()
        button(R.string.two_minutes).assertIsNotSelected()

        // A window that just opened takes keys only once it has settled.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
        awaitNoMenu()
        openMenu()
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.tapOutside()
        awaitNoMenu()

        autoButton().assert(noState)
        button(R.string.pause).assertDoesNotExist()
        assertEquals(30, preferences.autoModeIntervalSeconds)
        closeButton().assertIsDisplayed()
    }

    private fun closeButton() = compose.onNodeWithContentDescription(string(R.string.close_prayer_time))

    @Test
    fun aChosenIntervalIsWrittenAndALaterSessionStartsWithIt() {
        start()

        choose(R.string.one_minute)

        assertEquals(60, preferences.autoModeIntervalSeconds)
        autoButton().assert(noState)
        choose(R.string.auto_advance)
        autoButton().assert(on)
        choose(R.string.two_minutes)
        assertEquals(120, preferences.autoModeIntervalSeconds)

        closeButton().performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { services.prayerSession.value == null }
        startPrayerTime()

        autoButton().assert(noState)
        openMenu()
        button(R.string.auto_advance).assertIsOff()
        button(R.string.two_minutes).assertIsSelected()
    }

    @Test
    fun aStoredIntervalIsCheckedAndOneNotOfferedStaysStored() {
        preferences.autoModeIntervalSeconds = 45
        start()

        openMenu()

        button(R.string.thirty_seconds).assertIsSelected()
        assertEquals(45, preferences.autoModeIntervalSeconds)
        button(R.string.thirty_seconds).performClick()
        awaitNoMenu()
        assertEquals(30, preferences.autoModeIntervalSeconds)
    }

    @Test
    fun anIntervalStoredBeforeTheUpgradeIsTheCheckedOne() {
        preferences.autoModeIntervalSeconds = 120
        start()

        openMenu()

        button(R.string.two_minutes).assertIsSelected()
    }

    @Test
    fun aPassedIntervalMovesOnAndPauseHoldsItUntilResume() {
        start()
        choose(R.string.auto_advance)
        button(R.string.pause).assertIsDisplayed()

        pass(25)
        assertStaysOn(0)
        pass(6)
        awaitFace(1)
        assertEquals(1, session.recordedIds.size)

        button(R.string.pause).performClick()
        pass(120)
        assertStaysOn(1)
        button(R.string.pause).assertDoesNotExist()

        button(R.string.resume).performClick()
        pass(25)
        assertStaysOn(1)
        pass(6)
        awaitFace(2)

        choose(R.string.auto_advance)
        button(R.string.pause).assertDoesNotExist()
        button(R.string.resume).assertDoesNotExist()
        pass(120)
        assertStaysOn(2)
    }

    @Test
    fun theOpenMenuLeavesTheCountdownRunningAndTheSheetOfCardsHoldsIt() {
        start()
        choose(R.string.auto_advance)

        openMenu()
        pass(31)
        awaitFace(1)
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
        awaitNoMenu()

        button(R.string.loose_cards).performClick()
        compose.waitForIdle()
        pass(120)
        assertStaysOn(1)
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
        compose.waitUntilDoesNotExist(hasText("C ${testName.methodName}") and isSelectable(), TIMEOUT_MILLIS)
        pass(31)
        awaitFace(2)
    }

    @Test
    fun theEndTurnsItOffAndKeepsOnlyClose() {
        start()
        choose(R.string.auto_advance)
        listOf(1, 2, 3).forEach { face ->
            pass(31)
            awaitFace(face)
        }

        closeButton().assertIsDisplayed()
        autoButton().assertDoesNotExist()
        button(R.string.pause).assertDoesNotExist()
        assertFalse(session.isAuto)

        compose.runOnIdle { checkNotNull(services.prayerSession.value).previous() }
        awaitFace(2)

        autoButton().assert(noState)
        button(R.string.pause).assertDoesNotExist()
    }

    @Test
    fun aMoveToTheBackgroundPausesItAndNothingIsRecordedThere() {
        start()
        choose(R.string.auto_advance)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        pass(120)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        button(R.string.resume).assertIsDisplayed()
        assertStaysOn(0)
        assertTrue(session.recordedIds.isEmpty())
        autoButton().assert(on)
    }

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitUntilAtLeastOneExists(
            hasContentDescription(string(R.string.close_prayer_time)),
            TIMEOUT_MILLIS,
        )
    }

    @Test
    fun aRecreatedActivityKeepsItRunningWithItsSecondsLeftOrPaused() {
        start()
        choose(R.string.auto_advance)
        pass(20)

        recreate()

        button(R.string.pause).assertIsDisplayed()
        assertStaysOn(0)
        // Less than the interval, so a countdown that started over would not get there.
        pass(12)
        awaitFace(1)

        button(R.string.pause).performClick()
        recreate()

        button(R.string.resume).assertIsDisplayed()
        pass(120)
        assertStaysOn(1)
    }

    private fun assertNoBrokenWord(label: Int) {
        val word = string(label)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(word, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertUncut(word, layout)
        (0 until layout.lineCount - 1).forEach {
            assertEquals("$word breaks inside a word", ' ', word[layout.getLineEnd(it) - 1])
        }
    }

    // The touch target, which an icon button draws smaller than it takes.
    private fun assertReachable(control: SemanticsNodeInteraction) {
        compose.assertOnScreen(control)
        val node = control.fetchSemanticsNode()
        val least = 48 * node.layoutInfo.density.density - 1
        assertTrue(node.touchBoundsInRoot.width >= least)
        assertTrue(node.touchBoundsInRoot.height >= least)
    }

    private fun bounds(control: SemanticsNodeInteraction) = control.fetchSemanticsNode().boundsInRoot

    @Test
    @LargestSizes
    fun atTheLargestSizesPauseIsAboveOrInAWideWindowsRowAndEveryControlCanBeReached() {
        start()
        assertEquals(2f, compose.activity.resources.configuration.fontScale)
        choose(R.string.auto_advance)

        val pause = bounds(button(R.string.pause))
        val previous = bounds(button(R.string.previous))
        val next = bounds(button(R.string.next))
        val window = compose.activity.window.decorView
        if (window.width > window.height) {
            assertEquals(previous.top, pause.top, 1f)
            assertTrue(previous.right < pause.left && pause.right < next.left)
        } else {
            assertTrue(pause.bottom <= previous.top)
            assertEquals(previous.left, pause.left, 1f)
            assertEquals(next.right, pause.right, 1f)
        }
        listOf(R.string.pause, R.string.previous, R.string.next).forEach {
            assertReachable(button(it))
            assertNoBrokenWord(it)
        }
        assertReachable(closeButton())
        assertReachable(autoButton())

        openMenu()
        listOf(R.string.auto_advance, R.string.thirty_seconds, R.string.one_minute, R.string.two_minutes).forEach {
            button(it).performScrollTo()
            assertReachable(button(it))
            assertNoBrokenWord(it)
        }
    }
}
