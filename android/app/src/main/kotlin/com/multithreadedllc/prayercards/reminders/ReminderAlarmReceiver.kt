package com.multithreadedllc.prayercards.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.PracticingPrayerApplication

/**
 * Where an alarm goes when it fires. The rebuild posts what is due, so that an alarm and any other
 * rebuild cannot post one due time twice.
 */
class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Keeps the process alive until finish().
        val broadcast = goAsync()
        val services = (context.applicationContext as PracticingPrayerApplication).services
        handle(services, intent.reminderPrayerId, broadcast::finish)
    }

    /** Apart from [onReceive], so that a test passes its own [services]. */
    internal fun handle(services: AppServices, prayerId: Long?, finished: () -> Unit) {
        services.rebuildRemindersAfterAlarm(prayerId, finished)
    }
}
