package com.multithreadedllc.prayercards.prayerkit.data

import java.time.LocalDateTime
import java.time.ZoneOffset

// No message or property holds the ticks or the stored value, because a failure may be logged.
sealed class TicksDateError(message: String) : Exception(message) {
    class OutOfRange : TicksDateError("The ticks are out of range")

    data class InvalidValue(val column: String) : TicksDateError("$column does not hold ticks")

    data class ColumnOutOfRange(val column: String) : TicksDateError("$column holds ticks out of range")
}

private const val TICKS_PER_SECOND = 10_000_000L
private const val NANOS_PER_TICK = 100L

/**
 * .NET ticks (100 ns since 0001-01-01) read as local wall-clock time, matching `DateTime.Now`
 * stored by sqlite-net. No time zone is read, so a time that daylight saving skips is kept.
 */
fun localDateTimeFromTicks(ticks: Long): LocalDateTime {
    if (ticks !in TicksDate.validTicks) throw TicksDateError.OutOfRange()
    val sinceUnix = ticks - TicksDate.unixEpochTicks
    // UTC only as the arithmetic of a clock that never changes.
    return LocalDateTime.ofEpochSecond(
        sinceUnix.floorDiv(TICKS_PER_SECOND),
        (sinceUnix.mod(TICKS_PER_SECOND) * NANOS_PER_TICK).toInt(),
        ZoneOffset.UTC,
    )
}

val LocalDateTime.ticks: Long
    get() {
        val seconds = toEpochSecond(ZoneOffset.UTC) + TicksDate.unixEpochTicks / TICKS_PER_SECOND
        // Clamped before multiplying, because a far year overflows a Long of ticks.
        return when {
            seconds < 0 -> TicksDate.validTicks.first
            seconds > TicksDate.validTicks.last / TICKS_PER_SECOND -> TicksDate.validTicks.last
            else -> seconds * TICKS_PER_SECOND + nano / NANOS_PER_TICK
        }
    }

/** The codec for sqlite-net date columns. A stored value is null, Long, String, Double or ByteArray. */
data class TicksDate(val date: LocalDateTime) {
    companion object {
        const val unixEpochTicks = 621_355_968_000_000_000L

        /** 0001-01-01 through `DateTime.MaxValue`. */
        val validTicks = 0L..3_155_378_975_999_999_999L

        /** INTEGER and base-10 TEXT decode, because `AnsweredAt` can be a `TEXT` column. */
        fun decode(value: Any?, column: String): LocalDateTime? =
            decodeTicks(value, column)?.let(::localDateTimeFromTicks)

        /** Validated raw ticks, for records that must write back the exact stored value. */
        fun decodeTicks(value: Any?, column: String): Long? {
            val ticks = when (value) {
                null -> return null
                is Long -> value
                is String -> value.takeIf(::isBase10Integer)?.toLongOrNull()
                else -> null
            } ?: throw TicksDateError.InvalidValue(column)
            if (ticks !in validTicks) throw TicksDateError.ColumnOutOfRange(column)
            return ticks
        }

        fun encode(date: LocalDateTime?): Long? = date?.ticks

        // `toLongOrNull` alone also takes "+5" and the digits of other scripts.
        private fun isBase10Integer(text: String): Boolean {
            val digits = text.removePrefix("-")
            return digits.isNotEmpty() && digits.all { it in '0'..'9' }
        }
    }
}
