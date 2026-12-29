package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.contractDb
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private fun card(
    id: Long,
    mode: CardProtectionMode? = CardProtectionMode.Unprotected,
    boxId: Long? = 0,
) = PrayerCardRecord(
    id = id, title = "Card $id", canNotify = false, prayerFrequency = PrayerFrequency.Weekly, isAnswered = false,
    isFavorite = false, isSystem = false, isImported = false, protectionMode = mode, boxId = boxId,
    preArchiveBoxId = null, systemKey = null, createdAtTicks = 1, updatedAtTicks = 1,
)

private fun box(id: Long, protectAll: Boolean, mode: CardProtectionMode) = CardBoxRecord(
    id = id, name = "Box $id", isSystem = false, systemKey = null, sortOrder = 0,
    protectAllCards = protectAll, cardProtectionMode = mode, createdAtTicks = 1, updatedAtTicks = 1,
)

private fun prayer(id: Long, card: Long) = PrayerRequestRecord(
    id = id, prayerCardId = card, title = "Prayer $id", details = null, canNotify = false,
    prayerFrequency = PrayerFrequency.Weekly, isAnswered = false, answeredAtTicks = null, notifyHour = null,
    notifyMinute = null, notifyDayOfWeek = null, notifyDayOfMonth = null, notifyDateTicks = null,
    isImported = null, createdAtTicks = 1, updatedAtTicks = 1,
)

private fun interaction(id: Long, prayer: Long) = PrayerInteractionRecord(
    id = id, prayerId = prayer, interactionType = "Prayed", interactionAtTicks = 1,
    createdAtTicks = 1, updatedAtTicks = 1,
)

private fun junction(id: Long, request: Long?) =
    PrayerCardTagRecord(id = id, prayerCardId = 0, prayerTagId = 1, prayerRequestId = request, createdAtTicks = 1)

private fun split(
    cards: List<PrayerCardRecord>,
    boxes: List<CardBoxRecord> = emptyList(),
    prayers: List<PrayerRequestRecord> = emptyList(),
    interactions: List<PrayerInteractionRecord> = emptyList(),
    junctions: List<PrayerCardTagRecord> = emptyList(),
) = ConfidentialExportSplitter.split(cards, boxes, prayers, interactions, junctions)

private data class Rows(
    val cards: List<PrayerCardRecord>,
    val prayers: List<PrayerRequestRecord>,
    val interactions: List<PrayerInteractionRecord>,
    val junctions: List<PrayerCardTagRecord>,
    val boxes: List<CardBoxRecord>,
) {
    companion object {
        fun read(file: File): Rows = PrayerDatabase(file.path).use { database ->
            database.read { db ->
                Rows(
                    cards = PrayerCardRecord.fetchAll(db).sortedBy { it.id },
                    prayers = PrayerRequestRecord.fetchAll(db).sortedBy { it.id },
                    interactions = PrayerInteractionRecord.fetchAll(db).sortedBy { it.id },
                    junctions = PrayerCardTagRecord.fetchAll(db).sortedBy { it.id },
                    boxes = CardBoxRecord.fetchAll(db).sortedBy { it.id },
                )
            }
        }
    }

    fun split(cards: List<PrayerCardRecord> = this.cards, boxes: List<CardBoxRecord> = this.boxes) =
        split(cards, boxes, prayers, interactions, junctions)
}

private fun Rows.firstCardHidden() =
    cards.mapIndexed { index, card -> if (index == 0) card.copy(protectionMode = CardProtectionMode.Hidden) else card }

class ConfidentialExportSplitterTests {
    @get:Rule
    val folder = TemporaryFolder()

    private val destination by lazy { File(folder.root, "scrubbed.db") }

    private fun source(): File = contractDb("long-upgraded.db").copyTo(File(folder.root, "source.db"))

    @Test
    fun ownModeIsConfidential() {
        val result = split(listOf(card(1, mode = CardProtectionMode.Hidden), card(2)))

        assertEquals(listOf(1L), result.confidentialCards.map { it.id })
        assertEquals(listOf(2L), result.remainingCards.map { it.id })
    }

    @Test
    fun boxProtectAllCardsInherits() {
        val result = split(
            cards = listOf(card(1, boxId = 10), card(2, boxId = 11)),
            boxes = listOf(
                box(10, protectAll = true, mode = CardProtectionMode.LockedVisible),
                box(11, protectAll = false, mode = CardProtectionMode.Hidden),
            ),
        )

        assertEquals(listOf(1L), result.confidentialCards.map { it.id })
        assertEquals(listOf(2L), result.remainingCards.map { it.id })
    }

    @Test
    fun unknownBoxIdUsesOwnMode() {
        val result = split(listOf(card(1, mode = CardProtectionMode.Hidden, boxId = 99), card(2, boxId = 99)))

        assertEquals(listOf(1L), result.confidentialCards.map { it.id })
        assertEquals(listOf(2L), result.remainingCards.map { it.id })
    }

    @Test
    fun nilBoxIdIsLoose() {
        val result = split(
            cards = listOf(
                card(1, mode = CardProtectionMode.Hidden, boxId = null),
                card(2, mode = null, boxId = null),
            ),
            boxes = listOf(box(5, protectAll = true, mode = CardProtectionMode.Hidden)),
        )

        assertEquals(listOf(1L), result.confidentialCards.map { it.id })
        assertEquals(listOf(2L), result.remainingCards.map { it.id })
    }

    @Test
    fun theFirstCollectionOfAnIdIsKept() {
        val result = split(
            cards = listOf(card(1, boxId = 10)),
            boxes = listOf(
                box(10, protectAll = true, mode = CardProtectionMode.Hidden),
                box(10, protectAll = false, mode = CardProtectionMode.Unprotected),
            ),
        )

        assertEquals(listOf(1L), result.confidentialCards.map { it.id })
    }

    @Test
    fun prayersInteractionsJunctionsFollow() {
        val result = split(
            cards = listOf(card(1, mode = CardProtectionMode.Hidden), card(2)),
            prayers = listOf(prayer(100, card = 1), prayer(101, card = 2)),
            interactions = listOf(interaction(500, prayer = 100), interaction(501, prayer = 101)),
            junctions = listOf(junction(900, request = 100), junction(901, request = 101)),
        )

        assertEquals(listOf(100L), result.confidentialPrayers.map { it.id })
        assertEquals(listOf(101L), result.remainingPrayers.map { it.id })
        assertEquals(listOf(500L), result.confidentialInteractions.map { it.id })
        assertEquals(listOf(501L), result.remainingInteractions.map { it.id })
        assertEquals(listOf(900L), result.confidentialTagJunctions.map { it.id })
        assertEquals(listOf(901L), result.remainingTagJunctions.map { it.id })
    }

    @Test
    fun zeroOrNilRequestIdJunctionStaysInRemainder() {
        val result = split(
            cards = listOf(card(1, mode = CardProtectionMode.Hidden)),
            // A prayer with id 0 would own the zero link if zero were not left out.
            prayers = listOf(prayer(100, card = 1), prayer(0, card = 1)),
            junctions = listOf(junction(1, request = 0), junction(2, request = null)),
        )

        assertEquals(emptyList<PrayerCardTagRecord>(), result.confidentialTagJunctions)
        assertEquals(listOf(1L, 2L), result.remainingTagJunctions.map { it.id })
    }

    @Test
    fun noConfidentialCardsReturnsEmptyLists() {
        val result = split(
            cards = listOf(card(1)),
            prayers = listOf(prayer(100, card = 1)),
            interactions = listOf(interaction(500, prayer = 100)),
            junctions = listOf(junction(900, request = 100)),
        )

        assertTrue(result.confidentialCards.isEmpty())
        assertTrue(result.confidentialPrayers.isEmpty())
        assertTrue(result.confidentialInteractions.isEmpty())
        assertTrue(result.confidentialTagJunctions.isEmpty())
        assertEquals(1, result.remainingCards.size)
    }

    @Test
    fun scrubbedCopyDropsConfidentialRows() {
        val source = source()
        val before = source.readBytes()
        val rows = Rows.read(source)
        val result = rows.split(cards = rows.firstCardHidden())
        assertFalse(result.confidentialCards.isEmpty())
        assertFalse(result.confidentialPrayers.isEmpty())

        ScrubbedDatabase.write(source, destination, result)

        val scrubbed = Rows.read(destination)
        assertEquals(result.remainingCards.map { it.id }, scrubbed.cards.map { it.id })
        assertEquals(result.remainingPrayers, scrubbed.prayers)
        assertEquals(result.remainingInteractions, scrubbed.interactions)
        assertEquals(result.remainingTagJunctions, scrubbed.junctions)
        assertEquals(rows.cards.size - result.confidentialCards.size, scrubbed.cards.size)
        assertArrayEquals(before, source.readBytes())
    }

    @Test
    fun scrubbedCopyWithNoConfidentialKeepsEveryRow() {
        val source = source()
        val rows = Rows.read(source)
        val result = rows.split(
            cards = rows.cards.map { it.copy(protectionMode = CardProtectionMode.Unprotected) },
            boxes = rows.boxes.map { it.copy(protectAllCards = false) },
        )
        assertTrue(result.confidentialCards.isEmpty())

        ScrubbedDatabase.write(source, destination, result)

        assertEquals(rows, Rows.read(destination))
    }

    @Test
    fun scrubbedCopyLeavesNoConfidentialTextInFreePages() {
        val source = source()
        val confidentialCardId = Rows.read(source).cards.first().id
        // Enough bulk that the deletes free whole pages, which keep their bytes unless the scrub clears them.
        PrayerDatabase(source.path).use { database ->
            database.write { db ->
                repeat(300) {
                    db.insertPrayer(confidentialCardId, "LEAKTITLE-$it", "leakdetail-$it ".repeat(20))
                }
            }
        }
        val rows = Rows.read(source)
        val result = rows.split(cards = rows.firstCardHidden())
        val remaining = result.remainingCards.map { it.title } +
            result.remainingPrayers.flatMap { listOfNotNull(it.title, it.details) }
        val needles = (
            result.confidentialCards.map { it.title } +
                result.confidentialPrayers.flatMap { listOfNotNull(it.title, it.details) }
            ).filter { needle -> needle.isNotEmpty() && remaining.none { needle in it } }
        assertFalse(needles.isEmpty())
        val before = source.readBytes()
        for (needle in needles) assertTrue(needle, before.holds(needle))

        ScrubbedDatabase.write(source, destination, result)

        val after = destination.readBytes()
        for (needle in needles) assertFalse("$needle survived the scrub", after.holds(needle))
    }
}
