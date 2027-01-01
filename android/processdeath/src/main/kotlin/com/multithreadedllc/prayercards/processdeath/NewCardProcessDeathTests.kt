package com.multithreadedllc.prayercards.processdeath

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A new card's typed title through the end of the app's process, by the protection of its chosen collection. */
@RunWith(AndroidJUnit4::class)
class NewCardProcessDeathTests : AppProcess() {
    private val stamp = System.currentTimeMillis().toString()
    private val collection = "Shelf $stamp"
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
    fun aNewCardInALockedCollectionDoesNotComeBack() {
        typeANewCardTitle(isLocked = true)

        endStoppedApp()
        launch()

        tab("Cards")
        assertNull(find(typed))
        assertNull(device.findObject(By.text("Save")))
    }

    @Test
    fun aNewCardInAnUnprotectedCollectionComesBackWithItsTypedTitle() {
        typeANewCardTitle(isLocked = false)

        endStoppedApp()
        launch()

        await(By.clazz(FIELD).text(typed))
        await(By.text("Save"))
    }

    /** Types into the editor of a new card that a collection's page opens, which chooses that collection. */
    private fun typeANewCardTitle(isLocked: Boolean) {
        tab("Cards")
        // Cards lists no collection while there is no card at all.
        newLooseCard()
        newCollection(collection, isLocked)
        named(collection).click()
        if (isLocked) unlockIfAsked()
        named("New Card").click()
        type(await(By.clazz(FIELD).hasDescendant(By.text("Title"))), typed)
    }
}
