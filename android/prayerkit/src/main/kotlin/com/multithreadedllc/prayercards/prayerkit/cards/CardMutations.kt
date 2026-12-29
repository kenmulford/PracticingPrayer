package com.multithreadedllc.prayercards.prayerkit.cards

import androidx.sqlite.SQLiteConnection
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.execute
import com.multithreadedllc.prayercards.prayerkit.data.lastInsertedRowId
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionError
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import java.time.LocalDateTime

// No error holds the card's text, because a failure may be logged.
sealed class CardMutationError(message: String) : Exception(message) {
    class EmptyTitle : CardMutationError("The title is empty")

    data class CardNotFound(val id: Long) : CardMutationError("No card has the id $id")

    data class BoxNotFound(val id: Long) : CardMutationError("No collection has the id $id")

    data class SystemCard(val id: Long) : CardMutationError("The card with the id $id belongs to the app")

    class ArchivedFolderUnset : CardMutationError("No Archived collection is set")
}

data class CardDraft(
    val title: String,
    val boxId: Long = 0,
    val protectionMode: CardProtectionMode = CardProtectionMode.Unprotected,
    val isImported: Boolean? = null,
)

/** Every function blocks, so call it off the main thread. */
class CardMutations(private val database: PrayerDatabase, private val preferences: AppPreferences) {
    fun create(draft: CardDraft, now: LocalDateTime): PrayerCardRecord {
        validate(draft)
        return database.write { connection ->
            requireBox(draft.boxId, connection)
            requireCard(insertRow(draft, now.ticks, connection = connection), connection)
        }
    }

    fun update(id: Long, draft: CardDraft, now: LocalDateTime, ownerVerified: Boolean) {
        validate(draft)
        database.write { connection ->
            val stored = requireCard(id, connection)
            requireBox(draft.boxId, connection)
            val edited = stored.copy(
                title = draft.title,
                boxId = draft.boxId,
                protectionMode = draft.protectionMode,
                updatedAtTicks = now.ticks,
            )
            requireOwner(stored, edited, ownerVerified, connection)
            edited.update(connection)
        }
    }

    fun setFavorite(id: Long, isFavorite: Boolean, now: LocalDateTime) {
        database.write { connection ->
            requireCard(id, connection)
                .copy(isFavorite = isFavorite, updatedAtTicks = now.ticks)
                .update(connection)
        }
    }

    fun move(id: Long, boxId: Long, now: LocalDateTime, ownerVerified: Boolean) =
        relocate(id, Relocation.Move(boxId), now, ownerVerified)

    fun archive(id: Long, now: LocalDateTime, ownerVerified: Boolean) =
        relocate(id, Relocation.Archive, now, ownerVerified)

    fun unarchive(id: Long, now: LocalDateTime, ownerVerified: Boolean) =
        relocate(id, Relocation.Unarchive, now, ownerVerified)

    // These answer from the plan and comparison the writes use, so a question and its write can't disagree.
    fun moveLowersProtection(id: Long, boxId: Long): Boolean =
        relocationLowersProtection(id, Relocation.Move(boxId))

    fun archiveLowersProtection(id: Long): Boolean = relocationLowersProtection(id, Relocation.Archive)

    fun unarchiveLowersProtection(id: Long): Boolean = relocationLowersProtection(id, Relocation.Unarchive)

    fun delete(id: Long) {
        database.write { connection ->
            requireMutableCard(id, connection)
            deleteRows(id, connection)
        }
    }

    private sealed interface Relocation {
        data class Move(val boxId: Long) : Relocation

        data object Archive : Relocation

        data object Unarchive : Relocation
    }

    /** The card as it is stored and as the change would store it. */
    private data class Change(val stored: PrayerCardRecord, val moved: PrayerCardRecord)

    private fun relocate(id: Long, relocation: Relocation, now: LocalDateTime, ownerVerified: Boolean) {
        val folder = preferences.archivedFolderId.toLong()
        database.write { connection ->
            val change = plan(relocation, id, folder, connection) ?: return@write
            requireOwner(change.stored, change.moved, ownerVerified, connection)
            change.moved.copy(updatedAtTicks = now.ticks).update(connection)
        }
    }

    private fun relocationLowersProtection(id: Long, relocation: Relocation): Boolean {
        val folder = preferences.archivedFolderId.toLong()
        return database.read { connection ->
            val change = plan(relocation, id, folder, connection)
            change != null && lowersProtection(change.stored, change.moved, connection)
        }
    }

    /** Null when the change writes nothing. */
    private fun plan(
        relocation: Relocation,
        id: Long,
        folder: Long,
        connection: SQLiteConnection,
    ): Change? = when (relocation) {
        is Relocation.Move -> {
            val stored = requireCard(id, connection)
            requireBox(relocation.boxId, connection)
            Change(stored, stored.copy(boxId = relocation.boxId))
        }

        Relocation.Archive -> {
            val stored = requireMutableCard(id, connection)
            if (folder == 0L) throw CardMutationError.ArchivedFolderUnset()
            val current = stored.boxId ?: 0
            if (current == folder) null else Change(stored, stored.copy(preArchiveBoxId = current, boxId = folder))
        }

        Relocation.Unarchive -> {
            val stored = requireMutableCard(id, connection)
            if (folder == 0L || (stored.boxId ?: 0) != folder) {
                null
            } else {
                val target = stored.preArchiveBoxId?.takeIf { it != 0L && boxExists(it, connection) } ?: 0
                Change(stored, stored.copy(boxId = target, preArchiveBoxId = null))
            }
        }
    }

    private fun requireOwner(
        stored: PrayerCardRecord,
        changed: PrayerCardRecord,
        ownerVerified: Boolean,
        connection: SQLiteConnection,
    ) {
        // Compared first, so that a collection that cannot be decoded throws for a verified owner too.
        if (lowersProtection(stored, changed, connection) && !ownerVerified) {
            throw ProtectionError.OwnerVerificationRequired()
        }
    }

    private fun lowersProtection(
        stored: PrayerCardRecord,
        changed: PrayerCardRecord,
        connection: SQLiteConnection,
    ): Boolean {
        fun effective(card: PrayerCardRecord) =
            ProtectionPolicy.effectiveMode(card, PrayerDatabase.collection(of = card, connection))
        return ProtectionPolicy.isLowering(effective(stored), effective(changed))
    }

    private fun validate(draft: CardDraft) {
        if (draft.title.all { PrayerStore.isWhiteSpace(it) }) throw CardMutationError.EmptyTitle()
    }

    private fun requireCard(id: Long, connection: SQLiteConnection): PrayerCardRecord =
        PrayerCardRecord.fetch(connection, id) ?: throw CardMutationError.CardNotFound(id)

    private fun requireMutableCard(id: Long, connection: SQLiteConnection): PrayerCardRecord {
        val record = requireCard(id, connection)
        if (record.isSystem == true) throw CardMutationError.SystemCard(id)
        return record
    }

    private fun requireBox(id: Long, connection: SQLiteConnection) {
        if (id != 0L && !boxExists(id, connection)) throw CardMutationError.BoxNotFound(id)
    }

    // The row is not decoded, so a damaged collection still counts as one.
    private fun boxExists(id: Long, connection: SQLiteConnection): Boolean =
        connection.prepare("SELECT 1 FROM CardBox WHERE Id = ?").use {
            it.bindLong(1, id)
            it.step()
        }

    companion object {
        /**
         * Returns the new id. It checks neither the title nor the collection. It opens no transaction,
         * so call it inside a [PrayerDatabase.write] block.
         */
        internal fun insertRow(
            draft: CardDraft,
            ticks: Long,
            isSystem: Boolean = false,
            systemKey: String? = null,
            connection: SQLiteConnection,
        ): Long {
            // Not the record's insert, which writes `Id`.
            connection.execute(
                "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, IsSystem, " +
                    "IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey, CreatedAt, UpdatedAt) " +
                    "VALUES (?, 0, ?, 0, 0, ?, ?, ?, ?, NULL, ?, ?, ?)",
                listOf(
                    draft.title,
                    PrayerFrequency.Weekly.rawValue,
                    isSystem,
                    draft.isImported ?: false,
                    draft.protectionMode.rawValue,
                    draft.boxId,
                    systemKey,
                    ticks,
                    ticks,
                ),
            )
            return lastInsertedRowId(connection)
        }

        /**
         * Removes the card and its prayers' rows, a system card's too. It opens no transaction, so
         * call it inside a [PrayerDatabase.write] block.
         */
        internal fun deleteRows(cardId: Long, connection: SQLiteConnection) {
            val prayerIds = connection.prepare(
                "SELECT Id FROM PrayerRequest WHERE PrayerCardId = ? ORDER BY Id",
            ).use { row ->
                row.bindLong(1, cardId)
                buildList { while (row.step()) add(row.getLong(0)) }
            }
            for (prayerId in prayerIds) PrayerStore.deleteRows(prayerId, connection)
            PrayerCardRecord.delete(connection, cardId)
        }
    }
}
