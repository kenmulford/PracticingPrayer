package com.multithreadedllc.prayercards.prayerkit.prayers

import com.multithreadedllc.prayercards.prayerkit.MapStore
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.localDateTimeFromTicks
import com.multithreadedllc.prayercards.prayerkit.data.sqliteResultCode
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.date
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.withDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SQLITE_ERROR = 1

/** The time of each of the three interactions of `long-upgraded.db`, 2025-01-01 00:00. */
private const val FIXTURE_PRAYED = 638_712_864_000_000_000L
private const val SECOND = 10_000_000L

private fun PrayerDatabase.interact(prayerId: Long, ticks: Long, type: String = "Prayed") = execute(
    "INSERT INTO PrayerInteraction (PrayerId, InteractionType, InteractionAt, CreatedAt, UpdatedAt) " +
        "VALUES ($prayerId, '$type', $ticks, $ticks, $ticks)",
)

private fun PrayerDatabase.protectCard(ofPrayer: Long, mode: Int = 1) = execute(
    "UPDATE PrayerCard SET ProtectionMode = $mode " +
        "WHERE Id = (SELECT PrayerCardId FROM PrayerRequest WHERE Id = $ofPrayer)",
)

private fun ids(records: List<PrayerRequestRecord>): List<Long> = records.map { it.id }

private fun overdueIds(prayers: List<OverduePrayer>): List<Long> = prayers.map { it.record.id }

private fun assertReadFails(body: () -> Unit) {
    val error = assertThrows(RuntimeException::class.java) { body() }
    assertEquals(SQLITE_ERROR, sqliteResultCode(error))
}

class HomeMetricsTests {
    @Test
    fun recordPrayedInsertsOnePrayedRow() = withDatabase{ database ->
        val now = date(2025, 2, 1, 8, 30)

        PrayerInteractionRecorder(database).recordPrayed(listOf(1), now)

        assertEquals(
            PrayerInteractionRecord(
                id = 4,
                prayerId = 1,
                interactionType = "Prayed",
                interactionAtTicks = now.ticks,
                createdAtTicks = now.ticks,
                updatedAtTicks = now.ticks,
            ),
            database.read { PrayerInteractionRecord.fetch(it, 4) },
        )
    }

    @Test
    fun interactionCountCountsRows() = withDatabase{ database ->
        assertEquals(1, database.interactionCount(5))
        assertEquals(0, database.interactionCount(1))
        database.interact(prayerId = 5, ticks = FIXTURE_PRAYED + SECOND, type = "Other")
        assertEquals(2, database.interactionCount(5))
    }

    @Test
    fun overdueUsesDefaultThreshold() = withDatabase{ database ->
        val metrics = database.homeMetrics(
            now = date(2025, 2, 15, 12),
            overdueDayThreshold = AppPreferences(MapStore()).overdueDayThreshold,
            isSessionUnlocked = true,
        )

        assertEquals(listOf(5L, 7L), ids(metrics.overdue))
    }

    @Test
    fun latestExactlyAtCutoffIsNotOverdue() = withDatabase{ database ->
        val now = date(2025, 1, 31)

        assertTrue(database.overduePrayers(now, overdueDayThreshold = 30, isSessionUnlocked = true).isEmpty())
        assertEquals(
            listOf(5L, 7L),
            overdueIds(database.overduePrayers(now.plusSeconds(1), overdueDayThreshold = 30, isSessionUnlocked = true)),
        )
        assertTrue(database.overduePrayers(now, isSessionUnlocked = true).isEmpty())
        assertEquals(listOf(5L, 7L), overdueIds(database.overduePrayers(now.plusSeconds(1), isSessionUnlocked = true)))
    }

    @Test
    fun aThresholdBelowOneCountsAsOne() = withDatabase{ database ->
        val dayLater = date(2025, 1, 2)

        for (threshold in listOf(0, -5)) {
            assertTrue(database.overduePrayers(dayLater, threshold, isSessionUnlocked = true).isEmpty())
            assertEquals(
                listOf(5L, 7L),
                overdueIds(database.overduePrayers(dayLater.plusSeconds(1), threshold, isSessionUnlocked = true)),
            )
        }
    }

    @Test
    fun overdueOrdersOldestLatestFirst() = withDatabase{ database ->
        PrayerInteractionRecorder(database).recordPrayed(listOf(5), date(2025, 1, 10))

        val overdue = database.overduePrayers(date(2025, 3, 1), isSessionUnlocked = true)

        assertEquals(listOf(7L, 5L), overdueIds(overdue))
        assertEquals(
            listOf(localDateTimeFromTicks(FIXTURE_PRAYED), date(2025, 1, 10)),
            overdue.map { it.lastPrayed },
        )
    }

    @Test
    fun activeCardsAndUnanswered() = withDatabase{ database ->
        val metrics = database.homeMetrics(now = date(2025, 2, 15), isSessionUnlocked = true)

        assertEquals(3, metrics.activeCards)
        assertEquals(6, metrics.unanswered)
    }

    @Test
    fun lastPrayedIsMaxInteraction() = withDatabase{ database ->
        assertEquals(localDateTimeFromTicks(FIXTURE_PRAYED), database.lastPrayed())

        database.interact(prayerId = 1, ticks = FIXTURE_PRAYED + SECOND, type = "Other")

        assertEquals(localDateTimeFromTicks(FIXTURE_PRAYED + SECOND), database.lastPrayed())
    }

    @Test
    fun `Last prayed on a card is the latest interaction of the prayers now on it`() = withDatabase{ database ->
        // Card 2 holds prayer 5 (active) and 6 (answered).
        database.execute("DELETE FROM PrayerInteraction")
        database.interact(prayerId = 1, ticks = FIXTURE_PRAYED + SECOND)
        database.interact(prayerId = 5, ticks = FIXTURE_PRAYED + 2 * SECOND)
        database.interact(prayerId = 6, ticks = FIXTURE_PRAYED + 3 * SECOND, type = "Other")
        database.interact(prayerId = 7, ticks = FIXTURE_PRAYED + 4 * SECOND)
        val second = localDateTimeFromTicks(FIXTURE_PRAYED + 2 * SECOND)
        val third = localDateTimeFromTicks(FIXTURE_PRAYED + 3 * SECOND)
        val fourth = localDateTimeFromTicks(FIXTURE_PRAYED + 4 * SECOND)

        assertEquals(third, database.lastPrayed(2))
        assertEquals(fourth, database.lastPrayed(3))

        database.execute("UPDATE PrayerRequest SET PrayerCardId = 1 WHERE Id = 6")

        assertEquals(second, database.lastPrayed(2))
        assertEquals(third, database.lastPrayed(1))
    }

    // Card 1 was never prayed, card 4 has no prayers and card 999 does not exist.
    @Test
    fun `Last prayed is nil without an interaction`() = withDatabase{ database ->
        for (cardId in listOf(1L, 4L, 999L)) {
            assertNull("card $cardId", database.lastPrayed(cardId))
        }
    }

    @Test
    fun `Last prayed on a card throws when the interactions can't be read`() = withDatabase{ database ->
        database.execute("DROP TABLE PrayerInteraction")

        assertReadFails { database.lastPrayed(2) }
    }

    @Test
    fun answeredOnThisDayMatchesEarlierYear() = withDatabase{ database ->
        assertEquals(listOf(6L), ids(database.answeredOnThisDay(date(2026, 1, 1, 9), isSessionUnlocked = true)))
        assertTrue(database.answeredOnThisDay(date(2025, 1, 1, 9), isSessionUnlocked = true).isEmpty())
        assertTrue(database.answeredOnThisDay(date(2026, 1, 2, 9), isSessionUnlocked = true).isEmpty())
    }

    @Test
    fun answeredOnThisDayOrdersById() = withDatabase{ database ->
        // Prayer 6's card sorts before prayer 1's, so the store lists 6 first.
        database.execute(
            "UPDATE PrayerRequest SET IsAnswered = 1, AnsweredAt = ${date(2024, 1, 1).ticks} WHERE Id = 1",
        )

        assertEquals(listOf(1L, 6L), ids(database.answeredOnThisDay(date(2026, 1, 1), isSessionUnlocked = true)))
    }

    @Test
    fun anAnsweredPrayerWithNoDateIsNotOnThisDay() = withDatabase{ database ->
        database.execute("UPDATE PrayerRequest SET AnsweredAt = NULL WHERE Id = 6")

        assertTrue(database.answeredOnThisDay(date(2026, 1, 1), isSessionUnlocked = true).isEmpty())
    }

    @Test
    fun anArchivedCardLeavesTheFiguresButStillCountsAsPrayed() = withDatabase{ database ->
        val prayed = date(2025, 1, 10)
        PrayerInteractionRecorder(database).recordPrayed(listOf(5), prayed)
        val overdueAt = date(2025, 3, 1)
        val answeredAt = date(2026, 1, 1)
        fun figures() = listOf(
            database.homeMetrics(overdueAt, isSessionUnlocked = true),
            database.homeMetrics(answeredAt, isSessionUnlocked = true),
        )
        val before = figures()

        database.execute(
            "UPDATE PrayerCard SET BoxId = (SELECT Id FROM CardBox WHERE SystemKey = 'archived') WHERE Id = 2",
        )

        val metrics = database.homeMetrics(overdueAt, isSessionUnlocked = true)
        assertEquals(listOf(7L), ids(metrics.overdue))
        assertEquals(listOf(7L), overdueIds(database.overduePrayers(overdueAt, isSessionUnlocked = true)))
        assertEquals(2, metrics.activeCards)
        assertEquals(5, metrics.unanswered)
        assertEquals(prayed, metrics.lastPrayed)
        assertEquals(prayed, database.lastPrayed(2))
        assertTrue(database.answeredOnThisDay(answeredAt, isSessionUnlocked = true).isEmpty())

        database.execute("UPDATE PrayerCard SET BoxId = NULL WHERE Id = 2")

        assertEquals(before, figures())
    }

    @Test
    fun emptyDatabaseReturnsZeros() = withDatabase("fresh-install.db") { database ->
        val metrics = database.homeMetrics(now = date(2026, 1, 1), isSessionUnlocked = true)

        assertEquals(HomeMetrics(emptyList(), 0, 0, null, emptyList()), metrics)
        assertEquals(0, database.interactionCount(1))
    }

    @Test
    fun readFailureThrows() = withDatabase{ database ->
        database.execute("DROP TABLE PrayerInteraction")

        assertReadFails { database.homeMetrics(now = date(2026, 1, 1), isSessionUnlocked = true) }
        assertReadFails { database.interactionCount(1) }
    }

    @Test
    fun lockedAnsweredOnThisDayExcludesProtectedCard() = withDatabase{ database ->
        database.protectCard(ofPrayer = 6)
        val now = date(2026, 1, 1, 9)

        assertTrue(database.answeredOnThisDay(now, isSessionUnlocked = false).isEmpty())
        assertEquals(listOf(6L), ids(database.answeredOnThisDay(now, isSessionUnlocked = true)))
    }

    @Test
    fun lockedOverdueExcludesProtectedCard() = withDatabase{ database ->
        database.protectCard(ofPrayer = 5)
        val now = date(2025, 2, 15, 12)

        assertEquals(listOf(7L), overdueIds(database.overduePrayers(now, isSessionUnlocked = false)))
        assertEquals(listOf(5L, 7L), overdueIds(database.overduePrayers(now, isSessionUnlocked = true)))
    }

    @Test
    fun lockedHomeMetricsExcludeProtectedPrayers() = withDatabase{ database ->
        val prayed = date(2025, 1, 10)
        PrayerInteractionRecorder(database).recordPrayed(listOf(5), prayed)
        val now = date(2025, 2, 15, 12)

        // Locked, then Hidden.
        for (mode in listOf(1, 2)) {
            database.protectCard(ofPrayer = 5, mode = mode)

            val locked = database.homeMetrics(now, isSessionUnlocked = false)
            val unlocked = database.homeMetrics(now, isSessionUnlocked = true)

            assertEquals(listOf(7L), ids(locked.overdue))
            assertEquals(5, locked.unanswered)
            assertEquals(2, locked.activeCards)
            assertEquals(listOf(7L, 5L), ids(unlocked.overdue))
            assertEquals(6, unlocked.unanswered)
            assertEquals(3, unlocked.activeCards)
            assertEquals(prayed, locked.lastPrayed)
            assertEquals(prayed, database.lastPrayed(2))
        }
    }
}
