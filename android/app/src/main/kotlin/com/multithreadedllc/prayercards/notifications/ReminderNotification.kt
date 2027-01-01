package com.multithreadedllc.prayercards.notifications

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.multithreadedllc.prayercards.R

/**
 * Shows the prayer's reminder under its ID, as 1.7.2 did. Android drops it, without an error, while
 * notifications are not allowed.
 */
internal fun postReminderNotification(context: Context, prayerId: Long, body: String) {
    val notification = NotificationCompat.Builder(context, REMINDERS_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText(body)
        // The priority and the sound count only below Android 8, where there is no channel.
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setDefaults(NotificationCompat.DEFAULT_SOUND)
        .setContentIntent(reminderTapIntent(context, prayerId))
        .setAutoCancel(true)
        .build()
    context.getSystemService(NotificationManager::class.java).notify(prayerId.toInt(), notification)
}
