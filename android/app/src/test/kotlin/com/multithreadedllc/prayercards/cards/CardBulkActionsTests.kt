package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import java.io.File
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Archived Cards collection of the fixture. */
private const val ARCHIVED_BOX = 2L

private val NOW = LocalDateTime.of(2026, 12, 3, 9, 30)

class CardBulkActionsTests {
    private val writes = mutableListOf<String>()
    private val failures = mutableMapOf<Long, Exception>()

    /** For each rebuild asked for, the writes made before it. */
    private val rebuilds = mutableListOf<List<String>>()

    private val actions = CardBulkActions(
        moveCard = { id, boxId, _ -> write(id, "move $id to $boxId") },
        archiveCard = { id, _ -> write(id, "archive $id") },
        deleteCard = { write(it, "delete $it") },
        mergeCards = { ids, title ->
            write(ids.first(), "merge $ids $title")
            40L
        },
        planMerge = { error("No test here asks for a plan") },
        reconcileReminders = { rebuilds += writes.toList() },
        moveLowers = { _, _ -> false },
        archiveLowers = { false },
    )

    private fun write(id: Long, line: String) {
        failures[id]?.let { throw it }
        writes += line
    }

    @Test
    fun aMergeIsOneWriteThatTakesTheCardsInTheOrderTheyWereSelected() {
        val result = actions.merge(listOf(4, 2), "Family")

        assertEquals(listOf("merge [4, 2] Family"), writes)
        assertEquals(listOf(writes), rebuilds)
        assertEquals(setOf(2L, 4L), result.succeeded)
        assertEquals(40L, result.mergedId)
        assertNull(result.error)
    }

    @Test
    fun aMergeThatFailsHasChangedNoCard() {
        val failure = IllegalStateException("The disk is full")
        failures[4] = failure

        val result = actions.merge(listOf(4, 2), "Family")

        assertEquals(emptySet<Long>(), result.succeeded)
        assertSame(failure, result.error)
        assertEquals(emptyList<List<String>>(), rebuilds)
    }

    @Test
    fun aMoveMovesEveryCardInAscendingIdOrder() {
        val result = actions.move(setOf(4, 2, 3), boxId = 7)

        assertEquals(listOf("move 2 to 7", "move 3 to 7", "move 4 to 7"), writes)
        assertEquals(listOf(writes), rebuilds)
        assertEquals(setOf(2L, 3L, 4L), result.succeeded)
        assertNull(result.error)
    }

    @Test
    fun anArchiveArchivesEveryCard() {
        val result = actions.archive(setOf(3, 2))

        assertEquals(listOf("archive 2", "archive 3"), writes)
        assertEquals(listOf(writes), rebuilds)
        assertEquals(setOf(2L, 3L), result.succeeded)
        assertNull(result.error)
    }

    @Test
    fun aDeleteDeletesEveryCard() {
        val result = actions.delete(setOf(3, 2))

        assertEquals(listOf("delete 2", "delete 3"), writes)
        assertEquals(listOf(writes), rebuilds)
        assertEquals(setOf(2L, 3L), result.succeeded)
        assertNull(result.error)
    }

    @Test
    fun theFirstFailureStopsTheRun() {
        val failure = IllegalStateException("The disk is full")
        failures[3] = failure

        val result = actions.delete(setOf(5, 2, 3, 4))

        assertEquals(listOf("delete 2"), writes)
        assertEquals(listOf(writes), rebuilds)
        assertEquals(setOf(2L), result.succeeded)
        assertSame(failure, result.error)
    }

    @Test
    fun aFailureWithNoMessageIsStillAFailure() {
        val failure = IllegalStateException()
        failures[2] = failure

        for (result in listOf(actions.move(setOf(2), 0), actions.archive(setOf(2)), actions.delete(setOf(2)))) {
            assertEquals(emptySet<Long>(), result.succeeded)
            assertSame(failure, result.error)
        }
        assertEquals(emptyList<List<String>>(), rebuilds)
    }

    @Test
    fun aCancellationIsNotAFailureOfTheCard() {
        failures[2] = CancellationException()

        assertThrows(CancellationException::class.java) { actions.archive(setOf(2, 3)) }
        assertEquals(emptyList<String>(), writes)
        assertEquals(emptyList<List<String>>(), rebuilds)
    }

    @Test
    fun noCardWritesNothing() {
        val result = actions.delete(emptySet())

        assertEquals(emptyList<String>(), writes)
        assertEquals(emptyList<List<String>>(), rebuilds)
        assertEquals(emptySet<Long>(), result.succeeded)
        assertNull(result.error)
    }

    @Test
    fun oneCardThatWouldBeLoweredAsksForTheWholeSelection() {
        val file = File.createTempFile("bulk", ".db")
        File("../../contracts/db/long-upgraded.db").copyTo(file, overwrite = true)
        val database = PrayerDatabase(file.path)
        val preferences = AppPreferences(MemoryKeyValueStore()).also { it.archivedFolderId = ARCHIVED_BOX.toInt() }
        var rebuilds = 0
        val stored = storeCardBulkActions({ database }, preferences) { rebuilds++ }
        fun card(title: String) = CardMutations(database, preferences).create(CardDraft(title), NOW).id
        fun boxId(id: Long) = database.read { PrayerCardRecord.fetch(it, id) }?.boxId
        try {
            val first = card("Bulk lowered")
            val second = card("Bulk plain")
            val locked = CollectionStore(database).create("Bulk Locked", NOW).id
            CollectionStore(database)
                .setProtection(locked, true, CardProtectionMode.LockedVisible, NOW, ownerVerified = false)
            val both = setOf(first, second)
            assertFalse(stored.moveRequiresOwnerVerification(both, locked))
            stored.move(setOf(first), locked)

            assertTrue(stored.moveRequiresOwnerVerification(both, 0))
            assertTrue(stored.archiveRequiresOwnerVerification(both))
            assertFalse(stored.moveRequiresOwnerVerification(setOf(second), 0))
            assertFalse(stored.archiveRequiresOwnerVerification(setOf(second)))
            assertFalse(stored.archiveRequiresOwnerVerification(emptySet()))

            listOf(stored.move(both, 0), stored.archive(both)).forEach { unverified ->
                assertEquals(emptySet<Long>(), unverified.succeeded)
                assertNotNull(unverified.error)
            }
            assertEquals(locked, boxId(first))
            assertEquals(1, rebuilds)

            assertEquals(both, stored.move(both, 0, ownerVerified = true).succeeded)
            stored.move(setOf(first), locked)
            assertEquals(both, stored.archive(both, ownerVerified = true).succeeded)
            assertEquals(4, rebuilds)
        } finally {
            database.close()
            listOf("", "-journal", "-wal", "-shm").forEach { File(file.path + it).delete() }
        }
    }

    // A collection that is gone, or no Archived folder, is for the write to refuse and not for a prompt.
    @Test
    fun aQuestionThatCannotBeAnsweredAsksForNoCheck() {
        val refusing = CardBulkActions(
            moveCard = { _, _, _ -> },
            archiveCard = { _, _ -> },
            deleteCard = {},
            mergeCards = { _, _ -> 0L },
            planMerge = { error("No test here asks for a plan") },
            reconcileReminders = {},
            moveLowers = { id, _ -> if (id == 2L) true else error("No collection has the id 999") },
            archiveLowers = { error("No Archived collection is set") },
        )

        assertFalse(refusing.moveRequiresOwnerVerification(setOf(3), 999))
        assertFalse(refusing.archiveRequiresOwnerVerification(setOf(2, 3)))
        assertTrue(refusing.moveRequiresOwnerVerification(setOf(3, 2), 0))
    }
}
