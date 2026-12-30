package com.multithreadedllc.prayercards.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** The preferences file of 1.7.2's notification plugin, and its two lists. */
private const val PLUGIN_STORE = "plugin.LocalNotification.NotificationRepository"
private val STORED_LISTS = listOf("PendingList", "DeliveredList")

internal const val LEGACY_ALARM_RECEIVER = "plugin.LocalNotification.ScheduledAlarmReceiver"

// A monthly reminder of 1.7.2 had one alarm for each month (LocalNotificationCenterWrapper.cs).
private const val MONTHLY_ID_OFFSET = 1_000_000
private const val MONTHLY_ALARMS = 12

/** Android matches a pending intent on its flags, and the plugin set `FLAG_IMMUTABLE` only from API 31. */
internal fun legacyAlarmFlags(sdk: Int): Int =
    if (sdk >= Build.VERSION_CODES.S) {
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
    } else {
        PendingIntent.FLAG_NO_CREATE
    }

/**
 * Cancels the alarms 1.7.2 left pending and removes the plugin's lists of them. [run] blocks, and
 * throws when it could not finish, after cancelling what it could.
 */
class LegacyReminderCleanup(
    private val context: Context,
    private val prayerIds: () -> List<Long>,
    private val storeName: String = PLUGIN_STORE,
    private val cancelUnknownAlarms: Boolean = true,
) {
    fun run() {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val store = context.getSharedPreferences(storeName, Context.MODE_PRIVATE)
        val ids = STORED_LISTS.flatMapTo(mutableSetOf()) { notificationIds(store.all[it] as? String) }
        try {
            // The database too, because the plugin drops an alarm from its lists before the alarm is gone.
            for (prayerId in prayerIds()) {
                ids.add(prayerId.toInt())
                repeat(MONTHLY_ALARMS) { ids.add((MONTHLY_ID_OFFSET + prayerId * 100 + it).toInt()) }
            }
        } finally {
            // Also after a failed read, which must not leave an alarm that needs no read to find.
            cancel(alarms, ids)
        }
        // Not reached after a failed read, so that the lists are there for the next run.
        // Only where there is a list to remove, because a commit creates a file that is absent.
        if (STORED_LISTS.any(store::contains)) {
            val editor = store.edit()
            STORED_LISTS.forEach(editor::remove)
            check(editor.commit()) { "The stored reminder lists were not removed" }
        }
    }

    private fun cancel(alarms: AlarmManager, ids: Set<Int>) {
        val intent = Intent().setClassName(context.packageName, LEGACY_ALARM_RECEIVER)
        val flags = legacyAlarmFlags(Build.VERSION.SDK_INT)
        for (id in ids) {
            val pending = PendingIntent.getBroadcast(context, id, intent, flags) ?: continue
            alarms.cancel(pending)
            pending.cancel()
        }
        if (cancelUnknownAlarms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            alarms.cancelAll()
        }
    }

    /** The IDs of a stored list, and none where the list is absent or is not JSON. */
    private fun notificationIds(list: String?): List<Int> {
        if (list == null) return emptyList()
        val parsed: JsonElement = try {
            Json.parseToJsonElement(list)
        } catch (error: IllegalArgumentException) {
            return emptyList()
        }
        return (parsed as? JsonArray).orEmpty().mapNotNull {
            ((it as? JsonObject)?.get("NotificationId") as? JsonPrimitive)?.intOrNull
        }
    }
}
