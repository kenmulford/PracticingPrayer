package com.multithreadedllc.prayercards.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.multithreadedllc.prayercards.MainActivity

private const val EXTRA_REMINDER_TAP = "com.multithreadedllc.prayercards.extra.REMINDER_TAP"

internal val Intent.isReminderTap: Boolean get() = getBooleanExtra(EXTRA_REMINDER_TAP, false)

/** What a tap on a reminder's notification sends. */
internal fun reminderTapIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java)
        // So that the running activity takes the tap. singleTop alone opens a second one when another
        // activity, as a file picker, is on top of it.
        .addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
        .putExtra(EXTRA_REMINDER_TAP, true)
    return PendingIntent.getActivity(
        context,
        0,
        intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
