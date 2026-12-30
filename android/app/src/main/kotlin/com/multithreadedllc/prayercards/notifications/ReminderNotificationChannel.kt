package com.multithreadedllc.prayercards.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.multithreadedllc.prayercards.R

// 1.7.2's channel ID. Android keys each person's sound and importance choices to it.
internal const val REMINDERS_CHANNEL_ID = "prayer_reminders"

/**
 * Safe on every launch, because Android keeps the importance and sound of a channel that already
 * exists. [channelId] is for tests, which cannot reset the real channel.
 */
fun createReminderNotificationChannel(context: Context, channelId: String = REMINDERS_CHANNEL_ID) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val channel = NotificationChannel(
        channelId,
        context.getString(R.string.reminder_channel_name),
        NotificationManager.IMPORTANCE_HIGH,
    )
    channel.description = context.getString(R.string.reminder_channel_description)
    channel.enableVibration(true)
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}
