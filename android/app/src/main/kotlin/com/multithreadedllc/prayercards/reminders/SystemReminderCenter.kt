package com.multithreadedllc.prayercards.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest

/** The prayer's ID and nothing else, so that an old alarm cannot show a card protected later. */
internal fun reminderAlarmIntent(context: Context, prayerId: Long): Intent =
    Intent(context, ReminderAlarmReceiver::class.java).putExtra("prayerId", prayerId)

/** One inexact alarm for each prayer, which [AlarmManager] keys by the prayer's ID. */
class SystemReminderCenter(
    private val context: Context,
    prayerIds: () -> List<Long>,
    private val recordName: String = "reminder_alarms",
) : ReminderCenter {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val legacy = LegacyReminderCleanup(context, prayerIds)

    // The IDs that were set, because AlarmManager lists no alarm.
    private val record by lazy { context.getSharedPreferences(recordName, Context.MODE_PRIVATE) }

    override fun removeLegacyRequests() = legacy.run()

    override fun removeAllPendingRequests() {
        for (prayerId in record.all.keys) {
            val pending = pendingIntent(prayerId.toLong(), PendingIntent.FLAG_NO_CREATE) ?: continue
            alarms.cancel(pending)
            pending.cancel()
        }
        check(record.edit().clear().commit()) { "The alarm record was not emptied" }
    }

    override fun add(request: ReminderRequest) {
        // Committed before the alarm is set, so that a process killed between the two leaves no
        // alarm that a later rebuild cannot find.
        check(record.edit().putBoolean(request.prayerId.toString(), true).commit()) {
            "The alarm record was not written"
        }
        alarms.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            request.fireAt.toEpochMilli(),
            pendingIntent(request.prayerId, PendingIntent.FLAG_UPDATE_CURRENT)!!,
        )
    }

    private fun pendingIntent(prayerId: Long, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        prayerId.toInt(),
        reminderAlarmIntent(context, prayerId),
        flag or PendingIntent.FLAG_IMMUTABLE,
    )
}
