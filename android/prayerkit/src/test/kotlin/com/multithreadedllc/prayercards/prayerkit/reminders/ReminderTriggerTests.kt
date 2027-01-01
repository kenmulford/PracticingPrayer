package com.multithreadedllc.prayercards.prayerkit.reminders

import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.date
import com.multithreadedllc.prayercards.prayerkit.instant
import com.multithreadedllc.prayercards.prayerkit.zone
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.TicksDate
import com.multithreadedllc.prayercards.prayerkit.data.TicksDateError
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.Month
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

private fun record(
    id: Long = 1,
    canNotify: Boolean = true,
    frequency: PrayerFrequency,
    answered: Boolean = false,
    hour: Long? = null,
    minute: Long? = null,
    dayOfWeek: Long? = null,
    dayOfMonth: Long? = null,
    notifyDate: LocalDateTime? = null,
    createdAt: LocalDateTime = date(2026, 9, 1, 8),
) = PrayerRequestRecord(
    id = id,
    prayerCardId = 1,
    title = "Heal",
    details = null,
    canNotify = canNotify,
    prayerFrequency = frequency,
    isAnswered = answered,
    answeredAtTicks = null,
    notifyHour = hour,
    notifyMinute = minute,
    notifyDayOfWeek = dayOfWeek,
    notifyDayOfMonth = dayOfMonth,
    notifyDateTicks = notifyDate?.ticks,
    isImported = false,
    createdAtTicks = createdAt.ticks,
    updatedAtTicks = createdAt.ticks,
)

private fun nextFire(
    record: PrayerRequestRecord, hour: Int = 9, minute: Int = 0, now: LocalDateTime,
): LocalDateTime? =
    ReminderTrigger.nextFire(record, hour, minute, instant(now), zone)
        ?.let { LocalDateTime.ofInstant(it, zone) }

private fun fires(
    record: PrayerRequestRecord, count: Int, hour: Int = 9, minute: Int = 0, now: LocalDateTime,
): List<LocalDateTime> =
    generateSequence(nextFire(record, hour, minute, now)) { nextFire(record, hour, minute, it) }
        .take(count)
        .toList()

private fun recentIds(
    vararg records: PrayerRequestRecord,
    now: LocalDateTime,
    defaultHour: Int = 9,
    lastPrayedTicks: Map<Long, Long> = emptyMap(),
    reminderSetTicks: Map<Long, Long> = emptyMap(),
): List<Long> = ReminderTrigger.recentlyNotifiedIds(
    records.toList(), defaultHour, 0, instant(now), zone, lastPrayedTicks, reminderSetTicks,
)

class ReminderTriggerTests {
    @Test
    fun oneTimeFiresAtNotifyDatePlusTime() {
        val r = record(frequency = PrayerFrequency.OneTime, notifyDate = date(2026, 11, 5))
        assertEquals(
            listOf(date(2026, 11, 5, 7, 30)),
            fires(r, 2, hour = 7, minute = 30, now = date(2026, 10, 28)),
        )
    }

    @Test
    fun oneTimePastFireSchedulesNothing() {
        val r = record(frequency = PrayerFrequency.OneTime, notifyDate = date(2026, 10, 1))
        assertNull(nextFire(r, now = date(2026, 10, 28)))
    }

    @Test
    fun dailyAndWeeklyRepeatOnCalendar() {
        val daily = record(frequency = PrayerFrequency.Daily)
        assertEquals(
            listOf(date(2026, 10, 28, 8, 15), date(2026, 10, 29, 8, 15)),
            fires(daily, 2, hour = 8, minute = 15, now = date(2026, 10, 28)),
        )
        val weekly = record(frequency = PrayerFrequency.Weekly, dayOfWeek = 3)
        assertEquals(
            listOf(date(2026, 10, 28, 9), date(2026, 11, 4, 9)),
            fires(weekly, 2, now = date(2026, 10, 28)),
        )
    }

    @Test
    fun weeklyWithoutDayUsesNextOccurrence() {
        // Created on a Tuesday before 09:00, so every occurrence is a Tuesday.
        val unset = record(frequency = PrayerFrequency.Weekly, dayOfWeek = -1)
        assertEquals(date(2026, 11, 3, 9), nextFire(unset, now = date(2026, 10, 27, 10)))
        val absent = record(frequency = PrayerFrequency.Weekly, dayOfWeek = null)
        assertEquals(date(2026, 10, 27, 9), nextFire(absent, now = date(2026, 10, 27, 8)))
    }

    @Test
    fun monthlyWithoutDayUsesCreatedAtDay() {
        val r = record(
            id = 7, frequency = PrayerFrequency.Monthly, dayOfMonth = 0,
            createdAt = date(2026, 9, 17, 8),
        )
        assertEquals(
            listOf(date(2026, 11, 17, 9), date(2026, 12, 17, 9)),
            fires(r, 2, now = date(2026, 10, 28)),
        )
        val explicit = record(frequency = PrayerFrequency.Monthly, dayOfMonth = 5)
        assertEquals(date(2026, 11, 5, 9), nextFire(explicit, now = date(2026, 10, 28)))
    }

    @Test
    fun `Day 31 monthly prayer also fires on the last day of each shorter month`() {
        val r = record(id = 7, frequency = PrayerFrequency.Monthly, dayOfMonth = 31)
        val days = listOf(
            2026 to (10 to 31), 2026 to (11 to 30), 2026 to (12 to 31), 2027 to (1 to 31),
            2027 to (2 to 28), 2027 to (3 to 31), 2027 to (4 to 30), 2027 to (5 to 31),
            2027 to (6 to 30), 2027 to (7 to 31), 2027 to (8 to 31), 2027 to (9 to 30),
        )
        assertEquals(
            days.map { (year, monthDay) -> date(year, monthDay.first, monthDay.second, 7, 30) },
            fires(r, 12, hour = 7, minute = 30, now = date(2026, 10, 28)),
        )
    }

    @Test
    fun `Reminder count and February day follow the prayer's day`() {
        data class Case(val day: Int, val now: LocalDateTime, val count: Int, val february: Int?)
        val cases = listOf(
            Case(28, date(2026, 10, 28), 1, null),
            Case(29, date(2026, 10, 28), 2, 28),
            Case(29, date(2027, 10, 28), 1, null),
            Case(30, date(2026, 10, 28), 2, 28),
            Case(30, date(2027, 10, 28), 2, 29),
            Case(31, date(2026, 10, 28), 6, 28),
            Case(31, date(2027, 10, 28), 6, 29),
        )
        for ((day, now, count, february) in cases) {
            val chosen = record(frequency = PrayerFrequency.Monthly, dayOfMonth = day.toLong())
            val createdOnDay = record(
                frequency = PrayerFrequency.Monthly, dayOfMonth = 0, createdAt = date(2026, 8, day, 8),
            )
            for (r in listOf(chosen, createdOnDay)) {
                val year = fires(r, 12, now = now)
                val case = "day $day after $now"
                // iOS adds one request for each month that fires before the prayer's day.
                assertEquals(case, count - 1, year.count { it.dayOfMonth < day })
                assertEquals(case, 13 - count, year.count { it.dayOfMonth == day })
                assertEquals(case, february ?: day, year.first { it.month == Month.FEBRUARY }.dayOfMonth)
            }
        }
    }

    @Test
    fun `February reminder is dated for the next February still ahead`() {
        val cases = listOf(
            date(2027, 2, 28, 8, 59) to date(2027, 2, 28, 9),
            date(2027, 2, 28, 9) to date(2028, 2, 29, 9),
            date(2028, 2, 29, 10) to date(2029, 2, 28, 9),
        )
        val r = record(frequency = PrayerFrequency.Monthly, dayOfMonth = 31)
        for ((now, expected) in cases) {
            val february = fires(r, 13, now = now).first { it.month == Month.FEBRUARY }
            assertEquals("after $now", expected, february)
        }
    }

    @Test
    fun `Only monthly prayers get added reminders`() {
        fun prayer(frequency: PrayerFrequency) =
            record(frequency = frequency, dayOfMonth = 31, notifyDate = date(2026, 12, 31))
        val expected = mapOf(
            PrayerFrequency.Daily to listOf(date(2026, 10, 28, 9), date(2026, 10, 29, 9)),
            PrayerFrequency.Weekly to listOf(date(2026, 11, 3, 9), date(2026, 11, 10, 9)),
            PrayerFrequency.Yearly to listOf(date(2026, 12, 31, 9), date(2027, 12, 31, 9)),
            PrayerFrequency.OneTime to listOf(date(2026, 12, 31, 9)),
        )
        for ((frequency, dates) in expected) {
            assertEquals(frequency.name, dates, fires(prayer(frequency), 2, now = date(2026, 10, 28)))
        }
    }

    @Test
    fun `Day 31 prayer is recently notified after the last day of a shorter month`() {
        val r = record(
            frequency = PrayerFrequency.Monthly, dayOfMonth = 31, createdAt = date(2026, 8, 31, 8),
        )
        for (now in listOf(date(2026, 10, 1, 8), date(2027, 3, 1, 8))) {
            assertEquals("at $now", listOf(1L), recentIds(r, now = now))
        }
    }

    @Test
    fun yearlyFiresAtNextAnniversary() {
        val r = record(frequency = PrayerFrequency.Yearly, notifyDate = date(2020, 6, 10))
        assertEquals(date(2027, 6, 10, 9), nextFire(r, now = date(2026, 7, 1)))
    }

    @Test
    fun yearlyFeb29MapsToFeb28() {
        val r = record(frequency = PrayerFrequency.Yearly, notifyDate = date(2024, 2, 29))
        assertEquals(date(2026, 2, 28, 9), nextFire(r, now = date(2026, 1, 1)))
        assertEquals(date(2028, 2, 29, 9), nextFire(r, now = date(2027, 3, 1)))
    }

    @Test
    fun yearlyWithoutDateAnchorsOnFirstFire() {
        // Created after 09:00 on Mar 10, so the first fire is Mar 11 and the anniversary follows it.
        val r = record(frequency = PrayerFrequency.Yearly, createdAt = date(2026, 3, 10, 20))
        assertEquals(date(2027, 3, 11, 9), nextFire(r, now = date(2026, 3, 12)))
    }

    @Test
    fun `A day a month lacks is not the next fire of a repeating reminder`() {
        val r = record(frequency = PrayerFrequency.Monthly, dayOfMonth = 31)
        assertEquals(date(2027, 2, 28, 9), nextFire(r, now = date(2027, 2, 1)))
    }

    @Test
    fun answeredAndNonNotifyingNeverTagged() {
        val created = date(2025, 1, 1)
        val ids = recentIds(
            record(id = 1, frequency = PrayerFrequency.Daily, createdAt = created),
            record(id = 2, canNotify = false, frequency = PrayerFrequency.Daily, createdAt = created),
            record(id = 3, frequency = PrayerFrequency.Daily, answered = true, createdAt = created),
            now = date(2025, 3, 1, 12),
        )
        assertEquals(listOf(1L), ids)
    }

    @Test
    fun everyFrequencyFiresStrictlyAfterNow() {
        val expected = mapOf(
            PrayerFrequency.OneTime to null,
            PrayerFrequency.Daily to date(2026, 10, 29, 9),
            PrayerFrequency.Weekly to date(2026, 11, 3, 9),
            PrayerFrequency.Monthly to date(2026, 11, 1, 9),
            PrayerFrequency.Yearly to date(2027, 10, 28, 9),
        )
        assertEquals(PrayerFrequency.entries.toSet(), expected.keys)
        for ((frequency, next) in expected) {
            val r = record(frequency = frequency, notifyDate = date(2026, 10, 28))
            assertEquals(frequency.name, next, nextFire(r, now = date(2026, 10, 28, 9)))
        }
    }

    @Test
    fun dailyFiresTodayOnlyWhileTheTimeIsAhead() {
        val r = record(frequency = PrayerFrequency.Daily)
        assertEquals(date(2026, 10, 28, 9), nextFire(r, now = date(2026, 10, 28, 8, 59)))
        assertEquals(date(2026, 10, 29, 9), nextFire(r, now = date(2026, 10, 28, 9)))
        assertEquals(date(2026, 10, 29, 9), nextFire(r, now = date(2026, 10, 28, 9, 1)))
    }

    @Test
    fun oneTimeReadsOnlyTheDayOfItsStoredDate() {
        val r = record(frequency = PrayerFrequency.OneTime, notifyDate = date(2026, 11, 5, 23, 45))
        assertEquals(date(2026, 11, 5, 9), nextFire(r, now = date(2026, 11, 5, 8, 59)))
        assertNull(nextFire(r, now = date(2026, 11, 5, 9)))
    }

    @Test
    fun oneTimeWithoutDateFiresAtTheFirstTimeAfterCreation() {
        val cases = listOf(
            date(2026, 9, 1, 8) to date(2026, 9, 1, 9),
            date(2026, 9, 1, 9) to date(2026, 9, 2, 9),
            date(2026, 9, 1, 10) to date(2026, 9, 2, 9),
        )
        for ((createdAt, fire) in cases) {
            val r = record(frequency = PrayerFrequency.OneTime, createdAt = createdAt)
            assertEquals("created $createdAt", fire, nextFire(r, now = createdAt))
            assertNull("created $createdAt", nextFire(r, now = fire))
            assertEquals(
                "created $createdAt",
                instant(fire),
                ReminderTrigger.oneTimeFire(null, createdAt, 9, 0, zone),
            )
        }
    }

    @Test
    fun yearlyIgnoresTheStoredYear() {
        val r = record(frequency = PrayerFrequency.Yearly, notifyDate = date(2030, 6, 10))
        assertEquals(date(2026, 6, 10, 9), nextFire(r, now = date(2026, 5, 1)))
        assertEquals(date(2027, 6, 10, 9), nextFire(r, now = date(2026, 6, 10, 9)))
    }

    @Test
    fun weeklyWithStoredDayFiresOnThatDay() {
        // 2026-10-28 is a Wednesday, and 0 is Sunday.
        val expected = listOf(
            date(2026, 11, 1, 9), date(2026, 11, 2, 9), date(2026, 11, 3, 9), date(2026, 10, 28, 9),
            date(2026, 10, 29, 9), date(2026, 10, 30, 9), date(2026, 10, 31, 9),
        )
        for ((stored, fire) in expected.withIndex()) {
            val r = record(frequency = PrayerFrequency.Weekly, dayOfWeek = stored.toLong())
            assertEquals("day $stored", fire, nextFire(r, now = date(2026, 10, 28)))
        }
    }

    @Test
    fun weeklyWithoutAValidDayKeepsTheFirstFireWeekdayOnEveryDay() {
        val cases = listOf(
            date(2026, 9, 1, 8) to DayOfWeek.TUESDAY,
            date(2026, 9, 1, 10) to DayOfWeek.WEDNESDAY,
        )
        for ((createdAt, weekday) in cases) {
            for (stored in listOf(null, -1L, -2L, 7L, 100L)) {
                val r = record(
                    frequency = PrayerFrequency.Weekly, dayOfWeek = stored, createdAt = createdAt,
                )
                for (later in 0L..13L) {
                    val now = date(2026, 10, 27, 12).plusDays(later)
                    val fire = checkNotNull(nextFire(r, now = now))
                    assertEquals("stored $stored at $now", weekday, fire.dayOfWeek)
                }
            }
        }
    }

    @Test
    fun monthlyFiresOnTheLastDayOfAShorterMonth() {
        val leap = record(frequency = PrayerFrequency.Monthly, dayOfMonth = 30)
        assertEquals(date(2028, 2, 29, 9), nextFire(leap, now = date(2028, 2, 1)))
        for (stored in listOf(null, -1L, 0L)) {
            val r = record(
                frequency = PrayerFrequency.Monthly, dayOfMonth = stored,
                createdAt = date(2026, 8, 31, 10),
            )
            assertEquals("stored $stored", date(2026, 9, 30, 9), nextFire(r, now = date(2026, 9, 1)))
        }
    }

    @Test
    fun outOfRangeStoredTimeIsClampedToTheDay() {
        val r = record(
            frequency = PrayerFrequency.Daily, hour = 25, minute = -1,
            createdAt = date(2026, 10, 1),
        )
        assertEquals(
            date(2026, 10, 28, 23),
            nextFire(r, hour = 25, minute = -1, now = date(2026, 10, 28)),
        )
        assertEquals(listOf(1L), recentIds(r, now = date(2026, 10, 28)))
    }

    @Test
    fun recentlyNotifiedKeepsTheOrderOfTheRecords() {
        val ids = recentIds(
            record(id = 9, frequency = PrayerFrequency.Daily),
            record(id = 2, frequency = PrayerFrequency.Daily),
            record(id = 5, frequency = PrayerFrequency.Daily),
            now = date(2026, 10, 28, 12),
        )
        assertEquals(listOf(9L, 2L, 5L), ids)
    }

    @Test
    fun recentlyNotifiedUsesTheDefaultTimeOnlyWhenThePrayerStoresNone() {
        val created = date(2026, 10, 28, 8)
        val unset = record(id = 1, frequency = PrayerFrequency.Daily, createdAt = created)
        val later = record(
            id = 2, frequency = PrayerFrequency.Daily, hour = 13, minute = 0, createdAt = created,
        )
        assertEquals(listOf(1L), recentIds(unset, later, now = date(2026, 10, 28, 12)))
        assertEquals(
            emptyList<Long>(),
            recentIds(unset, later, now = date(2026, 10, 28, 12), defaultHour = 13),
        )
    }

    @Test
    fun recentlyNotifiedIncludesThe24thHourAndNoLater() {
        val r = record(frequency = PrayerFrequency.OneTime, notifyDate = date(2026, 10, 28))
        assertEquals(emptyList<Long>(), recentIds(r, now = date(2026, 10, 28, 8, 59)))
        assertEquals(listOf(1L), recentIds(r, now = date(2026, 10, 28, 9)))
        assertEquals(listOf(1L), recentIds(r, now = date(2026, 10, 29, 9)))
        assertEquals(emptyList<Long>(), recentIds(r, now = date(2026, 10, 29, 9).plusSeconds(1)))
    }

    @Test
    fun prayerPrayedSinceItsReminderFiredIsNotRecentlyNotified() {
        val r = record(frequency = PrayerFrequency.Daily)
        val fire = date(2026, 10, 28, 9).ticks
        val now = date(2026, 10, 28, 12)
        assertEquals(listOf(1L), recentIds(r, now = now, lastPrayedTicks = mapOf(1L to fire - 1)))
        assertEquals(emptyList<Long>(), recentIds(r, now = now, lastPrayedTicks = mapOf(1L to fire)))
        assertEquals(
            emptyList<Long>(),
            recentIds(r, now = now, lastPrayedTicks = mapOf(1L to date(2026, 10, 28, 10).ticks)),
        )
        assertEquals(listOf(1L), recentIds(r, now = now, lastPrayedTicks = mapOf(2L to fire)))
    }

    @Test
    fun recentlyNotifiedIsEmptyWhenNothingIsDue() {
        assertEquals(emptyList<Long>(), recentIds(now = date(2026, 10, 28, 11)))

        val created = date(2026, 10, 28, 10)
        val now = date(2026, 10, 28, 11)
        val due = listOf(
            // Fired at 09:00, before the prayer was created.
            record(
                frequency = PrayerFrequency.OneTime, notifyDate = date(2026, 10, 28),
                createdAt = created,
            ),
            record(
                frequency = PrayerFrequency.Yearly, notifyDate = date(2020, 10, 28),
                createdAt = created,
            ),
            // Still ahead of now.
            record(frequency = PrayerFrequency.OneTime, notifyDate = date(2026, 10, 30)),
            record(frequency = PrayerFrequency.Yearly, notifyDate = date(2020, 10, 29)),
        )
        for (r in due) {
            assertEquals("$r", emptyList<Long>(), recentIds(r, now = now))
        }
    }

    @Test
    fun recentlyNotifiedReadsLastYearsFireWhenThisYearsIsAhead() {
        val r = record(frequency = PrayerFrequency.Yearly, notifyDate = date(2020, 12, 31))
        assertEquals(listOf(1L), recentIds(r, now = date(2027, 1, 1, 8)))
    }

    @Test
    fun recentlyNotifiedReadsAStoredWeekdayOnThatDay() {
        // 2026-10-11 is a Sunday, and 0 is Sunday. The prayer's first fire was on a Tuesday.
        for (stored in 0..6) {
            val r = record(frequency = PrayerFrequency.Weekly, dayOfWeek = stored.toLong())
            val fire = date(2026, 10, 11, 9).plusDays(stored.toLong())
            assertEquals("day $stored", listOf(1L), recentIds(r, now = fire))
            assertEquals("day $stored", listOf(1L), recentIds(r, now = fire.plusDays(1)))
            assertEquals("day $stored", emptyList<Long>(), recentIds(r, now = fire.plusDays(1).plusSeconds(1)))
            assertEquals("day $stored", emptyList<Long>(), recentIds(r, now = fire.minusSeconds(1)))
        }
    }

    @Test
    fun recentlyNotifiedReadsAStoredDayOfTheMonthOnThatDay() {
        // The prayer's first fire was on the 1st.
        val r = record(frequency = PrayerFrequency.Monthly, dayOfMonth = 20)
        assertEquals(listOf(1L), recentIds(r, now = date(2026, 10, 20, 10)))
        assertEquals(emptyList<Long>(), recentIds(r, now = date(2026, 10, 20, 8)))
        assertEquals(emptyList<Long>(), recentIds(r, now = date(2026, 11, 1, 10)))
    }

    @Test
    fun aStoredDayFireIsListedUntilItIsPrayed() {
        val weekly = record(frequency = PrayerFrequency.Weekly, dayOfWeek = 3)
        val fire = date(2026, 10, 28, 9)
        val now = date(2026, 10, 28, 12)
        assertEquals(listOf(1L), recentIds(weekly, now = now, lastPrayedTicks = mapOf(1L to fire.ticks - 1)))
        assertEquals(emptyList<Long>(), recentIds(weekly, now = now, lastPrayedTicks = mapOf(1L to fire.ticks)))
    }

    @Test
    fun aStoredDayFireFromBeforeThePrayerWasCreatedIsNotListed() {
        val created = date(2026, 10, 28, 10)
        val due = listOf(
            record(frequency = PrayerFrequency.Weekly, dayOfWeek = 3, createdAt = created),
            record(frequency = PrayerFrequency.Monthly, dayOfMonth = 28, createdAt = created),
        )
        for (r in due) {
            assertEquals("$r", emptyList<Long>(), recentIds(r, now = date(2026, 10, 28, 11)))
        }
    }

    @Test
    fun aFireFromBeforeTheReminderWasSetIsNotListed() {
        // Each fired on 2026-10-28 at 09:00, a Wednesday.
        val created = date(2026, 10, 21, 8)
        val due = listOf(
            record(frequency = PrayerFrequency.Daily, createdAt = created),
            record(frequency = PrayerFrequency.Weekly, createdAt = created),
            record(frequency = PrayerFrequency.Weekly, dayOfWeek = 3, createdAt = created),
            record(frequency = PrayerFrequency.Monthly, createdAt = date(2026, 9, 28, 8)),
            record(frequency = PrayerFrequency.Monthly, dayOfMonth = 28, createdAt = created),
            record(frequency = PrayerFrequency.Yearly, createdAt = date(2025, 10, 28, 8)),
            record(frequency = PrayerFrequency.Yearly, notifyDate = date(2020, 10, 28), createdAt = created),
            record(frequency = PrayerFrequency.OneTime, notifyDate = date(2026, 10, 28), createdAt = created),
        )
        val fire = date(2026, 10, 28, 9)
        val now = date(2026, 10, 28, 11)
        for (r in due) {
            assertEquals("$r", listOf(1L), recentIds(r, now = now, reminderSetTicks = mapOf(1L to fire.ticks)))
            assertEquals(
                "$r",
                emptyList<Long>(),
                recentIds(r, now = now, reminderSetTicks = mapOf(1L to fire.ticks + 1)),
            )
        }
    }

    @Test
    fun recentlyNotifiedStepsFromTheFirstFireWithNoStoredDayInRange() {
        // The first fire was a Tuesday.
        for (stored in listOf(null, -1L, 7L)) {
            val weekly = record(frequency = PrayerFrequency.Weekly, dayOfWeek = stored)
            assertEquals("day $stored", listOf(1L), recentIds(weekly, now = date(2026, 10, 27, 10)))
            assertEquals("day $stored", emptyList<Long>(), recentIds(weekly, now = date(2026, 10, 30, 10)))
        }

        // The first fire was on the 1st.
        for (stored in listOf(null, 0L, 32L)) {
            val monthly = record(frequency = PrayerFrequency.Monthly, dayOfMonth = stored)
            assertEquals("day $stored", listOf(1L), recentIds(monthly, now = date(2026, 11, 1, 10)))
            assertEquals("day $stored", emptyList<Long>(), recentIds(monthly, now = date(2026, 10, 20, 10)))
        }

        // 365 days after 2027-03-01 is 2028-02-29.
        val yearly = record(frequency = PrayerFrequency.Yearly, createdAt = date(2027, 3, 1, 8))
        assertEquals(listOf(1L), recentIds(yearly, now = date(2028, 2, 29, 9)))
        assertEquals(emptyList<Long>(), recentIds(yearly, now = date(2028, 3, 1, 10)))

        val once = record(frequency = PrayerFrequency.OneTime)
        assertEquals(listOf(1L), recentIds(once, now = date(2026, 9, 2, 9)))
        assertEquals(emptyList<Long>(), recentIds(once, now = date(2026, 9, 2, 10)))
    }

    @Test
    fun outOfRangeTicksThrow() {
        val now = instant(date(2026, 10, 28))
        val yearly = record(frequency = PrayerFrequency.Yearly, notifyDate = date(2026, 6, 10))
        val damaged = listOf(
            yearly.copy(createdAtTicks = -1),
            yearly.copy(notifyDateTicks = TicksDate.validTicks.last + 1),
        )
        for (r in damaged) {
            assertThrows(TicksDateError.OutOfRange::class.java) {
                ReminderTrigger.nextFire(r, 9, 0, now, zone)
            }
            assertThrows(TicksDateError.OutOfRange::class.java) {
                ReminderTrigger.recentlyNotifiedIds(listOf(r), 9, 0, now, zone)
            }
        }
    }

    @Test
    fun theSystemTimeZoneIsNotRead() {
        val r = record(frequency = PrayerFrequency.Daily)
        val now = Instant.parse("2026-10-28T12:00:00Z")
        val original = TimeZone.getDefault()
        try {
            for (system in listOf("UTC", "Pacific/Kiritimati", "America/Los_Angeles")) {
                TimeZone.setDefault(TimeZone.getTimeZone(system))
                assertEquals(
                    system,
                    Instant.parse("2026-10-28T13:00:00Z"),
                    ReminderTrigger.nextFire(r, 9, 0, now, zone),
                )
                assertEquals(
                    system,
                    listOf(1L),
                    ReminderTrigger.recentlyNotifiedIds(listOf(r), 9, 0, now, zone),
                )
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun dailyReminderKeepsItsLocalTimeAcrossTheSpringChange() {
        val r = record(frequency = PrayerFrequency.Daily)
        val first = ReminderTrigger.nextFire(r, 9, 0, instant(date(2027, 3, 13)), zone)
        assertEquals(Instant.parse("2027-03-13T14:00:00Z"), first)
        assertEquals(
            Instant.parse("2027-03-14T13:00:00Z"),
            ReminderTrigger.nextFire(r, 9, 0, checkNotNull(first), zone),
        )
    }

    @Test
    fun aSkippedTimeFiresWhenTheClockResumes() {
        val r = record(frequency = PrayerFrequency.Daily)
        val first = ReminderTrigger.nextFire(r, 2, 30, instant(date(2027, 3, 13, 12)), zone)
        // 03:00 in New York.
        assertEquals(Instant.parse("2027-03-14T07:00:00Z"), first)
        // 02:30 the next day.
        assertEquals(
            Instant.parse("2027-03-15T06:30:00Z"),
            ReminderTrigger.nextFire(r, 2, 30, checkNotNull(first), zone),
        )
    }

    @Test
    fun aRepeatedTimeFiresOnceAtItsFirstOccurrence() {
        val r = record(frequency = PrayerFrequency.Daily)
        val first = ReminderTrigger.nextFire(r, 1, 30, instant(date(2026, 10, 31, 12)), zone)
        assertEquals(Instant.parse("2026-11-01T05:30:00Z"), first)
        val next = Instant.parse("2026-11-02T06:30:00Z")
        assertEquals(next, ReminderTrigger.nextFire(r, 1, 30, checkNotNull(first), zone))
        // 01:15 the second time round, before the clock shows 01:30 again.
        val secondPass = Instant.parse("2026-11-01T06:15:00Z")
        assertEquals(next, ReminderTrigger.nextFire(r, 1, 30, secondPass, zone))
    }
}
