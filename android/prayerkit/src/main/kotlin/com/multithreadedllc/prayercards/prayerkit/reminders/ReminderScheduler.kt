package com.multithreadedllc.prayercards.prayerkit.reminders

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.RecordDecodingError
import com.multithreadedllc.prayercards.prayerkit.data.execute
import com.multithreadedllc.prayercards.prayerkit.data.long
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.logging.Logger

/**
 * Posts the reminders that came due, removes the shown ones that no longer match their prayers, and
 * rebuilds the pending alarms and the Recently Notified links from the database; safe to run on every
 * launch. Every call blocks, and the caller runs one rebuild at a time.
 */
class ReminderScheduler(
    private val database: PrayerDatabase,
    private val preferences: AppPreferences,
    private val center: ReminderCenter,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val log: (String) -> Unit = ::logError,
) {
    fun reconcile(now: Instant) {
        if (!preferences.allowNotifications) {
            // Before the read, so that a failed read leaves no alarm of a reminder turned off.
            removePendingRequests()
            // Still recomputed, because the tag lists the due prayers in the app.
            recomputeRecentlyNotified(notifyingPrayers(), now)
            return
        }
        // Every read and the whole plan first, so that a failed read with notifications on posts
        // nothing and leaves every pending alarm, 1.7.2's included, and the next rebuild starts again.
        val records = notifyingPrayers()
        recomputeRecentlyNotified(records, now)
        val requests = plan(records, now)
        val due = dueReminders(now)
        // Before the due ones are posted, so that a fresh post is never judged by an old text.
        for (prayerId in staleReminders()) removeShown(prayerId)
        // Before the removal, which forgets the alarms that came due.
        for ((prayerId, body) in due) post(center, prayerId, body, log)
        removePendingRequests()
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
            val record = queryNotifying(connection, "AND Id = ?", prayerId) { row ->
                if (row.step()) PrayerRequestRecord(row) else null
            } ?: return@read null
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
            .sortedWith(soonestFirst)
    }

    /** The prayer and text of each alarm that came due in the last 24 hours and was not posted. */
    private fun dueReminders(now: Instant): List<Pair<Long, String>> = center.recordedRequests()
        .filter { isDue(it, now) }
        .sortedWith(soonestFirst)
        .mapNotNull { dueReminder(it.prayerId) }

    // A damaged record posts no text, and does not stop every other reminder.
    private fun dueReminder(prayerId: Long): Pair<Long, String>? = try {
        notificationBody(prayerId)?.let { prayerId to it }
    } catch (error: RecordDecodingError) {
        logFailure("Reading prayer $prayerId", error)
        null
    }

    // A shown notification keeps its text until it is taken away, so it can name a prayer protected or
    // removed since. Every one is read before any is removed, so that a failed read removes none.
    private fun staleReminders(): List<Long> = shownReminders().filter(::isStale).map { it.prayerId }

    private fun shownReminders(): List<ShownReminder> = try {
        center.shownReminders()
    } catch (error: Exception) {
        logFailure("Listing the shown reminders", error)
        emptyList()
    }

    // A Time to pray text names nothing, so it stays as long as its prayer gets a reminder.
    private fun isStale(shown: ShownReminder): Boolean = try {
        val body = notificationBody(shown.prayerId)
        body == null || (shown.body != body && shown.body != protectedBody)
    } catch (error: RecordDecodingError) {
        logFailure("Reading prayer ${shown.prayerId}", error)
        true
    }

    private fun removeShown(prayerId: Long) {
        try {
            center.removeShown(prayerId)
        } catch (error: Exception) {
            logFailure("Removing the notification of prayer $prayerId", error)
        }
    }

    // One transaction, so that a failure keeps the links as they were.
    private fun recomputeRecentlyNotified(records: List<PrayerRequestRecord>, now: Instant) {
        try {
            // Before the write, so that a database without the tag still keeps the set times.
            val setTicks = reminderSetTicks(records)
            database.write { connection ->
                val tagId = TagStore.recentlyNotifiedId(connection) ?: return@write
                val ids = ReminderTrigger.recentlyNotifiedIds(
                    records,
                    preferences.defaultNotifyHour,
                    preferences.defaultNotifyMinute,
                    now,
                    zone,
                    lastPrayedTicks(connection),
                    setTicks,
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

    // The database holds only a prayer's last edit, which a later title change moves past a fire that
    // did happen, so the edit time is kept from the first rebuild that sees each schedule.
    private fun reminderSetTicks(records: List<PrayerRequestRecord>): Map<Long, Long> {
        val stored = preferences.reminderSetTicks
        val keys = records.associate { it.id to scheduleKey(it) }
        val kept = records.associate {
            val key = keys.getValue(it.id)
            key to (stored[key] ?: it.updatedAtTicks)
        }
        // Only a change is written, so that a rebuild with no reminder on leaves the settings alone.
        if (kept != stored) preferences.reminderSetTicks = kept
        return keys.mapValues { (_, key) -> kept.getValue(key) }
    }

    private fun scheduleKey(record: PrayerRequestRecord): String {
        val frequency = record.prayerFrequency
        // Only these two are dated, so a date left behind on another does not set it again.
        val dated = frequency == PrayerFrequency.OneTime || frequency == PrayerFrequency.Yearly
        val schedule = listOf(
            record.notifyDayOfWeek,
            record.notifyDayOfMonth,
            record.notifyHour,
            record.notifyMinute,
            record.notifyDateTicks.takeIf { dated },
        ).joinToString(",") { it?.toString().orEmpty() }
        return "${record.id}:${frequency.rawValue}:$schedule"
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

    private fun removePendingRequests() {
        if (!preferences.nativeRemindersMigrated) clearLegacyRequests()
        center.removeAllPendingRequests()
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
            val records = queryNotifying(connection) { row ->
                requireDecodedColumns(row)
                buildList { while (row.step()) decodeOrSkip(row)?.let { add(it) } }
            }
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
    private fun <T> queryNotifying(
        connection: SQLiteConnection,
        condition: String = "",
        vararg values: Long,
        block: (SQLiteStatement) -> T,
    ): T = connection
        .prepare(
            "SELECT *, NULL AS NotifyDate FROM ${PrayerRequestRecord.databaseTableName} " +
                "WHERE CanNotify != 0 AND IFNULL(IsAnswered, 0) = 0 $condition",
        )
        .use { row ->
            values.forEachIndexed { index, value -> row.bindLong(index + 1, value) }
            block(row)
        }

    // A missing column fails every row, and skipping every row would remove every alarm.
    private fun requireDecodedColumns(row: SQLiteStatement) {
        val found = List(row.getColumnCount()) { row.getColumnName(it) }
        for (column in decodedColumns) {
            if (found.none { it.equals(column, ignoreCase = true) }) {
                throw RecordDecodingError.InvalidValue(PrayerRequestRecord.databaseTableName, column)
            }
        }
    }

    // A damaged prayer is left out, so that it does not stop every other reminder.
    private fun decodeOrSkip(row: SQLiteStatement): PrayerRequestRecord? = try {
        PrayerRequestRecord(row)
    } catch (error: RecordDecodingError) {
        logFailure("Reading prayer ${readableId(row) ?: "with no readable ID"}", error)
        null
    }

    private fun readableId(row: SQLiteStatement): Long? = try {
        row.long("Id", PrayerRequestRecord.databaseTableName)
    } catch (_: RecordDecodingError) {
        null
    }

    private fun request(record: PrayerRequestRecord, now: Instant): ReminderRequest? = try {
        val hour = record.notifyHour?.toInt() ?: preferences.defaultNotifyHour
        val minute = record.notifyMinute?.toInt() ?: preferences.defaultNotifyMinute
        ReminderTrigger.nextFire(record, hour, minute, now, zone)?.let {
            ReminderRequest(record.id, it, ReminderTrigger.repeatOf(record, hour, minute, zone))
        }
    } catch (error: Exception) {
        logFailure("Scheduling prayer ${record.id}", error)
        null
    }

    private fun logFailure(step: String, error: Exception) = log(failureMessage(step, error))

    companion object {
        const val protectedBody = "Time to pray"

        // Each column that `PrayerRequestRecord` decodes.
        private val decodedColumns = listOf(
            "Id", "PrayerCardId", "Title", "Details", "CanNotify", "PrayerFrequency", "IsAnswered",
            "AnsweredAt", "NotifyHour", "NotifyMinute", "NotifyDayOfWeek", "NotifyDayOfMonth",
            "NotifyDate", "IsImported", "CreatedAt", "UpdatedAt",
        )

        private val soonestFirst = compareBy(ReminderRequest::fireAt, ReminderRequest::prayerId)

        /**
         * For a fired alarm whose database cannot be read: posts [protectedBody], because protection
         * cannot be checked, while the prayer's recorded alarm is due, and sets the next alarm of a
         * repeating one from its record, also when it came too late to post. It blocks, and the caller
         * runs it as it runs a rebuild, one at a time, so that one due time never posts twice.
         */
        fun postWithoutDatabase(
            center: ReminderCenter,
            preferences: AppPreferences,
            prayerId: Long,
            now: Instant,
            zone: ZoneId = ZoneId.systemDefault(),
            log: (String) -> Unit = ::logError,
        ) {
            if (!preferences.allowNotifications) return
            val fired = center.recordedRequests()
                .firstOrNull { it.prayerId == prayerId && it.fireAt <= now } ?: return
            if (isDue(fired, now)) post(center, prayerId, protectedBody, log)
            val repeat = fired.repeat ?: return
            try {
                center.add(ReminderRequest(prayerId, ReminderTrigger.nextFire(repeat, now, zone), repeat))
            } catch (error: Exception) {
                log(failureMessage("Scheduling prayer $prayerId", error))
            }
        }

        private fun isDue(request: ReminderRequest, now: Instant) = request.fireAt <= now &&
            Duration.between(request.fireAt, now) <= ReminderTrigger.recentWindow

        private fun post(center: ReminderCenter, prayerId: Long, body: String, log: (String) -> Unit) {
            try {
                center.post(prayerId, body)
            } catch (error: Exception) {
                log(failureMessage("Posting prayer $prayerId", error))
            }
        }

        // The class only, because an exception's message can quote a prayer.
        private fun failureMessage(step: String, error: Exception) = "$step failed: ${error.javaClass.simpleName}"

        fun logError(message: String) =
            Logger.getLogger("PrayerKit.Reminders").severe(message)
    }
}
