package com.multithreadedllc.prayercards.prayerkit.import

import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private val now: LocalDateTime = LocalDateTime.of(2027, 1, 15, 8, 0)
private val formatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)

private fun withCopy(body: (PrayerDatabase, ImportResolver) -> Unit) =
    withContractCopy("long-upgraded.db") { copy ->
        PrayerDatabase(copy.path).use { database -> body(database, ImportResolver(database, formatter)) }
    }

private fun PrayerDatabase.execute(vararg statements: String) = write { connection ->
    statements.forEach { connection.execSQL(it) }
}

private fun PrayerDatabase.count(table: String, clause: String = "1"): Int = read { connection ->
    connection.prepare("SELECT COUNT(*) FROM $table WHERE $clause").use {
        it.step()
        it.getInt(0)
    }
}

private fun PrayerDatabase.card(id: Long): PrayerCardRecord =
    read { requireNotNull(PrayerCardRecord.fetch(it, id)) }

private fun PrayerDatabase.prayersOn(cardId: Long): List<PrayerRequestRecord> = read { connection ->
    PrayerRequestRecord.fetchAll(connection).filter { it.prayerCardId == cardId }.sortedBy { it.id }
}

/** Every row that an import can write, to show that a refused or failed save changed none. */
private fun PrayerDatabase.storedRows(): List<Any> = read { connection ->
    PrayerCardRecord.fetchAll(connection) +
        PrayerRequestRecord.fetchAll(connection) +
        PrayerCardTagRecord.fetchAll(connection)
}

private fun titles(prayers: List<SharedPrayer>) = prayers.map { it.title }

private fun request(title: String, notes: String? = null) = SharePayload.Request(SharedPrayer(title, notes))

private fun cardOf(vararg titles: String) = SharePayload.Card("X", titles.map { SharedPrayer(it, null) })

private val splitPayload = SharePayload.Card(
    "X",
    listOf(SharedPrayer("sample  prayer ENTRY 1", "other"), SharedPrayer("New One", null)),
)

class ImportResolverTests {
    @Test
    fun newCardCreatesImportedLooseCardWithDefaultTitle() = withCopy { database, resolver ->
        val payload = SharePayload.Card("Ignored", listOf(SharedPrayer("One", null), SharedPrayer("Two", "n")))
        val date = LocalDateTime.of(2026, 3, 5, 12, 0)

        val result = resolver.save(resolver.resolve(payload, ImportTarget.NewCard), now = date)

        assertEquals(2, result.savedCount)
        val expectedCard = PrayerCardRecord(
            id = result.cardId, title = "Imported Mar 5", canNotify = false,
            prayerFrequency = PrayerFrequency.Weekly, isAnswered = false, isFavorite = false, isSystem = false,
            isImported = true, protectionMode = CardProtectionMode.Unprotected, boxId = 0, preArchiveBoxId = null,
            systemKey = null, createdAtTicks = date.ticks, updatedAtTicks = date.ticks,
        )
        assertEquals(expectedCard, database.card(result.cardId))
        val saved = database.prayersOn(result.cardId)
        assertEquals(listOf("One" to null, "Two" to "n"), saved.map { it.title to it.details })
        assertEquals(
            PrayerRequestRecord(
                id = saved[0].id, prayerCardId = result.cardId, title = "One", details = null, canNotify = false,
                prayerFrequency = PrayerFrequency.Weekly, isAnswered = false, answeredAtTicks = null,
                notifyHour = 9, notifyMinute = 0, notifyDayOfWeek = -1, notifyDayOfMonth = -1,
                notifyDateTicks = null, isImported = true, createdAtTicks = date.ticks, updatedAtTicks = date.ticks,
            ),
            saved[0],
        )
        assertEquals(true, saved[1].isImported)
    }

    @Test
    fun newCardUsesBoxId() = withCopy { database, resolver ->
        val result = resolver.save(resolver.resolve(request("One"), ImportTarget.NewCard), boxId = 2, now = now)

        assertEquals(2L, database.card(result.cardId).boxId)
    }

    @Test
    fun newCardRunsNoMatching() = withCopy { database, resolver ->
        val payloads = listOf(request("Sample Prayer Entry 1"), cardOf("Sample Prayer Entry 1", "New One"))

        // The database is not reentrant, so a read by `resolve` would throw inside this block.
        val resolutions = database.read { payloads.map { resolver.resolve(it, ImportTarget.NewCard) } }

        assertEquals(listOf("Sample Prayer Entry 1"), titles(resolutions[0].toImport))
        assertEquals(listOf("Sample Prayer Entry 1", "New One"), titles(resolutions[1].toImport))
        resolutions.forEach {
            assertTrue(it.alreadyOnCard.isEmpty())
            assertNull(it.lookupError)
        }
    }

    @Test
    fun existingCardSplitsDuplicates() = withCopy { _, resolver ->
        val resolution = resolver.resolve(splitPayload, ImportTarget.ExistingCard(1))

        assertEquals(listOf("sample  prayer ENTRY 1"), titles(resolution.alreadyOnCard))
        assertEquals(listOf("New One"), titles(resolution.toImport))
        assertNull(resolution.lookupError)
    }

    @Test
    fun answeredPrayersMatchAndEachListKeepsTheSharedOrder() = withCopy { database, resolver ->
        database.execute("UPDATE PrayerRequest SET IsAnswered = 1 WHERE PrayerCardId = 2")
        val payload = cardOf("Zed", "Fixture Prayer 2", "Alpha", "Fixture Prayer 1")

        val resolution = resolver.resolve(payload, ImportTarget.ExistingCard(2))

        assertEquals(listOf("Fixture Prayer 2", "Fixture Prayer 1"), titles(resolution.alreadyOnCard))
        assertEquals(listOf("Zed", "Alpha"), titles(resolution.toImport))
    }

    @Test
    fun matchNormalizesQuotes() = withCopy { database, resolver ->
        database.execute("UPDATE PrayerRequest SET Title = 'Mom\u2019s surgery' WHERE Id = 1")

        val resolution = resolver.resolve(request("Mom's surgery"), ImportTarget.ExistingCard(1))

        assertEquals(listOf("Mom's surgery"), titles(resolution.alreadyOnCard))
    }

    @Test
    fun matchIgnoresComposedAndDecomposedAccents() = withCopy { database, resolver ->
        database.execute("UPDATE PrayerRequest SET Title = 'Ren\u00E9 and Zo\u0065\u0308' WHERE Id = 1")

        val resolution = resolver.resolve(request("REN\u0045\u0301 AND ZO\u00CB"), ImportTarget.ExistingCard(1))

        assertEquals(1, resolution.alreadyOnCard.size)
        assertTrue(resolution.toImport.isEmpty())
    }

    @Test
    fun matchIgnoresNoBreakSpacesAndOuterWhiteSpace() = withCopy { database, resolver ->
        database.execute("UPDATE PrayerRequest SET Title = 'Mom\u00A0 surgery' WHERE Id = 1")

        val resolution = resolver.resolve(request("\u00A0 mom surgery \n"), ImportTarget.ExistingCard(1))

        assertEquals(1, resolution.alreadyOnCard.size)
        assertTrue(resolution.toImport.isEmpty())
    }

    @Test
    fun equalSharedTitlesTheCardDoesNotHoldBothStay() = withCopy { _, resolver ->
        val resolution = resolver.resolve(cardOf("Twice", "Twice"), ImportTarget.ExistingCard(1))

        assertEquals(listOf("Twice", "Twice"), titles(resolution.toImport))
        assertTrue(resolution.alreadyOnCard.isEmpty())
    }

    @Test
    fun cardWithNoPrayersAndIdOfNoCardImportEverything() = withCopy { database, resolver ->
        database.execute("DELETE FROM PrayerRequest WHERE PrayerCardId = 1")

        for (id in listOf(1L, 999L)) {
            val resolution = resolver.resolve(splitPayload, ImportTarget.ExistingCard(id))

            assertEquals(splitPayload.requests, resolution.toImport)
            assertTrue(resolution.alreadyOnCard.isEmpty())
            assertNull(resolution.lookupError)
        }
    }

    @Test
    fun existingCardSavesOnlyToImport() = withCopy { database, resolver ->
        val result = resolver.save(resolver.resolve(splitPayload, ImportTarget.ExistingCard(1)), now = now)

        assertEquals(ImportSaveResult(cardId = 1, savedCount = 1), result)
        assertEquals(5, database.count("PrayerRequest", "PrayerCardId = 1"))
        assertEquals(1, database.count("PrayerRequest", "Title = 'New One' AND IsImported = 1"))
    }

    @Test
    fun existingCardRowStaysAsStored() = withCopy { database, resolver ->
        val stored = database.card(1)
        val cards = database.count("PrayerCard")

        resolver.save(
            resolver.resolve(splitPayload, ImportTarget.ExistingCard(1)),
            newCardTitle = "Other", boxId = 2, now = now,
        )

        assertEquals(stored, database.card(1))
        assertEquals(cards, database.count("PrayerCard"))
    }

    @Test
    fun movedDuplicateIsSaved() = withCopy { database, resolver ->
        val resolution = resolver.resolve(splitPayload, ImportTarget.ExistingCard(1))

        val moved = resolution.moveToImport(0)
        resolver.save(moved, now = now)

        assertEquals(listOf("New One", "sample  prayer ENTRY 1"), titles(moved.toImport))
        assertTrue(moved.alreadyOnCard.isEmpty())
        assertEquals(listOf("sample  prayer ENTRY 1"), titles(resolution.alreadyOnCard))
        assertEquals(6, database.count("PrayerRequest", "PrayerCardId = 1"))
    }

    @Test
    fun moveToImportRefusesAnIndexOutsideTheList() = withCopy { _, resolver ->
        val resolution = resolver.resolve(splitPayload, ImportTarget.ExistingCard(1))

        for (index in listOf(-1, 1)) {
            assertThrows(IndexOutOfBoundsException::class.java) { resolution.moveToImport(index) }
        }
    }

    @Test
    fun allDuplicatesRejectsSave() = withCopy { database, resolver ->
        val stored = database.storedRows()
        val resolution = resolver.resolve(
            cardOf("Fixture Prayer 1", "Fixture Prayer 2"), ImportTarget.ExistingCard(2),
        )

        assertTrue(resolution.isAllDuplicates)
        assertTrue(resolution.hasNothingToSave)
        assertFalse(resolution.isEmpty)
        assertThrows(ImportResolverError.NothingToSave::class.java) { resolver.save(resolution, now = now) }
        assertEquals(stored, database.storedRows())
    }

    @Test
    fun emptyPayloadRejectsSave() = withCopy { database, resolver ->
        val stored = database.storedRows()
        val resolution = resolver.resolve(cardOf(), ImportTarget.NewCard)

        assertTrue(resolution.isEmpty)
        assertFalse(resolution.isAllDuplicates)
        assertThrows(ImportResolverError.NothingToSave::class.java) { resolver.save(resolution, now = now) }
        assertEquals(stored, database.storedRows())
    }

    @Test
    fun onlyBlankTitlesRejectSave() = withCopy { database, resolver ->
        val stored = database.storedRows()
        val resolution = resolver.resolve(cardOf("  ", "\u00A0\n"), ImportTarget.NewCard)

        assertFalse(resolution.isEmpty)
        assertTrue(resolution.hasNothingToSave)
        assertThrows(ImportResolverError.NothingToSave::class.java) { resolver.save(resolution, now = now) }
        assertEquals(stored, database.storedRows())
    }

    @Test
    fun lookupFailureImportsEverything() = withCopy { database, resolver ->
        database.execute("DROP TABLE PrayerCardTag")

        val resolution = resolver.resolve(request("Sample Prayer Entry 1"), ImportTarget.ExistingCard(1))

        assertTrue(resolution.lookupError is ImportResolverError.LookupFailed)
        assertEquals(1, resolution.toImport.size)
        assertTrue(resolution.alreadyOnCard.isEmpty())
        assertEquals(7, database.count("PrayerRequest"))
    }

    @Test
    fun writeFailureRollsBack() = withCopy { database, resolver ->
        database.execute(
            "CREATE TRIGGER boom BEFORE INSERT ON PrayerRequest WHEN NEW.Title = 'Boom' " +
                "BEGIN SELECT RAISE(ABORT, 'boom'); END",
        )
        val stored = database.storedRows()

        for (target in listOf(ImportTarget.NewCard, ImportTarget.ExistingCard(1))) {
            val resolution = resolver.resolve(cardOf("A", "Boom"), target)

            val error = assertThrows(ImportResolverError.WriteFailed::class.java) {
                resolver.save(resolution, now = now)
            }

            assertEquals(0, error.savedCount)
            assertEquals(stored, database.storedRows())
        }
    }

    @Test
    fun missingExistingCardFailsWrite() = withCopy { database, resolver ->
        val stored = database.storedRows()
        val resolution = resolver.resolve(request("A"), ImportTarget.ExistingCard(999))

        val error = assertThrows(ImportResolverError.WriteFailed::class.java) { resolver.save(resolution, now = now) }

        assertEquals(0, error.savedCount)
        assertEquals(stored, database.storedRows())
    }

    @Test
    fun blankTitlesDropped() = withCopy { database, resolver ->
        val result = resolver.save(resolver.resolve(cardOf("A", "   "), ImportTarget.NewCard), now = now)

        assertEquals(1, result.savedCount)
        assertEquals(listOf("A"), database.prayersOn(result.cardId).map { it.title })
    }

    @Test
    fun savedTextNormalized() = withCopy { database, resolver ->
        val payload = request("  \u201CHi\u201D  ", "  ")

        val result = resolver.save(resolver.resolve(payload, ImportTarget.ExistingCard(1)), now = now)

        assertEquals(1, result.savedCount)
        val row = database.prayersOn(1).last()
        assertEquals("\"Hi\"", row.title)
        assertNull(row.details)

        val detailed = request("Two", "\u00A0 Mom\u2019s \n")
        resolver.save(resolver.resolve(detailed, ImportTarget.ExistingCard(1)), now = now)
        assertEquals("Mom's", database.prayersOn(1).last().details)
    }

    @Test
    fun newCardTitleIsCleanedAndABlankOneTakesTheDefault() = withCopy { database, resolver ->
        val resolution = resolver.resolve(request("One"), ImportTarget.NewCard)

        fun savedTitle(newCardTitle: String?) =
            database.card(resolver.save(resolution, newCardTitle = newCardTitle, now = now).cardId).title

        assertEquals("Mom's card", savedTitle("\u00A0 Mom\u2019s card \n"))
        assertEquals("Imported Jan 15", savedTitle(null))
        assertEquals("Imported Jan 15", savedTitle(" \u00A0 "))
        assertEquals("Imported Jan 15", ImportResolver.defaultCardTitle(now, formatter))
    }
}
