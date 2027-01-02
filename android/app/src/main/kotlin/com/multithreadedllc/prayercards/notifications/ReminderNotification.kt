package com.multithreadedllc.prayercards.notifications

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.multithreadedllc.prayercards.R

// One key for every reminder. With none, Android groups them under a summary of its own, whose tap is not a
// reminder tap.
private const val REMINDERS_GROUP_KEY = "com.multithreadedllc.prayercards.REMINDERS"

// A reminder has its prayer's ID and no tag, so no reminder replaces a notification that has one.
private const val SUMMARY_TAG = "reminder_group"
private const val SUMMARY_ID = 0

/**
 * Shows the prayer's reminder under its ID, as 1.7.2 did, and the summary of the reminders' group. Android
 * drops both, without an error, while notifications are not allowed.
 */
internal fun postReminderNotification(context: Context, prayerId: Long, body: String) {
    val reminder = groupedNotification(context)
        .setContentText(body)
        .setDefaults(NotificationCompat.DEFAULT_SOUND)
        .setContentIntent(reminderTapIntent(context, prayerId))
        .build()
    // Android shows it only around two or more reminders. It has no text, so that it names no prayer.
    val summary = groupedNotification(context)
        .setGroupSummary(true)
        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
        .setContentIntent(reminderGroupTapIntent(context))
        .build()
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.notify(prayerId.toInt(), reminder)
    manager.notify(SUMMARY_TAG, SUMMARY_ID, summary)
}

/**
 * Takes the reminders' summary away, which Android keeps when the app cancels the last reminder. Android
 * cancels with it every reminder still in its group.
 */
internal fun cancelReminderSummary(context: Context) {
    context.getSystemService(NotificationManager::class.java).cancel(SUMMARY_TAG, SUMMARY_ID)
}

private fun groupedNotification(context: Context) =
    NotificationCompat.Builder(context, REMINDERS_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.app_name))
        // The priority and the sound count only below Android 8, where there is no channel.
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setGroup(REMINDERS_GROUP_KEY)
        .setAutoCancel(true)
