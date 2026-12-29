package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READWRITE
import java.io.File

sealed class PrayerDatabaseError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class FileNotFound : PrayerDatabaseError("The database file does not exist")

    class NotADatabase(cause: Throwable) : PrayerDatabaseError("The file is not a SQLite database", cause)
}

/**
 * Opens an existing MAUI-owned SQLite file in place. No `PRAGMA` is written, so `user_version` and
 * the journal mode stay as the MAUI app left them.
 */
class PrayerDatabase(path: String) : AutoCloseable {
    private val connection: SQLiteConnection = open(path)

    /** The only way to the connection, because the bundled driver's is not thread-safe. */
    @Synchronized
    fun <T> read(block: (SQLiteConnection) -> T): T = block(connection)

    @Synchronized
    override fun close() = connection.close()

    private fun open(path: String): SQLiteConnection {
        if (!File(path).exists()) throw PrayerDatabaseError.FileNotFound()
        // Without SQLITE_OPEN_CREATE, a file removed since the check is not replaced by an empty one.
        val opened = BundledSQLiteDriver().open(path, SQLITE_OPEN_READWRITE)
        try {
            // SQLite opens any file and reads it only at the first statement.
            opened.prepare("SELECT 1 FROM sqlite_master").use { it.step() }
        } catch (error: RuntimeException) {
            // Not `androidx.sqlite.SQLiteException`: on Android that name is another class, so a
            // catch compiled on the JVM would have no class on the device.
            opened.close()
            val isNotADatabase = error.message?.startsWith("Error code: 26") == true
            throw if (isNotADatabase) PrayerDatabaseError.NotADatabase(error) else error
        }
        return opened
    }
}
