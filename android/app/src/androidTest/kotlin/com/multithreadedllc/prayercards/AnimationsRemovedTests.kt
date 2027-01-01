package com.multithreadedllc.prayercards

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayertime.PrayerTimeLauncher
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.AppModalBottomSheet
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val SHEET = "sheet-content"

/** The scale each test gives the animations, so that the device's own setting decides nothing. */
private class MotionScale : MotionDurationScale {
    override var scaleFactor by mutableFloatStateOf(1f)
}

/**
 * The app with animations removed in system settings, over screens and data of each test's own, which carry
 * the test's name. A test of the app starts on Home.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
class AnimationsRemovedTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

    private val motion = MotionScale()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>(effectContext = motion)

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val servicesScope = CoroutineScope(SupervisorJob())
    private lateinit var services: AppServices
    private lateinit var navigator: Navigator

    private var isSheetShown by mutableStateOf(true)
    private var dismissals = 0
    private lateinit var sheetState: SheetState
    private lateinit var sheetScope: CoroutineScope
    private lateinit var sheetDispatcher: NavigationEventDispatcher

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("AnimationsRemovedTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        servicesScope.cancel()
        if (::services.isInitialized) services.database?.close()
        directory.deleteRecursively()
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun holdBack(dispatcher: NavigationEventDispatcher): DirectNavigationEventInput {
        val input = DirectNavigationEventInput()
        compose.runOnUiThread {
            dispatcher.addInput(input)
            input.backStarted(NavigationEvent(progress = 0f))
            input.backProgressed(NavigationEvent(progress = 0.6f))
        }
        compose.waitForIdle()
        return input
    }

    private fun release(gesture: () -> Unit) {
        compose.runOnUiThread(gesture)
        compose.waitForIdle()
    }

    private fun setScale(scale: Float) {
        compose.runOnUiThread { motion.scaleFactor = scale }
        compose.waitForIdle()
    }

    private fun setShell() = compose.setContent {
        PracticingPrayerTheme {
            AppShell(
                phase = AppServices.Phase.Open,
                databaseGeneration = 0,
                onTryAgain = {},
                entries = { current ->
                    navigator = current
                    entry(AppTab.Home) { Page("home-page") }
                    entry(AppTab.Cards) { Page("cards-page") }
                    entry<CardsRoute.Card> { Page("card-page") }
                },
            )
        }
    }

    @Composable
    private fun Page(tag: String) {
        Box(Modifier.fillMaxSize().testTag(tag)) { Text("$tag of ${testName.methodName}") }
    }

    private fun openCard() {
        compose.runOnIdle { navigator.open(CardsRoute.Card(1)) }
        compose.waitForIdle()
    }

    @Test
    fun aHeldBackGestureMovesAScreenOnlyWithAnimationsOn() {
        motion.scaleFactor = 0f
        setShell()
        val cards = hasText(string(R.string.cards)) and isSelectable()
        compose.onNode(hasText(string(R.string.home)) and isSelectable()).assertIsSelected()
        compose.onNode(cards).performClick()
        openCard()
        val dispatcher = compose.activity.navigationEventDispatcher
        val rest = bounds("card-page")

        val cancelled = holdBack(dispatcher)

        assertEquals(rest, bounds("card-page"))
        assertEquals(rest, bounds("cards-page"))
        release { cancelled.backCancelled() }
        assertEquals(rest, bounds("card-page"))
        compose.onNodeWithTag("cards-page").assertDoesNotExist()

        val completed = holdBack(dispatcher)
        release { completed.backCompleted() }

        compose.onNodeWithTag("card-page").assertDoesNotExist()
        assertEquals(rest, bounds("cards-page"))
        compose.onNode(cards).assertIsSelected()

        setScale(1f)
        openCard()
        val moving = holdBack(dispatcher)

        assertTrue(bounds("card-page").width < rest.width)
        release { moving.backCancelled() }
        assertEquals(rest, bounds("card-page"))
    }

    private fun setSheet(skipsPartlyExpanded: Boolean) = compose.setContent {
        PracticingPrayerTheme {
            if (isSheetShown) {
                val state = rememberModalBottomSheetState(skipPartiallyExpanded = skipsPartlyExpanded)
                AppModalBottomSheet(
                    onDismissRequest = {
                        dismissals++
                        isSheetShown = false
                    },
                    sheetState = state,
                ) {
                    val scope = rememberCoroutineScope()
                    val owner = checkNotNull(LocalNavigationEventDispatcherOwner.current)
                    SideEffect {
                        sheetState = state
                        sheetScope = scope
                        sheetDispatcher = owner.navigationEventDispatcher
                    }
                    // Taller than half a window, so that a sheet has a partly expanded state to go to.
                    Box(Modifier.fillMaxWidth().height(if (skipsPartlyExpanded) 240.dp else 2_000.dp).testTag(SHEET)) {
                        Text("Sheet of ${testName.methodName}")
                    }
                }
            }
        }
    }

    @Test
    fun aHeldBackGestureShrinksASheetOnlyWithAnimationsOn() {
        motion.scaleFactor = 0f
        setSheet(skipsPartlyExpanded = true)
        compose.waitForIdle()
        val rest = bounds(SHEET)

        val completed = holdBack(sheetDispatcher)

        assertEquals(rest, bounds(SHEET))
        release { completed.backCompleted() }
        compose.onNodeWithTag(SHEET).assertDoesNotExist()
        assertEquals(1, dismissals)

        release {
            motion.scaleFactor = 1f
            isSheetShown = true
        }
        val shown = bounds(SHEET)
        val moving = holdBack(sheetDispatcher)

        assertTrue(bounds(SHEET).width < shown.width)
        release { moving.backCancelled() }
        assertEquals(1, dismissals)
    }

    /** A dialog takes keys only once its window has the focus. */
    private fun pressBackOnSheet() {
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
    }

    @Test
    fun backOnASheetLeavesItAsItDoesWithAnimationsOn() {
        isSheetShown = false
        setSheet(skipsPartlyExpanded = false)

        listOf(0f, 1f).forEachIndexed { dismissed, scale ->
            release {
                motion.scaleFactor = scale
                isSheetShown = true
            }
            release { sheetScope.launch { sheetState.expand() } }
            assertEquals(SheetValue.Expanded, compose.runOnIdle { sheetState.currentValue })

            pressBackOnSheet()

            assertEquals(SheetValue.PartiallyExpanded, compose.runOnIdle { sheetState.currentValue })
            assertEquals(dismissed, dismissals)

            pressBackOnSheet()

            compose.onNodeWithTag(SHEET).assertDoesNotExist()
            assertEquals(dismissed + 1, dismissals)
        }
    }

    private fun SemanticsNodeInteraction.pixels() = captureToImage().toPixelMap()

    private fun PixelMap.colors() = (0 until width).flatMap { x -> (0 until height).map { y -> this[x, y] } }

    /** The pixel in the middle of the 4 dp stroke, [degrees] clockwise from the top of the ring. */
    private fun PixelMap.onRing(degrees: Double): Color {
        val radius = (width - 4 * compose.density.density) / 2
        val angle = Math.toRadians(degrees)
        val x = (width / 2f + radius * sin(angle)).roundToInt()
        val y = (height / 2f - radius * cos(angle)).roundToInt()
        return this[x, y]
    }

    @Test
    fun theProgressIndicatorIsAStillOpenRingUntilTheSettingChanges() {
        motion.scaleFactor = 0f
        // Stopped from the start, because a test that runs the clock itself cancels an endless animation.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PracticingPrayerTheme {
                Box(Modifier.background(Color.White)) { AppProgressIndicator(Modifier.testTag("indicator")) }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        val indicator = compose.onNodeWithTag("indicator")
        indicator.assert(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
        val still = indicator.pixels()

        compose.mainClock.advanceTimeBy(500)

        assertEquals(still.colors(), indicator.pixels().colors())
        // The ring runs clockwise from the top, so the quarter that comes back up to the top is open.
        assertEquals(still[0, 0], still.onRing(315.0))
        assertNotEquals(still[0, 0], still.onRing(135.0))

        compose.runOnUiThread { motion.scaleFactor = 1f }
        compose.mainClock.advanceTimeBy(100)
        val turning = indicator.pixels()
        compose.mainClock.advanceTimeBy(300)

        assertNotEquals(turning.colors(), indicator.pixels().colors())
        indicator.assert(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
    }

    private fun title(card: Int) = "Card $card ${testName.methodName}"

    /** Opens Prayer Time from Home over [cards] new cards of one prayer each. */
    private fun openSession(cards: Int) {
        directory.deleteRecursively()
        directory.mkdirs()
        services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = servicesScope,
            preferences = AppPreferences(MemoryStore()),
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            // A write is done when the move returns, so that a stopped clock sees it.
            ioDispatcher = InlineDispatcher,
            isOnboardingSuppressed = true,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        val database = checkNotNull(services.database)
        val ids = (1..cards).map { card ->
            val id = CardMutations(database, services.preferences)
                .create(CardDraft(title(card)), LocalDateTime.now()).id
            val prayer = "Prayer $card ${testName.methodName}"
            PrayerStore(database).create(PrayerDraft(id, prayer, null), LocalDateTime.now())
            id
        }
        compose.setContent {
            val snackbar = remember { AppSnackbar() }
            PracticingPrayerTheme {
                CompositionLocalProvider(LocalAppSnackbar provides snackbar) { AppShell(services) }
            }
        }
        compose.onNode(hasText(string(R.string.home)) and isSelectable()).assertIsSelected()
        services.showPrayerTime(PrayerTimeLauncher(database).items(PrayerTimeScope.Cards(ids.toSet())))
        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.close_prayer_time)), TIMEOUT_MILLIS)
        compose.waitUntilAtLeastOneExists(hasText(title(1)), TIMEOUT_MILLIS)
    }

    private fun session() = checkNotNull(services.prayerSession.value)

    private fun card() = compose.onNodeWithTag("prayer-time-card")

    private fun left() = compose.onNodeWithTag("prayer-time-left")

    private fun next() = compose.onNode(hasText(string(R.string.next)) and hasClickAction())

    private fun SemanticsNodeInteraction.position() = fetchSemanticsNode().positionInRoot

    private fun advance(millis: Long) = compose.mainClock.advanceTimeBy(millis)

    /** Both faces are in the card's place part of the way through the fade, and one is left after it. */
    private fun assertCrossFades(place: Offset) {
        advance(150)
        assertEquals(place, left().position())
        assertEquals(place, card().position())
        advance(400)
        left().assertDoesNotExist()
    }

    @Test
    fun aPrayerTimeMoveByButtonSwipeOrAutoAdvanceCrossFadesInPlace() {
        motion.scaleFactor = 0f
        openSession(cards = 3)
        val place = card().position()
        compose.mainClock.autoAdvance = false

        next().performClick()
        assertCrossFades(place)

        compose.onNodeWithTag("prayer-time-faces").performTouchInput { swipeRight() }
        assertCrossFades(place)
        compose.onNodeWithTag("prayer-time-faces").performTouchInput { swipeLeft() }
        assertCrossFades(place)

        compose.runOnUiThread { session().setAuto(true) }
        advance(100)
        val autoPlace = card().position()
        val moves = session().state.value.moves
        compose.mainClock.advanceTimeUntil(40_000) { session().state.value.moves > moves }
        assertCrossFades(autoPlace)

        compose.runOnUiThread {
            session().setAuto(false)
            motion.scaleFactor = 1f
        }
        advance(500)
        val slidePlace = card().position()
        compose.onNodeWithTag("prayer-time-faces").performTouchInput { swipeRight() }
        advance(100)

        // With animations on again, the face that comes back slides in over the one that stays.
        assertEquals(slidePlace, left().position())
        assertTrue(card().position().x < slidePlace.x)
    }
}
