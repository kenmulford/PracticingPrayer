package com.multithreadedllc.prayercards.prayerkit.tags

import androidx.sqlite.SQLiteConnection
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.data.execute
import com.multithreadedllc.prayercards.prayerkit.data.lastInsertedRowId
import com.multithreadedllc.prayercards.prayerkit.data.mappingDuplicate
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import java.time.LocalDateTime

// No error holds a tag's name, because a failure may be logged.
sealed class TagError(message: String) : Exception(message) {
    class DuplicateName : TagError("Another tag has that name")

    class SystemTag : TagError("A system tag cannot be renamed or deleted")
}

data class TagSummary(
    val tag: PrayerTagRecord,
    val prayerCount: Int,
)

/** Every function blocks, so call it off the main thread. */
class TagStore(private val database: PrayerDatabase) {
    /** Each count is what the tag's page lists for this session: its active prayers. */
    fun tags(isSessionUnlocked: Boolean = false): List<TagSummary> {
        val records = database.read { PrayerTagRecord.fetchAll(it) }
        // Outside the block above, because the store's own `read` cannot run inside one.
        val listed = PrayerStore(database).prayers(
            segment = PrayerSegment.Active,
            isSessionUnlocked = isSessionUnlocked,
            includesArchived = false,
        )
        val counts = listed.flatMap { it.tagIds }.groupingBy { it }.eachCount()
        val byName = TextOrder.localizedStandard()
        return records
            .sortedWith(compareByDescending<PrayerTagRecord> { it.isSystem == true }.thenBy(byName) { it.name })
            .map { TagSummary(it, counts[it.id] ?: 0) }
    }

    fun createTag(name: String, color: String, now: LocalDateTime): PrayerTagRecord {
        val ticks = now.ticks
        return mappingDuplicate(TagError::DuplicateName) {
            database.write { connection ->
                // Not the record's insert, which writes `Id`.
                connection.execute(
                    "INSERT INTO PrayerTag (Name, Color, IsSystem, CreatedAt, UpdatedAt) VALUES (?, ?, 0, ?, ?)",
                    listOf(name, color, ticks, ticks),
                )
                PrayerTagRecord(
                    id = lastInsertedRowId(connection),
                    name = name,
                    color = color,
                    isSystem = false,
                    createdAtTicks = ticks,
                    updatedAtTicks = ticks,
                )
            }
        }
    }

    fun renameTag(id: Long, name: String, now: LocalDateTime) {
        mappingDuplicate(TagError::DuplicateName) {
            database.write { connection ->
                val tag = PrayerTagRecord.fetch(connection, id) ?: return@write
                if (tag.isSystem == true) throw TagError.SystemTag()
                connection.execute(
                    "UPDATE PrayerTag SET Name = ?, UpdatedAt = ? WHERE Id = ?",
                    listOf(name, now.ticks, id),
                )
            }
        }
    }

    fun recolorTag(id: Long, color: String, now: LocalDateTime) {
        database.write { connection ->
            connection.execute(
                "UPDATE PrayerTag SET Color = ?, UpdatedAt = ? WHERE Id = ?",
                listOf(color, now.ticks, id),
            )
        }
    }

    fun deleteTag(id: Long) {
        database.write { connection ->
            val tag = PrayerTagRecord.fetch(connection, id) ?: return@write
            if (tag.isSystem == true) throw TagError.SystemTag()
            connection.execute("DELETE FROM PrayerCardTag WHERE PrayerTagId = ?", listOf(id))
            PrayerTagRecord.delete(connection, id)
        }
    }

    fun seedSystemTags(now: LocalDateTime) {
        val ticks = now.ticks
        database.write { connection ->
            if (recentlyNotifiedId(connection) != null) return@write
            connection.execute(
                "INSERT INTO PrayerTag (Name, Color, IsSystem, CreatedAt, UpdatedAt) VALUES (?, ?, 1, ?, ?)",
                listOf(recentlyNotifiedName, recentlyNotifiedColor, ticks, ticks),
            )
        }
    }

    fun recentlyNotifiedTagId(): Long? = database.read(::recentlyNotifiedId)

    companion object {
        const val recentlyNotifiedName = "Recently Notified"
        const val recentlyNotifiedColor = "#505050"

        /** It opens no transaction, so call it inside a [PrayerDatabase.write] block. */
        internal fun removeRecentlyNotified(prayerId: Long, connection: SQLiteConnection) {
            val tagId = recentlyNotifiedId(connection) ?: return
            connection.execute(
                "DELETE FROM PrayerCardTag WHERE PrayerRequestId = ? AND PrayerTagId = ?",
                listOf(prayerId, tagId),
            )
        }

        // A person's tag may differ from the system tag only in case, so the system tag comes first. Another tag
        // is taken only when there is no system tag, because 1.7.2 data may need that.
        internal fun recentlyNotifiedId(connection: SQLiteConnection): Long? =
            connection.prepare(
                "SELECT Id FROM PrayerTag WHERE LOWER(Name) = LOWER(?) ORDER BY IsSystem DESC, Id LIMIT 1",
            ).use {
                it.bindText(1, recentlyNotifiedName)
                if (it.step()) it.getLong(0) else null
            }
    }
}
