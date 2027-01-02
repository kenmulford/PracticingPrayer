package com.multithreadedllc.prayercards.prayertime

import android.content.Context
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
import android.content.res.Configuration.ORIENTATION_LANDSCAPE
import android.content.res.Configuration.ORIENTATION_PORTRAIT
import android.view.Surface
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.PracticingPrayerApplication
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cardOnPage
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.shell
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val LANDSCAPE_MODE = "PrayerTimeLandscape"
private const val AUTO_ROTATE = "accelerometer_rotation"
private const val LOCKED_ROTATION = "user_rotation"

/**
 * Opens the menu of [button], checks that [row] of it, which is as wide as the menu, ends on screen where
 * the button does, closes the menu with nothing chosen and gives where that was. The screen is the measure
 * because a menu is a window of its own.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeTestRule.assertMenuEndsAtItsButton(button: SemanticsMatcher, row: SemanticsMatcher): Float {
    onNode(button).performClick()
    waitUntilAtLeastOneExists(row, TIMEOUT_MILLIS)
    // A window that just opened takes keys, and is where it will stay, only once it has settled.
    instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
    waitForIdle()
    // A menu aligns to the 48 dp of its button that takes a touch, which is wider than what is drawn.
    val end = onNode(button).fetchSemanticsNode()
        .let { it.positionOnScreen.x - it.positionInRoot.x + it.touchBoundsInRoot.right }
    assertEquals(end, onNode(row).fetchSemanticsNode().let { it.positionOnScreen.x + it.size.width }, 1f)
    pressSystemBack()
    waitUntilDoesNotExist(row, TIMEOUT_MILLIS)
    return end
}

/**
 * The orientation the app's own activity asks for around a Prayer Time, on a phone, and so skipped on a large
 * display. No emulator is turned by hand, so a test gives the sensor's reading itself and turns the window
 * with the system's rotation lock.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeOrientationTests {
    private val application =
        instrumentation.targetContext.applicationContext as PracticingPrayerApplication
    private val services = application.services
    private val settings =
        application.getSharedPreferences("${application.packageName}_preferences", Context.MODE_PRIVATE)
    private val compose = createAndroidComposeRule<MainActivity>()
    private val testName = TestName()

    // Around the activity, so that it launches upright and the settings go back after it has closed.
    private val phone = object : ExternalResource() {
        private var landscapeMode: Boolean? = null
        private var autoRotate = ""
        private var lockedRotation = ""

        override fun before() {
            assumeTrue(instrumentation.targetContext.resources.configuration.smallestScreenWidthDp < 600)
            landscapeMode = if (LANDSCAPE_MODE in settings) settings.getBoolean(LANDSCAPE_MODE, true) else null
            autoRotate = shell("settings get system $AUTO_ROTATE").trim()
            lockedRotation = shell("settings get system $LOCKED_ROTATION").trim()
            setLandscapeMode(true)
            shell("settings put system $LOCKED_ROTATION ${Surface.ROTATION_0}")
            shell("settings put system $AUTO_ROTATE 1")
        }

        override fun after() {
            instrumentation.runOnMainSync { services.closePrayerTime() }
            settings.edit()
                .apply { landscapeMode?.let { putBoolean(LANDSCAPE_MODE, it) } ?: remove(LANDSCAPE_MODE) }
                .commit()
            restore(AUTO_ROTATE, autoRotate)
            restore(LOCKED_ROTATION, lockedRotation)
        }

        private fun restore(name: String, value: String) {
            shell(if (value == "null") "settings delete system $name" else "settings put system $name $value")
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(testName).around(phone).around(compose)

    private val cardTitle get() = "Card ${testName.methodName}"

    private fun setLandscapeMode(on: Boolean) {
        settings.edit().putBoolean(LANDSCAPE_MODE, on).commit()
    }

    private fun string(id: Int) = application.getString(id)

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun session() = checkNotNull(services.prayerSession.value)

    private fun requested() = compose.activity.requestedOrientation

    private fun window() = compose.activity.resources.configuration.orientation

    private fun awaitRequested(orientation: Int) =
        compose.waitUntil(TIMEOUT_MILLIS) { requested() == orientation }

    private fun awaitWindow(orientation: Int) = compose.waitUntil(TIMEOUT_MILLIS) { window() == orientation }

    private fun awaitPrayerTime() = compose.waitUntilAtLeastOneExists(
        hasContentDescription(string(R.string.close_prayer_time)),
        TIMEOUT_MILLIS,
    )

    private fun awaitCardPage() =
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.pray)) and hasClickAction(), TIMEOUT_MILLIS)

    /** Seeds a card of this test's own and goes from Home to its page. */
    private fun openCardFromHome() {
        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        compose.onNode(destination(R.string.home)).assertIsSelected()
        val database = checkNotNull(services.database)
        val cardId = CardMutations(database, services.preferences)
            .create(CardDraft(cardTitle), LocalDateTime.now())
            .id
        PrayerStore(database).create(PrayerDraft(cardId, "Pray ${testName.methodName}"), LocalDateTime.now())
        compose.onNode(destination(R.string.cards)).performClick()
        val looseCards = hasText(string(R.string.loose_cards)) and hasClickAction()
        compose.waitUntilAtLeastOneExists(looseCards, TIMEOUT_MILLIS)
        compose.onNode(looseCards).performClick()
        // Other tests' cards share the app's database, and the list is read off the main thread.
        compose.waitUntil(TIMEOUT_MILLIS) {
            runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(cardOnPage(cardTitle)) }.isSuccess
        }
        compose.onNode(cardOnPage(cardTitle)).performClick()
        awaitCardPage()
    }

    private fun pray() {
        button(R.string.pray).performClick()
        awaitPrayerTime()
    }

    private fun prayInLandscape() {
        pray()
        awaitWindow(ORIENTATION_LANDSCAPE)
        awaitPrayerTime()
    }

    // On the scenario's activity of that moment, because a turn rebuilds it.
    private fun read(degrees: Int) {
        compose.activityRule.scenario.onActivity { it.prayerTimeOrientation.onReading(degrees) }
    }

    /** Turns the window as a turn of the phone would, which the system's rotation lock does here. */
    private fun turn(rotation: Int) {
        shell("settings put system $LOCKED_ROTATION $rotation")
        shell("settings put system $AUTO_ROTATE 0")
        // A turn that a release began can still be under way.
        instrumentation.uiAutomation.waitForIdle(500, TIMEOUT_MILLIS)
        awaitWindow(if (rotation == Surface.ROTATION_0) ORIENTATION_PORTRAIT else ORIENTATION_LANDSCAPE)
        awaitPrayerTime()
    }

    private fun leaveTheAppAndComeBack() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitPrayerTime()
    }

    // A window that just opened takes keys only once it has the focus.
    private fun back() {
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
    }

    private fun assertSameCardWithNothingRecorded(session: PrayerSession) {
        assertSame(session, session())
        assertEquals(0, session.state.value.faceIndex)
        assertEquals(emptySet<Long>(), session.state.value.recordedIds)
        compose.onNodeWithTag("prayer-time-card").assertIsDisplayed()
    }

    @Test
    fun prayerTimeOpensInLandscapeOnTheSameCard() {
        openCardFromHome()
        assertEquals(SCREEN_ORIENTATION_PORTRAIT, requested())

        prayInLandscape()

        assertEquals(SCREEN_ORIENTATION_SENSOR_LANDSCAPE, requested())
        assertEquals(true, session().holdsLandscape)
        assertSameCardWithNothingRecorded(session())
    }

    @Test
    fun aLandscapeReadingReleasesItForTheTurnsThatFollow() {
        openCardFromHome()
        prayInLandscape()
        val session = session()
        // Upright and flat.
        read(0)
        read(-1)
        assertEquals(SCREEN_ORIENTATION_SENSOR_LANDSCAPE, requested())

        read(90)

        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, requested())
        assertEquals(false, session.holdsLandscape)
        turn(Surface.ROTATION_0)
        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, requested())
        assertEquals(false, session.holdsLandscape)
        assertSameCardWithNothingRecorded(session)
        turn(Surface.ROTATION_90)
        assertSameCardWithNothingRecorded(session)
    }

    @Test
    fun bothMenusOpenAtTheirButtonsWithThePhoneTurnedEitherWayAndUpright() {
        openCardFromHome()
        prayInLandscape()
        read(90)

        // A cutout or a bar at a side of the window is at its left after one turn and its right after the other.
        listOf(Surface.ROTATION_90, Surface.ROTATION_270, Surface.ROTATION_0).forEach { rotation ->
            turn(rotation)
            compose.assertMenuEndsAtItsButton(
                hasContentDescription(string(R.string.auto_advance_description)),
                hasText(string(R.string.thirty_seconds)) and hasClickAction(),
            )
            compose.assertMenuEndsAtItsButton(
                hasContentDescription(application.getString(R.string.more_options_for, "Pray ${testName.methodName}")),
                hasText(string(R.string.mark_answered)) and hasClickAction(),
            )
        }
    }

    @Test
    fun withAutoRotateOffAReadingReleasesNothing() {
        openCardFromHome()
        shell("settings put system $AUTO_ROTATE 0")
        prayInLandscape()

        read(90)

        assertEquals(SCREEN_ORIENTATION_SENSOR_LANDSCAPE, requested())
        assertEquals(true, session().holdsLandscape)
    }

    @Test
    fun withLandscapeModeOffPrayerTimeStaysInPortrait() {
        setLandscapeMode(false)
        openCardFromHome()

        pray()
        read(90)
        compose.waitForIdle()

        assertEquals(SCREEN_ORIENTATION_PORTRAIT, requested())
        assertEquals(ORIENTATION_PORTRAIT, window())
        assertEquals(false, session().holdsLandscape)
    }

    @Test
    fun closeSystemBackAndDoneReturnThePhoneToPortrait() {
        openCardFromHome()
        val close = {
            compose.onNodeWithContentDescription(string(R.string.close_prayer_time)).performClick()
            Unit
        }
        val done = {
            button(R.string.next).performClick()
            compose.waitUntilAtLeastOneExists(hasText(string(R.string.done)) and hasClickAction(), TIMEOUT_MILLIS)
            // The end screen keeps the session's orientation.
            assertEquals(SCREEN_ORIENTATION_SENSOR_LANDSCAPE, requested())
            button(R.string.done).performClick()
            Unit
        }

        listOf(close, ::back, done).forEach { leave ->
            prayInLandscape()

            leave()

            awaitRequested(SCREEN_ORIENTATION_PORTRAIT)
            awaitWindow(ORIENTATION_PORTRAIT)
            awaitCardPage()
        }
    }

    @Test
    fun aSessionLeftInLandscapeComesBackInIt() {
        openCardFromHome()
        prayInLandscape()
        val session = session()
        read(90)
        turn(Surface.ROTATION_90)

        leaveTheAppAndComeBack()

        awaitRequested(SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        assertEquals(true, session.holdsLandscape)
        assertSameCardWithNothingRecorded(session)
    }

    @Test
    fun aSessionLeftInPortraitComesBackInPortrait() {
        openCardFromHome()
        prayInLandscape()
        val session = session()
        read(90)
        turn(Surface.ROTATION_0)

        leaveTheAppAndComeBack()

        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, requested())
        assertEquals(ORIENTATION_PORTRAIT, window())
        assertEquals(false, session.holdsLandscape)
        assertSameCardWithNothingRecorded(session)
    }
}
