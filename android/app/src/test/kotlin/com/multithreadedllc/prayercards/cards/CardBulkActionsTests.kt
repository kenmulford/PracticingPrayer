package com.multithreadedllc.prayercards.cards

import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class CardBulkActionsTests {
    private val writes = mutableListOf<String>()
    private val failures = mutableMapOf<Long, Exception>()

    /** For each rebuild asked for, the writes made before it. */
    private val rebuilds = mutableListOf<List<String>>()

    private val actions = CardBulkActions(
        moveCard = { id, boxId -> write(id, "move $id to $boxId") },
        archiveCard = { write(it, "archive $it") },
        deleteCard = { write(it, "delete $it") },
        mergeCards = { ids, title -> write(ids.first(), "merge $ids $title") },
        planMerge = { error("No test here asks for a plan") },
        reconcileReminders = { rebuilds += writes.toList() },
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
}
