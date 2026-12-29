package com.multithreadedllc.prayercards.notifications

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The reminder channel, whose ID carries each person's sound and importance over from 1.7.2. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
class ReminderNotificationChannelTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)

    // The instrumentation has already run the application's onCreate, on an install the test
    // script made new, so this reads what a first launch leaves.
    @Test
    fun aFirstLaunchCreatesTheChannelAs172Did() {
        val channel = manager.getNotificationChannel("prayer_reminders")

        assertNotNull(channel)
        assertEquals("Prayer Reminders", channel.name.toString())
        assertEquals("Scheduled prayer reminder notifications", channel.description)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(Settings.System.DEFAULT_NOTIFICATION_URI, channel.sound)
        assertTrue(channel.shouldVibrate())
    }

    // A channel of the test's own stands for one the person changed, because no app can put a
    // changed channel back.
    @Test
    fun creatingTheChannelAgainKeepsThePersonsImportanceAndSound() {
        val id = "ReminderNotificationChannelTest.changed"
        val chosen = NotificationChannel(id, "Changed", NotificationManager.IMPORTANCE_LOW)
        chosen.setSound(Settings.System.DEFAULT_ALARM_ALERT_URI, Notification.AUDIO_ATTRIBUTES_DEFAULT)
        manager.createNotificationChannel(chosen)
        try {
            createReminderNotificationChannel(context, id)

            val channel = manager.getNotificationChannel(id)
            assertEquals("Prayer Reminders", channel.name.toString())
            assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
            assertEquals(Settings.System.DEFAULT_ALARM_ALERT_URI, channel.sound)
        } finally {
            manager.deleteNotificationChannel(id)
        }
    }

    @Test
    fun theAppStartsAgainWithNotificationsOff() {
        assertFalse(manager.areNotificationsEnabled())
        val application = context.applicationContext as Application

        InstrumentationRegistry.getInstrumentation().runOnMainSync { application.onCreate() }

        assertNotNull(manager.getNotificationChannel("prayer_reminders"))
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithTag("main-surface").assertIsDisplayed()
        }
    }
}
