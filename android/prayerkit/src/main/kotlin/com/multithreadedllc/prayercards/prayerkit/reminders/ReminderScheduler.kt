package com.multithreadedllc.prayercards.prayerkit.reminders

import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import java.time.Instant
import java.time.ZoneId
import java.util.logging.Logger

/**
 * Rebuilds the pending alarms from the database; safe to run on every launch. Every call blocks,
 * and the caller runs one rebuild at a time.
 */
class ReminderScheduler(
    private val database: PrayerDatabase,
    private val preferences: AppPreferences,
    private val center: ReminderCenter,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val log: (String) -> Unit = ::logError,
) {
    fun reconcile(now: Instant) {
        // The whole plan first, so that a failed read leaves every pending alarm, 1.7.2's
        // included, and the next rebuild starts again.
        val requests = pendingRequests(now)
        // Also with AllowNotifications off, so that no 1.7.2 leftover survives that rebuild.
        if (!preferences.nativeRemindersMigrated) clearLegacyRequests()
        center.removeAllPendingRequests()
        for (request in requests) {
            try {
                center.add(request)
            } catch (error: Exception) {
                logFailure("Scheduling prayer ${request.prayerId}", error)
            }
        }
    }

    /** What [reconcile] would add at [now], soonest first, without any write. */
    fun pendingRequests(now: Instant): List<ReminderRequest> {
        if (!preferences.allowNotifications) return emptyList()
        return notifyingPrayers()
            .mapNotNull { request(it, now) }
            .sortedWith(compareBy(ReminderRequest::fireAt, ReminderRequest::prayerId))
    }

    private fun clearLegacyRequests() {
        try {
            center.removeLegacyRequests()
            preferences.nativeRemindersMigrated = true
        } catch (error: Exception) {
            // The rebuild goes on, so that the person still gets reminders.
            logFailure("Clearing the 1.7.2 reminders", error)
        }
    }

    // Protection is not read, because a request shows nothing of its prayer.
    private fun notifyingPrayers(): List<PrayerRequestRecord> {
        val archivedBoxId = preferences.archivedFolderId
        return database.read { connection ->
            // Filtered here, so that a row no alarm needs is never decoded and cannot stop the plan.
            // 1.6.0 to 1.6.2 made no NotifyDate column: a record reads the first column of a name,
            // so the appended NULL counts only where `*` holds none.
            val records = connection
                .prepare(
                    "SELECT *, NULL AS NotifyDate FROM ${PrayerRequestRecord.databaseTableName} " +
                        "WHERE CanNotify != 0 AND IFNULL(IsAnswered, 0) = 0",
                )
                .use { row -> buildList { while (row.step()) add(PrayerRequestRecord(row)) } }
            // Named by the archived cards, so that a prayer whose card row is missing still counts.
            val archivedCardIds = if (archivedBoxId == 0) {
                emptySet()
            } else {
                connection.prepare("SELECT Id FROM PrayerCard WHERE BoxId = ?").use { row ->
                    row.bindInt(1, archivedBoxId)
                    buildSet { while (row.step()) add(row.getLong(0)) }
                }
            }
            records.filter { it.prayerCardId !in archivedCardIds }
        }
    }

    private fun request(record: PrayerRequestRecord, now: Instant): ReminderRequest? = try {
        val hour = record.notifyHour?.toInt() ?: preferences.defaultNotifyHour
        val minute = record.notifyMinute?.toInt() ?: preferences.defaultNotifyMinute
        ReminderTrigger.nextFire(record, hour, minute, now, zone)?.let { ReminderRequest(record.id, it) }
    } catch (error: Exception) {
        logFailure("Scheduling prayer ${record.id}", error)
        null
    }

    // The class only, because an exception's message can quote a prayer.
    private fun logFailure(step: String, error: Exception) =
        log("$step failed: ${error.javaClass.simpleName}")

    companion object {
        fun logError(message: String) =
            Logger.getLogger("PrayerKit.Reminders").severe(message)
    }
}
