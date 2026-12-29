package com.multithreadedllc.prayercards.prayerkit.tags

import androidx.sqlite.SQLiteConnection
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.UserColorRecord
import com.multithreadedllc.prayercards.prayerkit.data.bind
import com.multithreadedllc.prayercards.prayerkit.data.execute
import com.multithreadedllc.prayercards.prayerkit.data.lastInsertedRowId
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import java.time.LocalDateTime

sealed class UserColorError(message: String) : Exception(message) {
    class NotFound : UserColorError("No color has that id")

    class DefaultColor : UserColorError("A default color cannot be deleted")

    class InvalidReplacement : UserColorError("The replacement is not another color of the table")
}

/** Every function blocks, so call it off the main thread. */
class UserColorStore(private val database: PrayerDatabase) {
    fun colors(): List<UserColorRecord> = database.read { connection ->
        connection.colors("SELECT * FROM UserColor ORDER BY CreatedAt, Id")
    }

    fun customColors(): List<UserColorRecord> = colors().filterNot { it.isDefault }

    /** A color that exists in any case is returned as it is stored. */
    fun saveColor(hex: String, now: LocalDateTime): UserColorRecord {
        val upper = hex.uppercase()
        return database.write { connection ->
            connection.colors("SELECT * FROM UserColor WHERE UPPER(HexValue) = ? ORDER BY Id", upper)
                .firstOrNull()
                ?: insert(connection, upper, now.ticks)
        }
    }

    fun deleteColor(id: Long, replacementHex: String, now: LocalDateTime) {
        database.write { connection ->
            val color = UserColorRecord.fetch(connection, id) ?: throw UserColorError.NotFound()
            if (color.isDefault) throw UserColorError.DefaultColor()
            val wanted = replacementHex.uppercase()
            if (color.hexValue.uppercase() == wanted) throw UserColorError.InvalidReplacement()
            val replacement = connection
                .colors("SELECT * FROM UserColor WHERE UPPER(HexValue) = ? AND Id <> ? ORDER BY Id", wanted, id)
                .firstOrNull() ?: throw UserColorError.InvalidReplacement()
            connection.execute(
                "UPDATE PrayerTag SET Color = ?, UpdatedAt = ? WHERE UPPER(Color) = UPPER(?)",
                listOf(replacement.hexValue, now.ticks, color.hexValue),
            )
            UserColorRecord.delete(connection, id)
        }
    }

    fun seedDefaults(now: LocalDateTime) {
        val ticks = now.ticks
        database.write { connection ->
            // No row is decoded, so a damaged color cannot stop a launch.
            if (connection.prepare("SELECT 1 FROM UserColor LIMIT 1").use { it.step() }) return@write
            for (hex in defaultPaletteHexValues) {
                connection.execute(
                    "INSERT INTO UserColor (HexValue, IsDefault, CreatedAt) VALUES (?, 1, ?)",
                    listOf(hex, ticks),
                )
            }
        }
    }

    private fun insert(connection: SQLiteConnection, hex: String, ticks: Long): UserColorRecord {
        // Not the record's insert, which writes `Id`.
        connection.execute(
            "INSERT INTO UserColor (HexValue, IsDefault, CreatedAt) VALUES (?, 0, ?)",
            listOf(hex, ticks),
        )
        return UserColorRecord(
            id = lastInsertedRowId(connection),
            hexValue = hex,
            isDefault = false,
            createdAtTicks = ticks,
        )
    }

    private fun SQLiteConnection.colors(sql: String, vararg values: Any): List<UserColorRecord> =
        prepare(sql).use { row ->
            values.forEachIndexed { index, value -> row.bind(index + 1, value) }
            buildList { while (row.step()) add(UserColorRecord(row)) }
        }

    companion object {
        val defaultPaletteHexValues = listOf(
            "#B84040", "#B35A20", "#7A4020", "#1E7870",
            "#2E5A9A", "#663C8C", "#8C3860", "#505050",
        )
    }
}
