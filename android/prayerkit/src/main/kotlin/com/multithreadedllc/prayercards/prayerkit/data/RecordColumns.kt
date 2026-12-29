package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteStatement

sealed class RecordDecodingError(message: String) : Exception(message) {
    data class UnknownEnumValue(val table: String, val column: String, val value: Long) :
        RecordDecodingError("$table.$column holds the unknown value $value")

    data class InvalidDate(val table: String, val column: String) :
        RecordDecodingError("$table.$column holds no valid date")

    data class InvalidValue(val table: String, val column: String) :
        RecordDecodingError("$table.$column is missing or holds no valid value")
}

/** Integer values match `PrayerApp/Models/PrayerFrequency.cs`; they are stored unchanged. */
enum class PrayerFrequency(val rawValue: Long) {
    OneTime(0),
    Daily(1),
    Weekly(2),
    Monthly(3),
    Yearly(4),
}

/** `Unprotected` is the C# `None`. The integer values are stored unchanged. */
enum class CardProtectionMode(val rawValue: Long) {
    Unprotected(0),
    LockedVisible(1),
    Hidden(2),
}

// Column names match without case, as SQLite's do. A damaged backup may lack one.
private fun SQLiteStatement.indexOfColumn(column: String): Int? =
    (0 until getColumnCount()).firstOrNull { getColumnName(it).equals(column, ignoreCase = true) }

// The storage class is read first, because the typed getters convert from one class to another.
internal fun SQLiteStatement.storedValue(index: Int): Any? = when (getColumnType(index)) {
    SQLITE_DATA_INTEGER -> getLong(index)
    SQLITE_DATA_FLOAT -> getDouble(index)
    SQLITE_DATA_TEXT -> getText(index)
    SQLITE_DATA_BLOB -> getBlob(index)
    else -> null
}

private inline fun <reified T : Any> SQLiteStatement.value(column: String, table: String): T? {
    val index = indexOfColumn(column) ?: throw RecordDecodingError.InvalidValue(table, column)
    val value = storedValue(index) ?: return null
    return value as? T ?: throw RecordDecodingError.InvalidValue(table, column)
}

internal fun SQLiteStatement.long(column: String, table: String): Long? = value(column, table)

internal fun SQLiteStatement.requiredLong(column: String, table: String): Long =
    long(column, table) ?: throw RecordDecodingError.InvalidValue(table, column)

// GRDB reads another storage type as the integer SQLite casts it to, which `getLong` does too.
internal fun SQLiteStatement.castLong(column: String, table: String): Long? {
    val index = indexOfColumn(column) ?: throw RecordDecodingError.InvalidValue(table, column)
    return if (isNull(index)) null else getLong(index)
}

internal fun SQLiteStatement.text(column: String, table: String): String? = value(column, table)

internal fun SQLiteStatement.requiredText(column: String, table: String): String =
    text(column, table) ?: throw RecordDecodingError.InvalidValue(table, column)

internal fun SQLiteStatement.boolean(column: String, table: String): Boolean? =
    long(column, table)?.let { it != 0L }

// sqlite-net read NULL into a `bool` as false and into an enum as 0. Columns it added with
// `ALTER TABLE ADD COLUMN` hold NULL on rows that predate them, so these read NULL the same way.
internal fun SQLiteStatement.flag(column: String, table: String): Boolean =
    boolean(column, table) ?: false

private fun <E> List<E>.stored(raw: Long, column: String, table: String, rawValue: (E) -> Long): E =
    firstOrNull { rawValue(it) == raw } ?: throw RecordDecodingError.UnknownEnumValue(table, column, raw)

internal fun SQLiteStatement.prayerFrequency(column: String, table: String): PrayerFrequency =
    PrayerFrequency.entries.stored(long(column, table) ?: 0L, column, table) { it.rawValue }

internal fun SQLiteStatement.optionalCardProtectionMode(column: String, table: String): CardProtectionMode? =
    long(column, table)?.let { raw -> CardProtectionMode.entries.stored(raw, column, table) { it.rawValue } }

internal fun SQLiteStatement.cardProtectionMode(column: String, table: String): CardProtectionMode =
    optionalCardProtectionMode(column, table) ?: CardProtectionMode.Unprotected

internal fun SQLiteStatement.ticks(column: String, table: String): Long? {
    val index = indexOfColumn(column) ?: throw RecordDecodingError.InvalidDate(table, column)
    return try {
        TicksDate.decodeTicks(storedValue(index), column)
    } catch (_: TicksDateError) {
        throw RecordDecodingError.InvalidDate(table, column)
    }
}

internal fun SQLiteStatement.requiredTicks(column: String, table: String): Long =
    ticks(column, table) ?: throw RecordDecodingError.InvalidDate(table, column)
