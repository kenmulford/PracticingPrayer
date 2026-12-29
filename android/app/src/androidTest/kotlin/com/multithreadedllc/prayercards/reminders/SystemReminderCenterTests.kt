package com.multithreadedllc.prayercards.reminders

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val RECEIVER = "com.multithreadedllc.prayercards.reminders.ReminderAlarmReceiver"

@RunWith(AndroidJUnit4::class)
class SystemReminderCenterTests {
    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    // Each test's own record, so that none touches the alarms the app recorded.
    private val recordName get() = "SystemReminderCenterTests.${testName.methodName}"
    private val record get() = context.getSharedPreferences(recordName, Context.MODE_PRIVATE)

    private val tomorrow = Instant.ofEpochMilli(System.currentTimeMillis()).plus(1, ChronoUnit.DAYS)

    private fun center() = SystemReminderCenter(context, prayerIds = { emptyList() }, recordName = recordName)

    private fun pending(prayerId: Long): PendingIntent? = PendingIntent.getBroadcast(
        context,
        prayerId.toInt(),
        Intent().setClassName(context.packageName, RECEIVER),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun fireTimes() = pendingAlarms(RECEIVER).map { it.fireAtMillis }.sorted()

    @After
    fun removeTheAlarmsAndTheRecord() {
        center().removeAllPendingRequests()
        context.deleteSharedPreferences(recordName)
    }

    @Test
    fun addSetsOneInexactAlarmThatWakesTheDeviceAndFiresWhileItIsIdle() {
        center().add(ReminderRequest(910_001, tomorrow))

        val alarms = pendingAlarms(RECEIVER)
        assertEquals(listOf(tomorrow.toEpochMilli()), alarms.map { it.fireAtMillis })
        val details = alarms.single().details
        assertTrue(details, details.contains("type=RTC_WAKEUP"))
        // A window of 0 is an exact alarm.
        assertTrue(details, !details.contains("window=0 ") && !details.contains("exactAllowReason"))
        // FLAG_ALLOW_WHILE_IDLE, or the flag Android swaps it for on an inexact alarm.
        val flags = Regex("flags=0x([0-9a-f]+)").find(details)!!.groupValues[1].toInt(16)
        assertTrue(details, flags and (0x4 or 0x20) != 0)
        assertNotNull(pending(910_001))
    }

    @Test
    fun addingAPrayerAgainReplacesItsAlarm() {
        val center = center()

        center.add(ReminderRequest(910_002, tomorrow))
        center.add(ReminderRequest(910_002, tomorrow.plusSeconds(60)))

        assertEquals(listOf(tomorrow.plusSeconds(60).toEpochMilli()), fireTimes())
    }

    @Test
    fun removeAllCancelsEveryAlarmThatAnEarlierInstanceSet() {
        val first = center()
        first.add(ReminderRequest(910_003, tomorrow))
        first.add(ReminderRequest(910_004, tomorrow.plusSeconds(60)))
        assertEquals(2, fireTimes().size)

        // As after a restart of the process.
        center().removeAllPendingRequests()

        assertEquals(emptyList<Long>(), fireTimes())
        assertNull(pending(910_003))
        assertNull(pending(910_004))
        assertEquals(emptyMap<String, Any>(), record.all)
    }

    @Test
    fun anAlarmAndItsRecordCarryOnlyThePrayerId() {
        val intent = reminderAlarmIntent(context, 910_005)

        assertEquals(RECEIVER, intent.component?.className)
        assertEquals(setOf("prayerId"), intent.extras?.keySet())
        assertEquals(910_005L, intent.getLongExtra("prayerId", 0))
        assertNull(intent.action)
        assertNull(intent.data)
        assertNull(intent.categories)

        center().add(ReminderRequest(910_005, tomorrow))

        assertEquals(mapOf("910005" to true), record.all)
    }

    @Test
    fun aFiredAlarmShowsNothing() {
        val notifications = context.getSystemService(NotificationManager::class.java)
        val shown = notifications.activeNotifications.size

        center().add(ReminderRequest(910_006, Instant.ofEpochMilli(System.currentTimeMillis())))
        assertEquals("the alarm was not set", 1, fireTimes().size)

        // Android holds a new alarm for a few seconds before it fires one that is already due.
        val deadline = System.currentTimeMillis() + 60_000
        while (pendingAlarms(RECEIVER).isNotEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(1_000)
        }
        assertEquals(emptyList<Long>(), fireTimes())
        // The receiver runs on the main thread of this process, so a crash in it ends the run.
        Thread.sleep(2_000)
        instrumentation.waitForIdleSync()
        assertEquals(shown, notifications.activeNotifications.size)
    }
}
