package com.multithreadedllc.prayercards.prayerkit.prayers

import androidx.sqlite.SQLiteConnection
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutationError
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.collection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import java.time.LocalDateTime

data class QuickAddPrayer(val title: String, val details: String? = null)

sealed interface QuickAddTarget {
    data class NewCard(val title: String, val boxId: Long) : QuickAddTarget

    data class ExistingCard(val id: Long) : QuickAddTarget
}

data class QuickAddRequest(val target: QuickAddTarget, val prayers: List<QuickAddPrayer>)

data class QuickAddResult(val cardId: Long, val savedCount: Int)

data class QuickAddSystemCard(val card: PrayerCardRecord, val box: CardBoxRecord?) {
    val effectiveMode: CardProtectionMode get() = ProtectionPolicy.effectiveMode(card, box)
}

/** Every function blocks, so call it off the main thread. */
class QuickAddSaver(private val database: PrayerDatabase) {
    fun save(request: QuickAddRequest, now: LocalDateTime): QuickAddResult {
        val prayers = titled(request.prayers)
        return database.write { connection ->
            val ticks = now.ticks
            val cardId = when (val target = request.target) {
                is QuickAddTarget.NewCard -> {
                    val title = target.title.trim { PrayerStore.isWhiteSpace(it) }
                    if (title.isEmpty()) throw CardMutationError.EmptyTitle()
                    if (target.boxId != 0L && !hasRow("CardBox", target.boxId, connection)) {
                        throw CardMutationError.BoxNotFound(target.boxId)
                    }
                    CardMutations.insertRow(CardDraft(title, target.boxId), ticks, connection = connection)
                }

                is QuickAddTarget.ExistingCard -> {
                    if (!hasRow("PrayerCard", target.id, connection)) throw PrayerStoreError.CardNotFound(target.id)
                    target.id
                }
            }
            insert(prayers, cardId, ticks, connection)
        }
    }

    /** Creates the card when no card holds the key. */
    fun saveToSystemCard(prayers: List<QuickAddPrayer>, now: LocalDateTime): QuickAddResult {
        val drafts = titled(prayers)
        return database.write { connection ->
            val ticks = now.ticks
            val cardId = keyedCard(connection)?.id ?: CardMutations.insertRow(
                // The title is stored data that 1.7.2 wrote in English, so it is not localized.
                CardDraft(title = "Quick Add", boxId = systemBoxId(connection)),
                ticks,
                isSystem = true,
                systemKey = SYSTEM_KEY,
                connection = connection,
            )
            insert(drafts, cardId, ticks, connection)
        }
    }

    fun systemCard(): QuickAddSystemCard? = database.read { connection ->
        keyedCard(connection)?.let { QuickAddSystemCard(it, PrayerDatabase.collection(of = it, connection)) }
    }

    private fun keyedCard(connection: SQLiteConnection): PrayerCardRecord? =
        connection.prepare("SELECT * FROM PrayerCard WHERE SystemKey = ? ORDER BY Id").use { row ->
            row.bindText(1, SYSTEM_KEY)
            if (row.step()) PrayerCardRecord(row) else null
        }

    private fun systemBoxId(connection: SQLiteConnection): Long =
        connection.prepare("SELECT Id FROM CardBox WHERE SystemKey = 'system' ORDER BY Id").use {
            if (it.step()) it.getLong(0) else 0L
        }

    // The row is not decoded, so a damaged card or collection still takes the save.
    private fun hasRow(table: String, id: Long, connection: SQLiteConnection): Boolean =
        connection.prepare("SELECT 1 FROM $table WHERE Id = ?").use {
            it.bindLong(1, id)
            it.step()
        }

    private fun titled(prayers: List<QuickAddPrayer>): List<QuickAddPrayer> {
        val titled = prayers.mapNotNull { prayer ->
            val title = prayer.title.trim { PrayerStore.isWhiteSpace(it) }
            if (title.isEmpty()) return@mapNotNull null
            val details = prayer.details?.trim { PrayerStore.isWhiteSpace(it) }
            QuickAddPrayer(title, details?.ifEmpty { null })
        }
        if (titled.isEmpty()) throw PrayerStoreError.EmptyTitle()
        return titled
    }

    private fun insert(
        prayers: List<QuickAddPrayer>,
        cardId: Long,
        ticks: Long,
        connection: SQLiteConnection,
    ): QuickAddResult {
        for (prayer in prayers) {
            PrayerStore.insertRow(PrayerDraft(cardId, prayer.title, prayer.details), ticks, connection)
        }
        return QuickAddResult(cardId, prayers.size)
    }

    private companion object {
        const val SYSTEM_KEY = "quick_add"
    }
}
