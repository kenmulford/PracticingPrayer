package com.multithreadedllc.prayercards.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.multithreadedllc.prayercards.MainActivity

private const val EXTRA_REMINDER_TAP = "com.multithreadedllc.prayercards.extra.REMINDER_TAP"
private const val EXTRA_TAPPED_PRAYER_ID = "com.multithreadedllc.prayercards.extra.TAPPED_PRAYER_ID"

internal val Intent.isReminderTap: Boolean get() = getBooleanExtra(EXTRA_REMINDER_TAP, false)

/** Null for the tap of a notification that was posted without it. */
internal val Intent.tappedPrayerId: Long?
    get() = if (hasExtra(EXTRA_TAPPED_PRAYER_ID)) getLongExtra(EXTRA_TAPPED_PRAYER_ID, 0) else null

/** What a tap on the notification of [prayerId]'s reminder sends. */
internal fun reminderTapIntent(context: Context, prayerId: Long): PendingIntent =
    // Extras do not tell two PendingIntents apart, and the request code does. With one code for all, every
    // notification would open the prayer of the one posted last.
    pendingTap(context, prayerId.toInt(), tapIntent(context).putExtra(EXTRA_TAPPED_PRAYER_ID, prayerId))

/** What a tap on the group of reminders sends, which names no prayer. */
internal fun reminderGroupTapIntent(context: Context): PendingIntent =
    // No prayer has the code 0, because IDs start at 1, so this rewrites no reminder's intent.
    pendingTap(context, 0, tapIntent(context))

private fun tapIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
    // So that the running activity takes the tap. singleTop alone opens a second one when another
    // activity, as a file picker, is on top of it.
    .addFlags(
        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP,
    )
    .putExtra(EXTRA_REMINDER_TAP, true)

private fun pendingTap(context: Context, requestCode: Int, intent: Intent): PendingIntent =
    PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
