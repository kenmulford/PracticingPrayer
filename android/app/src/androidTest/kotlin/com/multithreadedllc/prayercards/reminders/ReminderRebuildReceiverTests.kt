package com.multithreadedllc.prayercards.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.PracticingPrayerApplication
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.shell
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 60_000L
private const val THREE_DAYS_MILLIS = 3 * 24 * 60 * 60 * 1000L
private val REMINDER_TIME = LocalTime.of(9, 17)

/**
 * What sets the alarms again with no screen open, through the app's own database and record. The
 * system sends the time and time zone broadcasts here. Only it can send the restart and exact alarm
 * ones, so those go straight to the receiver.
 */
@RunWith(AndroidJUnit4::class)
class ReminderRebuildReceiverTests {
    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val packageName = context.packageName
    private val services = (context.applicationContext as PracticingPrayerApplication).services

    // Under the app's own record name, which the receiver's rebuild writes.
    private val center = SystemReminderCenter(context, prayerIds = { emptyList() })

    private val prayers = mutableListOf<Long>()
    private val cards = mutableListOf<Long>()

    private fun Job.await() = runBlocking { withTimeout(TIMEOUT_MILLIS) { join() } }

    /** A prayer of the test's own on a card of its own, with a daily reminder and no alarm yet. */
    private fun seed(): Long {
        val database = checkNotNull(services.database)
        val now = LocalDateTime.now()
        val card = CardMutations(database, services.preferences)
            .create(CardDraft("Card ${testName.methodName}"), now)
            .id
        cards += card
        val reminder = PrayerReminder(
            canNotify = true,
            frequency = PrayerFrequency.Daily,
            hour = REMINDER_TIME.hour.toLong(),
            minute = REMINDER_TIME.minute.toLong(),
        )
        val draft = PrayerDraft(card, "Heal ${testName.methodName}", reminder = reminder)
        return PrayerStore(database).create(draft, now).also { prayers += it }
    }

    private fun nextReminder(zone: ZoneId = ZoneId.systemDefault()): Instant {
        val today = LocalDate.now(zone).atTime(REMINDER_TIME).atZone(zone)
        return (if (today.toInstant() > Instant.now()) today else today.plusDays(1)).toInstant()
    }

    private fun awaitAlarm(prayerId: Long, expected: () -> Instant) {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MILLIS
        var recorded: Instant? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            recorded = center.recordedRequests().firstOrNull { it.prayerId == prayerId }?.fireAt
            val millis = expected().toEpochMilli()
            if (recorded?.toEpochMilli() == millis && isPending(millis)) return
            Thread.sleep(500)
        }
        throw AssertionError("no alarm for ${expected()}, and the record holds $recorded")
    }

    private fun isPending(fireAtMillis: Long) =
        pendingAlarms(ReminderAlarmReceiver::class.java.name).any { it.fireAtMillis == fireAtMillis }

    private fun handle(action: String) {
        val finished = CountDownLatch(1)
        ReminderRebuildReceiver().handle(context, action) { finished.countDown() }
        assertTrue("$action did not finish", finished.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
    }

    @Before
    fun allowRemindersAndLetTheLaunchRebuildFinish() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        allowExactAlarms()
        services.openIfNeeded().await()
        services.preferences.allowNotifications = true
    }

    @After
    fun removeWhatTheTestMade() {
        val database = checkNotNull(services.database)
        val notifications = context.getSystemService(NotificationManager::class.java)
        for (prayerId in prayers) {
            notifications.cancel(prayerId.toInt())
            PrayerStore(database).delete(prayerId)
        }
        database.write { connection -> cards.forEach { connection.execSQL("DELETE FROM PrayerCard WHERE Id = $it") } }
        services.reconcileReminders().await()
    }

    @Test
    fun eachRebuildBroadcastReachesTheReceiverWhichIsNotExported() {
        listOf(
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        ).forEach { action ->
            val matches = context.packageManager.queryBroadcastReceivers(Intent(action).setPackage(packageName), 0)

            assertEquals(
                action,
                listOf("$packageName.reminders.ReminderRebuildReceiver"),
                matches.map { it.activityInfo.name },
            )
            assertFalse(action, matches.single().activityInfo.exported)
        }
    }

    @Test
    fun aRestartSetsTheAlarmAgain() {
        val prayerId = seed()

        handle(Intent.ACTION_BOOT_COMPLETED)

        awaitAlarm(prayerId) { nextReminder() }
    }

    @Test
    fun anExactAlarmGrantSetsTheAlarmAgain() {
        val prayerId = seed()

        handle(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)

        awaitAlarm(prayerId) { nextReminder() }
    }

    @Test
    fun anyOtherActionFinishesAndSetsNoAlarm() {
        val prayerId = seed()

        handle(Intent.ACTION_POWER_CONNECTED)

        assertTrue(center.recordedRequests().none { it.prayerId == prayerId })
    }

    @Test
    fun aSetTimeMovesTheAlarmToTheNewTimesNextOne() {
        val prayerId = seed()
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        try {
            // Back, so that no alarm of another test comes due.
            shell("cmd alarm set-time ${wall - THREE_DAYS_MILLIS}")

            awaitAlarm(prayerId) { nextReminder() }
        } finally {
            shell("cmd alarm set-time ${wall + SystemClock.elapsedRealtime() - elapsed}")
            awaitBroadcasts()
        }
        awaitAlarm(prayerId) { nextReminder() }
    }

    @Test
    fun aNewTimeZoneMovesTheAlarmInTheRunningProcess() {
        val prayerId = seed()
        val original = TimeZone.getDefault().id
        // Half an hour off the whole hours, so that the alarm's instant moves from nearly any zone.
        val changed = if (original == "Asia/Kolkata") "Australia/Adelaide" else "Asia/Kolkata"
        try {
            shell("cmd alarm set-timezone $changed")

            awaitAlarm(prayerId) { nextReminder(ZoneId.of(changed)) }
        } finally {
            shell("cmd alarm set-timezone $original")
            awaitBroadcasts()
        }
        awaitAlarm(prayerId) { nextReminder(ZoneId.of(original)) }
    }
}
