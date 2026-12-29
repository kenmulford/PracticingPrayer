package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import java.time.LocalDateTime
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

private const val UNIX_EPOCH_TICKS = 621_355_968_000_000_000L
private const val KNOWN_TICKS = 638_460_882_450_000_000L
private const val MAX_TICKS = 3_155_378_975_999_999_999L

class TicksDateTests {
    private val knownDate = LocalDateTime.of(2024, 3, 15, 8, 30, 45)

    @Test
    fun roundTripsDateWithinOneTick() {
        val date = LocalDateTime.of(2026, 10, 29, 21, 33, 20, 123_456_789)
        assertEquals(date.withNano(123_456_700), localDateTimeFromTicks(date.ticks))
    }

    @Test
    fun knownTicksDecodeToSameWallClockComponents() {
        assertEquals(knownDate, localDateTimeFromTicks(KNOWN_TICKS))
        assertEquals(KNOWN_TICKS, knownDate.ticks)
    }

    @Test
    fun unixEpochTicksAreLocalMidnight1970() {
        val midnight = LocalDateTime.of(1970, 1, 1, 0, 0)
        assertEquals(midnight, localDateTimeFromTicks(UNIX_EPOCH_TICKS))
        assertEquals(UNIX_EPOCH_TICKS, midnight.ticks)
    }

    @Test
    fun nullDecodesToNilAndNilEncodesToNull() {
        assertNull(TicksDate.decode(null, column = "AnsweredAt"))
        assertNull(TicksDate.decodeTicks(null, column = "AnsweredAt"))
        assertNull(TicksDate.encode(null))
    }

    @Test
    fun digitTextDecodesLikeInteger() {
        val fromText = TicksDate.decode(KNOWN_TICKS.toString(), column = "AnsweredAt")
        assertEquals(knownDate, fromText)
        assertEquals(TicksDate.decode(KNOWN_TICKS, column = "AnsweredAt"), fromText)

        assertEquals(
            TicksDateError.ColumnOutOfRange("AnsweredAt"),
            assertThrows(TicksDateError::class.java) { TicksDate.decode("-1", column = "AnsweredAt") },
        )
    }

    @Test
    fun otherStorageThrowsNamingColumn() {
        val values = listOf<Any>(
            "2024-03-15", "+5", "", "-", "--5", " 5", "5 ", "١٢", "99999999999999999999",
            1.5, 5.0, byteArrayOf(1),
        )
        for (value in values) {
            assertEquals(
                "for $value",
                TicksDateError.InvalidValue("AnsweredAt"),
                assertThrows(TicksDateError::class.java) { TicksDate.decode(value, column = "AnsweredAt") },
            )
        }
    }

    @Test
    fun outOfRangeTicksThrow() {
        for (ticks in listOf(Long.MIN_VALUE, -1L, MAX_TICKS + 1, Long.MAX_VALUE)) {
            assertEquals(
                TicksDateError.ColumnOutOfRange("CreatedAt"),
                assertThrows(TicksDateError::class.java) { TicksDate.decode(ticks, column = "CreatedAt") },
            )
            assertThrows(TicksDateError.OutOfRange::class.java) { localDateTimeFromTicks(ticks) }
        }
    }

    @Test
    fun textAffinityAnsweredAtRoundTripsAsText() {
        val file = File.createTempFile("pk_ticks_", ".db")
        try {
            BundledSQLiteDriver().open(file.path).use { db ->
                db.execSQL("""CREATE TABLE "PrayerRequest" ("Id" integer primary key autoincrement not null , "AnsweredAt" TEXT)""")
                db.execSQL("""INSERT INTO "PrayerRequest" ("AnsweredAt") VALUES ($KNOWN_TICKS)""")

                val first = TicksDate.decode(db.answeredAtText(), column = "AnsweredAt")
                assertNotNull(first)

                db.prepare("""UPDATE "PrayerRequest" SET "AnsweredAt" = ?""").use {
                    it.bindLong(1, checkNotNull(TicksDate.encode(first)))
                    it.step()
                }

                db.prepare("""SELECT typeof("AnsweredAt") FROM "PrayerRequest"""").use {
                    it.step()
                    assertEquals("text", it.getText(0))
                }
                assertEquals(first, TicksDate.decode(db.answeredAtText(), column = "AnsweredAt"))
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun wallClockSurvivesEveryDefaultZone() {
        // The second time of each pair does not exist in its zone: a daylight saving change, or
        // Samoa's move across the date line, skipped it.
        val cases = listOf(
            "UTC" to knownDate,
            "America/New_York" to LocalDateTime.of(2024, 3, 10, 2, 30),
            "Europe/London" to LocalDateTime.of(2024, 3, 31, 1, 30),
            "Australia/Lord_Howe" to LocalDateTime.of(2024, 10, 6, 2, 15),
            "Pacific/Apia" to LocalDateTime.of(2011, 12, 30, 12, 0),
        )
        val original = TimeZone.getDefault()
        try {
            for ((zone, date) in cases) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                val ticks = date.ticks
                assertEquals(zone, date, localDateTimeFromTicks(ticks))
                assertEquals(zone, ticks, TicksDate.encode(TicksDate.decode(ticks, column = "NotifyDate")))
                assertEquals(zone, KNOWN_TICKS, knownDate.ticks)
                assertEquals(zone, knownDate, localDateTimeFromTicks(KNOWN_TICKS))
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun rangeEndsDecodeAndEncode() {
        val first = LocalDateTime.of(1, 1, 1, 0, 0)
        val last = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_900)
        assertEquals(first, localDateTimeFromTicks(0))
        assertEquals(last, localDateTimeFromTicks(MAX_TICKS))
        assertEquals(0L, first.ticks)
        assertEquals(MAX_TICKS, last.ticks)
    }

    @Test
    fun encodingClampsToTheValidRange() {
        assertEquals(0L, LocalDateTime.of(0, 12, 31, 23, 59, 59, 999_999_999).ticks)
        assertEquals(0L, LocalDateTime.MIN.ticks)
        assertEquals(MAX_TICKS, LocalDateTime.of(10000, 1, 1, 0, 0).ticks)
        assertEquals(MAX_TICKS, LocalDateTime.MAX.ticks)
    }

    @Test
    fun dateErrorsHoldNoTicksOrStoredValue() {
        val errors = listOf(
            assertThrows(TicksDateError::class.java) { localDateTimeFromTicks(-7_777L) },
            assertThrows(TicksDateError::class.java) { TicksDate.decode(-7_777L, column = "CreatedAt") },
            assertThrows(TicksDateError::class.java) { TicksDate.decode("secret 7777", column = "CreatedAt") },
        )
        for (error in errors) {
            assertFalse(error.stackTraceToString(), error.stackTraceToString().contains("7777"))
            assertFalse(error.toString(), error.toString().contains("7,777"))
        }
    }

    private fun SQLiteConnection.answeredAtText(): String =
        prepare("""SELECT "AnsweredAt" FROM "PrayerRequest"""").use {
            it.step()
            it.getText(0)
        }
}
