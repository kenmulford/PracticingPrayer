package com.multithreadedllc.prayercards.prayerkit.import

import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStoreError
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.TextNormalization
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

// No error holds the prayer's text, because a failure may be logged.
sealed class ImportResolverError(message: String) : Exception(message) {
    class LookupFailed : ImportResolverError("The card's prayers could not be read")

    class NothingToSave : ImportResolverError("There is no prayer to save")

    data class WriteFailed(val savedCount: Int) : ImportResolverError("The import could not be saved")
}

data class ImportSaveResult(val cardId: Long, val savedCount: Int)

/** [resolve] and [save] block, so call them off the main thread. */
class ImportResolver(private val database: PrayerDatabase, private val dateFormatter: DateTimeFormatter) {
    fun resolve(payload: SharePayload, target: ImportTarget): ImportResolution {
        val prayers = when (payload) {
            is SharePayload.Request -> listOf(payload.prayer)
            is SharePayload.Card -> payload.requests
        }
        if (target !is ImportTarget.ExistingCard) return ImportResolution(target, prayers)
        val existing = try {
            PrayerStore(database).prayers(target.id)
        } catch (_: Exception) {
            return ImportResolution(target, prayers, lookupError = ImportResolverError.LookupFailed())
        }
        val keys = existing.mapTo(mutableSetOf()) { matchKey(it.record.title) }
        val (duplicates, fresh) = prayers.partition { matchKey(it.title) in keys }
        return ImportResolution(target, toImport = fresh, alreadyOnCard = duplicates)
    }

    /**
     * Saves in one transaction, so a failure keeps none of the import. It checks neither the
     * collection that [boxId] names nor any card's protection.
     */
    fun save(
        resolution: ImportResolution,
        newCardTitle: String? = null,
        boxId: Long = 0,
        now: LocalDateTime,
    ): ImportSaveResult {
        if (resolution.hasNothingToSave) throw ImportResolverError.NothingToSave()
        val drafts = resolution.toImport.mapNotNull { prayer ->
            val title = cleaned(prayer.title)
            if (title.isEmpty()) {
                null
            } else {
                title to prayer.notes?.let { cleaned(it) }?.ifEmpty { null }
            }
        }
        val cardTitle = newCardTitle?.let { cleaned(it) }?.ifEmpty { null } ?: defaultCardTitle(now, dateFormatter)
        return try {
            database.write { connection ->
                val ticks = now.ticks
                val cardId = when (val target = resolution.target) {
                    ImportTarget.NewCard -> CardMutations.insertRow(
                        CardDraft(title = cardTitle, boxId = boxId, isImported = true),
                        ticks,
                        connection = connection,
                    )

                    is ImportTarget.ExistingCard -> {
                        PrayerCardRecord.fetch(connection, target.id)
                            ?: throw PrayerStoreError.CardNotFound(target.id)
                        target.id
                    }
                }
                for ((title, details) in drafts) {
                    PrayerStore.insertRow(
                        PrayerDraft(prayerCardId = cardId, title = title, details = details, isImported = true),
                        ticks,
                        connection,
                    )
                }
                ImportSaveResult(cardId, drafts.size)
            }
        } catch (_: Exception) {
            // The cause is dropped, because a driver's message can quote what it was writing.
            throw ImportResolverError.WriteFailed(savedCount = 0)
        }
    }

    private fun cleaned(text: String): String =
        TextNormalization.normalizeQuotes(text).trim { it.isUnicodeWhitespace() }

    // NFC, because Swift compares strings by their canonical form and Kotlin by their code units.
    private fun matchKey(title: String): String = TextOrder.composed(
        TextNormalization.collapseWhitespace(TextNormalization.normalizeQuotes(title)).lowercase(),
    )

    companion object {
        /** [dateFormatter] writes the month and day, which the app localizes. */
        fun defaultCardTitle(now: LocalDateTime, dateFormatter: DateTimeFormatter): String =
            "Imported " + dateFormatter.format(now)
    }
}
