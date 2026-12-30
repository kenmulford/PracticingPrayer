package com.multithreadedllc.prayercards.processdeath

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The editors and the Prayer Time sessions that do and do not come back after the app's process ends. */
@RunWith(AndroidJUnit4::class)
class EditorProcessDeathTests : AppProcess() {
    private val stamp = System.currentTimeMillis().toString()
    private val collection = "Shelf $stamp"
    private val card = "Card $stamp"
    private val prayer = "Praying $stamp"
    private val typed = "Typed $stamp"

    @Before
    fun startWithNothingOnHome() {
        clearTheApp()
        launch()
        clickIfShown(By.text("Skip Tour"))
    }

    // Also afterwards, because another test of this package sets a PIN of its own.
    @After
    fun clearTheApp() {
        device.executeShellCommand("pm clear $APP")
    }

    @Test
    fun anUnprotectedEditorComesBackWithItsTypedText() {
        tab("Tags")
        named("New Tag").click()
        type(await(By.clazz(FIELD)), typed)

        endStoppedApp()
        launch()

        await(By.clazz(FIELD).text(typed))
        await(By.text("Save"))
    }

    @Test
    fun aProtectedEditorDoesNotComeBack() {
        addAPrayer(isLocked = true)
        named("New Prayer").click()
        type(await(By.clazz(FIELD)), typed)

        endStoppedApp()
        launch()

        tab("Collections")
        assertNull(find(typed))
        assertNull(find(prayer))
        assertNull(device.findObject(By.text("Save")))
    }

    @Test
    fun anUnprotectedPrayerTimeComesBackPaused() {
        addAPrayer(isLocked = false)
        startPrayerTime()
        await(By.desc("Auto advance")).click()
        await(By.text("Auto Advance")).click()
        await(By.text("Pause"))

        endStoppedApp()
        launch()

        await(By.desc("Close Prayer Time"))
        await(By.text(prayer))
        await(By.text("Resume"))
    }

    @Test
    fun aProtectedPrayerTimeDoesNotComeBack() {
        addAPrayer(isLocked = true)
        startPrayerTime()
        await(By.text(prayer))

        endStoppedApp()
        launch()

        tab("Home")
        assertNull(device.findObject(By.desc("Close Prayer Time")))
        assertNull(find(prayer))
    }

    @Test
    fun aPinScreenDoesNotComeBack() {
        tab("Collections")
        named("Add a card or a collection").click()
        await(By.text("New Collection")).click()
        type(await(By.clazz(FIELD)), collection)
        await(By.text("Protect All Cards")).click()
        await(By.text("Locked")).click()
        await(By.text("Save")).click()
        await(By.text("Set PIN"))

        endStoppedApp()
        launch()

        tab("Collections")
        assertNull(device.findObject(By.text("Set PIN")))
    }

    /** Leaves the page of a new card that holds [prayer], in a collection of its own. */
    private fun addAPrayer(isLocked: Boolean) {
        tab("Collections")
        newCollection(collection, isLocked)
        named(collection).click()
        if (isLocked) unlockIfAsked()
        newCard(card)
        named(card).click()
        named("New Prayer").click()
        type(await(By.clazz(FIELD)), prayer)
        save()
        await(By.text(prayer))
    }

    /** A protected prayer joins only after the owner check, which asks for the PIN. */
    private fun startPrayerTime() {
        tab("Home")
        tab("Prayer Time")
        await(By.text("All Prayers")).click()
        unlockIfAsked()
        await(By.desc("Close Prayer Time"))
    }
}
