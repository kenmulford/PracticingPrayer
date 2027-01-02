package com.multithreadedllc.prayercards.onboarding

import android.app.UiAutomation
import android.content.res.Configuration
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.cardOnPage
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingStage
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
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val STEP = "OnboardingStep"
private const val COMPLETE = "OnboardingComplete"
private const val BANNER = "CollectionsBannerDismissed"
private const val TIMEOUT_MILLIS = 10_000L

/** The tips of the tour and of Collections in the app's shell, over each test's own database and settings. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class OnboardingTipsTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    private val testName = TestName()

    // The device's sizes change before the activity starts.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(testName).around(compose)

    private val scope = CoroutineScope(SupervisorJob())
    private val store = MemoryStore()
    private var opened: AppServices? = null
    private val services get() = checkNotNull(opened)
    private var isDark by mutableStateOf(false)

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("OnboardingTipsTests-${testName.methodName}")

    private val card get() = "Card for ${testName.methodName}"
    private val prayer get() = "Prayer for ${testName.methodName}"

    @After
    fun closeDatabase() {
        scope.cancel()
        opened?.database?.close()
        directory.deleteRecursively()
    }

    private fun start(vararg stored: Pair<String, Any>) {
        store.values.putAll(stored)
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = AppPreferences(store),
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
    }

    private fun seedCard(): Long = CardMutations(checkNotNull(services.database), services.preferences)
        .create(CardDraft(card), LocalDateTime.now())
        .id

    private fun seedPrayer(cardId: Long) {
        PrayerStore(checkNotNull(services.database)).create(PrayerDraft(cardId, prayer), LocalDateTime.now())
    }

    @Composable
    private fun App() {
        PracticingPrayerTheme(darkTheme = isDark) { WithoutKeyboard { AppShell(services) } }
    }

    private fun show() = compose.setContent { App() }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun described(label: Int) = compose.onNodeWithContentDescription(string(label))

    private fun prayerTimeButton() = compose.onNode(hasText(string(R.string.prayer_time)) and hasClickAction())

    private fun tap(node: SemanticsNodeInteraction) {
        node.performClick()
        compose.waitForIdle()
    }

    private fun open(label: Int) = tap(compose.onNode(destination(label)))

    private fun inTip(matcher: SemanticsMatcher) = compose.onNode(matcher and hasAnyAncestor(isPopup()))

    private fun closeButton() = inTip(hasText(string(R.string.close)) and hasClickAction())

    private fun messageInTip(message: String) =
        compose.onNode(hasText(message) and hasAnyAncestor(isPopup()), useUnmergedTree = true)

    private fun assertTip(title: Int, message: Int) {
        compose.waitUntilAtLeastOneExists(hasText(string(message)), TIMEOUT_MILLIS)
        compose.waitForIdle()
        // One tip at a time.
        compose.onAllNodes(isPopup()).assertCountEquals(1)
        // The title and the message are one item, and "Close" is another.
        inTip(hasText(string(title))).assert(hasText(string(message)) and !hasClickAction()).assertIsDisplayed()
        closeButton().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
    }

    private fun assertNoTip() {
        compose.waitForIdle()
        compose.onAllNodes(isPopup()).assertCountEquals(0)
    }

    private fun closeTip() = tap(closeButton())

    private fun enterTitleAndSave(title: String) {
        val field = hasSetTextAction() and hasText(string(R.string.title))
        compose.waitUntilExactlyOneExists(field, TIMEOUT_MILLIS)
        compose.onNode(field).performTextInput(title)
        tap(compose.onNodeWithText(string(R.string.save)))
        compose.waitUntilDoesNotExist(field, TIMEOUT_MILLIS)
    }

    private fun closeEditor() {
        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.close)), TIMEOUT_MILLIS)
        tap(described(R.string.close))
        compose.waitUntilDoesNotExist(hasContentDescription(string(R.string.close)), TIMEOUT_MILLIS)
    }

    // By the rows' click actions, because a short window can leave a row's middle off the screen.
    private fun openCardPage() {
        listOf(hasText(string(R.string.loose_cards)) and hasClickAction(), cardOnPage(card)).forEach {
            compose.waitUntilAtLeastOneExists(it, TIMEOUT_MILLIS)
            compose.onNode(it).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.new_prayer)), TIMEOUT_MILLIS)
    }

    /** A touch through the system, which a tip's window takes where it covers [node]. */
    private fun touch(node: SemanticsNodeInteraction) {
        val semantics = node.fetchSemanticsNode()
        val center = compose.runOnUiThread {
            semantics.layoutInfo.coordinates.localToScreen(
                Offset(semantics.size.width / 2f, semantics.size.height / 2f),
            )
        }
        val downAt = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, center.x, center.y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        compose.waitForIdle()
    }

    @Test
    fun theTourRunsFromHomeThroughANewCardAndPrayerToPrayerTime() {
        start(STEP to "CreateCard")
        show()
        compose.onNode(destination(R.string.home)).assertIsSelected()
        assertNoTip()

        open(R.string.cards)
        assertTip(R.string.create_first_prayer_card, R.string.give_it_a_name)
        tap(described(R.string.add_a_card_or_a_collection))
        assertEquals("CreateCard", store.values[STEP])
        tap(compose.onNodeWithText(string(R.string.new_card)))
        assertEquals("AddRequest", store.values[STEP])
        enterTitleAndSave(card)

        assertTip(R.string.collections, R.string.collections_help)
        closeTip()
        assertNoTip()
        assertEquals(true, store.values[BANNER])
        assertEquals("AddRequest", store.values[STEP])

        openCardPage()
        assertTip(R.string.add_a_prayer, R.string.add_first_prayer)
        tap(described(R.string.new_prayer))
        assertEquals("PrayerTimeHighlight", store.values[STEP])
        enterTitleAndSave(prayer)

        open(R.string.home)
        assertTip(R.string.prayer_time, R.string.pray_one_by_one)
        tap(prayerTimeButton())
        compose.waitUntil(TIMEOUT_MILLIS) { store.values[COMPLETE] == true }
        assertEquals("Complete", store.values[STEP])
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.pray_one_by_one)).assertDoesNotExist()
    }

    /** Walks the four tips by their Close buttons, with [check] run while each shows. */
    private fun closeEachTip(check: (title: Int, message: Int) -> Unit) {
        fun close(title: Int, message: Int) {
            assertTip(title, message)
            check(title, message)
            closeTip()
        }

        open(R.string.cards)
        close(R.string.create_first_prayer_card, R.string.give_it_a_name)
        assertEquals("AddRequest", store.values[STEP])
        close(R.string.collections, R.string.collections_help)
        assertEquals("AddRequest", store.values[STEP])

        openCardPage()
        close(R.string.add_a_prayer, R.string.add_first_prayer)
        assertEquals("PrayerTimeHighlight", store.values[STEP])
        assertNoTip()

        open(R.string.home)
        close(R.string.prayer_time, R.string.pray_one_by_one)
        assertEquals("Complete", store.values[STEP])
        assertEquals(true, store.values[COMPLETE])
        assertNoTip()
    }

    @Test
    fun closeMovesEachTourTipToTheNextStageAndTheThirdCompletes() {
        start(STEP to "CreateCard")
        seedCard()
        show()

        closeEachTip { _, _ -> }
    }

    private fun assertEveryTipStaysInTheWindow(orientation: Int) {
        fun current() = compose.activity.resources.configuration.orientation
        val turns = current() != orientation
        if (turns) instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_90)
        try {
            compose.waitUntil(TIMEOUT_MILLIS) { current() == orientation }
            start(STEP to "CreateCard")
            seedCard()
            show()

            closeEachTip { title, message ->
                listOf(false, true).forEach { dark ->
                    compose.runOnIdle { isDark = dark }
                    compose.assertOnScreen(inTip(hasText(string(title))))
                    // What shows of the message, which only the unmerged tree holds apart.
                    compose.assertOnScreen(messageInTip(string(message)))
                    compose.assertOnScreen(closeButton())
                    closeButton().assertHeightIsAtLeast(40.dp)
                }
            }
        } finally {
            if (turns) {
                instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0)
                instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
            }
        }
    }

    @Test
    fun theTourIsFinishedFromGetStartedByEachClose() {
        start()
        seedCard()
        show()
        // Welcome waits for the window's focus.
        val getStarted = hasText(string(R.string.get_started))
        compose.waitUntilAtLeastOneExists(getStarted, TIMEOUT_MILLIS)
        tap(compose.onNode(getStarted))

        closeEachTip { _, _ -> }
    }

    @LargestSizes
    @Test
    fun atTheLargestSizesALongMessageScrollsBetweenItsTitleAndClose() {
        val title = "Title for ${testName.methodName}"
        val message = "A message for ${testName.methodName}. ".repeat(30).trim()
        compose.setContent {
            PracticingPrayerTheme(darkTheme = isDark) {
                Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomEnd) {
                    TourTooltip(isShown = true, title = title, message = message, onClose = {}) {
                        Box(Modifier.size(48.dp))
                    }
                }
            }
        }
        compose.waitUntilAtLeastOneExists(hasText(message), TIMEOUT_MILLIS)

        listOf(false, true).forEach { dark ->
            compose.runOnIdle { isDark = dark }
            val shown = messageInTip(message)

            compose.assertOnScreen(inTip(hasText(title)))
            compose.assertOnScreen(shown)
            compose.assertOnScreen(closeButton())
            shown.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
            compose.waitForIdle()

            val range = shown.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            compose.runOnIdle {
                assertTrue("The message has nothing to scroll", range.maxValue() > 0f)
                assertEquals(range.maxValue(), range.value(), 1f)
            }
        }
    }

    @LargestSizes
    @Test
    fun atTheLargestSizesEveryTipStaysInAPortraitWindow() =
        assertEveryTipStaysInTheWindow(Configuration.ORIENTATION_PORTRAIT)

    @LargestSizes
    @Test
    fun atTheLargestSizesEveryTipStaysInALandscapeWindow() =
        assertEveryTipStaysInTheWindow(Configuration.ORIENTATION_LANDSCAPE)

    @Test
    fun aTapOutsideALongPressATabChangeAndARestorationKeepTheTip() {
        start(STEP to "CreateCard")
        val restoration = StateRestorationTester(compose)
        restoration.setContent { App() }
        fun assertStillThere() {
            assertTip(R.string.create_first_prayer_card, R.string.give_it_a_name)
            assertEquals("CreateCard", store.values[STEP])
        }
        open(R.string.cards)
        assertStillThere()

        compose.tapOutside(heightFraction = 0.1f)
        assertStillThere()

        // Cancelled, so that the press does not end as a tap.
        described(R.string.add_a_card_or_a_collection).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis * 2)
            cancel()
        }
        assertStillThere()

        open(R.string.home)
        assertNoTip()
        open(R.string.cards)
        assertStillThere()

        restoration.emulateSavedInstanceStateRestore()
        assertStillThere()

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertStillThere()
    }

    @Test
    fun theControlUnderATipTakesATouchAndSoDoesTheRestOfTheScreen() {
        start(STEP to "CreateCard")
        show()
        open(R.string.cards)
        assertTip(R.string.create_first_prayer_card, R.string.give_it_a_name)

        touch(described(R.string.add_a_card_or_a_collection))
        compose.onNodeWithText(string(R.string.new_card)).assertIsDisplayed()

        compose.pressSystemBack()
        touch(compose.onNode(destination(R.string.home)))
        compose.onNode(destination(R.string.home)).assertIsSelected()
    }

    private fun assertTipInFirstHalf(title: Int) {
        val tip = inTip(hasText(string(title))).fetchSemanticsNode()
        val center = tip.positionOnScreen.x + tip.size.width / 2
        val width = compose.activity.resources.displayMetrics.widthPixels
        assertTrue("The tip is in the second half: $center of $width", center < width / 2)
    }

    @Test
    fun withTwoPanesTheAddCardTipIsOnCollectionsUntilACardHidesThemAndNoneShowsInASelection() {
        assumeTrue(compose.activity.resources.configuration.screenWidthDp >= 840)
        start(STEP to "CreateCard")
        seedCard()
        show()
        open(R.string.cards)
        compose.waitUntilAtLeastOneExists(cardOnPage(card), TIMEOUT_MILLIS)

        assertTip(R.string.create_first_prayer_card, R.string.give_it_a_name)
        // The first pane is Collections', and the collection that the app filled in has the second.
        assertTipInFirstHalf(R.string.create_first_prayer_card)

        tap(compose.onNode(cardOnPage(card)))
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.onAllNodes(hasContentDescription(string(R.string.add_a_card_or_a_collection)))
                .fetchSemanticsNodes().isEmpty()
        }

        assertTip(R.string.create_first_prayer_card, R.string.give_it_a_name)
        assertTipInFirstHalf(R.string.create_first_prayer_card)

        compose.onNode(cardOnPage(card)).performTouchInput { longClick() }
        val oneSelected = compose.activity.getString(R.string.selected_count, 1)
        compose.waitUntilAtLeastOneExists(hasText(oneSelected), TIMEOUT_MILLIS)

        assertNoTip()
    }

    @Test
    fun noOtherActionMovesTheTour() {
        start(STEP to "CreateCard")
        val cardId = seedCard()
        seedPrayer(cardId)
        show()
        open(R.string.cards)

        tap(described(R.string.add_a_card_or_a_collection))
        tap(compose.onNodeWithText(string(R.string.new_collection)))
        closeEditor()
        assertTip(R.string.create_first_prayer_card, R.string.give_it_a_name)
        assertEquals("CreateCard", store.values[STEP])

        compose.runOnIdle { services.onboarding.advance(OnboardingStage.AddCard) }
        open(R.string.home)
        tap(described(R.string.quick_add))
        closeEditor()
        open(R.string.prayers)
        tap(described(R.string.new_prayer))
        closeEditor()
        assertEquals("AddRequest", store.values[STEP])

        compose.runOnIdle { services.onboarding.advance(OnboardingStage.AddPrayer) }
        open(R.string.cards)
        openCardPage()
        tap(compose.onNodeWithText(string(R.string.pray)))
        compose.waitUntil(TIMEOUT_MILLIS) { services.prayerSession.value != null }
        assertEquals("PrayerTimeHighlight", store.values[STEP])
    }

    @Test
    fun theEmptyStatesControlsAndTheCollectionPagesAddButtonAdvanceTheTour() {
        start(STEP to "CreateCard")
        show()
        open(R.string.cards)
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.add_card)), TIMEOUT_MILLIS)

        tap(compose.onNodeWithText(string(R.string.add_card)))
        assertEquals("AddRequest", store.values[STEP])
        enterTitleAndSave(card)

        openCardPage()
        // The empty state's button, which says what the top bar's button is named.
        tap(compose.onNodeWithText(string(R.string.new_prayer)))
        assertEquals("PrayerTimeHighlight", store.values[STEP])
        closeEditor()

        compose.runOnIdle {
            services.onboarding.replay()
            services.onboarding.getStarted()
        }
        compose.pressSystemBack()
        tap(described(R.string.new_card))
        assertEquals("AddRequest", store.values[STEP])
    }

    @Test
    fun aStoredStageShowsItsTipAndAPrayerTimeThatCannotStartLeavesTheTourThere() {
        start(STEP to "PrayerTimeHighlight")
        show()
        assertTip(R.string.prayer_time, R.string.pray_one_by_one)

        tap(prayerTimeButton())
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.couldnt_start_prayer_time)), TIMEOUT_MILLIS)

        assertEquals("PrayerTimeHighlight", store.values[STEP])
    }

    private fun boundsOnScreen(interaction: SemanticsNodeInteraction): Rect {
        val node = interaction.fetchSemanticsNode()
        return compose.runOnUiThread { Rect(node.positionOnScreen, node.size.toSize()) }
    }

    // At the largest sizes, where the room above the button reaches under the status bar.
    @LargestSizes
    @Test
    fun atTheLargestSizesThePrayerTimeTipLeavesItsButtonUncovered() {
        start(STEP to "PrayerTimeHighlight")
        show()
        assertTip(R.string.prayer_time, R.string.pray_one_by_one)

        // The whole of the tip's window, which takes the touches of what it covers.
        val tip = boundsOnScreen(compose.onNode(isPopup()))
        val button = boundsOnScreen(prayerTimeButton())

        assertFalse("The tip at $tip covers the button at $button", tip.overlaps(button))
    }

    @Test
    fun theCollectionsTipWaitsForSomethingToList() {
        start(COMPLETE to true)
        show()

        open(R.string.cards)
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.no_prayer_cards)), TIMEOUT_MILLIS)

        assertNoTip()
    }

    @Test
    fun aClosedCollectionsTipStaysClosedThroughTheTourAgain() {
        start(COMPLETE to true)
        seedCard()
        show()
        open(R.string.cards)
        assertTip(R.string.collections, R.string.collections_help)

        closeTip()
        open(R.string.home)
        open(R.string.cards)
        assertNoTip()

        compose.runOnIdle {
            services.onboarding.replay()
            services.onboarding.getStarted()
        }
        assertTip(R.string.create_first_prayer_card, R.string.give_it_a_name)
        closeTip()
        assertNoTip()
    }

    @Test
    fun aCollectionsBannerDismissedBeforeTheUpdateNeverComesBack() {
        start(COMPLETE to true, BANNER to true)
        seedCard()
        show()

        open(R.string.cards)
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.loose_cards)), TIMEOUT_MILLIS)

        assertNoTip()
    }
}
