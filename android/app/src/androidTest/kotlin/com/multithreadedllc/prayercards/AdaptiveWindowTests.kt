package com.multithreadedllc.prayercards

import android.app.UiAutomation
import android.content.Intent
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
import android.content.res.Configuration.ORIENTATION_LANDSCAPE
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.window.layout.WindowMetricsCalculator
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayertime.displaySmallestWidthDp
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

private const val TIMEOUT_MILLIS = 10_000L
private const val AUTO_ROTATE = "accelerometer_rotation"
private const val LOCKED_ROTATION = "user_rotation"
private const val COLLECTION = "Shelf"
private const val BOXED_CARD = "Boxed Card"
private const val BOXED_PRAYER = "Boxed Prayer"
private const val TAG = "Hope"

/** A test on a display 320 dp wide. */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
private annotation class At320Dp

/** Sets an [At320Dp] test's display before its activity launches, and puts size and rotation back. */
private class DisplayRule : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            val autoRotate = setting(AUTO_ROTATE)
            val lockedRotation = setting(LOCKED_ROTATION)
            val narrow = description.getAnnotation(At320Dp::class.java) != null
            try {
                if (narrow) {
                    instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0)
                    // The override where there is one, which `wm density` prints last.
                    val density = shell("wm density").trim().substringAfterLast(": ").toInt()
                    shell("wm size ${320 * density / 160}x${640 * density / 160}")
                }
                base.evaluate()
            } finally {
                if (narrow) shell("wm size reset")
                restore(LOCKED_ROTATION, lockedRotation)
                restore(AUTO_ROTATE, autoRotate)
            }
        }
    }

    private fun setting(name: String) = shell("settings get system $name").trim()

    private fun restore(name: String, value: String) {
        shell(if (value == "null") "settings delete system $name" else "settings put system $name $value")
    }
}

/**
 * The app's own activity on real windows: the orientation it asks for, that it fills a large display, what a
 * fold leaves open, and that every screen stays in reach in a narrow window. A test of a display that the
 * device does not have is skipped.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AdaptiveWindowTests {
    private val testName = TestName()
    private val foldable = FoldHelper()
    private val app = SeededAppRule()
    private val compose = app.compose

    @get:Rule
    val rules: RuleChain =
        RuleChain.outerRule(testName).around(DisplayRule()).around(foldable).around(app)

    private val services
        get() = (instrumentation.targetContext.applicationContext as PracticingPrayerApplication).services

    private val card get() = "Card ${testName.methodName}"

    @Test
    fun aLargeDisplayAsksForNoOrientationFullScreen() {
        assumeLargeDisplay()

        assertNothingIsAskedOfALargeDisplay()
    }

    @Test
    fun aLargeDisplayAsksForNoOrientationInANarrowWindow() {
        assumeLargeDisplay()
        turnToLandscape()

        inSplitScreen {
            // A large tablet's half is not narrow. An unfolded foldable's is.
            assumeTrue(compose.activity.resources.configuration.screenWidthDp < 600)
            assertNothingIsAskedOfALargeDisplay()
        }
    }

    @Test
    fun theAppFillsALargeDisplayInEveryRotation() {
        assumeLargeDisplay()
        val displays = instrumentation.targetContext.getSystemService(DisplayManager::class.java)

        listOf(
            UiAutomation.ROTATION_FREEZE_0,
            UiAutomation.ROTATION_FREEZE_90,
            UiAutomation.ROTATION_FREEZE_180,
            UiAutomation.ROTATION_FREEZE_270,
        ).forEach { rotation ->
            instrumentation.uiAutomation.setRotation(rotation)
            compose.waitUntil(TIMEOUT_MILLIS) { displays.getDisplay(Display.DEFAULT_DISPLAY).rotation == rotation }
            awaitSettledActivity()
            compose.waitForIdle()
            app.awaitHome()

            assertEquals(displayBounds(), windowBounds())
            awaitFilledWindow()
        }
    }

    @Test
    fun unfoldingAndFoldingKeepTheOpenPage() {
        foldable.hold(Posture.Closed)
        openCardPage()
        awaitRequested(SCREEN_ORIENTATION_PORTRAIT)

        foldable.hold(Posture.Flat)

        awaitCardPage()
        reach(hasText(app.prayer))
        awaitRequested(SCREEN_ORIENTATION_UNSPECIFIED)

        foldable.hold(Posture.Closed)

        awaitCardPage()
        reach(hasText(app.prayer))
        awaitRequested(SCREEN_ORIENTATION_PORTRAIT)
    }

    @Test
    fun foldingDuringPrayerTimeWithLandscapeModeOffTurnsItPortrait() {
        services.preferences.prayerTimeLandscape = false
        foldable.hold(Posture.Flat)
        openCardPage()
        pray()
        awaitRequested(SCREEN_ORIENTATION_UNSPECIFIED)
        val session = session()

        foldable.hold(Posture.Closed)

        awaitPrayerTime()
        awaitRequested(SCREEN_ORIENTATION_PORTRAIT)
        assertSame(session, session())
        assertEquals(false, session.holdsLandscape)
    }

    @Test
    fun aLandscapePrayerTimeKeepsItsPlaceWhenUnfoldedAndIsHeldAgainWhenFolded() {
        foldable.hold(Posture.Closed)
        openCardPage()
        pray()
        awaitLandscapeHold()
        val session = session()
        val prayerId = checkNotNull(session.state.value.face).items.first().record.id
        compose.runOnUiThread { session.setChecked(prayerId, true) }
        val faceIndex = session.state.value.faceIndex

        foldable.hold(Posture.Flat)

        awaitPrayerTime()
        awaitRequested(SCREEN_ORIENTATION_UNSPECIFIED)
        // On, so that only the display's size keeps the reading from releasing the hold.
        shell("settings put system $AUTO_ROTATE 1")
        read(90)
        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, requested())
        assertSame(session, session())
        assertEquals(true, session.holdsLandscape)
        assertEquals(faceIndex, session.state.value.faceIndex)
        assertEquals(setOf(prayerId), session.state.value.checkedIds)

        foldable.hold(Posture.Closed)

        awaitPrayerTime()
        awaitRequested(SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        assertSame(session, session())
    }

    @Test
    fun aReleasedHoldStaysReleasedThroughAnUnfoldAndAFold() {
        foldable.hold(Posture.Closed)
        openCardPage()
        pray()
        awaitLandscapeHold()
        val session = session()
        // A fold state leaves auto-rotate off, with which a reading releases nothing.
        shell("settings put system $AUTO_ROTATE 1")
        read(90)
        awaitRequested(SCREEN_ORIENTATION_UNSPECIFIED)

        foldable.hold(Posture.Flat)
        awaitPrayerTime()
        foldable.hold(Posture.Closed)

        awaitPrayerTime()
        awaitRequested(SCREEN_ORIENTATION_UNSPECIFIED)
        assertSame(session, session())
        assertEquals(false, session.holdsLandscape)
    }

    @Test
    fun aPrayerTimeStartedUnfoldedIsNotHeldByAFold() {
        foldable.hold(Posture.Flat)
        openCardPage()
        pray()
        val session = session()
        assertEquals(false, session.holdsLandscape)

        foldable.hold(Posture.Closed)

        awaitPrayerTime()
        awaitRequested(SCREEN_ORIENTATION_UNSPECIFIED)
        assertSame(session, session())
        assertEquals(false, session.holdsLandscape)
    }

    @At320Dp
    @Test
    fun everyScreenWorksAt320DpWide() {
        app.awaitHome()
        assertEquals(320, compose.activity.resources.configuration.screenWidthDp)
        awaitFilledWindow()
        // Off, so that Prayer Time is walked at this width too and not turned to landscape.
        services.preferences.prayerTimeLandscape = false
        seedCollectionAndTag()

        walkEveryScreen(isPhone = true, duringPrayerTime = SCREEN_ORIENTATION_PORTRAIT)
    }

    @Test
    fun everyScreenWorksInASplitScreenHalf() {
        app.awaitHome()
        val isPhone = displaySmallestWidthDp(compose.activity) < 600
        seedCollectionAndTag()

        inSplitScreen {
            awaitFilledWindow()
            walkEveryScreen(
                isPhone,
                duringPrayerTime =
                    if (isPhone) SCREEN_ORIENTATION_SENSOR_LANDSCAPE else SCREEN_ORIENTATION_UNSPECIFIED,
            )
        }
    }

    private fun string(id: Int) = app.string(id)

    private fun button(label: Int) = row(string(label))

    private fun row(text: String) = hasText(text) and hasClickAction()

    private fun icon(description: Int) = hasContentDescription(string(description)) and hasClickAction()

    private fun switchRow(label: Int) = hasText(string(label)) and isToggleable()

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    /** Fails unless the node can be scrolled to and then shows whole, with no side cut off. */
    private fun reach(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        compose.waitForIdle()
        compose.waitUntil(TIMEOUT_MILLIS) {
            exists(matcher) || run {
                // A lazy list holds no node for a row that it has not scrolled to.
                val lists = compose.onAllNodes(hasScrollToNodeAction())
                repeat(lists.fetchSemanticsNodes().size) { runCatching { lists[it].performScrollToNode(matcher) } }
                exists(matcher)
            }
        }
        val interaction = compose.onNode(matcher)
        // Not every node has a parent that scrolls.
        runCatching { interaction.performScrollTo() }
        // A lazy list also holds a node for a row that it fetched ahead and has not placed, which
        // performScrollTo cannot scroll to.
        if (!interaction.isDisplayed()) {
            val lists = compose.onAllNodes(hasScrollToNodeAction())
            repeat(lists.fetchSemanticsNodes().size) { lists[it].performTouchInput { swipeUp() } }
            runCatching { interaction.performScrollTo() }
        }
        interaction.assertIsDisplayed()
        val node = interaction.fetchSemanticsNode()
        val name = "${node.config}"
        assertEquals(name, node.size.width.toFloat(), node.boundsInRoot.width, 1f)
        assertEquals(name, node.size.height.toFloat(), node.boundsInRoot.height, 1f)
        return interaction
    }

    private fun tap(matcher: SemanticsMatcher) {
        reach(matcher).performClick()
    }

    private fun up() = tap(icon(R.string.navigate_up))

    private fun openTab(label: Int) = tap(app.destination(label))

    private fun requested() = compose.activity.prayerTimeOrientation.requestedOrientation

    private fun awaitRequested(orientation: Int) {
        compose.waitUntil(TIMEOUT_MILLIS) { requested() == orientation }
    }

    private fun session() = checkNotNull(services.prayerSession.value)

    private fun read(degrees: Int) {
        compose.activityRule.scenario.onActivity { it.prayerTimeOrientation.onReading(degrees) }
    }

    private fun awaitCardPage() = compose.waitUntilAtLeastOneExists(button(R.string.pray), TIMEOUT_MILLIS)

    private fun awaitPrayerTime() = compose.waitUntilAtLeastOneExists(
        hasContentDescription(string(R.string.close_prayer_time)),
        TIMEOUT_MILLIS,
    )

    private fun awaitLandscapeHold() {
        awaitRequested(SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.activity.resources.configuration.orientation == ORIENTATION_LANDSCAPE
        }
        awaitPrayerTime()
    }

    private fun openCardPage() {
        app.awaitHome()
        openTab(R.string.cards)
        tap(button(R.string.loose_cards))
        tap(cardOnPage(card))
        awaitCardPage()
    }

    private fun pray() {
        tap(button(R.string.pray))
        awaitPrayerTime()
    }

    private fun assumeLargeDisplay() {
        assumeTrue(displaySmallestWidthDp(compose.activity) >= 600)
    }

    private fun displayBounds(): Rect =
        WindowMetricsCalculator.getOrCreate().computeMaximumWindowMetrics(compose.activity).bounds

    private fun windowBounds(): Rect =
        WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(compose.activity).bounds

    private fun awaitFilledWindow() {
        compose.waitUntil(TIMEOUT_MILLIS) {
            val window = windowBounds()
            val decor = compose.activity.window.decorView
            decor.width == window.width() && decor.height == window.height()
        }
    }

    // So that a split puts the two windows side by side.
    private fun turnToLandscape() {
        listOf(UiAutomation.ROTATION_FREEZE_0, UiAutomation.ROTATION_FREEZE_90).forEach { rotation ->
            turnTo(rotation)
            compose.waitForIdle()
            if (displayBounds().run { width() > height() }) return
        }
        throw AssertionError("The display did not turn to landscape: ${displayBounds()}")
    }

    /** Runs [block] with a blank window beside the app's, in split screen. */
    private fun inSplitScreen(block: () -> Unit) {
        compose.activityRule.scenario.onActivity {
            it.startActivity(
                Intent(it, ComponentActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_MULTIPLE_TASK,
                ),
            )
        }
        try {
            compose.waitUntil(TIMEOUT_MILLIS) {
                runCatching { compose.activity.isInMultiWindowMode }.getOrDefault(false)
            }
            compose.waitForIdle()
            block()
        } finally {
            instrumentation.runOnMainSync {
                val monitor = ActivityLifecycleMonitorRegistry.getInstance()
                Stage.values()
                    .flatMap(monitor::getActivitiesInStage)
                    // The app's own activity is a subclass, so only the blank one matches.
                    .filter { it.javaClass == ComponentActivity::class.java }
                    .forEach { it.finishAndRemoveTask() }
            }
        }
    }

    /** Starts and ends on a tab's first page. Prayer Time runs with Landscape Mode as the test left it. */
    private fun assertNothingIsAskedOfALargeDisplay() {
        val allowsLandscape = services.preferences.prayerTimeLandscape
        awaitRequested(SCREEN_ORIENTATION_UNSPECIFIED)
        openTab(R.string.settings)
        tap(button(R.string.app_settings))
        reach(switchRow(R.string.allow_notifications))
        compose.onNodeWithText(string(R.string.prayer_time)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.landscape_mode)).assertDoesNotExist()

        openCardPage()
        pray()
        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, requested())
        assertEquals(false, session().holdsLandscape)
        tap(icon(R.string.close_prayer_time))
        // Back to Collections from the tab, because two panes have fewer ways up than one.
        openTab(R.string.cards)

        assertEquals(allowsLandscape, services.preferences.prayerTimeLandscape)
    }

    private fun seedCollectionAndTag() {
        val database = checkNotNull(services.database)
        val now = LocalDateTime.now()
        val collection = CollectionStore(database).create(COLLECTION, now).id
        val boxed = CardMutations(database, services.preferences)
            .create(CardDraft(BOXED_CARD, boxId = collection), now)
            .id
        val tag = TagStore(database).createTag(TAG, "#2E5A9A", now).id
        PrayerStore(database).create(PrayerDraft(boxed, BOXED_PRAYER, tagIds = listOf(tag)), now)
    }

    private fun walkEveryScreen(isPhone: Boolean, duringPrayerTime: Int) {
        val atRest = if (isPhone) SCREEN_ORIENTATION_PORTRAIT else SCREEN_ORIENTATION_UNSPECIFIED
        awaitRequested(atRest)
        walkHome()
        walkCards(duringPrayerTime)
        awaitRequested(atRest)
        walkPrayers()
        walkTags()
        walkSettings(isPhone)
    }

    private fun walkHome() {
        listOf(R.string.home, R.string.cards, R.string.prayers, R.string.tags, R.string.settings)
            .forEach { reach(app.destination(it)) }
        openTab(R.string.home)
        reach(button(R.string.prayer_time))
        val quickAdd = string(R.string.quick_add)
        tap((hasText(quickAdd) or hasContentDescription(quickAdd)) and hasClickAction())
        walkEditor()
    }

    private fun walkEditor() {
        reach(button(R.string.save))
        tap(icon(R.string.close))
    }

    private fun walkCards(duringPrayerTime: Int) {
        openTab(R.string.cards)
        reach(hasSetTextAction())
        reach(icon(R.string.add_a_card_or_a_collection))

        tap(row(COLLECTION))
        reach(icon(R.string.new_card))
        reach(icon(R.string.more_options))
        reach(cardOnPage(BOXED_CARD))
        up()

        tap(button(R.string.loose_cards))
        tap(cardOnPage(card))
        reach(hasText(app.prayer))
        reach(icon(R.string.new_prayer))
        reach(icon(R.string.more_options))
        tap(icon(R.string.edit_card))
        walkEditor()

        pray()
        awaitRequested(duringPrayerTime)
        reach(icon(R.string.close_prayer_time))
        tap(button(R.string.next))
        tap(button(R.string.done))
        awaitCardPage()
        up()
        up()
    }

    private fun walkPrayers() {
        openTab(R.string.prayers)
        reach(hasSetTextAction())
        reach(icon(R.string.new_prayer))
        tap(row(app.prayer))
        reach(button(R.string.mark_answered))
        reach(button(R.string.delete_prayer))
        reach(icon(R.string.edit_prayer))
        up()
    }

    private fun walkTags() {
        openTab(R.string.tags)
        tap(row(TAG))
        reach(row(BOXED_PRAYER))
        reach(icon(R.string.edit_tag))
        up()
        tap(icon(R.string.new_tag))
        walkEditor()
    }

    private fun walkSettings(isPhone: Boolean) {
        openTab(R.string.settings)
        tap(button(R.string.app_settings))
        reach(switchRow(R.string.allow_notifications))
        reach(icon(R.string.fewer_days))
        reach(icon(R.string.more_days))
        if (isPhone) {
            reach(switchRow(R.string.landscape_mode))
        } else {
            compose.onNodeWithText(string(R.string.landscape_mode)).assertDoesNotExist()
        }
        up()

        tap(button(R.string.collections))
        reach(hasText(COLLECTION))
        up()

        tap(button(R.string.backup_and_restore))
        reach(button(R.string.back_up_now))
        reach(button(R.string.restore_from_backup_ellipsis))
        up()

        tap(button(R.string.about))
        reach(button(R.string.privacy_policy))
        reach(button(R.string.website))
        up()

        // Last, because the replayed tour leaves Help.
        tap(button(R.string.help))
        tap(button(R.string.take_the_tour_again))
        reach(button(R.string.get_started))
        tap(button(R.string.skip_tour))
    }
}
