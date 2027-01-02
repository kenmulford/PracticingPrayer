package com.multithreadedllc.prayercards.prayerkit.cards

import androidx.sqlite.SQLiteConnection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.data.execute
import com.multithreadedllc.prayercards.prayerkit.data.lastInsertedRowId
import com.multithreadedllc.prayercards.prayerkit.data.mappingDuplicate
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionError
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace
import com.multithreadedllc.prayercards.prayerkit.sharing.isWhiteSpaceProperty
import java.time.LocalDateTime

// No error holds a collection's name, because a failure may be logged.
sealed class CollectionError(message: String) : Exception(message) {
    class EmptyName : CollectionError("The name is empty or too long")

    class DuplicateName : CollectionError("Another collection has that name")
}

enum class CollectionDeleteOption { UnassignCards, DeleteAll }

/** Every function blocks, so call it off the main thread. */
class CollectionStore(private val database: PrayerDatabase) {
    fun collections(): List<CardBoxRecord> {
        val records = database.read { CardBoxRecord.fetchAll(it) }
        val byName = TextOrder.localizedCaseInsensitive()
        return records.sortedWith(
            compareBy<CardBoxRecord> { it.sortOrder }.thenBy(byName) { it.name }.thenBy { it.id },
        )
    }

    fun create(name: String, now: LocalDateTime, isSessionUnlocked: Boolean = false): CardBoxRecord {
        val trimmed = validated(name)
        val ticks = now.ticks
        return mappingDuplicate(CollectionError::DuplicateName) {
            database.write { connection ->
                if (!isSessionUnlocked) renameHiddenCollection(trimmed, saving = null, ticks, connection)
                // Not the record's insert, which writes `Id`.
                connection.execute(
                    "INSERT INTO CardBox (Name, IsSystem, SystemKey, SortOrder, ProtectAllCards, " +
                        "CardProtectionMode, CreatedAt, UpdatedAt) VALUES (?, 0, NULL, 0, 0, 0, ?, ?)",
                    listOf(trimmed, ticks, ticks),
                )
                requireNotNull(CardBoxRecord.fetch(connection, lastInsertedRowId(connection)))
            }
        }
    }

    fun rename(id: Long, name: String, now: LocalDateTime, isSessionUnlocked: Boolean = false) {
        val trimmed = validated(name)
        val ticks = now.ticks
        mappingDuplicate(CollectionError::DuplicateName) {
            database.write { connection ->
                if (changeable(id, connection) == null) return@write
                if (!isSessionUnlocked) renameHiddenCollection(trimmed, saving = id, ticks, connection)
                storeName(id, trimmed, ticks, connection)
            }
        }
    }

    fun setProtection(
        id: Long,
        protectAllCards: Boolean,
        mode: CardProtectionMode,
        now: LocalDateTime,
        ownerVerified: Boolean,
    ) {
        database.write { connection ->
            val stored = changeable(id, connection) ?: return@write
            val changed = if (protectAllCards) mode else CardProtectionMode.Unprotected
            if (ProtectionPolicy.isLowering(ProtectionPolicy.collectionMode(stored), changed) && !ownerVerified) {
                throw ProtectionError.OwnerVerificationRequired()
            }
            // Not the record's update, which writes 0 into a column that holds NULL.
            connection.execute(
                "UPDATE CardBox SET ProtectAllCards = ?, CardProtectionMode = ?, UpdatedAt = ? WHERE Id = ?",
                listOf(protectAllCards, mode.rawValue, now.ticks, id),
            )
        }
    }

    fun delete(id: Long, option: CollectionDeleteOption, ownerVerified: Boolean, isSessionUnlocked: Boolean = false) {
        database.write { connection ->
            val stored = changeable(id, connection) ?: return@write
            if (ProtectionPolicy.collectionMode(stored) != CardProtectionMode.Unprotected && !ownerVerified) {
                throw ProtectionError.OwnerVerificationRequired()
            }
            if (option == CollectionDeleteOption.DeleteAll && !ownerVerified && !isSessionUnlocked &&
                holdsProtectedCard(id, connection)
            ) {
                throw ProtectionError.OwnerVerificationRequired()
            }
            when (option) {
                CollectionDeleteOption.UnassignCards ->
                    connection.execute("UPDATE PrayerCard SET BoxId = 0 WHERE BoxId = ?", listOf(id))

                CollectionDeleteOption.DeleteAll ->
                    for (cardId in cardIds(id, connection)) CardMutations.deleteRows(cardId, connection)
            }
            CardBoxRecord.delete(connection, id)
        }
    }

    /** Null for a system collection, which is never changed, and for an id that no collection has. */
    private fun changeable(id: Long, connection: SQLiteConnection): CardBoxRecord? =
        CardBoxRecord.fetch(connection, id)?.takeUnless { it.isSystem }

    // While locked, a "duplicate name" error would reveal a Hidden collection, so that collection gives up the name.
    // It does so before the saved collection is written, because CardBox_Name allows one row per name.
    private fun renameHiddenCollection(name: String, saving: Long?, ticks: Long, connection: SQLiteConnection) {
        // Matched in SQL, so that names compare as CardBox_Name compares them.
        val hidden = connection.prepare("SELECT * FROM CardBox WHERE Name = ?").use { row ->
            row.bindText(1, name)
            if (row.step()) CardBoxRecord(row) else null
        } ?: return
        if (hidden.id == saving || ProtectionPolicy.collectionMode(hidden) != CardProtectionMode.Hidden) return
        val freeName = generateSequence(2) { it + 1 }
            .map { numbered(hidden.name, it) }
            .first { !isTaken(it, connection) }
        storeName(hidden.id, freeName, ticks, connection)
    }

    private fun numbered(name: String, number: Int): String {
        val suffix = " $number"
        val kept = character.findAll(name)
            .map { it.value }
            .take(maxNameLength - suffix.length)
            .toList()
            .dropLastWhile { it.first().isWhiteSpaceProperty() }
        return kept.joinToString("") + suffix
    }

    private fun isTaken(name: String, connection: SQLiteConnection): Boolean =
        connection.prepare("SELECT 1 FROM CardBox WHERE Name = ?").use {
            it.bindText(1, name)
            it.step()
        }

    private fun storeName(id: Long, name: String, ticks: Long, connection: SQLiteConnection) {
        connection.execute("UPDATE CardBox SET Name = ?, UpdatedAt = ? WHERE Id = ?", listOf(name, ticks, id))
    }

    // A card's own protection, which its collection does not give it. An archived card counts for the
    // collection it came from, and `PreArchiveBoxId` is stale on a card that has since left Archived.
    private fun holdsProtectedCard(boxId: Long, connection: SQLiteConnection): Boolean =
        connection.prepare(
            "SELECT 1 FROM PrayerCard WHERE ProtectionMode != 0 AND (BoxId = ?1 OR (PreArchiveBoxId = ?1 " +
                "AND BoxId IN (SELECT Id FROM CardBox WHERE SystemKey = 'archived')))",
        ).use {
            it.bindLong(1, boxId)
            it.step()
        }

    private fun cardIds(boxId: Long, connection: SQLiteConnection): List<Long> =
        connection.prepare("SELECT Id FROM PrayerCard WHERE BoxId = ? ORDER BY Id").use { row ->
            row.bindLong(1, boxId)
            buildList { while (row.step()) add(row.getLong(0)) }
        }

    private fun validated(name: String): String {
        val trimmed = name.trim { it.isUnicodeWhitespace() }
        if (trimmed.isEmpty() || character.findAll(trimmed).count() > maxNameLength) throw CollectionError.EmptyName()
        return trimmed
    }

    companion object {
        const val maxNameLength = 50

        // One extended grapheme cluster, which is one character as a reader sees it.
        private val character = Regex("\\X")
    }
}
