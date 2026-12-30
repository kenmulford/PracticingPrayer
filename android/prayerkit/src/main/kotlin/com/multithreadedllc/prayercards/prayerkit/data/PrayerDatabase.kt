package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_CREATE
import androidx.sqlite.driver.bundled.SQLITE_OPEN_EXRESCODE
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READWRITE
import androidx.sqlite.execSQL
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private const val ERROR_CODE_PREFIX = "Error code: "
private const val SQLITE_NOTADB = 26
private const val SQLITE_CONSTRAINT_UNIQUE = 2067

/**
 * The SQLite result code of a driver error, which holds it only at the start of its message, or null.
 * The code is the extended one on a connection that [PrayerDatabase] opened.
 */
internal fun sqliteResultCode(error: Throwable): Int? {
    val message = (error as? RuntimeException)?.message ?: return null
    if (!message.startsWith(ERROR_CODE_PREFIX)) return null
    return message.removePrefix(ERROR_CODE_PREFIX).takeWhile { it in '0'..'9' }.toIntOrNull()
}

/** Runs [body], and throws [duplicate] in place of the driver's error for a broken unique index. */
internal fun <T> mappingDuplicate(duplicate: () -> Exception, body: () -> T): T = try {
    body()
} catch (error: RuntimeException) {
    if (sqliteResultCode(error) != SQLITE_CONSTRAINT_UNIQUE) throw error
    throw duplicate()
}

sealed class PrayerDatabaseError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class FileNotFound : PrayerDatabaseError("The database file does not exist")

    class NotADatabase(cause: Throwable) : PrayerDatabaseError("The file is not a SQLite database", cause)
}

/**
 * Opens an existing MAUI-owned SQLite file in place. No `PRAGMA` is written, so `user_version` and
 * the journal mode stay as the MAUI app left them.
 */
class PrayerDatabase private constructor(path: String, creating: Boolean) : AutoCloseable {
    constructor(path: String) : this(path, creating = false)

    private val connection: SQLiteConnection = open(path, creating)

    private val lock = ReentrantLock()

    private val mutableCommits = MutableStateFlow(0L)

    /** Rises once after each [write] that committed, so that what follows the data needs no word from its writer. */
    val commits: StateFlow<Long> = mutableCommits.asStateFlow()

    /**
     * [read] and [write] are the only ways to the connection, because the bundled driver's is not
     * thread-safe. Both block, so call them off the main thread. Calling either one, or [close], inside
     * the block of either one throws [IllegalStateException].
     */
    fun <T> read(block: (SQLiteConnection) -> T): T = locked { block(connection) }

    /** Runs [block] in one transaction, which a throw from the block or from the commit rolls back. */
    fun <T> write(block: (SQLiteConnection) -> T): T {
        val committed = locked {
            connection.execSQL("BEGIN IMMEDIATE TRANSACTION")
            try {
                val result = block(connection)
                connection.execSQL("END TRANSACTION")
                result
            } catch (error: Throwable) {
                // SQLite has already rolled back after some errors, a full database among them.
                if (connection.inTransaction()) {
                    runCatching { connection.execSQL("ROLLBACK TRANSACTION") }.onFailure(error::addSuppressed)
                }
                throw error
            }
        }
        // Outside the lock, so that a collector that resumes on this thread can read.
        mutableCommits.update { it + 1 }
        return committed
    }

    override fun close() = locked { connection.close() }

    private fun <T> locked(body: () -> T): T {
        check(!lock.isHeldByCurrentThread) { "PrayerDatabase is not reentrant" }
        return lock.withLock(body)
    }

    private fun open(path: String, creating: Boolean): SQLiteConnection {
        if (!creating && !File(path).exists()) throw PrayerDatabaseError.FileNotFound()
        // Without SQLITE_OPEN_CREATE, a file removed since the check is not replaced by an empty one.
        val create = if (creating) SQLITE_OPEN_CREATE else 0
        val opened = BundledSQLiteDriver().open(path, SQLITE_OPEN_READWRITE or SQLITE_OPEN_EXRESCODE or create)
        try {
            // SQLite opens any file and reads it only at the first statement.
            opened.prepare("SELECT 1 FROM sqlite_master").use { it.step() }
        } catch (error: RuntimeException) {
            // Not `androidx.sqlite.SQLiteException`: on Android that name is another class, so a
            // catch compiled on the JVM would have no class on the device.
            opened.close()
            val isNotADatabase = sqliteResultCode(error) == SQLITE_NOTADB
            throw if (isNotADatabase) PrayerDatabaseError.NotADatabase(error) else error
        }
        return opened
    }

    companion object {
        /**
         * Opens the file, or creates an empty one when none exists (a fresh install). The caller runs
         * [SchemaUpkeep.run] next, which builds the 1.7.2 schema and seeds the System and Archived collections.
         */
        fun openOrCreate(path: String): PrayerDatabase {
            val file = File(path)
            if (file.exists()) return PrayerDatabase(path)
            file.absoluteFile.parentFile?.mkdirs()
            return PrayerDatabase(path, creating = true)
        }
    }
}
