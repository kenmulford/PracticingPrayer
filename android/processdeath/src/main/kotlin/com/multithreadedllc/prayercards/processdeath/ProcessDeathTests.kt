package com.multithreadedllc.prayercards.processdeath

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

private const val APP = "com.multithreadedllc.prayercards"

// The alias that the launcher opens, which is the only exported way in.
private const val LAUNCHER = "crc6425c6d21f3599989c.MainActivity"
private const val PIN = "246810"
private const val FIELD = "android.widget.EditText"
private const val TIMEOUT_MILLIS = 15_000L
private const val ASK_MILLIS = 3_000L
private const val POLL_MILLIS = 200L

/**
 * What the app brings back after the system has ended its process. The app's data is new for each run,
 * and every record is made through the app's own screens, under a name of this run's own.
 */
@RunWith(AndroidJUnit4::class)
class ProcessDeathTests {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    @Test
    fun anEndedAppBringsBackAPageAndItsSearchAndNotAProtectedCardPage() {
        val stamp = System.currentTimeMillis().toString()
        val open = "Open $stamp"
        val card = "Card $stamp"
        val prayer = "Praying $stamp"
        val shut = "Shut $stamp"
        val secret = "Secret $stamp"

        launch()
        clickIfShown(By.text("Skip Tour"))

        tab("Collections")
        newCollection(open)
        named(open).click()
        newCard(card)
        named(card).click()
        named("New Prayer").click()
        type(await(By.clazz(FIELD)), prayer)
        save()
        await(By.text(prayer))

        // The destination that shows goes back to its first page when chosen again.
        tab("Collections")
        newCollection(shut, isLocked = true)
        named(shut).click()
        unlockIfAsked()
        newCard(secret)
        named(secret).click()
        await(By.desc("Navigate up"))

        tab("Prayers")
        type(await(By.clazz(FIELD)), stamp)
        await(By.text(prayer)).click()
        await(By.desc("Navigate up"))

        endStoppedApp()
        launch()

        await(By.text(prayer))
        await(By.desc("Navigate up")).click()
        assertEquals(stamp, await(By.clazz(FIELD)).text)

        tab("Collections")
        named(open)
        assertNull(find(secret))
        assertNull(device.findObject(By.desc("Navigate up")))
    }

    private fun launch() {
        instrumentation.context.startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(APP, LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        check(device.wait(Until.hasObject(By.pkg(APP)), TIMEOUT_MILLIS)) { "The app did not open" }
    }

    /** Stops the app and ends its process, as the system does when it needs the memory. */
    private fun endStoppedApp() {
        device.pressHome()
        check(device.wait(Until.gone(By.pkg(APP)), TIMEOUT_MILLIS)) { "The app did not leave the screen" }
        // The system refuses until it has counted the app as stopped.
        poll("The app's process did not end") {
            device.executeShellCommand("am kill $APP")
            device.executeShellCommand("pidof $APP").isBlank().takeIf { it }
        }
    }

    private fun newCollection(name: String, isLocked: Boolean = false) {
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

    private fun newCard(title: String) {
        named("New Card").click()
        type(await(By.clazz(FIELD)), title)
        save()
    }

    private fun setPin(collection: String) {
        await(By.text("Set PIN"))
        // The editor under the sheet keeps its name field.
        val fields = device.findObjects(By.clazz(FIELD)).filterNot { it.text == collection }
        check(fields.size == 2) { "Expected the two PIN fields, found ${fields.size}" }
        fields.forEach { type(it, PIN) }
        device.findObjects(By.text("Save")).last().click()
    }

    private fun unlockIfAsked() {
        if (device.wait(Until.hasObject(By.text("Enter PIN")), ASK_MILLIS)) {
            type(await(By.clazz(FIELD)), PIN)
            check(device.wait(Until.gone(By.text("Enter PIN")), TIMEOUT_MILLIS)) { "The PIN was not taken" }
        }
    }

    private fun save() {
        await(By.text("Save")).click()
        check(device.wait(Until.gone(By.text("Save")), TIMEOUT_MILLIS)) { "The editor did not close" }
    }

    private fun type(field: UiObject2, text: String) {
        field.text = text
        device.waitForIdle()
    }

    private fun tab(label: String) {
        poll("No destination $label") {
            device.findObject(By.clickable(true).hasDescendant(By.text(label)))
                ?: device.findObject(By.clickable(true).text(label))
        }.click()
        device.waitForIdle()
    }

    private fun clickIfShown(selector: BySelector) {
        device.wait(Until.findObject(selector), ASK_MILLIS)?.click()
    }

    private fun await(selector: BySelector): UiObject2 =
        checkNotNull(device.wait(Until.findObject(selector), TIMEOUT_MILLIS)) { "Not on screen: $selector" }

    /** A row or a button, which gives its name as text or as a description. */
    private fun find(name: String): UiObject2? =
        device.findObject(By.textContains(name)) ?: device.findObject(By.descContains(name))

    private fun named(name: String): UiObject2 = poll("Not on screen: $name") { find(name) }

    private fun <T : Any> poll(failure: String, read: () -> T?): T {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MILLIS
        while (true) {
            read()?.let { return it }
            check(SystemClock.elapsedRealtime() < deadline) { failure }
            SystemClock.sleep(POLL_MILLIS)
        }
    }
}
