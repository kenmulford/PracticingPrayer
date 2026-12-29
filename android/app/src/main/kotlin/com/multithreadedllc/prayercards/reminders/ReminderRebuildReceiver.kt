package com.multithreadedllc.prayercards.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.multithreadedllc.prayercards.PracticingPrayerApplication

/**
 * Sets the alarms again after an update, with no screen open: 1.7.2's point at a receiver that the
 * update removed.
 */
class ReminderRebuildReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // Keeps the process alive until finish().
        val broadcast = goAsync()
        val services = (context.applicationContext as PracticingPrayerApplication).services
        services.rebuildRemindersAfterUpdate(broadcast::finish)
    }
}
