package com.multithreadedllc.prayercards.prayertime

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val LEFT = "prayer-time-left"

/** The scale each test gives the animations, so that the device's own setting decides nothing. */
private class TestMotionScale : MotionDurationScale {
    override var scaleFactor by mutableFloatStateOf(1f)
}

/** In memory, so that no test writes the app's settings. */
private class SwipeSettings : KeyValueStore {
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
private object SwipeNoReminders : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

/**
 * The swipes, the edges and the movement of Prayer Time over the app, on a database of the test's own
 * whose cards and prayers carry the test's name. Each test starts on Home.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeSwipeTests {
    private val motion = TestMotionScale()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>(effectContext = motion)

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val scope = CoroutineScope(SupervisorJob())
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PrayerTimeSwipeTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        scope.cancel()
        if (::services.isInitialized) services.database?.close()
        directory.deleteRecursively()
    }

    private fun title(card: Int) = "Card $card ${testName.methodName}"

    private fun prayer(card: Int) = "Prayer $card ${testName.methodName}"

    /** Opens Prayer Time from Home over [cards] new cards of one prayer, the first with [detailsOnFirst]. */
    private fun openSession(cards: Int, detailsOnFirst: String? = null) {
        directory.deleteRecursively()
        directory.mkdirs()
        services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = AppPreferences(SwipeSettings()),
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { SwipeNoReminders },
            // A write is done when the move returns, so that a stopped clock sees it.
            ioDispatcher = Dispatchers.Unconfined,
            isOnboardingSuppressed = true,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        val database = checkNotNull(services.database)
        val ids = (1..cards).map { card ->
            val id = CardMutations(database, services.preferences)
                .create(CardDraft(title(card)), LocalDateTime.now()).id
            val details = detailsOnFirst.takeIf { card == 1 }
            PrayerStore(database).create(PrayerDraft(id, prayer(card), details), LocalDateTime.now())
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
        awaitCard(1)
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun state() = checkNotNull(services.prayerSession.value).state.value

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun area() = compose.onNodeWithTag("prayer-time-faces")

    private fun card() = compose.onNodeWithTag("prayer-time-card")

    private fun left() = compose.onNodeWithTag(LEFT)

    private fun awaitCard(card: Int) = compose.waitUntilAtLeastOneExists(hasText(title(card)), TIMEOUT_MILLIS)

    private fun awaitEnd() = compose.waitUntilAtLeastOneExists(
        hasText(string(R.string.prayed_through_all_cards)),
        TIMEOUT_MILLIS,
    )

    private fun swipeToStart() = area().performTouchInput { swipeLeft() }

    private fun swipeToEnd() = area().performTouchInput { swipeRight() }

    private fun SemanticsNodeInteraction.drag(across: Dp, down: Dp = 0.dp) = performTouchInput {
        down(center)
        moveBy(Offset(across.toPx(), down.toPx()))
        up()
    }

    private fun SemanticsNodeInteraction.position() = fetchSemanticsNode().positionInRoot

    private fun SemanticsNodeInteraction.size() = fetchSemanticsNode().size

    private fun advance(millis: Long) = compose.mainClock.advanceTimeBy(millis)

    @Test
    fun aSwipeTowardTheStartGoesOnAndOneTowardTheEndGoesBack() {
        openSession(cards = 3)

        swipeToStart()
        awaitCard(2)
        assertEquals(1, state().moves)
        assertEquals(1, state().recordedIds.size)

        swipeToEnd()
        awaitCard(1)
        assertEquals(2, state().moves)
        assertEquals(1, state().recordedIds.size)

        swipeToEnd()
        compose.waitForIdle()
        assertEquals(0, state().faceIndex)
        assertEquals(2, state().moves)
    }

    @Test
    fun theEndScreenGoesBackOnASwipeTowardTheEndAndStaysOnOneTowardTheStart() {
        openSession(cards = 1)

        swipeToEnd()
        compose.waitForIdle()
        assertEquals(0, state().moves)

        swipeToStart()
        awaitEnd()
        swipeToStart()
        compose.waitForIdle()
        assertEquals(1, state().moves)

        swipeToEnd()
        awaitCard(1)
        assertEquals(2, state().moves)
    }

    @Test
    fun aShortDragAndADragDownwardMoveNoCardAndALongCardScrolls() {
        // Taller than a face, which keeps it on one face that scrolls.
        openSession(cards = 2, detailsOnFirst = List(60) { "Line $it" }.joinToString("\n"))

        card().drag(across = (-40).dp)
        card().drag(across = (-60).dp, down = 200.dp)
        compose.onNodeWithText(prayer(1)).assertIsDisplayed()
        card().performTouchInput { swipeUp() }
        compose.waitForIdle()

        compose.onNodeWithText(prayer(1)).assertIsNotDisplayed()
        assertEquals(0, state().moves)
    }

    @Test
    fun aSwipeThatBeginsOnDoneDoesNotAlsoTapIt() {
        openSession(cards = 2)
        swipeToStart()
        awaitCard(2)
        swipeToStart()
        awaitEnd()
        // The last face covers Done until it has left.
        compose.waitForIdle()

        button(R.string.done).drag(across = 80.dp)

        awaitCard(2)
        assertNotNull(services.prayerSession.value)
        swipeToStart()
        awaitEnd()
        compose.waitForIdle()
        button(R.string.done).performClick()
        compose.waitUntilDoesNotExist(
            hasContentDescription(string(R.string.close_prayer_time)),
            TIMEOUT_MILLIS,
        )
    }

    @Test
    fun threeEdgesShowUnderAFirstFaceAndNoneUnderALastOne() {
        openSession(cards = 5)
        val height = card().size().height

        listOf(6f, 12f, 18f).zip(edgeInsets()).forEach { (inset, sides) ->
            assertNotNull("no edge inset $inset", sides)
            assertEquals("left of the edge inset $inset", inset, sides!!.first, 1.5f)
            assertEquals("right of the edge inset $inset", inset, sides.second, 1.5f)
        }

        (2..5).forEach {
            button(R.string.next).performClick()
            awaitCard(it)
        }
        compose.waitForIdle()

        assertTrue(edgeInsets().all { it == null })
        assertEquals(height, card().size().height)
    }

    /** For each of the three rows an edge can show in, how far in from the card's sides it draws, in dp. */
    private fun edgeInsets(): List<Pair<Float, Float>?> {
        val pixels = area().captureToImage().toPixelMap()
        val areaBounds = area().fetchSemanticsNode().boundsInRoot
        val card = card().fetchSemanticsNode().boundsInRoot
        val density = compose.density.density
        return (0..2).map { depth ->
            val row = (card.bottom - areaBounds.top + depth * 6 * density).roundToInt() + 2
            val page = pixels[0, row]
            val drawn = (0 until pixels.width).filterNot { pixels[it, row].isNear(page) }
            if (drawn.isEmpty()) {
                null
            } else {
                val left = drawn.first() - (card.left - areaBounds.left)
                val right = card.right - areaBounds.left - 1 - drawn.last()
                left / density to right / density
            }
        }
    }

    private fun Color.isNear(other: Color): Boolean =
        listOf(red - other.red, green - other.green, blue - other.blue).all { abs(it) <= 2f / 255f }

    @Test
    fun aMoveSlidesTheEarlierFaceAndLeavesTheOtherInPlace() {
        openSession(cards = 3)
        val place = card().position()
        compose.mainClock.autoAdvance = false

        swipeToStart()
        advance(100)

        assertTrue(left().position().x < place.x)
        assertEquals(place, card().position())
        compose.onNodeWithText(title(2)).assertExists()
        // The face left is out of reach.
        compose.onNodeWithText(title(1)).assertDoesNotExist()
        advance(2_000)
        left().assertDoesNotExist()

        swipeToEnd()
        advance(100)

        assertEquals(place, left().position())
        assertTrue(card().position().x < place.x)
        advance(2_000)
        left().assertDoesNotExist()
        assertEquals(place, card().position())
    }

    @Test
    fun theLastFaceSlidesOffTheEndScreenAndBackOverIt() {
        openSession(cards = 2)
        button(R.string.next).performClick()
        awaitCard(2)
        compose.waitForIdle()
        val place = card().position()
        val size = card().size()
        compose.mainClock.autoAdvance = false

        swipeToStart()
        advance(100)

        compose.onNodeWithText(string(R.string.prayed_through_all_cards)).assertExists()
        assertTrue(left().position().x < place.x)
        assertEquals(size, left().size())
        advance(2_000)
        left().assertDoesNotExist()

        swipeToEnd()
        advance(100)

        assertTrue(card().position().x < place.x)
        assertEquals(size, card().size())
        // The end screen is the face left now.
        button(R.string.done).assertDoesNotExist()
        advance(2_000)
        left().assertDoesNotExist()
        assertEquals(place, card().position())
    }

    @Test
    fun aMoveMadeWhileAFaceSlidesTakesEffectAtOnce() {
        openSession(cards = 3)
        compose.mainClock.autoAdvance = false
        swipeToStart()
        advance(100)

        button(R.string.next).performClick()
        advance(100)

        assertEquals(2, state().faceIndex)
        compose.onNodeWithText(title(3)).assertExists()
        compose.onNodeWithText(title(2)).assertDoesNotExist()
    }

    @Test
    fun withAnimationsRemovedAMoveCrossFadesUntilTheSettingChanges() {
        motion.scaleFactor = 0f
        openSession(cards = 3)
        val place = card().position()
        compose.mainClock.autoAdvance = false

        swipeToStart()
        advance(150)

        assertEquals(place, left().position())
        assertEquals(place, card().position())
        advance(400)
        left().assertDoesNotExist()

        compose.runOnUiThread { motion.scaleFactor = 1f }
        advance(100)
        swipeToStart()
        advance(100)

        assertTrue(left().position().x < place.x)
    }
}
