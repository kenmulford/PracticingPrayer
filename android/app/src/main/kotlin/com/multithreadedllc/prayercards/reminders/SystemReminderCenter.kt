package com.multithreadedllc.prayercards.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.multithreadedllc.prayercards.notifications.postReminderNotification
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import java.time.Instant

private const val EXTRA_PRAYER_ID = "prayerId"

/** The prayer's ID and nothing else, so that an old alarm cannot show a card protected later. */
internal fun reminderAlarmIntent(context: Context, prayerId: Long): Intent =
    Intent(context, ReminderAlarmReceiver::class.java).putExtra(EXTRA_PRAYER_ID, prayerId)

/** The prayer that an alarm's intent names, or null when it names none. */
internal val Intent.reminderPrayerId: Long?
    get() = if (hasExtra(EXTRA_PRAYER_ID)) getLongExtra(EXTRA_PRAYER_ID, 0) else null

/** Only where Android already allows them, because the app never asks for the access. */
private fun exactAlarmsAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

/** One alarm for each prayer, which [AlarmManager] keys by the prayer's ID, and its notification. */
class SystemReminderCenter(
    private val context: Context,
    prayerIds: () -> List<Long>,
    private val recordName: String = "reminder_alarms",
    private val canScheduleExact: () -> Boolean = { exactAlarmsAllowed(context) },
) : ReminderCenter {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val legacy = LegacyReminderCleanup(context, prayerIds)

    // The fire time of each alarm that was set, by prayer ID, because AlarmManager lists no alarm.
    private val record by lazy { context.getSharedPreferences(recordName, Context.MODE_PRIVATE) }

    override fun removeLegacyRequests() = legacy.run()

    // Synchronized with `add`, because an alarm set between the cancels and the clear would lose its
    // record, and turning notifications off removes the requests while a rebuild may still be adding.
    @Synchronized
    override fun removeAllPendingRequests() {
        record.all.keys.forEach { cancel(it.toLong()) }
        check(record.edit().clear().commit()) { "The alarm record was not emptied" }
    }

    @Synchronized
    override fun add(request: ReminderRequest) {
        // Committed before the alarm is set, so that a process killed between the two leaves no
        // alarm that a later rebuild cannot find.
        check(record.edit().putLong(request.prayerId.toString(), request.fireAt.toEpochMilli()).commit()) {
            "The alarm record was not written"
        }
        try {
            setAlarm(request)
        } catch (error: Exception) {
            // An alarm that is not set must not be posted later as a missed one.
            forget(request.prayerId)
            throw error
        }
    }

    override fun recordedRequests(): List<ReminderRequest> = record.all.mapNotNull { (prayerId, fireAt) ->
        (fireAt as? Long)?.let { ReminderRequest(prayerId.toLong(), Instant.ofEpochMilli(it)) }
    }

    override fun post(prayerId: Long, body: String) {
        postReminderNotification(context, prayerId, body)
        // A late alarm can still be pending, and with no record no rebuild would cancel it.
        cancel(prayerId)
        forget(prayerId)
    }

    private fun cancel(prayerId: Long) {
        val pending = pendingIntent(prayerId, PendingIntent.FLAG_NO_CREATE) ?: return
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

    private fun forget(prayerId: Long) {
        check(record.edit().remove(prayerId.toString()).commit()) { "The alarm record was not written" }
    }

    private fun pendingIntent(prayerId: Long, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        prayerId.toInt(),
        reminderAlarmIntent(context, prayerId),
        flag or PendingIntent.FLAG_IMMUTABLE,
    )
}
