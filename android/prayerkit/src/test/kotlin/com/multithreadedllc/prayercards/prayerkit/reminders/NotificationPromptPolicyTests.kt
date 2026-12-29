package com.multithreadedllc.prayercards.prayerkit.reminders

import com.multithreadedllc.prayercards.prayerkit.withDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPromptPolicyTests {
    private fun decide(
        status: NotificationPermissionStatus = NotificationPermissionStatus.NotDetermined,
        allow: Boolean = true,
        hasReminder: Boolean = true,
        clear: Boolean = true,
    ): Boolean = NotificationPromptPolicy.shouldRequest(
        status = status,
        allowNotifications = allow,
        hasReminder = { hasReminder },
        isPresentationClear = clear,
    )

    /** `long-upgraded.db` holds one active reminder, prayer 7 on card 3. */
    private fun hasReminderAfter(vararg setup: String): Boolean =
        withDatabase(sql = setup.toList()) { NotificationPromptPolicy.hasReminder(it) }

    @Test
    fun requestsWhenUndeterminedEnabledWithReminderAndClear() {
        assertTrue(decide())
    }

    @Test
    fun skipsOnceTheUserHasAnswered() {
        for (status in listOf(NotificationPermissionStatus.Authorized, NotificationPermissionStatus.Denied)) {
            assertFalse("$status", decide(status = status))
        }
    }

    @Test
    fun skipsWhenNotificationsAreOffInPreferences() {
        assertFalse(decide(allow = false))
    }

    @Test
    fun skipsWithoutAnyReminder() {
        assertFalse(decide(hasReminder = false))
    }

    @Test
    fun waitsWhileAnotherPresentationIsUp() {
        assertFalse(decide(clear = false))
    }

    @Test
    fun readsRemindersOnlyWhenTheCheapChecksPass() {
        var reads = 0
        val counted = { reads += 1; true }
        NotificationPromptPolicy.shouldRequest(NotificationPermissionStatus.Authorized, true, counted, true)
        NotificationPromptPolicy.shouldRequest(NotificationPermissionStatus.NotDetermined, false, counted, true)
        NotificationPromptPolicy.shouldRequest(NotificationPermissionStatus.NotDetermined, true, counted, false)
        assertEquals(0, reads)
        NotificationPromptPolicy.shouldRequest(NotificationPermissionStatus.NotDetermined, true, counted, true)
        assertEquals(1, reads)
    }

    @Test
    fun anActivePrayerWithItsReminderOnCounts() {
        assertTrue(hasReminderAfter())
    }

    @Test
    fun aPrayerOnAProtectedCardCounts() {
        for (mode in listOf(1, 2)) {
            assertTrue("mode $mode", hasReminderAfter("UPDATE PrayerCard SET ProtectionMode = $mode WHERE Id = 3"))
        }
    }

    @Test
    fun aPrayerOnAnArchivedCardDoesNotCount() {
        assertFalse(hasReminderAfter("UPDATE PrayerCard SET BoxId = 2 WHERE Id = 3"))
    }

    @Test
    fun anAnsweredOrSilencedPrayerDoesNotCount() {
        for (setup in listOf("IsAnswered = 1", "CanNotify = 0")) {
            assertFalse(setup, hasReminderAfter("UPDATE PrayerRequest SET $setup WHERE Id = 7"))
        }
    }

    @Test
    fun aDatabaseThatCannotBeReadHasNoReminder() {
        assertFalse(hasReminderAfter("UPDATE PrayerRequest SET PrayerFrequency = 9 WHERE Id = 7"))
    }
}
