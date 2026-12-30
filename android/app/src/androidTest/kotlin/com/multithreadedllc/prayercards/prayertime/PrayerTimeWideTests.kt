package com.multithreadedllc.prayercards.prayertime

import android.app.UiAutomation
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.FoldHelper
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Posture
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SeededAppRule
import com.multithreadedllc.prayercards.TestPracticingPrayerApplication
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.shell
import java.time.LocalDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** The Material large width, from which the buttons are at their widest. */
private const val LARGE_WIDTH_DP = 1200

/** The room under the card inside its place: 12 dp, and 6 dp for each of the three sheets. */
private const val UNDER_CARD_DP = 30

/**
 * Prayer Time on a tablet and on a foldable, in the app's own activity over a database of one test's own.
 * A test is skipped on a device that lacks the screen or the fold it needs.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeWideTests {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @get:Rule
    val testName = TestName()

    /** Whether the tablet turned on its own before a test turned it, and null until one does. */
    private var autoRotated: Boolean? = null

    private val compose get() = app.compose

    private val services
        get() = checkNotNull(
            (instrumentation.targetContext.applicationContext as TestPracticingPrayerApplication).replacement,
        )

    private val database: PrayerDatabase get() = checkNotNull(services.database)

    private val session get() = checkNotNull(services.prayerSession.value).state.value

    @After
    fun releaseRotation() {
        val wasAuto = autoRotated ?: return
        instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0)
        if (wasAuto) instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
    }

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun awaitPrayerTime() {
        await(hasContentDescription(string(R.string.close_prayer_time)))
        compose.waitForIdle()
    }

    private fun startPrayerTime() {
        button(R.string.prayer_time).performClick()
        await(hasText(string(R.string.all_prayers)) and hasClickAction())
        button(R.string.all_prayers).performScrollTo().performClick()
        awaitPrayerTime()
    }

    /** A card of this test's own with [count] prayers, each with [details]. */
    private fun addCard(title: String, count: Int = 1, details: String? = null) {
        val now = LocalDateTime.now()
        val card = CardMutations(database, AppPreferences(MemoryStore())).create(CardDraft(title), now).id
        val store = PrayerStore(database)
        repeat(count) { store.create(PrayerDraft(card, "Pray $it $title", details), now) }
    }

    /** Turns a tablet until its window has the Material large width, or has less. */
    private fun turnTablet(isLarge: Boolean) {
        val configuration = compose.activity.resources.configuration
        assumeTrue(maxOf(configuration.screenWidthDp, configuration.screenHeightDp) >= LARGE_WIDTH_DP)
        val isThere = { (compose.activity.resources.configuration.screenWidthDp >= LARGE_WIDTH_DP) == isLarge }
        autoRotated = shell("settings get system accelerometer_rotation").trim() == "1"
        instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0)
        instrumentation.uiAutomation.waitForIdle(500, TIMEOUT_MILLIS)
        if (!isThere()) instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_90)
        compose.waitUntil(TIMEOUT_MILLIS) { isThere() }
        app.awaitHome()
    }

    private fun bounds(matcher: SemanticsMatcher): Rect = compose.onNode(matcher).fetchSemanticsNode().boundsInRoot

    private fun assertDp(expected: Int, pixels: Float) {
        val density = compose.activity.resources.displayMetrics.density
        assertEquals(expected.toFloat(), pixels / density, 1f)
    }

    /** The card's margins and height, against its place between the top row and the buttons. */
    private fun assertCardMargins(margin: Int) {
        val place = bounds(hasTestTag("prayer-time-faces"))
        val card = bounds(hasTestTag("prayer-time-card"))
        assertDp(margin, card.left - place.left)
        assertDp(margin, place.right - card.right)
        assertDp(4, card.top - place.top)
        assertDp(UNDER_CARD_DP, place.bottom - card.bottom)
    }

    private fun buttonRow(): Pair<Rect, Rect> {
        val previous = bounds(hasText(string(R.string.previous)) and hasClickAction())
        val next = bounds(hasText(string(R.string.next)) and hasClickAction())
        return previous to next
    }

    private fun assertButtonsWide(width: Int) {
        val place = bounds(hasTestTag("prayer-time-faces"))
        val (previous, next) = buttonRow()
        assertDp(width, next.right - previous.left)
        assertDp(0, (previous.left - place.left) - (place.right - next.right))
    }

    @Test
    fun aTabletHeldWideHas24DpCardMarginsAndButtons928DpWide() {
        app.awaitHome()
        turnTablet(isLarge = true)

        startPrayerTime()

        assertCardMargins(24)
        assertButtonsWide(928)
    }

    @Test
    fun aTabletHeldUprightHas24DpCardMarginsAndButtons688DpWide() {
        app.awaitHome()
        turnTablet(isLarge = false)

        startPrayerTime()

        assertCardMargins(24)
        assertButtonsWide(688)
    }

    @Test
    fun aFlatFoldableHas24DpCardMarginsAndAClosedOne16Dp() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        startPrayerTime()
        assertCardMargins(24)
        assertButtonsWide(688)

        foldable.hold(Posture.Closed)
        compose.waitUntil(TIMEOUT_MILLIS) { compose.activity.resources.configuration.screenWidthDp < 600 }
        awaitPrayerTime()

        assertCardMargins(16)
        val place = bounds(hasTestTag("prayer-time-faces"))
        val (previous, next) = buttonRow()
        assertDp(16, previous.left - place.left)
        assertDp(16, place.right - next.right)
    }

    private fun awaitFaces(isExpected: (Int) -> Boolean): Int {
        compose.waitUntil(TIMEOUT_MILLIS) { isExpected(session.faces.size) }
        awaitPrayerTime()
        val face = checkNotNull(session.face)
        if (face.count > 1) await(hasText(string(R.string.position_of_total, face.number, face.count)))
        return session.faces.size
    }

    @Test
    fun aLongCardThroughClosedFlatAndClosedAgainKeepsItsPlaceAndRecordsNothing() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        // Named to run first, and with details that take more lines on a narrow card.
        addCard("A long ${testName.methodName}", count = 30, details = "Pray for patience and rest. ".repeat(6))
        startPrayerTime()
        val flat = awaitFaces { it > 2 }

        foldable.hold(Posture.Closed)
        val closed = awaitFaces { it != flat }
        foldable.hold(Posture.Flat)
        awaitFaces { it == flat }
        foldable.hold(Posture.Closed)
        awaitFaces { it == closed }

        assertEquals(0, session.faceIndex)
        assertEquals(emptySet<Long>(), session.recordedIds)

        button(R.string.next).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { session.faceIndex == 1 }
        val movedTo = checkNotNull(session.movedToId)
        val recorded = session.recordedIds
        assertTrue("Next recorded nothing", recorded.isNotEmpty())

        foldable.hold(Posture.Flat)
        awaitFaces { it == flat }
        assertTrue(movedTo in checkNotNull(session.face))
        foldable.hold(Posture.Closed)
        awaitFaces { it == closed }

        assertEquals(1, session.faceIndex)
        assertEquals(movedTo, session.movedToId)
        assertEquals(recorded, session.recordedIds)
    }

    @Test
    fun theEndScreenStaysThroughAnUnfoldAndPreviousShowsTheLastFace() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        val last = "Z last ${testName.methodName}"
        addCard(last)
        startPrayerTime()
        foldable.hold(Posture.Closed)
        awaitPrayerTime()
        button(R.string.next).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { session.faceIndex == 1 }
        await(hasText("Pray 0 $last"))
        button(R.string.next).performClick()
        await(hasText(string(R.string.prayed_through_all_cards)))
        val recorded = session.recordedIds

        foldable.hold(Posture.Flat)
        awaitPrayerTime()

        compose.onNodeWithText(string(R.string.prayed_through_all_cards)).assertIsDisplayed()
        compose.onNodeWithTag("prayer-time-card").assertDoesNotExist()

        compose.onNodeWithTag("prayer-time-faces").performTouchInput { swipeRight() }

        await(hasText("Pray 0 $last"))
        compose.onNodeWithText("Pray 0 $last").assertIsDisplayed()
        assertEquals(session.faces.lastIndex, session.faceIndex)
        assertEquals(recorded, session.recordedIds)
    }

    @Test
    fun autoAdvanceAndAMarkedPrayerAreKeptThroughAFold() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        startPrayerTime()
        val checkbox = hasContentDescription(string(R.string.i_prayed_for, app.prayer))
        val answered = hasText(string(R.string.answered)) and hasAnyAncestor(hasTestTag("prayer-time-card"))
        compose.onNode(checkbox).performClick()
        compose.onNodeWithContentDescription(string(R.string.more_options_for, app.prayer)).performClick()
        await(hasText(string(R.string.mark_answered)) and hasClickAction())
        button(R.string.mark_answered).performClick()
        await(answered)
        chooseInAutoAdvanceMenu(R.string.auto_advance)
        chooseInAutoAdvanceMenu(R.string.one_minute)
        button(R.string.pause).performClick()
        await(hasText(string(R.string.resume)) and hasClickAction())
        val before = session

        listOf(Posture.Closed, Posture.Flat).forEach { posture ->
            foldable.hold(posture)
            awaitPrayerTime()

            compose.onNode(checkbox).assertIsOn()
            compose.onNode(answered).assertIsDisplayed()
            button(R.string.resume).assertIsDisplayed()
            assertEquals(before.checkedIds, session.checkedIds)
            assertEquals(before.answeredIds, session.answeredIds)
            assertTrue("Auto advance is off", session.isAuto)
            assertTrue("Auto advance is not paused", session.isPaused)
            assertEquals(60, session.interval)
            assertEquals(before.secondsRemaining, session.secondsRemaining)
        }
    }

    private fun chooseInAutoAdvanceMenu(row: Int) {
        compose.onNodeWithContentDescription(string(R.string.auto_advance_description)).performClick()
        await(hasText(string(R.string.thirty_seconds)))
        button(row).performClick()
        compose.waitUntilDoesNotExist(hasText(string(R.string.thirty_seconds)), TIMEOUT_MILLIS)
    }
}
