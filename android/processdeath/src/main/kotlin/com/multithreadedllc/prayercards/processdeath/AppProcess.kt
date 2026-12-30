package com.multithreadedllc.prayercards.processdeath

import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

internal const val APP = "com.multithreadedllc.prayercards"

// The alias that the launcher opens, which is the only exported way in.
private const val LAUNCHER = "crc6425c6d21f3599989c.MainActivity"
private const val PIN = "246810"
internal const val FIELD = "android.widget.EditText"
internal const val TIMEOUT_MILLIS = 15_000L
private const val ASK_MILLIS = 3_000L
private const val POLL_MILLIS = 200L

/** Drives the app's own screens from a process of the test's own, and ends the app's process. */
abstract class AppProcess {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val device: UiDevice = UiDevice.getInstance(instrumentation)

    protected fun launch() {
        instrumentation.context.startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(APP, LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        check(device.wait(Until.hasObject(By.pkg(APP)), TIMEOUT_MILLIS)) { "The app did not open" }
    }

    /** Stops the app and ends its process, as the system does when it needs the memory. */
    protected fun endStoppedApp() {
        device.pressHome()
        check(device.wait(Until.gone(By.pkg(APP)), TIMEOUT_MILLIS)) { "The app did not leave the screen" }
        // The system refuses until it has counted the app as stopped.
        poll("The app's process did not end") {
            device.executeShellCommand("am kill $APP")
            device.executeShellCommand("pidof $APP").isBlank().takeIf { it }
        }
    }

    protected fun newCollection(name: String, isLocked: Boolean = false) {
        named("Add a card or a collection").click()
        await(By.text("New Collection")).click()
        type(await(By.clazz(FIELD)), name)
        if (isLocked) {
            await(By.text("Protect All Cards")).click()
            await(By.text("Locked")).click()
        }
        await(By.text("Save")).click()
        if (isLocked) setPin(name)
        check(device.wait(Until.gone(By.text("Save")), TIMEOUT_MILLIS)) { "The editor did not close" }
    }

    protected fun newCard(title: String) {
        named("New Card").click()
        type(await(By.clazz(FIELD)), title)
        save()
    }

    protected fun setPin(collection: String) {
        await(By.text("Set PIN"))
        // The editor under the sheet keeps its name field.
        val fields = device.findObjects(By.clazz(FIELD)).filterNot { it.text == collection }
        check(fields.size == 2) { "Expected the two PIN fields, found ${fields.size}" }
        fields.forEach { type(it, PIN) }
        device.findObjects(By.text("Save")).last().click()
    }

    protected fun unlockIfAsked() {
        if (device.wait(Until.hasObject(By.text("Enter PIN")), ASK_MILLIS)) {
            type(await(By.clazz(FIELD)), PIN)
            check(device.wait(Until.gone(By.text("Enter PIN")), TIMEOUT_MILLIS)) { "The PIN was not taken" }
        }
    }

    protected fun save() {
        await(By.text("Save")).click()
        check(device.wait(Until.gone(By.text("Save")), TIMEOUT_MILLIS)) { "The editor did not close" }
    }

    protected fun type(field: UiObject2, text: String) {
        field.text = text
        device.waitForIdle()
    }

    protected fun tab(label: String) {
        poll("No destination $label") {
            device.findObject(By.clickable(true).hasDescendant(By.text(label)))
                ?: device.findObject(By.clickable(true).text(label))
        }.click()
        device.waitForIdle()
    }

    protected fun clickIfShown(selector: BySelector) {
        device.wait(Until.findObject(selector), ASK_MILLIS)?.click()
    }

    protected fun await(selector: BySelector): UiObject2 =
        checkNotNull(device.wait(Until.findObject(selector), TIMEOUT_MILLIS)) { "Not on screen: $selector" }

    /** A row or a button, which gives its name as text or as a description. */
    protected fun find(name: String): UiObject2? =
        device.findObject(By.textContains(name)) ?: device.findObject(By.descContains(name))

    protected fun named(name: String): UiObject2 = poll("Not on screen: $name") { find(name) }

    protected fun <T : Any> poll(failure: String, read: () -> T?): T {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MILLIS
        while (true) {
            read()?.let { return it }
            check(SystemClock.elapsedRealtime() < deadline) { failure }
            SystemClock.sleep(POLL_MILLIS)
        }
    }
}
