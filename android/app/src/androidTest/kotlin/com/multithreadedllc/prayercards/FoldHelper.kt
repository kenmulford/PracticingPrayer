package com.multithreadedllc.prayercards

import android.app.Activity
import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.res.Resources
import android.hardware.display.DisplayManager
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeTrue
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * A way to hold a foldable. [rotations] are tried in turn, because which of them puts the fold upright
 * depends on the natural orientation of the device.
 */
internal enum class Posture(val deviceState: String, val rotations: List<Int>) {
    Closed("CLOSED", listOf(UiAutomation.ROTATION_FREEZE_0)),
    Flat("OPENED", listOf(UiAutomation.ROTATION_FREEZE_0)),
    Upright("HALF_OPENED", listOf(UiAutomation.ROTATION_FREEZE_0, UiAutomation.ROTATION_FREEZE_90)),
    Level("HALF_OPENED", listOf(UiAutomation.ROTATION_FREEZE_90, UiAutomation.ROTATION_FREEZE_0)),
}

/** What the app is told of the fold, and the width of its window. */
internal data class FoldReport(val fold: FoldingFeature?, val widthDp: Int, val smallestWidthDp: Int) {
    fun shows(posture: Posture): Boolean = when (posture) {
        // Its smallest width, because a Prayer Time can hold the cover screen in landscape.
        Posture.Closed -> fold == null && smallestWidthDp < 600
        Posture.Flat -> fold?.state == FoldingFeature.State.FLAT
        Posture.Upright -> isHalfOpened(FoldingFeature.Orientation.VERTICAL)
        Posture.Level -> isHalfOpened(FoldingFeature.Orientation.HORIZONTAL)
    }

    private fun isHalfOpened(orientation: FoldingFeature.Orientation) =
        fold?.state == FoldingFeature.State.HALF_OPENED && fold.orientation == orientation
}

/**
 * Folds a foldable through the shell, and leaves it flat in its natural rotation when the test ends. A test
 * that asks this of a device with no fold states is skipped. The app must have an activity on screen.
 */
internal class FoldHelper : TestRule {
    private var states = emptyMap<String, Int>()
    private var hasHeld = false
    private var autoRotated = false

    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            try {
                base.evaluate()
            } finally {
                if (hasHeld) release()
            }
        }
    }

    /** Whether the device folds. */
    val isFoldable: Boolean get() = Posture.Flat.deviceState in deviceStates()

    /** Returns what the app reports once it shows [posture]. */
    fun hold(posture: Posture): FoldReport {
        states = deviceStates()
        assumeTrue("The device has no fold states", Posture.entries.any { it.deviceState in states })
        val state = states[posture.deviceState]
            ?: throw AssertionError("The device has no ${posture.deviceState} state for the $posture fold state")

        if (!hasHeld) autoRotated = shell("settings get system accelerometer_rotation").trim() == "1"
        hasHeld = true
        change(state)

        var last: FoldReport? = null
        for (rotation in posture.rotations) {
            turnTo(rotation, ::wake)
            val deadline = SystemClock.elapsedRealtime() + WAIT_MILLIS
            while (SystemClock.elapsedRealtime() < deadline) {
                // Again, because the fold state's own rotation can arrive late and undo the one asked for.
                if (displayRotation() != rotation) turnTo(rotation, ::wake)
                last = report() ?: last
                last?.takeIf { it.shows(posture) }?.let { return it }
                SystemClock.sleep(POLL_MILLIS)
            }
        }
        throw AssertionError("The app did not report the $posture fold state. Its last report was $last")
    }

    private fun change(state: Int) {
        shell("cmd device_state state $state")
        awaitUnlocked()
    }

    private fun release() {
        states[Posture.Flat.deviceState]?.let(::change)
        instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_0)
        shell("cmd device_state state reset")
        awaitUnlocked()
        if (autoRotated) instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        // The next test launches into the change that this one started.
        SystemClock.sleep(SETTLED_MILLIS)
    }

    private fun report(): FoldReport? {
        // Fetched on each read, because folding recreates the activity.
        var resumed: Activity? = null
        instrumentation.runOnMainSync {
            resumed = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .firstOrNull()
        }
        // The fold can put the device to sleep after the wake that followed the change.
        val activity = resumed ?: run {
            wake()
            return null
        }
        val layout = runBlocking {
            withTimeoutOrNull(REPORT_MILLIS) {
                WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).first()
            }
        } ?: return null
        return FoldReport(
            layout.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull(),
            activity.resources.configuration.screenWidthDp,
            activity.resources.configuration.smallestScreenWidthDp,
        )
    }

    private companion object {
        const val WAIT_MILLIS = 10_000L
        const val REPORT_MILLIS = 1_000L
        const val POLL_MILLIS = 200L
    }
}

private const val SETTLED_MILLIS = 1_500L
private const val SETTLE_LIMIT_MILLIS = 20_000L

/** A line of `print-states`, as `DeviceState{identifier=1, name='HALF_OPENED', ...`. */
private val DEVICE_STATE = Regex("identifier=(\\d+), name='([^']+)'")

private fun deviceStates(): Map<String, Int> {
    val output = shell("cmd device_state print-states")
    val found = DEVICE_STATE.findAll(output).associate { it.groupValues[2] to it.groupValues[1].toInt() }
    // Output that this cannot read would otherwise skip every test of a foldable.
    check("Supported states" in output && (found.isNotEmpty() || "DeviceState" !in output)) {
        "Cannot read the device states from: $output"
    }
    return found
}

// Folding can put the device to sleep.
private fun wake() {
    shell("input keyevent KEYCODE_WAKEUP")
    shell("wm dismiss-keyguard")
}

// The sleep and the lock screen of a fold can each land after the command that folded has ended, and a test
// that starts behind either one sees no screen, so this returns once the device has stayed awake and unlocked.
private fun awaitUnlocked() {
    val context = instrumentation.targetContext
    val power = context.getSystemService(PowerManager::class.java)
    val keyguard = context.getSystemService(KeyguardManager::class.java)
    val deadline = SystemClock.elapsedRealtime() + SETTLE_LIMIT_MILLIS
    var since = SystemClock.elapsedRealtime()
    var asked = since
    wake()
    while (SystemClock.elapsedRealtime() - since < SETTLED_MILLIS) {
        SystemClock.sleep(100)
        if (power.isInteractive && !keyguard.isKeyguardLocked) continue
        since = SystemClock.elapsedRealtime()
        check(since < deadline) { "The device did not stay awake and unlocked" }
        // Not on each poll, because a dismissal takes a moment to run.
        if (since - asked >= SETTLED_MILLIS) {
            asked = since
            wake()
        }
    }
}

/**
 * A phone's window for a class that tests the screens as one pane shows them, set before its first activity
 * launches: a foldable is closed to its cover screen, and another large display takes a phone's size.
 */
class PhoneWindowRule : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            if (isPhoneScreen()) return base.evaluate()
            // A change of size or density stores the text size in use, so one still on its way would be lost.
            awaitTextSize()
            val closed = deviceStates()[Posture.Closed.deviceState]
            try {
                if (closed != null) {
                    shell("cmd device_state state $closed")
                    awaitUnlocked()
                } else {
                    shell("wm size 1080x2424")
                    shell("wm density 420")
                }
                awaitPhoneWidth()
                base.evaluate()
            } finally {
                awaitTextSize()
                if (closed != null) {
                    shell("cmd device_state state reset")
                    awaitUnlocked()
                } else {
                    shell("wm density reset")
                    shell("wm size reset")
                }
                // The next class launches into the change that this one started.
                SystemClock.sleep(SETTLED_MILLIS)
            }
        }
    }

    // The app hears of the change after the command has ended.
    private fun awaitPhoneWidth() {
        val deadline = SystemClock.elapsedRealtime() + SETTLE_LIMIT_MILLIS
        while (Resources.getSystem().configuration.smallestScreenWidthDp >= 600) {
            check(SystemClock.elapsedRealtime() < deadline) { "The screen did not become a phone's" }
            SystemClock.sleep(100)
        }
        SystemClock.sleep(SETTLED_MILLIS)
    }
}

private fun displayRotation(): Int = instrumentation.targetContext.getSystemService(DisplayManager::class.java)
    .getDisplay(Display.DEFAULT_DISPLAY)
    .rotation

/**
 * Freezes the display at [rotation] and waits until the app has settled there. A change of fold state applies
 * that state's own rotation setting a moment later, which can undo a rotation asked for in between, so the
 * request is made again until the display holds it or the time is up.
 */
internal fun turnTo(rotation: Int, onNoActivity: () -> Unit = {}) {
    val deadline = SystemClock.elapsedRealtime() + SETTLE_LIMIT_MILLIS
    do {
        instrumentation.uiAutomation.setRotation(rotation)
        awaitSettledActivity(onNoActivity)
    } while (displayRotation() != rotation && SystemClock.elapsedRealtime() < deadline)
}

/**
 * Waits until one activity stays resumed under one rotation. A change of fold state and one of rotation each
 * recreate the activity, and a Compose test that reads the screen while its window goes away waits without a
 * limit for a frame of that window. [onNoActivity] runs while nothing is resumed.
 */
internal fun awaitSettledActivity(onNoActivity: () -> Unit = {}) {
    val deadline = SystemClock.elapsedRealtime() + SETTLE_LIMIT_MILLIS
    var seen: Pair<Activity, Int>? = null
    var since = 0L
    while (SystemClock.elapsedRealtime() < deadline) {
        var now: Pair<Activity, Int>? = null
        instrumentation.runOnMainSync {
            now = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .firstOrNull()
                ?.let { it to displayRotation() }
        }
        if (now == null) onNoActivity()
        if (now != seen) {
            seen = now
            since = SystemClock.elapsedRealtime()
        } else if (now != null && SystemClock.elapsedRealtime() - since >= SETTLED_MILLIS) {
            return
        }
        SystemClock.sleep(100)
    }
    throw AssertionError("No activity stayed resumed under one rotation")
}
