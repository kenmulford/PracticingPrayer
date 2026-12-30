package com.multithreadedllc.prayercards.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.R

/** The action of the intent that a tapped reminder sends the activity. */
internal const val ACTION_REMINDER_TAP = "com.multithreadedllc.prayercards.action.REMINDER_TAP"

/**
 * Shows the prayer's reminder under its ID, as 1.7.2 did. Android drops it, without an error, while
 * notifications are not allowed.
 */
internal fun postReminderNotification(context: Context, prayerId: Long, body: String) {
    val tap = Intent(context, MainActivity::class.java)
        .setAction(ACTION_REMINDER_TAP)
        // So that the running activity takes the tap, and no second one opens.
        .addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
    val notification = NotificationCompat.Builder(context, REMINDERS_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText(body)
        // The priority and the sound count only below Android 8, where there is no channel.
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setDefaults(NotificationCompat.DEFAULT_SOUND)
        .setContentIntent(PendingIntent.getActivity(context, 0, tap, PendingIntent.FLAG_IMMUTABLE))
        .setAutoCancel(true)
        .build()
    context.getSystemService(NotificationManager::class.java).notify(prayerId.toInt(), notification)
}
