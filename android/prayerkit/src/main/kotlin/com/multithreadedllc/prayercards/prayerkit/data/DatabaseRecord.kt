package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement

sealed class RecordError(message: String) : Exception(message) {
    data class RecordNotFound(val table: String) : RecordError("$table has no row with that id")
}

/** A row of one table, holding every column that its Swift record maps. */
abstract class DatabaseRecord internal constructor(private val table: RecordTable<*>) {
    abstract val id: Long

    /** Each mapped column except `Id`, with a value that is null, a Long, a String or a Boolean. */
    internal abstract val columnValues: List<Pair<String, Any?>>

    /** Writes [id] too. A row that takes a new id is inserted with SQL that leaves `Id` out. */
    fun insert(connection: SQLiteConnection) {
        val columns = listOf("Id" to id) + columnValues
        connection.execute(
            "INSERT INTO ${table.databaseTableName} (${columns.joinToString { it.first }}) " +
                "VALUES (${columns.joinToString { "?" }})",
            columns.map { it.second },
        )
    }

    /** A column that the record does not map keeps its value. */
    fun update(connection: SQLiteConnection) {
        val columns = columnValues
        val changed = connection.execute(
            "UPDATE ${table.databaseTableName} SET ${columns.joinToString { "${it.first} = ?" }} WHERE Id = ?",
            columns.map { it.second } + id,
        )
        if (changed == 0L) throw RecordError.RecordNotFound(table.databaseTableName)
    }
}

/** The table of one record type. Each record's companion object is one. */
abstract class RecordTable<R : DatabaseRecord> internal constructor(
    val databaseTableName: String,
    private val decode: (SQLiteStatement) -> R,
) {
    fun fetchAll(connection: SQLiteConnection): List<R> =
        connection.prepare("SELECT * FROM $databaseTableName").use { row ->
            buildList { while (row.step()) add(decode(row)) }
        }

    fun fetch(connection: SQLiteConnection, id: Long): R? =
        connection.prepare("SELECT * FROM $databaseTableName WHERE Id = ?").use { row ->
            row.bindLong(1, id)
            if (row.step()) decode(row) else null
        }

    /** The row is not decoded, so a damaged one still counts. */
    internal fun exists(connection: SQLiteConnection, id: Long): Boolean =
        connection.prepare("SELECT 1 FROM $databaseTableName WHERE Id = ?").use {
            it.bindLong(1, id)
            it.step()
        }

    /** False when no row has [id]. */
    fun delete(connection: SQLiteConnection, id: Long): Boolean =
        connection.execute("DELETE FROM $databaseTableName WHERE Id = ?", listOf(id)) > 0
}

/** The id that SQLite gave the row last inserted on [connection]. */
fun lastInsertedRowId(connection: SQLiteConnection): Long = connection.number("SELECT last_insert_rowid()")

/** Runs one statement and returns the number of rows it changed. */
internal fun SQLiteConnection.execute(sql: String, values: List<Any?>): Long {
    prepare(sql).use { statement ->
        values.forEachIndexed { index, value -> statement.bind(index + 1, value) }
        statement.step()
    }
    return number("SELECT changes()")
}

private fun SQLiteConnection.number(sql: String): Long =
    prepare(sql).use {
        it.step()
        it.getLong(0)
    }

internal fun SQLiteStatement.bind(index: Int, value: Any?) = when (value) {
    null -> bindNull(index)
    is Long -> bindLong(index, value)
    is Double -> bindDouble(index, value)
    is String -> bindText(index, value)
    is ByteArray -> bindBlob(index, value)
    is Boolean -> bindLong(index, if (value) 1L else 0L)
    else -> error("No column holds this type")
}
