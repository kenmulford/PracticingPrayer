package com.multithreadedllc.prayercards.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Where an alarm goes when it fires. It shows nothing. */
class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
