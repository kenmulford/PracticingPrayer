package com.multithreadedllc.prayercards.prayerkit.reminders

import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.localDateTimeFromTicks
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Schedule math ported from `ReminderTrigger.swift`. Stored dates are local wall-clock values read
 * in the supplied zone, and neither the system zone nor the system clock is read.
 */
object ReminderTrigger {
    internal val recentWindow: Duration = Duration.ofHours(24)

    /** The next fire strictly after [now], or null for a one-time reminder that has passed. */
    fun nextFire(
        record: PrayerRequestRecord, hour: Int, minute: Int, now: Instant, zone: ZoneId,
    ): Instant? {
        repeatOf(record, hour, minute, zone)?.let { return nextFire(it, now, zone) }
        return oneTimeFire(
            record.notifyDateTicks?.let(::localDateTimeFromTicks),
            localDateTimeFromTicks(record.createdAtTicks),
            hour,
            minute,
            zone,
        ).takeIf { it > now }
    }

    /** The schedule of a repeating reminder, with a day that is not stored filled in, or null for one-time. */
    fun repeatOf(
        record: PrayerRequestRecord, hour: Int, minute: Int, zone: ZoneId,
    ): ReminderRepeat? {
        val createdAt = localDateTimeFromTicks(record.createdAtTicks)
        val notifyDate = record.notifyDateTicks?.let(::localDateTimeFromTicks)
        val frequency = record.prayerFrequency

        fun repeat(day: Int = 0, month: Int = 0) = ReminderRepeat(frequency, hour, minute, day, month)

        return when (frequency) {
            PrayerFrequency.OneTime -> null

            PrayerFrequency.Daily -> repeat()

            PrayerFrequency.Weekly -> repeat(
                day = record.notifyDayOfWeek?.takeIf { it in 0L..6L }?.toInt()
                    // From the first fire, so that a rebuild on another day never moves it.
                    ?: (firstFireDay(createdAt, hour, minute, zone).dayOfWeek.value % 7),
            )

            PrayerFrequency.Monthly -> repeat(
                day = record.notifyDayOfMonth?.takeIf { it > 0 }?.coerceAtMost(31)?.toInt()
                    ?: createdAt.dayOfMonth,
            )

            PrayerFrequency.Yearly -> {
                val anniversary = notifyDate?.toLocalDate() ?: firstFireDay(createdAt, hour, minute, zone)
                repeat(day = anniversary.dayOfMonth, month = anniversary.monthValue)
            }
        }
    }

    /** The next fire of [repeat] strictly after [now]. */
    fun nextFire(repeat: ReminderRepeat, now: Instant, zone: ZoneId): Instant {
        val today = LocalDateTime.ofInstant(now, zone).toLocalDate()

        fun firstAfterNow(days: Sequence<LocalDate>): Instant =
            days.map { atTime(it, repeat.hour, repeat.minute, zone) }.first { it > now }

        return when (repeat.frequency) {
            PrayerFrequency.OneTime -> throw IllegalArgumentException("A one-time reminder does not repeat")

            PrayerFrequency.Daily -> firstAfterNow(generateSequence(today) { it.plusDays(1) })

            PrayerFrequency.Weekly -> {
                val first = today.with(TemporalAdjusters.nextOrSame(weekday(repeat.day)))
                firstAfterNow(generateSequence(first) { it.plusWeeks(1) })
            }

            PrayerFrequency.Monthly -> firstAfterNow(
                generateSequence(YearMonth.from(today)) { it.plusMonths(1) }
                    .map { it.atDayOrLast(repeat.day) },
            )

            PrayerFrequency.Yearly -> {
                val anniversary = MonthDay.of(repeat.month, repeat.day)
                // `atYear` gives February 28 for February 29 in a year that has none.
                firstAfterNow(generateSequence(today.year) { it + 1 }.map(anniversary::atYear))
            }
        }
    }

    fun oneTimeFire(
        notifyDate: LocalDateTime?, createdAt: LocalDateTime, hour: Int, minute: Int, zone: ZoneId,
    ): Instant {
        val day = notifyDate?.toLocalDate() ?: firstFireDay(createdAt, hour, minute, zone)
        return atTime(day, hour, minute, zone)
    }

    /**
     * IDs of notifying, unanswered prayers whose reminder fired within the last 24 hours, after it
     * was set, and that have not been prayed at or after that fire. [reminderSetTicks] holds the
     * set time by prayer ID.
     */
    fun recentlyNotifiedIds(
        records: List<PrayerRequestRecord>,
        defaultHour: Int,
        defaultMinute: Int,
        now: Instant,
        zone: ZoneId,
        lastPrayedTicks: Map<Long, Long> = emptyMap(),
        reminderSetTicks: Map<Long, Long> = emptyMap(),
    ): List<Long> = records.filter { record ->
        if (!record.canNotify || record.isAnswered) return@filter false
        val hour = record.notifyHour?.toInt() ?: defaultHour
        val minute = record.notifyMinute?.toInt() ?: defaultMinute
        val fire = latestFire(record, hour, minute, now, zone) ?: return@filter false
        val fireTicks = LocalDateTime.ofInstant(fire, zone).ticks
        val prayed = lastPrayedTicks[record.id]
        Duration.between(fire, now) <= recentWindow &&
            fireTicks >= (reminderSetTicks[record.id] ?: 0) &&
            (prayed == null || prayed < fireTicks)
    }.map { it.id }

    /** The latest fire at or before [now], or null when the reminder has not fired. */
    private fun latestFire(
        record: PrayerRequestRecord, hour: Int, minute: Int, now: Instant, zone: ZoneId,
    ): Instant? {
        val createdAt = localDateTimeFromTicks(record.createdAtTicks)
        val frequency = record.prayerFrequency
        chosenDayFire(record, hour, minute, now, zone)?.let { fire ->
            return fire.takeIf { it >= createdAt.atZone(zone).toInstant() }
        }
        val notifyTicks = record.notifyDateTicks
        val dated = frequency == PrayerFrequency.OneTime || frequency == PrayerFrequency.Yearly
        if (notifyTicks == null || !dated) {
            val firstDay = firstFireDay(createdAt, hour, minute, zone)
            return mostRecentFireTime(firstDay, frequency, hour, minute, now, zone)
        }

        val notifyDate = localDateTimeFromTicks(notifyTicks)
        val fire = if (frequency == PrayerFrequency.OneTime) {
            oneTimeFire(notifyDate, createdAt, hour, minute, zone)
        } else {
            val anniversary = MonthDay.from(notifyDate)
            val year = LocalDateTime.ofInstant(now, zone).year
            atTime(anniversary.atYear(year), hour, minute, zone).takeIf { it <= now }
                ?: atTime(anniversary.atYear(year - 1), hour, minute, zone)
        }
        return fire.takeIf { it >= createdAt.atZone(zone).toInstant() && it <= now }
    }

    /**
     * The latest fire at or before [now] of a weekly or monthly reminder on the day that [nextFire]
     * schedules it for, or null without a stored day in range.
     */
    private fun chosenDayFire(
        record: PrayerRequestRecord, hour: Int, minute: Int, now: Instant, zone: ZoneId,
    ): Instant? {
        val today = LocalDateTime.ofInstant(now, zone).toLocalDate()
        val days = when (record.prayerFrequency) {
            PrayerFrequency.Weekly -> {
                val stored = record.notifyDayOfWeek?.takeIf { it in 0L..6L } ?: return null
                val latest = today.with(TemporalAdjusters.previousOrSame(weekday(stored.toInt())))
                sequenceOf(latest, latest.minusWeeks(1))
            }

            PrayerFrequency.Monthly -> {
                val stored = record.notifyDayOfMonth?.takeIf { it in 1L..31L } ?: return null
                val month = YearMonth.from(today)
                sequenceOf(month, month.minusMonths(1)).map { it.atDayOrLast(stored.toInt()) }
            }

            PrayerFrequency.OneTime, PrayerFrequency.Daily, PrayerFrequency.Yearly -> return null
        }
        return days.map { atTime(it, hour, minute, zone) }.first { it <= now }
    }

    /** Weekly and yearly step by fixed 7 and 365 day intervals, as in 1.7.2. */
    private fun mostRecentFireTime(
        firstDay: LocalDate,
        frequency: PrayerFrequency,
        hour: Int,
        minute: Int,
        now: Instant,
        zone: ZoneId,
    ): Instant? {
        fun fireOn(day: LocalDate) = atTime(day, hour, minute, zone)

        val firstFire = fireOn(firstDay)
        if (firstFire > now) return null
        val today = LocalDateTime.ofInstant(now, zone).toLocalDate()

        fun latestByInterval(days: Long): Instant {
            val steps = ChronoUnit.DAYS.between(firstDay, today) / days
            val candidate = firstDay.plusDays(steps * days)
            return fireOn(candidate).takeIf { it <= now } ?: fireOn(candidate.minusDays(days))
        }

        return when (frequency) {
            PrayerFrequency.OneTime -> firstFire
            PrayerFrequency.Daily ->
                fireOn(today).takeIf { it <= now } ?: fireOn(today.minusDays(1))

            PrayerFrequency.Weekly -> latestByInterval(7)
            PrayerFrequency.Monthly -> {
                val month = YearMonth.from(today)
                sequenceOf(month, month.minusMonths(1))
                    .map { fireOn(it.atDayOrLast(firstDay.dayOfMonth)) }
                    .firstOrNull { it >= firstFire && it <= now }
            }

            PrayerFrequency.Yearly -> latestByInterval(365)
        }
    }

    /** The day of the first time the reminder's time comes strictly after the prayer was created. */
    private fun firstFireDay(
        createdAt: LocalDateTime, hour: Int, minute: Int, zone: ZoneId,
    ): LocalDate {
        val day = createdAt.toLocalDate()
        val sameDay = atTime(day, hour, minute, zone)
        return if (createdAt.atZone(zone).toInstant() < sameDay) day else day.plusDays(1)
    }

    /**
     * A time that a clock change skips is the first instant after the gap, and a repeated time is
     * its first occurrence, as Foundation resolves both.
     */
    private fun atTime(day: LocalDate, hour: Int, minute: Int, zone: ZoneId): Instant {
        // A damaged database can hold a time out of range, which Swift does not throw on.
        val local = day.atTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        val transition = zone.rules.getTransition(local)
        return if (transition != null && transition.isGap) {
            transition.instant
        } else {
            local.atZone(zone).toInstant()
        }
    }

    /** [stored] counts from 0 for Sunday, as the database does. */
    private fun weekday(stored: Int): DayOfWeek = DayOfWeek.SUNDAY.plus(stored.toLong())

    private fun YearMonth.atDayOrLast(day: Int): LocalDate = atDay(minOf(day, lengthOfMonth()))
}
