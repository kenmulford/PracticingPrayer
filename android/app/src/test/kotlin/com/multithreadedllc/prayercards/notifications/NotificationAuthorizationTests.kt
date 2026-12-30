package com.multithreadedllc.prayercards.notifications

import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationAuthorizationTests {
    private val values = mutableMapOf<String, Any>()
    private val preferences = AppPreferences(
        object : KeyValueStore {
            override fun get(key: String): Any? = values[key]

            override fun putBoolean(key: String, value: Boolean) {
                values[key] = value
            }

            override fun putInt(key: String, value: Int) {
                values[key] = value
            }

            override fun putString(key: String, value: String) {
                values[key] = value
            }
        },
    )
    private var rebuilds = 0
    private var reminderReads = 0

    private fun status(
        sdk: Int,
        isEnabled: Boolean = false,
        isGranted: Boolean = false,
        showsRationale: Boolean = false,
        hasAsked: Boolean = false,
    ) = notificationStatus(sdk, isEnabled, isGranted, showsRationale, hasAsked)

    private fun asks(isClear: Boolean = true, hasReminder: Boolean = true) = NotificationPromptPolicy.shouldRequest(
        status = status(sdk = 33),
        allowNotifications = preferences.allowNotifications,
        hasReminder = {
            reminderReads++
            hasReminder
        },
        isPresentationClear = isClear,
    )

    private fun answer(granted: Boolean, showedRationale: Boolean = false, showsRationale: Boolean = false) =
        answerLaunchAsk(granted, showedRationale, showsRationale, preferences) { rebuilds++ }

    private fun isClear(
        isResumed: Boolean = true,
        phase: AppServices.Phase = AppServices.Phase.Open,
        isPrayerTimeOpenOrWaiting: Boolean = false,
        showsStartFailure: Boolean = false,
        showsWelcome: Boolean = false,
        holdsReminderTap: Boolean = false,
    ) = isClearForLaunchAsk(
        isResumed,
        phase,
        isPrayerTimeOpenOrWaiting,
        showsStartFailure,
        showsWelcome,
        holdsReminderTap,
    )

    @Test
    fun enabledNotificationsAreAuthorizedOnEveryVersion() {
        listOf(24, 32, 33, 36).forEach {
            assertEquals(NotificationPermissionStatus.Authorized, status(sdk = it, isEnabled = true))
        }
    }

    @Test
    fun onApi32AndBelowDisabledNotificationsAreDenied() {
        listOf(24, 26, 32).forEach { assertEquals(NotificationPermissionStatus.Denied, status(sdk = it)) }
    }

    @Test
    fun onApi33AndAboveOnlyAPermissionNeverAskedForIsUndecided() {
        listOf(33, 36).forEach { sdk ->
            assertEquals(NotificationPermissionStatus.NotDetermined, status(sdk))
            assertEquals(NotificationPermissionStatus.Denied, status(sdk, hasAsked = true))
            assertEquals(NotificationPermissionStatus.Denied, status(sdk, showsRationale = true))
            // Granted, and then switched off in Settings.
            assertEquals(NotificationPermissionStatus.Denied, status(sdk, isGranted = true))
        }
    }

    @Test
    fun anAllowedLaunchAskRebuildsAndStoresNothing() {
        assertTrue(asks())

        answer(granted = true)

        assertEquals(1, rebuilds)
        assertEquals(emptyMap<String, Any>(), values)
    }

    @Test
    fun aFirstDontAllowStoresAllowNotificationsFalse() {
        answer(granted = false, showsRationale = true)

        assertEquals(mapOf<String, Any>("AllowNotifications" to false), values)
        assertEquals(0, rebuilds)
    }

    @Test
    fun aSecondDontAllowStoresAllowNotificationsFalse() {
        answer(granted = false, showedRationale = true)

        assertEquals(mapOf<String, Any>("AllowNotifications" to false), values)
    }

    @Test
    fun aRequestAnsweredWithoutADialogStoresNothing() {
        answer(granted = false)

        assertEquals(emptyMap<String, Any>(), values)
        assertEquals(0, rebuilds)
    }

    @Test
    fun aCoveredScreenIsNotClear() {
        assertTrue(isClear())
        assertFalse(isClear(isResumed = false))
        assertFalse(isClear(phase = AppServices.Phase.Opening))
        assertFalse(isClear(phase = AppServices.Phase.Restoring))
        assertFalse(isClear(phase = AppServices.Phase.Failed))
        assertFalse(isClear(isPrayerTimeOpenOrWaiting = true))
        assertFalse(isClear(showsStartFailure = true))
        assertFalse(isClear(showsWelcome = true))
        assertFalse(isClear(holdsReminderTap = true))
    }

    @Test
    fun nothingIsAskedOrReadWhileCovered() {
        assertFalse(asks(isClear = false))
        assertEquals(0, reminderReads)
    }

    @Test
    fun nothingIsAskedWithNoReminder() {
        assertFalse(asks(hasReminder = false))
    }

    @Test
    fun nothingIsAskedWithAllowNotificationsOff() {
        preferences.allowNotifications = false

        assertFalse(asks())
        assertEquals(0, reminderReads)
    }
}
