package com.multithreadedllc.prayercards.reminders

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.multithreadedllc.prayercards.PracticingPrayerApplication

private val rebuildActions = setOf(
    Intent.ACTION_MY_PACKAGE_REPLACED,
    Intent.ACTION_BOOT_COMPLETED,
    Intent.ACTION_TIME_CHANGED,
    Intent.ACTION_TIMEZONE_CHANGED,
    // Sent when the access is granted only, because Android stops the app as it revokes it.
    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
)

/**
 * Sets the alarms again with no screen open: after an update, which leaves 1.7.2's pointing at a
 * receiver that it removed, and after what Android drops or moves them for.
 */
class ReminderRebuildReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Keeps the process alive until finish().
        val broadcast = goAsync()
        handle(context, intent.action, broadcast::finish)
    }

    /** Apart from [onReceive], because only the system can send some of these broadcasts. */
    internal fun handle(context: Context, action: String?, finished: () -> Unit) {
        if (action !in rebuildActions) return finished()
        val services = (context.applicationContext as PracticingPrayerApplication).services
        services.rebuildRemindersAfterBroadcast(finished)
    }
}
