package com.multithreadedllc.prayercards.prayerkit.cards

import androidx.sqlite.SQLiteConnection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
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
import com.multithreadedllc.prayercards.prayerkit.sharing.isAllWhitespace
import java.time.LocalDateTime

// No error holds the card's text, because a failure may be logged.
sealed class CardMutationError(message: String) : Exception(message) {
    class EmptyTitle : CardMutationError("The title is empty")

    data class CardNotFound(val id: Long) : CardMutationError("No card has the id $id")

    data class BoxNotFound(val id: Long) : CardMutationError("No collection has the id $id")

    data class SystemCard(val id: Long) : CardMutationError("The card with the id $id belongs to the app")

    class ArchivedFolderUnset : CardMutationError("No Archived collection is set")

    class TooFewCards : CardMutationError("A merge needs two cards")
}

data class CardDraft(
    val title: String,
    val boxId: Long = 0,
    val protectionMode: CardProtectionMode = CardProtectionMode.Unprotected,
    val isImported: Boolean? = null,
)

/** What merging cards would make. The merge writes it and the page before it reads it, so the two agree. */
data class CardMergePlan(
    val boxId: Long,
    val preArchiveBoxId: Long?,
    val isFavorite: Boolean,
    /** The new card's own mode. */
    val protectionMode: CardProtectionMode,
    /** The mode that a prayer with no protection now would get, or null when no prayer gains any. */
    val addedProtection: CardProtectionMode?,
    /** One of the cards is protected, where it is or where it would unarchive to. */
    val isProtected: Boolean,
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

    fun mergePlan(ids: List<Long>): CardMergePlan {
        val folder = preferences.archivedFolderId.toLong()
        return database.read { mergePlan(ids, folder, it) }
    }

    /**
     * Moves every prayer on the cards to one new card and deletes them, in one write, and returns the
     * new id. [ids] are in the order they were selected, which decides where an archived merge unarchives
     * to. It never lowers protection, so it asks for no owner check.
     */
    fun merge(ids: List<Long>, title: String, now: LocalDateTime): Long {
        validate(CardDraft(title))
        val folder = preferences.archivedFolderId.toLong()
        val ticks = now.ticks
        return database.write { connection ->
            val plan = mergePlan(ids, folder, connection)
            val draft = CardDraft(title, plan.boxId, plan.protectionMode)
            val mergedId = insertRow(draft, ticks, connection = connection)
            requireCard(mergedId, connection)
                .copy(isFavorite = plan.isFavorite, preArchiveBoxId = plan.preArchiveBoxId)
                .update(connection)
            for (id in ids.distinct()) {
                // Tags and history are stored by prayer ID, so they follow.
                connection.execute(
                    "UPDATE PrayerRequest SET PrayerCardId = ?, UpdatedAt = ? WHERE PrayerCardId = ?",
                    listOf(mergedId, ticks, id),
                )
                // Only after the move, because this deletes the prayers still on a card.
                deleteRows(id, connection)
            }
            mergedId
        }
    }

    private fun mergePlan(ids: List<Long>, folder: Long, connection: SQLiteConnection): CardMergePlan {
        val cards = ids.distinct().map { requireMutableCard(it, connection) }
        if (cards.size < 2) throw CardMutationError.TooFewCards()
        val first = cards.first()
        val boxId = first.boxId ?: 0
        val isArchived = folder != 0L && boxId == folder
        val unarchiveBoxIds = cards.map { unarchiveBoxId(it, connection) }
        val preArchiveBoxId = if (isArchived) unarchiveBoxIds.firstOrNull { it != 0L } else null

        val current = cards.map { effectiveMode(it, connection) }
        // An archived card also has the protection it would take back on unarchiving.
        val unarchived = if (isArchived) {
            cards.zip(unarchiveBoxIds) { card, target -> effectiveMode(card.copy(boxId = target), connection) }
        } else {
            emptyList()
        }
        val strongest = (current + unarchived).reduce { kept, mode ->
            if (ProtectionPolicy.isLowering(mode, kept)) mode else kept
        }

        // What a card with no mode of its own would have where the new card stays, or ends up.
        val followed = effectiveMode(
            first.copy(
                protectionMode = CardProtectionMode.Unprotected,
                boxId = if (isArchived) preArchiveBoxId ?: 0 else boxId,
            ),
            connection,
        )
        val hasOwn = cards.any {
            (it.protectionMode ?: CardProtectionMode.Unprotected) != CardProtectionMode.Unprotected
        }
        val own = if (hasOwn || ProtectionPolicy.isLowering(strongest, followed)) {
            strongest
        } else {
            CardProtectionMode.Unprotected
        }

        val shown = effectiveMode(first.copy(protectionMode = own, boxId = boxId), connection)
        val protectsAPrayer = cards.zip(current).any { (card, was) ->
            was == CardProtectionMode.Unprotected && hasPrayer(card.id, connection)
        }
        return CardMergePlan(
            boxId = boxId,
            preArchiveBoxId = preArchiveBoxId,
            isFavorite = cards.any { it.isFavorite },
            protectionMode = own,
            addedProtection = shown.takeIf { it != CardProtectionMode.Unprotected && protectsAPrayer },
            isProtected = strongest != CardProtectionMode.Unprotected,
        )
    }

    private fun hasPrayer(cardId: Long, connection: SQLiteConnection): Boolean =
        connection.prepare("SELECT EXISTS (SELECT 1 FROM PrayerRequest WHERE PrayerCardId = ?)").use { row ->
            row.bindLong(1, cardId)
            row.step() && row.getLong(0) != 0L
        }

    /** Where unarchiving would put [card], which is 0 when its stored collection is none or gone. */
    private fun unarchiveBoxId(card: PrayerCardRecord, connection: SQLiteConnection): Long =
        card.preArchiveBoxId?.takeIf { it != 0L && CardBoxRecord.exists(connection, it) } ?: 0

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
                val target = unarchiveBoxId(stored, connection)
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
    ): Boolean =
        ProtectionPolicy.isLowering(effectiveMode(stored, connection), effectiveMode(changed, connection))

    private fun effectiveMode(card: PrayerCardRecord, connection: SQLiteConnection): CardProtectionMode =
        ProtectionPolicy.effectiveMode(card, PrayerDatabase.collection(of = card, connection))

    private fun validate(draft: CardDraft) {
        if (draft.title.isAllWhitespace()) throw CardMutationError.EmptyTitle()
    }

    private fun requireCard(id: Long, connection: SQLiteConnection): PrayerCardRecord =
        PrayerCardRecord.fetch(connection, id) ?: throw CardMutationError.CardNotFound(id)

    private fun requireMutableCard(id: Long, connection: SQLiteConnection): PrayerCardRecord {
        val record = requireCard(id, connection)
        if (record.isSystem == true) throw CardMutationError.SystemCard(id)
        return record
    }

    private fun requireBox(id: Long, connection: SQLiteConnection) {
        if (id != 0L && !CardBoxRecord.exists(connection, id)) throw CardMutationError.BoxNotFound(id)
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
