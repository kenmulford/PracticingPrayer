package com.multithreadedllc.prayercards.prayerkit.prayers

import androidx.sqlite.SQLiteConnection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.data.execute
import com.multithreadedllc.prayercards.prayerkit.data.lastInsertedRowId
import com.multithreadedllc.prayercards.prayerkit.data.requiredLong
import com.multithreadedllc.prayercards.prayerkit.data.text
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import java.text.Normalizer
import java.time.LocalDateTime

enum class PrayerSegment { Active, Answered, All }

// No error holds the prayer's text, because a failure may be logged.
sealed class PrayerStoreError(message: String) : Exception(message) {
    class EmptyTitle : PrayerStoreError("The title is empty")

    data class CardNotFound(val id: Long) : PrayerStoreError("No card has the id $id")

    data class PrayerNotFound(val id: Long) : PrayerStoreError("No prayer has the id $id")
}

data class PrayerReminder(
    val canNotify: Boolean,
    val frequency: PrayerFrequency,
    val hour: Long,
    val minute: Long,
    val dayOfWeek: Long? = null,
    val dayOfMonth: Long? = null,
    val dateTicks: Long? = null,
)

data class PrayerDraft(
    val prayerCardId: Long,
    val title: String,
    val details: String? = null,
    val tagIds: List<Long> = emptyList(),
    val isImported: Boolean? = null,
    /** Null leaves the reminder columns alone on update and writes the defaults on create. */
    val reminder: PrayerReminder? = null,
)

data class PrayerListItem(
    val record: PrayerRequestRecord,
    val cardTitle: String,
    val tagIds: List<Long>,
)

/** The items with these ids, in the order of [withIds]. An id with no item is left out. */
fun List<PrayerListItem>.items(withIds: List<Long>): List<PrayerListItem> {
    // `distinctBy` keeps the first item of an id, as on iOS, where `associateBy` alone keeps the last.
    val byId = distinctBy { it.record.id }.associateBy { it.record.id }
    return withIds.mapNotNull { byId[it] }
}

/** Every function blocks, so call it off the main thread. */
class PrayerStore(private val database: PrayerDatabase) {
    fun create(draft: PrayerDraft, now: LocalDateTime): Long {
        validate(draft)
        return database.write { connection ->
            requireCard(draft.prayerCardId, connection)
            insertRow(draft, now.ticks, connection)
        }
    }

    fun update(id: Long, draft: PrayerDraft, now: LocalDateTime) {
        validate(draft)
        database.write { connection ->
            val stored = requirePrayer(id, connection)
            requireCard(draft.prayerCardId, connection)
            val edited = stored.copy(
                prayerCardId = draft.prayerCardId,
                title = draft.title,
                details = draft.details,
                updatedAtTicks = now.ticks,
            )
            val reminder = draft.reminder
            val changed = if (reminder == null) {
                edited
            } else {
                edited.copy(
                    canNotify = reminder.canNotify,
                    prayerFrequency = reminder.frequency,
                    notifyHour = reminder.hour,
                    notifyMinute = reminder.minute,
                    notifyDayOfWeek = reminder.dayOfWeek ?: stored.notifyDayOfWeek,
                    notifyDayOfMonth = reminder.dayOfMonth ?: stored.notifyDayOfMonth,
                    notifyDateTicks = reminder.dateTicks ?: stored.notifyDateTicks,
                )
            }
            changed.update(connection)
            replaceTags(id, draft.tagIds, now.ticks, connection)
        }
    }

    fun delete(id: Long) {
        database.write { connection ->
            if (!deleteRows(id, connection)) throw PrayerStoreError.PrayerNotFound(id)
        }
    }

    fun markAnswered(id: Long, answeredDate: LocalDateTime? = null, now: LocalDateTime) {
        database.write { connection ->
            requirePrayer(id, connection).copy(
                isAnswered = true,
                answeredAtTicks = (answeredDate ?: now).toLocalDate().atStartOfDay().ticks,
                updatedAtTicks = now.ticks,
            ).update(connection)
        }
    }

    fun markActive(id: Long, now: LocalDateTime) {
        database.write { connection ->
            requirePrayer(id, connection)
                .copy(isAnswered = false, answeredAtTicks = null, updatedAtTicks = now.ticks)
                .update(connection)
        }
    }

    /** [includesArchived] has no default, so that each caller decides about Archived Cards. */
    fun prayers(
        segment: PrayerSegment,
        search: String = "",
        tagIds: Set<Long> = emptySet(),
        isSessionUnlocked: Boolean,
        includesArchived: Boolean,
    ): List<PrayerListItem> {
        val query = composed(search.trim { isWhiteSpace(it) })
        // One block, so that no write lands between the protection check and the list.
        val (items, leftOutCardIds) = database.read { connection ->
            val blocked = if (isSessionUnlocked) {
                emptySet()
            } else {
                ProtectionPolicy.blockedCardIds(
                    cards = PrayerCardRecord.fetchAll(connection),
                    boxes = CardBoxRecord.fetchAll(connection),
                    isSessionUnlocked = false,
                )
            }
            val archived = if (includesArchived) emptySet() else archivedCardIds(connection)
            loadItems(connection) to blocked + archived
        }
        return items.filter { item ->
            val isInSegment = when (segment) {
                PrayerSegment.Active -> !item.record.isAnswered
                PrayerSegment.Answered -> item.record.isAnswered
                PrayerSegment.All -> true
            }
            item.record.prayerCardId !in leftOutCardIds &&
                isInSegment &&
                (tagIds.isEmpty() || item.tagIds.any { it in tagIds }) &&
                (
                    query.isEmpty() ||
                        composed(item.record.title).contains(query, ignoreCase = true) ||
                        composed(item.cardTitle).contains(query, ignoreCase = true)
                    )
        }
    }

    /** Every prayer of the card, whatever its protection, so only show it for a card that may be shown. */
    fun prayers(cardId: Long): List<PrayerListItem> =
        database.read { loadItems(it) }.filter { it.record.prayerCardId == cardId }

    private fun validate(draft: PrayerDraft) {
        if (draft.title.all { isWhiteSpace(it) }) throw PrayerStoreError.EmptyTitle()
    }

    private fun requireCard(id: Long, connection: SQLiteConnection) {
        // The row is not decoded, so a damaged card still takes its prayers.
        val exists = connection.prepare("SELECT 1 FROM PrayerCard WHERE Id = ?").use {
            it.bindLong(1, id)
            it.step()
        }
        if (!exists) throw PrayerStoreError.CardNotFound(id)
    }

    private fun requirePrayer(id: Long, connection: SQLiteConnection): PrayerRequestRecord =
        PrayerRequestRecord.fetch(connection, id) ?: throw PrayerStoreError.PrayerNotFound(id)

    private fun archivedCardIds(connection: SQLiteConnection): Set<Long> = connection.prepare(
        "SELECT Id FROM PrayerCard WHERE BoxId IN (SELECT Id FROM CardBox WHERE SystemKey = 'archived')",
    ).use { row ->
        buildSet { while (row.step()) add(row.getLong(0)) }
    }

    private fun loadItems(connection: SQLiteConnection): List<PrayerListItem> {
        val records = PrayerRequestRecord.fetchAll(connection)
        val cardTitles = connection.prepare("SELECT Id, Title FROM PrayerCard").use { row ->
            buildMap {
                while (row.step()) {
                    put(row.requiredLong("Id", "PrayerCard"), row.text("Title", "PrayerCard").orEmpty())
                }
            }
        }
        val tagsByPrayer = mutableMapOf<Long, MutableSet<Long>>()
        connection.prepare(
            "SELECT PrayerRequestId, PrayerTagId FROM PrayerCardTag WHERE PrayerRequestId IS NOT NULL",
        ).use { row ->
            while (row.step()) {
                tagsByPrayer.getOrPut(row.requiredLong("PrayerRequestId", "PrayerCardTag")) { mutableSetOf() }
                    .add(row.requiredLong("PrayerTagId", "PrayerCardTag"))
            }
        }
        val items = records.map {
            PrayerListItem(
                record = it,
                cardTitle = cardTitles[it.prayerCardId].orEmpty(),
                tagIds = tagsByPrayer[it.id].orEmpty().sorted(),
            )
        }
        return items.sortedWith(
            compareBy<PrayerListItem, String>(titleOrder) { it.cardTitle }.thenBy(onCardOrder) { it.record },
        )
    }

    companion object {
        private val titleOrder = TextOrder.caseInsensitive()

        // Swift's white space takes in the no-break spaces, which `isWhitespace` leaves out.
        internal fun isWhiteSpace(character: Char): Boolean =
            character.isWhitespace() || Character.isSpaceChar(character)

        internal fun composed(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)

        private val onCardOrder: Comparator<PrayerRequestRecord> =
            compareBy<PrayerRequestRecord, String>(titleOrder) { it.title }.thenBy { it.id }

        /** The order of one card's prayers, which its preview shares with its page. */
        internal fun precedesOnCard(a: PrayerRequestRecord, b: PrayerRequestRecord): Boolean =
            onCardOrder.compare(a, b) < 0

        /**
         * Returns the new id. It checks neither the title nor the card. It opens no transaction, so
         * call it inside a [PrayerDatabase.write] block.
         */
        internal fun insertRow(draft: PrayerDraft, ticks: Long, connection: SQLiteConnection): Long {
            val reminder = draft.reminder
            // Not the record's insert, which writes `Id`.
            connection.execute(
                "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, " +
                    "NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, " +
                    "IsImported, IsAnswered, AnsweredAt, CreatedAt, UpdatedAt) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, NULL, ?, ?)",
                listOf(
                    draft.prayerCardId,
                    draft.title,
                    draft.details,
                    reminder?.canNotify ?: false,
                    (reminder?.frequency ?: PrayerFrequency.Weekly).rawValue,
                    reminder?.hour ?: 9L,
                    reminder?.minute ?: 0L,
                    reminder?.dayOfWeek ?: -1L,
                    reminder?.dayOfMonth ?: -1L,
                    reminder?.dateTicks,
                    draft.isImported ?: false,
                    ticks,
                    ticks,
                ),
            )
            val id = lastInsertedRowId(connection)
            replaceTags(id, draft.tagIds, ticks, connection)
            return id
        }

        /**
         * False when no prayer has the id, after its links and interactions are deleted anyway. It
         * opens no transaction, so call it inside a [PrayerDatabase.write] block.
         */
        internal fun deleteRows(prayerId: Long, connection: SQLiteConnection): Boolean {
            connection.execute("DELETE FROM PrayerInteraction WHERE PrayerId = ?", listOf(prayerId))
            connection.execute("DELETE FROM PrayerCardTag WHERE PrayerRequestId = ?", listOf(prayerId))
            return PrayerRequestRecord.delete(connection, prayerId)
        }

        private fun replaceTags(prayerId: Long, tagIds: List<Long>, ticks: Long, connection: SQLiteConnection) {
            connection.execute("DELETE FROM PrayerCardTag WHERE PrayerRequestId = ?", listOf(prayerId))
            for (tagId in tagIds.toSortedSet()) {
                connection.execute(
                    "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) " +
                        "VALUES (0, ?, ?, ?)",
                    listOf(tagId, prayerId, ticks),
                )
            }
        }
    }
}
