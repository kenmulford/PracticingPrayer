package com.multithreadedllc.prayercards.reminders

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.notification.StatusBarNotification
import com.multithreadedllc.prayercards.notifications.cancelReminderNotification
import com.multithreadedllc.prayercards.notifications.postReminderNotification
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRepeat
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import java.time.Instant
import java.time.YearMonth

private const val EXTRA_PRAYER_ID = "prayerId"

/** The prayer's ID and nothing else, so that an old alarm cannot show a card protected later. */
internal fun reminderAlarmIntent(context: Context, prayerId: Long): Intent =
    Intent(context, ReminderAlarmReceiver::class.java).putExtra(EXTRA_PRAYER_ID, prayerId)

/** The prayer that an alarm's intent names, or null when it names none. */
internal val Intent.reminderPrayerId: Long?
    get() = if (hasExtra(EXTRA_PRAYER_ID)) getLongExtra(EXTRA_PRAYER_ID, 0) else null

/** Keeps a record's backup alarm apart from each prayer's own, which an equal intent would replace. */
internal fun backupAlarmAction(recordName: String): String = "$recordName.backup"

/** Only where Android already allows them, because the app never asks for the access. */
private fun exactAlarmsAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

/** The fire time, frequency, hour and minute, and then the day that the frequency has, month first. */
private fun repeatEntry(fireAt: Long, repeat: ReminderRepeat): String {
    val day = when (repeat.frequency) {
        PrayerFrequency.Weekly, PrayerFrequency.Monthly -> listOf(repeat.day)
        PrayerFrequency.Yearly -> listOf(repeat.month, repeat.day)
        PrayerFrequency.OneTime, PrayerFrequency.Daily -> emptyList()
    }
    return (listOf(fireAt, repeat.frequency.rawValue, repeat.hour, repeat.minute) + day).joinToString(",")
}

/** What [repeatEntry] wrote, or null for text that is not that. */
private fun repeatingRequest(prayerId: Long, entry: String): ReminderRequest? {
    val numbers = entry.split(',').map { it.toLongOrNull() ?: return null }
    if (numbers.size < 4) return null
    val (fireAt, rawFrequency, hour, minute) = numbers
    val day = numbers.drop(4).map(Long::toInt)
    val frequency = PrayerFrequency.entries.firstOrNull { it.rawValue == rawFrequency } ?: return null
    val repeat = ReminderRepeat(frequency, hour.toInt(), minute.toInt())
    val resolved = when {
        frequency == PrayerFrequency.Daily && day.isEmpty() -> repeat
        frequency == PrayerFrequency.Weekly && day.size == 1 && day[0] in 0..6 -> repeat.copy(day = day[0])
        frequency == PrayerFrequency.Monthly && day.size == 1 && day[0] in 1..31 -> repeat.copy(day = day[0])
        // 2000 was a leap year, so February 29 is a date of it.
        frequency == PrayerFrequency.Yearly && day.size == 2 && isDate(2000, day[0], day[1]) ->
            repeat.copy(day = day[1], month = day[0])
        else -> return null
    }
    return ReminderRequest(prayerId, Instant.ofEpochMilli(fireAt), resolved)
}

private fun isDate(year: Int, month: Int, day: Int): Boolean =
    month in 1..12 && day in 1..YearMonth.of(year, month).lengthOfMonth()

/**
 * One alarm for each prayer, which [AlarmManager] keys by the prayer's ID, and its shown notification.
 * Android deletes exact alarms when their access is turned off, so one inexact backup for the whole
 * record waits at its earliest time, and the rebuild that it starts sets every alarm again.
 */
class SystemReminderCenter(
    private val context: Context,
    prayerIds: () -> List<Long>,
    private val recordName: String = "reminder_alarms",
    private val canScheduleExact: () -> Boolean = { exactAlarmsAllowed(context) },
    // A seam for a test, which cannot make Android's list hold on to a cancelled notification.
    private val activeNotifications: () -> Array<StatusBarNotification> = {
        context.getSystemService(NotificationManager::class.java).activeNotifications
    },
) : ReminderCenter {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val legacy = LegacyReminderCleanup(context, prayerIds)

    // Each alarm that was set, by prayer ID, because AlarmManager lists none: a Long of its fire time
    // when it fires once, which is also what an earlier version wrote for every alarm, and else text.
    private val record by lazy { context.getSharedPreferences(recordName, Context.MODE_PRIVATE) }

    override fun removeLegacyRequests() = legacy.run()

    // Synchronized with `add`, because an alarm set between the cancels and the clear would lose its
    // record, and turning notifications off removes the requests while a rebuild may still be adding.
    @Synchronized
    override fun removeAllPendingRequests() {
        record.all.keys.forEach { cancel(it.toLong()) }
        cancelBackup()
        check(record.edit().clear().commit()) { "The alarm record was not emptied" }
    }

    @Synchronized
    override fun add(request: ReminderRequest) {
        // Committed before the alarm is set, so that a process killed between the two leaves no
        // alarm that a later rebuild cannot find.
        val key = request.prayerId.toString()
        val fireAt = request.fireAt.toEpochMilli()
        val edit = record.edit()
        val repeat = request.repeat
        if (repeat == null) edit.putLong(key, fireAt) else edit.putString(key, repeatEntry(fireAt, repeat))
        check(edit.commit()) { "The alarm record was not written" }
        try {
            setAlarm(request)
        } catch (error: Exception) {
            // An alarm that is not set must not be posted later as a missed one.
            forget(request.prayerId)
            throw error
        }
        // Set here, ahead of any revocation, because turning "Alarms & reminders" off deletes the exact
        // alarms and sends the app nothing that it could set another one from.
        keepBackup()
    }

    override fun recordedRequests(): List<ReminderRequest> = record.all.mapNotNull { (prayerId, entry) ->
        when (entry) {
            is Long -> ReminderRequest(prayerId.toLong(), Instant.ofEpochMilli(entry))
            is String -> repeatingRequest(prayerId.toLong(), entry)
            else -> null
        }
    }

    override fun post(prayerId: Long, body: String) {
        postReminderNotification(context, prayerId, body)
        // A late alarm can still be pending, and with no record no rebuild would cancel it.
        cancel(prayerId)
        forget(prayerId)
    }

    // A reminder has no tag. The group's summary, and any that Android makes, is no prayer's.
    override fun shownReminders(): List<ShownReminder> = activeNotifications()
        .filter { it.tag == null && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        .map { shown ->
            val body = shown.notification.extras.getCharSequence(Notification.EXTRA_TEXT)
            ShownReminder(shown.id.toLong(), body?.toString())
        }

    override fun removeShown(prayerId: Long) =
        cancelReminderNotification(context, prayerId) { shownReminders().map { it.prayerId } }

    private fun cancel(prayerId: Long) {
        cancel(pendingIntent(prayerId, PendingIntent.FLAG_NO_CREATE))
    }

    private fun cancelBackup() {
        cancel(backupIntent(0, PendingIntent.FLAG_NO_CREATE))
    }

    private fun cancel(pending: PendingIntent?) {
        if (pending == null) return
        alarms.cancel(pending)
        pending.cancel()
    }

    private fun setAlarm(request: ReminderRequest) {
        val exact = canScheduleExact()
        val fireAt = request.fireAt.toEpochMilli()
        val pending = pendingIntent(request.prayerId, PendingIntent.FLAG_UPDATE_CURRENT)!!
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending)
        }
    }

    // Synchronized, because a backup set while `removeAllPendingRequests` runs would outlast it.
    @Synchronized
    private fun forget(prayerId: Long) {
        check(record.edit().remove(prayerId.toString()).commit()) { "The alarm record was not written" }
        keepBackup()
    }

    // Where exact alarms are not allowed the backup moves but is never made, so that a device that never
    // allowed them has one alarm for each reminder. One already pending is from while they were.
    private fun keepBackup() {
        val next = recordedRequests().minByOrNull { it.fireAt } ?: return cancelBackup()
        if (!canScheduleExact() && backupIntent(next.prayerId, PendingIntent.FLAG_NO_CREATE) == null) return
        val pending = backupIntent(next.prayerId, PendingIntent.FLAG_UPDATE_CURRENT)!!
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.fireAt.toEpochMilli(), pending)
    }

    private fun pendingIntent(prayerId: Long, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        prayerId.toInt(),
        reminderAlarmIntent(context, prayerId),
        flag or PendingIntent.FLAG_IMMUTABLE,
    )

    // The prayer is the one a delivery posts when there is no database to read.
    private fun backupIntent(prayerId: Long, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        0,
        reminderAlarmIntent(context, prayerId).setAction(backupAlarmAction(recordName)),
        flag or PendingIntent.FLAG_IMMUTABLE,
    )
}
