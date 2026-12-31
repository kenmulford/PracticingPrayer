package com.multithreadedllc.prayercards.processdeath

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the app brings back after the system has ended its process. The app's data is new for each run,
 * and every record is made through the app's own screens, under a name of this run's own.
 */
@RunWith(AndroidJUnit4::class)
class ProcessDeathTests : AppProcess() {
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

        tab("Cards")
        newLooseCard()
        newCollection(open)
        named(open).click()
        newCard(card)
        named(card).click()
        named("New Prayer").click()
        type(await(By.clazz(FIELD)), prayer)
        save()
        named(prayer)

        // The destination that shows goes back to its first page when chosen again.
        tab("Cards")
        newCollection(shut, isLocked = true)
        named(shut).click()
        unlockIfAsked()
        newCard(secret)
        named(secret).click()
        await(By.desc("Navigate up"))

        tab("Prayers")
        type(await(By.clazz(FIELD)), stamp)
        named(prayer).click()
        await(By.desc("Edit Prayer"))

        endStoppedApp()
        launch()

        await(By.desc("Edit Prayer"))
        // One pane shows the prayer over the list, which two panes show beside it.
        device.findObject(By.desc("Navigate up"))?.click()
        assertEquals(stamp, await(By.clazz(FIELD)).text)

        tab("Cards")
        named(open)
        assertNull(find(secret))
        assertNull(device.findObject(By.desc("Navigate up")))
    }
}
