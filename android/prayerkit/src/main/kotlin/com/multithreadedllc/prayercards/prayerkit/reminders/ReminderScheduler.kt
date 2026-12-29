package com.multithreadedllc.prayercards.prayerkit.reminders

import androidx.sqlite.SQLiteConnection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.execute
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.logging.Logger

/**
 * Rebuilds the pending alarms and the Recently Notified links from the database; safe to run on
 * every launch. Every call blocks, and the caller runs one rebuild at a time.
 */
class ReminderScheduler(
    private val database: PrayerDatabase,
    private val preferences: AppPreferences,
    private val center: ReminderCenter,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val log: (String) -> Unit = ::logError,
) {
    fun reconcile(now: Instant) {
        // The read and the whole plan first, so that a failed read leaves every pending alarm,
        // 1.7.2's included, and the next rebuild starts again.
        val records = notifyingPrayers()
        // Also with AllowNotifications off, because the tag lists the due prayers in the app.
        recomputeRecentlyNotified(records, now)
        val requests = plan(records, now)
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
        // Before the read, so that a plan with notifications off cannot fail on it.
        if (!preferences.allowNotifications) return emptyList()
        return plan(notifyingPrayers(), now)
    }

    /**
     * The text of the prayer's reminder, or null when it gets none. Read when the alarm fires, so
     * that protection set since is seen. A failed read throws, so that no title is shown.
     */
    fun notificationBody(prayerId: Long): String? {
        val archivedBoxId = preferences.archivedFolderId
        return database.read { connection ->
            val record = notifyingRecords(connection, "AND Id = ?", prayerId).firstOrNull()
                ?: return@read null
            val card = PrayerCardRecord.fetch(connection, record.prayerCardId)
            if (archivedBoxId != 0 && card?.boxId == archivedBoxId.toLong()) return@read null
            val blocked = ProtectionPolicy.blockedCardIds(
                cards = listOfNotNull(card),
                boxes = CardBoxRecord.fetchAll(connection),
                isSessionUnlocked = false,
            )
            if (record.prayerCardId in blocked) protectedBody else record.title
        }
    }

    private fun plan(records: List<PrayerRequestRecord>, now: Instant): List<ReminderRequest> {
        if (!preferences.allowNotifications) return emptyList()
        return records
            .mapNotNull { request(it, now) }
            .sortedWith(compareBy(ReminderRequest::fireAt, ReminderRequest::prayerId))
    }

    // One transaction, so that a failure keeps the links as they were.
    private fun recomputeRecentlyNotified(records: List<PrayerRequestRecord>, now: Instant) {
        try {
            database.write { connection ->
                val tagId = TagStore.recentlyNotifiedId(connection) ?: return@write
                val ids = ReminderTrigger.recentlyNotifiedIds(
                    records,
                    preferences.defaultNotifyHour,
                    preferences.defaultNotifyMinute,
                    now,
                    zone,
                    lastPrayedTicks(connection),
                )
                connection.execute("DELETE FROM PrayerCardTag WHERE PrayerTagId = ?", listOf(tagId))
                val createdAt = LocalDateTime.ofInstant(now, zone).ticks
                for (id in ids) {
                    connection.execute(
                        "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) " +
                            "VALUES (0, ?, ?, ?)",
                        listOf(tagId, id, createdAt),
                    )
                }
            }
        } catch (error: Exception) {
            logFailure("Recently Notified recompute", error)
        }
    }

    private fun lastPrayedTicks(connection: SQLiteConnection): Map<Long, Long> = connection.prepare(
        "SELECT PrayerId, MAX(InteractionAt) FROM PrayerInteraction " +
            "WHERE InteractionType = 'Prayed' GROUP BY PrayerId",
    ).use { row ->
        buildMap {
            while (row.step()) {
                if (!row.isNull(0) && !row.isNull(1)) put(row.getLong(0), row.getLong(1))
            }
        }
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
            val records = notifyingRecords(connection)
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

    // Filtered here, so that a row no alarm needs is never decoded and cannot stop the plan.
    // 1.6.0 to 1.6.2 made no NotifyDate column: a record reads the first column of a name,
    // so the appended NULL counts only where `*` holds none.
    private fun notifyingRecords(
        connection: SQLiteConnection,
        condition: String = "",
        vararg values: Long,
    ): List<PrayerRequestRecord> = connection
        .prepare(
            "SELECT *, NULL AS NotifyDate FROM ${PrayerRequestRecord.databaseTableName} " +
                "WHERE CanNotify != 0 AND IFNULL(IsAnswered, 0) = 0 $condition",
        )
        .use { row ->
            values.forEachIndexed { index, value -> row.bindLong(index + 1, value) }
            buildList { while (row.step()) add(PrayerRequestRecord(row)) }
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
        const val protectedBody = "Time to pray"

        fun logError(message: String) =
            Logger.getLogger("PrayerKit.Reminders").severe(message)
    }
}
