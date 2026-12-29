package com.multithreadedllc.prayercards.prayerkit.prayers

import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutationError
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.RecordDecodingError
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

private val now: LocalDateTime = LocalDateTime.of(2027, 1, 15, 8, 0)

private fun withCopy(body: (PrayerDatabase, QuickAddSaver) -> Unit) =
    withContractCopy("long-upgraded.db") { copy ->
        PrayerDatabase(copy.path).use { body(it, QuickAddSaver(it)) }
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

/** Every row that a save can write, to show that a refused or failed save changed none. */
private fun PrayerDatabase.storedRows(): List<Any> = read { connection ->
    PrayerCardRecord.fetchAll(connection) +
        PrayerRequestRecord.fetchAll(connection) +
        PrayerCardTagRecord.fetchAll(connection)
}

private fun PrayerDatabase.failPrayerInserts(title: String) = execute(
    "CREATE TRIGGER boom BEFORE INSERT ON PrayerRequest WHEN NEW.Title = '$title' " +
        "BEGIN SELECT RAISE(ABORT, 'boom'); END",
)

// long-upgraded.db holds one card with the quick_add key, as Id 4 in the system collection.
private fun PrayerDatabase.removeSystemCard() = execute("DELETE FROM PrayerCard WHERE SystemKey = 'quick_add'")

private fun prayers(vararg titles: String) = titles.map { QuickAddPrayer(it) }

private fun newCard(title: String, boxId: Long = 0, prayers: List<QuickAddPrayer> = prayers("A")) =
    QuickAddRequest(QuickAddTarget.NewCard(title, boxId), prayers)

private fun existingCard(id: Long, prayers: List<QuickAddPrayer> = prayers("A")) =
    QuickAddRequest(QuickAddTarget.ExistingCard(id), prayers)

class QuickAddSaverTests {
    @Test
    fun newCardSavesCardAndTitledPrayers() = withCopy { database, saver ->
        val request = newCard(
            " Family ",
            prayers = listOf(
                QuickAddPrayer("A", " note "),
                QuickAddPrayer("  "),
                QuickAddPrayer(" B\n", "   "),
            ),
        )

        val result = saver.save(request, now)

        assertEquals(2, result.savedCount)
        assertEquals(5, database.count("PrayerCard"))
        assertEquals(9, database.count("PrayerRequest"))
        val card = database.card(result.cardId)
        assertEquals("Family", card.title)
        assertEquals(0L, card.boxId)
        assertEquals(false, card.isSystem)
        assertNull(card.systemKey)
        val saved = database.prayersOn(result.cardId)
        assertEquals(listOf("A", "B"), saved.map { it.title })
        assertEquals(listOf("note", null), saved.map { it.details })
    }

    @Test
    fun newCardGoesInTheChosenCollection() = withCopy { database, saver ->
        val result = saver.save(newCard("Family", boxId = 1), now)

        assertEquals(1L, database.card(result.cardId).boxId)
    }

    @Test
    fun existingCardSavesPrayers() = withCopy { database, saver ->
        val stored = database.card(1)

        val result = saver.save(existingCard(1, prayers("One")), now)

        assertEquals(QuickAddResult(cardId = 1, savedCount = 1), result)
        assertEquals(4, database.count("PrayerCard"))
        assertEquals(8, database.count("PrayerRequest"))
        assertEquals(stored, database.card(1))
    }

    @Test
    fun protectedExistingCardIsSavedTo() = withCopy { database, saver ->
        database.execute("UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 1")

        val result = saver.save(existingCard(1), now)

        assertEquals(1, result.savedCount)
        assertEquals(8, database.count("PrayerRequest"))
    }

    @Test
    fun prayerInsertFailureLeavesNoCard() = withCopy { database, saver ->
        database.failPrayerInserts("Boom")
        val stored = database.storedRows()

        assertThrows(RuntimeException::class.java) {
            saver.save(newCard("Family", prayers = prayers("A", "Boom")), now)
        }

        assertEquals(stored, database.storedRows())
    }

    @Test
    fun blankCardTitleThrows() = withCopy { database, saver ->
        val stored = database.storedRows()

        assertThrows(CardMutationError.EmptyTitle::class.java) { saver.save(newCard("  "), now) }
        assertThrows(CardMutationError.EmptyTitle::class.java) { saver.save(newCard("\u00A0\n"), now) }

        assertEquals(stored, database.storedRows())
    }

    @Test
    fun missingBoxThrows() = withCopy { database, saver ->
        val stored = database.storedRows()

        val error = assertThrows(CardMutationError.BoxNotFound::class.java) {
            saver.save(newCard("X", boxId = 999), now)
        }

        assertEquals(999L, error.id)
        assertEquals(stored, database.storedRows())
    }

    @Test
    fun missingCardThrows() = withCopy { database, saver ->
        val stored = database.storedRows()

        val error = assertThrows(PrayerStoreError.CardNotFound::class.java) {
            saver.save(existingCard(999), now)
        }

        assertEquals(999L, error.id)
        assertEquals(stored, database.storedRows())
    }

    @Test
    fun noTitledPrayerThrows() = withCopy { database, saver ->
        val stored = database.storedRows()

        listOf(emptyList(), prayers(" "), prayers("\u00A0")).forEach { untitled ->
            assertThrows(PrayerStoreError.EmptyTitle::class.java) {
                saver.save(newCard("X", prayers = untitled), now)
            }
            assertThrows(PrayerStoreError.EmptyTitle::class.java) {
                saver.saveToSystemCard(untitled, now)
            }
        }

        assertEquals(stored, database.storedRows())
    }

    @Test
    fun theFirstProblemReportedIsThePrayersThenTheTitleThenTheCollection() = withCopy { _, saver ->
        assertThrows(PrayerStoreError.EmptyTitle::class.java) {
            saver.save(newCard(" ", boxId = 999, prayers = prayers(" ")), now)
        }
        assertThrows(CardMutationError.EmptyTitle::class.java) {
            saver.save(newCard(" ", boxId = 999), now)
        }
    }

    @Test
    fun savedPrayersAreNotImported() = withCopy { database, saver ->
        val result = saver.save(newCard("X"), now)

        assertEquals(1, database.count("PrayerCard", "Id = ${result.cardId} AND IsImported = 0"))
        val saved = database.prayersOn(result.cardId).single()
        val expected = PrayerRequestRecord(
            id = saved.id, prayerCardId = result.cardId, title = "A", details = null, canNotify = false,
            prayerFrequency = PrayerFrequency.Weekly, isAnswered = false, answeredAtTicks = null, notifyHour = 9,
            notifyMinute = 0, notifyDayOfWeek = -1, notifyDayOfMonth = -1, notifyDateTicks = null,
            isImported = false, createdAtTicks = now.ticks, updatedAtTicks = now.ticks,
        )
        assertEquals(expected, saved)
        // NULL reads back as false, so the stored values are asked for too.
        assertEquals(1, database.count("PrayerRequest", "Id = ${saved.id} AND IsImported = 0"))
        assertEquals(0, database.count("PrayerCardTag", "PrayerRequestId = ${saved.id}"))
    }

    @Test
    fun `The system card is found by its key, not its title`() = withCopy { database, saver ->
        database.execute("UPDATE PrayerCard SET Title = 'Renamed' WHERE Id = 4")
        val stored = database.card(4)

        val result = saver.saveToSystemCard(listOf(QuickAddPrayer(" A ", " note "), QuickAddPrayer("  ")), now)

        assertEquals(QuickAddResult(cardId = 4, savedCount = 1), result)
        assertEquals(4, database.count("PrayerCard"))
        assertEquals(1, database.count("PrayerRequest", "PrayerCardId = 4 AND Title = 'A' AND Details = 'note'"))
        assertEquals(stored, database.card(4))
    }

    @Test
    fun `The lowest Id wins among system cards`() = withCopy { database, saver ->
        database.execute("UPDATE PrayerCard SET SystemKey = 'quick_add' WHERE Id = 2")

        assertEquals(2L, saver.systemCard()?.card?.id)
        assertEquals(2L, saver.saveToSystemCard(prayers("A"), now).cardId)
    }

    @Test
    fun `A person's own Quick Add card is never used`() = withCopy { database, saver ->
        database.execute("UPDATE PrayerCard SET SystemKey = NULL, IsSystem = 0 WHERE Id = 4")
        val own = database.card(4)

        assertNull(saver.systemCard())
        val result = saver.saveToSystemCard(prayers("A"), now)

        assertNotEquals(4L, result.cardId)
        assertEquals(own, database.card(4))
        assertEquals(0, database.count("PrayerRequest", "PrayerCardId = 4"))
    }

    @Test
    fun `Launch upkeep leaves a person's own Quick Add card alone once the system card exists`() =
        withCopy { database, saver ->
            database.removeSystemCard()
            val ownId = saver.save(newCard("Quick Add"), now).cardId
            val first = saver.saveToSystemCard(prayers("B"), now)
            val own = database.card(ownId)

            SchemaUpkeep.run(database, now = now)

            assertEquals(own, database.card(ownId))
            assertEquals(first.cardId, saver.systemCard()?.card?.id)
            assertEquals(first.cardId, saver.saveToSystemCard(prayers("C"), now).cardId)
        }

    @Test
    fun `A missing system card is created`() = withCopy { database, saver ->
        database.removeSystemCard()

        val result = saver.saveToSystemCard(prayers("A"), now)

        val expected = PrayerCardRecord(
            id = result.cardId, title = "Quick Add", canNotify = false, prayerFrequency = PrayerFrequency.Weekly,
            isAnswered = false, isFavorite = false, isSystem = true, isImported = false,
            protectionMode = CardProtectionMode.Unprotected, boxId = 1, preArchiveBoxId = null,
            systemKey = "quick_add", createdAtTicks = now.ticks, updatedAtTicks = now.ticks,
        )
        assertEquals(expected, database.card(result.cardId))
        assertEquals(1, database.count("PrayerRequest", "PrayerCardId = ${result.cardId}"))
    }

    @Test
    fun aCreatedSystemCardGoesInTheSystemCollectionWithTheLowestId() = withCopy { database, saver ->
        database.removeSystemCard()
        database.execute(
            "INSERT INTO CardBox (Id, Name, IsSystem, SystemKey, SortOrder, ProtectAllCards, CardProtectionMode, " +
                "CreatedAt, UpdatedAt) VALUES (60, 'Second', 1, 'system', 1, 0, 0, 0, 0)",
        )

        val result = saver.saveToSystemCard(prayers("A"), now)

        assertEquals(1L, database.card(result.cardId).boxId)
    }

    @Test
    fun `A created system card has no collection without a System box`() = withCopy { database, saver ->
        database.removeSystemCard()
        database.execute("DELETE FROM CardBox WHERE SystemKey = 'system'")

        val result = saver.saveToSystemCard(prayers("A"), now)

        assertEquals(0L, database.card(result.cardId).boxId)
    }

    @Test
    fun `Two saves create one system card`() = withCopy { database, saver ->
        database.removeSystemCard()

        val first = saver.saveToSystemCard(prayers("A"), now)
        val second = saver.saveToSystemCard(prayers("B"), now)

        assertEquals(first.cardId, second.cardId)
        assertEquals(1, database.count("PrayerCard", "SystemKey = 'quick_add'"))
        assertEquals(2, database.count("PrayerRequest", "PrayerCardId = ${first.cardId}"))
    }

    @Test
    fun `A failed save leaves no system card`() = withCopy { database, saver ->
        database.removeSystemCard()
        database.failPrayerInserts("Boom")
        val stored = database.storedRows()

        assertThrows(RuntimeException::class.java) { saver.saveToSystemCard(prayers("A", "Boom"), now) }

        assertEquals(stored, database.storedRows())
    }

    @Test
    fun `A blank save creates no system card`() = withCopy { database, saver ->
        database.removeSystemCard()

        assertThrows(PrayerStoreError.EmptyTitle::class.java) { saver.saveToSystemCard(prayers(" "), now) }

        assertEquals(3, database.count("PrayerCard"))
        assertEquals(7, database.count("PrayerRequest"))
    }

    @Test
    fun `Reading a missing system card writes nothing`() = withCopy { database, saver ->
        database.removeSystemCard()

        assertNull(saver.systemCard())

        assertEquals(3, database.count("PrayerCard"))
    }

    @Test
    fun `The read returns the stored system card`() = withCopy { database, saver ->
        val stored = database.card(4)

        val found = requireNotNull(saver.systemCard())

        assertEquals(stored, found.card)
        assertEquals(stored.boxId, found.box?.id)
        assertEquals(CardProtectionMode.Unprotected, found.effectiveMode)
        assertEquals(stored, database.card(4))
    }

    @Test
    fun aSystemCardThatCannotBeDecodedThrows() = withCopy { database, saver ->
        database.execute("UPDATE PrayerCard SET ProtectionMode = 99 WHERE Id = 4")

        assertThrows(RecordDecodingError::class.java) { saver.systemCard() }
        assertThrows(RecordDecodingError::class.java) { saver.saveToSystemCard(prayers("A"), now) }

        assertEquals(4, database.count("PrayerCard"))
        assertEquals(7, database.count("PrayerRequest"))
    }

    @Test
    fun `A protected system card is read and saved to`() {
        for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
            for (fromCollection in listOf(false, true)) {
                withCopy { database, saver ->
                    if (fromCollection) {
                        database.execute(
                            "INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, " +
                                "CardProtectionMode, CreatedAt, UpdatedAt) " +
                                "VALUES (50, 'Private', 0, 1, 1, ${mode.rawValue}, 0, 0)",
                            "UPDATE PrayerCard SET BoxId = 50 WHERE Id = 4",
                        )
                    } else {
                        database.execute("UPDATE PrayerCard SET ProtectionMode = ${mode.rawValue} WHERE Id = 4")
                    }

                    val case = "$mode, fromCollection = $fromCollection"
                    assertEquals(case, mode, saver.systemCard()?.effectiveMode)
                    assertEquals(case, 4L, saver.saveToSystemCard(prayers("A"), now).cardId)
                    assertEquals(case, 1, database.count("PrayerRequest", "PrayerCardId = 4"))
                }
            }
        }
    }
}
