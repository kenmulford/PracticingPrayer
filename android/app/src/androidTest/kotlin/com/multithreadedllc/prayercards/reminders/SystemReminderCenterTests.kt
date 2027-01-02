package com.multithreadedllc.prayercards.reminders

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRepeat
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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

    private fun center(canScheduleExact: () -> Boolean) =
        SystemReminderCenter(context, { emptyList() }, recordName, canScheduleExact)

    private val alarmType = "type=RTC_WAKEUP"

    private fun flags(details: String) =
        Regex("flags=0x([0-9a-f]+)").find(details)!!.groupValues[1].toInt(16)

    private fun pending(prayerId: Long): PendingIntent? = PendingIntent.getBroadcast(
        context,
        prayerId.toInt(),
        Intent().setClassName(context.packageName, RECEIVER),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    )

    // Each prayer's alarm and the record's backup.
    private fun alarms() = pendingAlarms(RECEIVER) + pendingBackupAlarms(recordName)

    private fun fireTimes() = alarms().map { it.fireAtMillis }.sorted()

    // A window of 0 is an exact alarm.
    private fun PendingAlarm.isExact() = "window=0 " in details

    @After
    fun removeTheAlarmsAndTheRecord() {
        center().removeAllPendingRequests()
        context.deleteSharedPreferences(recordName)
    }

    @Test
    fun addSetsOneInexactAlarmThatWakesTheDeviceAndFiresWhileItIsIdle() {
        center { false }.add(ReminderRequest(910_001, tomorrow))

        val alarms = alarms()
        assertEquals(listOf(tomorrow.toEpochMilli()), alarms.map { it.fireAtMillis })
        val details = alarms.single().details
        assertTrue(details, details.contains(alarmType))
        // A window of 0 is an exact alarm.
        assertTrue(details, !details.contains("window=0 ") && !details.contains("exactAllowReason"))
        // FLAG_ALLOW_WHILE_IDLE, or the flag Android swaps it for on an inexact alarm.
        assertTrue(details, flags(details) and (0x4 or 0x20) != 0)
        assertNotNull(pending(910_001))
    }

    @Test
    fun whereExactAlarmsAreAllowedEachReminderHasAnExactAlarmAndTheEarliestAnInexactBackup() {
        allowExactAlarms()
        val later = tomorrow.plusSeconds(60)

        // With the default check, which is the one the app runs. The later one is added first, so that the
        // backup has to move.
        center().add(ReminderRequest(910_007, later))
        center().add(ReminderRequest(910_017, tomorrow))

        val (exact, inexact) = alarms().partition { it.isExact() }
        assertEquals(listOf(tomorrow.toEpochMilli(), later.toEpochMilli()), exact.map { it.fireAtMillis }.sorted())
        assertEquals(listOf(tomorrow.toEpochMilli()), inexact.map { it.fireAtMillis })
        for (alarm in exact) {
            assertTrue(alarm.details, alarm.details.contains(alarmType))
            // FLAG_ALLOW_WHILE_IDLE.
            assertTrue(alarm.details, flags(alarm.details) and 0x4 != 0)
        }
        val backup = inexact.single().details
        assertTrue(backup, backup.contains(alarmType))
        assertTrue(backup, !backup.contains("exactAllowReason"))
        // FLAG_ALLOW_WHILE_IDLE, or the flag Android swaps it for on an inexact alarm.
        assertTrue(backup, flags(backup) and (0x4 or 0x20) != 0)
    }

    @Test
    fun aReminderPostedAfterTheAccessIsGoneMovesTheBackupToTheNextOne() {
        allowExactAlarms()
        val first = ReminderRequest(910_018, tomorrow)
        val second = ReminderRequest(910_019, tomorrow.plusSeconds(60))
        center().add(first)
        center().add(second)

        try {
            center { false }.post(first.prayerId, "Time to pray")

            val inexact = alarms().filterNot { it.isExact() }
            assertEquals(listOf(second.fireAt.toEpochMilli()), inexact.map { it.fireAtMillis })
        } finally {
            context.getSystemService(NotificationManager::class.java).cancel(first.prayerId.toInt())
        }
    }

    @Test
    fun anAlarmThatAndroidRefusesLeavesNoRecord() {
        val center = center { throw SecurityException("refused") }

        assertThrows(SecurityException::class.java) { center.add(ReminderRequest(910_008, tomorrow)) }

        assertEquals(emptyMap<String, Any>(), record.all)
        assertEquals(emptyList<ReminderRequest>(), center.recordedRequests())
        assertEquals(emptyList<Long>(), fireTimes())
    }

    @Test
    fun theRecordedRequestsAreTheAlarmsSetAndNotYetPosted() {
        allowExactAlarms()
        val first = ReminderRequest(910_009, tomorrow)
        val second = ReminderRequest(910_010, tomorrow.plusSeconds(60))
        center().add(first)
        center().add(second)

        assertEquals(setOf(first, second), center().recordedRequests().toSet())

        try {
            center().post(first.prayerId, "Time to pray")

            assertEquals(listOf(second), center().recordedRequests())
            // Its exact alarm, and the backup.
            assertEquals(List(2) { second.fireAt.toEpochMilli() }, fireTimes())

            center().post(second.prayerId, "Time to pray")

            assertEquals(emptyList<Long>(), fireTimes())
        } finally {
            val notifications = context.getSystemService(NotificationManager::class.java)
            notifications.cancel(first.prayerId.toInt())
            notifications.cancel(second.prayerId.toInt())
        }
    }

    @Test
    fun addingAPrayerAgainReplacesItsAlarm() {
        allowExactAlarms()
        val center = center()

        center.add(ReminderRequest(910_002, tomorrow))
        center.add(ReminderRequest(910_002, tomorrow.plusSeconds(60)))

        // Its exact alarm, and the backup.
        assertEquals(List(2) { tomorrow.plusSeconds(60).toEpochMilli() }, fireTimes())
    }

    @Test
    fun removeAllCancelsEveryAlarmThatAnEarlierInstanceSet() {
        allowExactAlarms()
        val first = center()
        first.add(ReminderRequest(910_003, tomorrow))
        first.add(ReminderRequest(910_004, tomorrow.plusSeconds(60)))
        assertEquals(3, fireTimes().size)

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

        assertEquals(mapOf("910005" to tomorrow.toEpochMilli()), record.all)
    }

    private val repeating = listOf(
        ReminderRequest(910_011, tomorrow, ReminderRepeat(PrayerFrequency.Daily, 9, 5)),
        ReminderRequest(910_012, tomorrow, ReminderRepeat(PrayerFrequency.Weekly, 9, 0, day = 0)),
        ReminderRequest(910_013, tomorrow, ReminderRepeat(PrayerFrequency.Monthly, 21, 30, day = 31)),
        ReminderRequest(910_014, tomorrow, ReminderRepeat(PrayerFrequency.Yearly, 9, 0, day = 29, month = 2)),
    )

    @Test
    fun aRepeatingAlarmIsRecordedAsNumbersAndReadBack() {
        repeating.forEach { center().add(it) }

        val fireAt = tomorrow.toEpochMilli()
        assertEquals(
            mapOf(
                "910011" to "$fireAt,1,9,5",
                "910012" to "$fireAt,2,9,0,0",
                "910013" to "$fireAt,3,21,30,31",
                "910014" to "$fireAt,4,9,0,2,29",
            ),
            record.all,
        )
        assertEquals(repeating.toSet(), center().recordedRequests().toSet())

        center().removeAllPendingRequests()

        assertEquals(emptyList<Long>(), fireTimes())
        assertEquals(emptyMap<String, Any>(), record.all)
    }

    @Test
    fun aRecordThatHoldsOnlyATimeIsReadWithNoRepeat() {
        assertTrue(record.edit().putLong("910015", tomorrow.toEpochMilli()).commit())

        assertEquals(listOf(ReminderRequest(910_015, tomorrow)), center().recordedRequests())
    }

    @Test
    fun anEntryThatCannotBeReadIsLeftOut() {
        val fireAt = tomorrow.toEpochMilli()
        val unreadable = listOf(
            "Heal", "", "$fireAt", "$fireAt,9,9,0", "$fireAt,0,9,0", "$fireAt,1,9", "$fireAt,1,9,0,1",
            "$fireAt,2,9,0", "$fireAt,2,9,0,7", "$fireAt,3,9,0,32", "$fireAt,4,9,0,2,30",
            "$fireAt,4,9,0,13,1",
        )
        val edit = record.edit()
        unreadable.forEachIndexed { index, value -> edit.putString("${910_100 + index}", value) }
        edit.putInt("910200", 1)
        assertTrue(edit.putLong("910016", fireAt).commit())

        assertEquals(listOf(ReminderRequest(910_016, tomorrow)), center().recordedRequests())
    }
}
