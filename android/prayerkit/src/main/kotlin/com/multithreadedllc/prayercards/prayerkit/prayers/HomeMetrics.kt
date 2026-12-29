package com.multithreadedllc.prayercards.prayerkit.prayers

import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.TicksDate
import com.multithreadedllc.prayercards.prayerkit.data.localDateTimeFromTicks
import com.multithreadedllc.prayercards.prayerkit.data.storedValue
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import java.time.LocalDateTime
import java.time.MonthDay

data class HomeMetrics(
    val overdue: List<PrayerRequestRecord>,
    val activeCards: Int,
    val unanswered: Int,
    val lastPrayed: LocalDateTime?,
    val answeredOnThisDay: List<PrayerRequestRecord>,
)

data class OverduePrayer(
    val record: PrayerRequestRecord,
    val lastPrayed: LocalDateTime,
)

/** Blocks, as every function here does, so call it off the main thread. */
fun PrayerDatabase.homeMetrics(
    now: LocalDateTime,
    overdueDayThreshold: Int = 30,
    isSessionUnlocked: Boolean,
): HomeMetrics {
    val active = shownPrayers(PrayerSegment.Active, isSessionUnlocked)
    return HomeMetrics(
        overdue = overduePrayers(now, overdueDayThreshold, isSessionUnlocked).map { it.record },
        activeCards = active.distinctBy { it.prayerCardId }.size,
        unanswered = active.size,
        lastPrayed = lastPrayed(),
        answeredOnThisDay = answeredOnThisDay(now, isSessionUnlocked),
    )
}

fun PrayerDatabase.interactionCount(prayerId: Long): Int = read { connection ->
    connection.prepare("SELECT COUNT(*) FROM PrayerInteraction WHERE PrayerId = ?").use {
        it.bindLong(1, prayerId)
        it.step()
        it.getInt(0)
    }
}

/** Longest without a prayer first. A prayer never prayed is not overdue. */
fun PrayerDatabase.overduePrayers(
    now: LocalDateTime,
    overdueDayThreshold: Int = 30,
    isSessionUnlocked: Boolean,
): List<OverduePrayer> {
    val active = shownPrayers(PrayerSegment.Active, isSessionUnlocked)
    val latest = read { connection ->
        connection.prepare(
            "SELECT PrayerId, MAX(InteractionAt) FROM PrayerInteraction GROUP BY PrayerId",
        ).use { row ->
            buildMap {
                while (row.step()) {
                    val ticks = TicksDate.decodeTicks(row.storedValue(1), "InteractionAt") ?: continue
                    put(row.getLong(0), ticks)
                }
            }
        }
    }
    val cutoff = now.minusDays(maxOf(1, overdueDayThreshold).toLong()).ticks
    return active
        .mapNotNull { record -> latest[record.id]?.let { record to it } }
        .filter { (_, ticks) -> ticks < cutoff }
        .sortedWith(compareBy({ it.second }, { it.first.id }))
        .map { (record, ticks) -> OverduePrayer(record, localDateTimeFromTicks(ticks)) }
}

/** No session state, so a protected card's interaction counts too. */
fun PrayerDatabase.lastPrayed(): LocalDateTime? = read { connection ->
    connection.prepare("SELECT MAX(InteractionAt) FROM PrayerInteraction").use {
        it.step()
        TicksDate.decode(it.storedValue(0), "InteractionAt")
    }
}

/** Counts the prayers now on the card, whatever card each was prayed on. */
fun PrayerDatabase.lastPrayed(cardId: Long): LocalDateTime? = read { connection ->
    connection.prepare(
        "SELECT MAX(InteractionAt) FROM PrayerInteraction " +
            "JOIN PrayerRequest ON PrayerRequest.Id = PrayerInteraction.PrayerId " +
            "WHERE PrayerRequest.PrayerCardId = ?",
    ).use {
        it.bindLong(1, cardId)
        it.step()
        TicksDate.decode(it.storedValue(0), "InteractionAt")
    }
}

fun PrayerDatabase.answeredOnThisDay(now: LocalDateTime, isSessionUnlocked: Boolean): List<PrayerRequestRecord> =
    shownPrayers(PrayerSegment.Answered, isSessionUnlocked)
        .filter { record ->
            val answered = record.answeredAtTicks?.let(::localDateTimeFromTicks) ?: return@filter false
            MonthDay.from(answered) == MonthDay.from(now) && answered.year < now.year
        }
        .sortedBy { it.id }

private fun PrayerDatabase.shownPrayers(segment: PrayerSegment, isSessionUnlocked: Boolean): List<PrayerRequestRecord> =
    PrayerStore(this)
        .prayers(segment = segment, isSessionUnlocked = isSessionUnlocked, includesArchived = false)
        .map { it.record }
