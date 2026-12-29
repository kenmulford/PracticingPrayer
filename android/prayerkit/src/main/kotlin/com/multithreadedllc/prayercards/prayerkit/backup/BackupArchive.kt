package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabaseError
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.RecordDecodingError
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.data.UserColorRecord
import com.multithreadedllc.prayercards.prayerkit.data.sqliteResultCode
import com.multithreadedllc.prayercards.prayerkit.sharing.Gzip
import com.multithreadedllc.prayercards.prayerkit.sharing.GzipError
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// No message or property holds file content, because a failure may be logged.
sealed class BackupArchiveError(message: String) : Exception(message) {
    class InvalidBackup : BackupArchiveError("The backup is not valid")

    class InsufficientStorage : BackupArchiveError("There is not enough free storage")

    class PutBackFailed : BackupArchiveError("The previous data could not be put back")
}

class BackupInspection(val confidentialPayload: ByteArray?)

data class BackupPrepareResult(val copyURL: File, val protectedCardsLeftOut: Boolean)

/**
 * The `.pcrd` backup container, a ZIP archive shared with the MAUI and iOS apps. Every function
 * blocks, so call it off the main thread.
 */
object BackupArchive {
    const val databaseEntry = "prayer_app.db"
    const val confidentialEntry = "confidential.enc"
    const val maxEntryBytes = 256 * 1024 * 1024

    private const val RESTORE_NAME = "prayer_app_restore.db"
    private const val SQLITE_FULL = 13

    /** Matches the MAUI name, `DateTime.Now.ToString("yyyy-MM-dd")`. */
    // `LocalDate.toString` is ISO-8601 whatever the default locale is.
    fun fileName(date: LocalDateTime): String = "practicing_prayer_${date.toLocalDate()}.pcrd"

    /**
     * Writes a backup of [databaseFile], which the caller has made complete. Every `.pcrd` file in
     * [exportDirectory] is removed first, so it needs a folder of its own.
     */
    fun export(
        databaseFile: File,
        confidential: ByteArray?,
        exportDirectory: File,
        now: LocalDateTime = LocalDateTime.now(),
    ): File {
        // `mkdirs` is false for a folder that is already there.
        if (!exportDirectory.mkdirs() && !exportDirectory.isDirectory) {
            throw IOException("The export folder could not be created")
        }
        val files = exportDirectory.listFiles() ?: throw IOException("The export folder could not be read")
        for (file in files) {
            if ((file.name.endsWith(".pcrd") || file.name.endsWith(".pcrd.tmp")) && !file.delete()) {
                throw IOException("An older backup could not be removed")
            }
        }
        val items = buildList {
            add(databaseEntry to databaseFile.readBytes())
            if (confidential != null) add(confidentialEntry to confidential)
        }
        val destination = File(exportDirectory, fileName(now))
        writeWhole(archive(items), destination)
        return destination
    }

    /** [destination] appears only once it holds all of [bytes]. */
    internal fun writeWhole(bytes: ByteArray, destination: File) {
        val partial = File(destination.path + ".tmp")
        try {
            partial.writeBytes(bytes)
            if (!partial.renameTo(destination)) throw IOException("The backup could not be renamed")
        } finally {
            // Nothing is left here after the rename.
            partial.delete()
        }
    }

    /** Validates the archive and returns its confidential blob without touching any database. */
    fun inspect(archiveFile: File): BackupInspection {
        val parsed = entries(archiveFile)
        if (databaseEntry !in parsed) throw BackupArchiveError.InvalidBackup()
        return BackupInspection(parsed[confidentialEntry])
    }

    /**
     * Builds a checked and upgraded copy of the backup beside [databaseURL], which is only ever
     * measured. On a throw the copy is removed.
     */
    fun prepare(
        archiveURL: File,
        databaseURL: File,
        confidential: ConfidentialExportPayload? = null,
        availableBytes: Long,
        upkeep: (PrayerDatabase) -> Unit = ::prepareUpkeep,
    ): BackupPrepareResult {
        val copyURL = databaseURL.resolveSibling(RESTORE_NAME)
        // Before the write: SQLite would replay a leftover journal into the new copy.
        removeDatabaseFiles(copyURL)
        val bytes = entries(archiveURL)[databaseEntry] ?: throw BackupArchiveError.InvalidBackup()

        // The copy and the current data exist together during the swap. A missing file counts 0.
        if (availableBytes < bytes.size + databaseURL.length()) throw BackupArchiveError.InsufficientStorage()

        var copy: PrayerDatabase? = null
        try {
            copyURL.writeBytes(bytes)
            val database = PrayerDatabase(copyURL.path).also { copy = it }
            check(database)
            upkeep(database)
            readEveryRow(database)
            val leftOut = !add(confidential, database)
            foldLog(database)
            database.close()
            // The swap moves the main file alone.
            if (File(copyURL.path + "-wal").length() > 0) throw BackupArchiveError.InvalidBackup()
            for (suffix in listOf("-wal", "-shm")) File(copyURL.path + suffix).delete()
            return BackupPrepareResult(copyURL, leftOut)
        } catch (error: Throwable) {
            runCatching { copy?.close() }.onFailure(error::addSuppressed)
            removeDatabaseFiles(copyURL)
            throw prepareError(error)
        }
    }

    /** What launch runs on the database, except that a step which ran out of storage throws. */
    internal fun prepareUpkeep(database: PrayerDatabase) {
        var fullStorage: Exception? = null
        SchemaUpkeep.runAtLaunch(
            database,
            failed = { if (fullStorage == null && isFullStorage(it)) fullStorage = it },
            beforeSeeds = { fullStorage?.let { throw it } },
        )
    }

    /** Runs before upkeep, which would create a missing table and hide that the data is gone. */
    private fun check(database: PrayerDatabase) = database.read { db ->
        fun texts(sql: String) = db.prepare(sql).use { row -> buildList { while (row.step()) add(row.getText(0)) } }

        val sound = texts("PRAGMA integrity_check") == listOf("ok")
        val tables = texts("SELECT name FROM sqlite_master WHERE type = 'table'")
        val required = listOf(PrayerCardRecord.databaseTableName, PrayerRequestRecord.databaseTableName)
        if (!sound || !required.all { name -> tables.any { it.equals(name, ignoreCase = true) } }) {
            throw BackupArchiveError.InvalidBackup()
        }
    }

    private fun readEveryRow(database: PrayerDatabase) = database.read { db ->
        listOf(
            PrayerCardRecord, PrayerRequestRecord, PrayerTagRecord, PrayerCardTagRecord,
            PrayerInteractionRecord, UserColorRecord, CardBoxRecord,
        ).forEach { it.fetchAll(db) }
    }

    /** False when the protected cards could not be added. */
    private fun add(confidential: ConfidentialExportPayload?, database: PrayerDatabase): Boolean {
        if (confidential == null) return true
        return try {
            ConfidentialBackupImporter.insert(confidential, database)
            true
        } catch (error: Exception) {
            if (isFullStorage(error)) throw error
            false
        }
    }

    // A write-ahead-log backup keeps its journal mode, so its log is folded into the main file.
    // `read`, because a checkpoint cannot run inside a transaction.
    private fun foldLog(database: PrayerDatabase) = database.read { db ->
        db.prepare("PRAGMA wal_checkpoint(TRUNCATE)").use { row ->
            // The first column is not 0 when the checkpoint could not finish.
            if (!row.step() || row.getLong(0) != 0L) throw BackupArchiveError.InvalidBackup()
        }
    }

    private fun isFullStorage(error: Throwable): Boolean =
        sqliteResultCode(error) == SQLITE_FULL ||
            (error is IOException && error.message?.contains("No space left on device") == true)

    private fun prepareError(error: Throwable): Throwable = when {
        isFullStorage(error) -> BackupArchiveError.InsufficientStorage()
        sqliteResultCode(error) != null || error is RecordDecodingError ||
            error is PrayerDatabaseError.NotADatabase -> BackupArchiveError.InvalidBackup()
        else -> error
    }

    private fun removeDatabaseFiles(file: File) {
        for (suffix in listOf("", "-journal", "-wal", "-shm")) File(file.path + suffix).delete()
    }

    internal fun entries(archiveFile: File): Map<String, ByteArray> =
        try {
            entries(archiveFile.readBytes())
        } catch (_: Exception) {
            throw BackupArchiveError.InvalidBackup()
        } catch (_: OutOfMemoryError) {
            throw BackupArchiveError.InvalidBackup()
        }

    internal fun archive(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    // ZIP reader. The fields are unsigned and are read and added as `Long`, so that no sum of them
    // overflows before it is checked against the file.

    private const val LOCAL_SIGNATURE = 0x04034B50L
    private const val CENTRAL_SIGNATURE = 0x02014B50L
    private const val END_SIGNATURE = 0x06054B50L
    private const val MAX_ENTRY_COUNT = 16
    private const val MARKER_16 = 0xFFFFL
    private const val MARKER_32 = 0xFFFFFFFFL
    private val expectedEntries = setOf(databaseEntry, confidentialEntry)

    private class CentralEntry(
        val name: String,
        val method: Int,
        val crc: Long,
        val compressedSize: Long,
        val size: Long,
        val start: Long,
    )

    /**
     * Sizes, CRC, and offsets come from the central directory; the local header is used only to find
     * where the data starts, because writers differ in the extra field they put there. Only the two
     * expected entries are inflated, and [maxEntryBytes] bounds their combined inflated size.
     */
    internal fun entries(archive: ByteArray, maxEntryBytes: Int = BackupArchive.maxEntryBytes): Map<String, ByteArray> {
        fun valid(condition: Boolean) {
            if (!condition) throw BackupArchiveError.InvalidBackup()
        }
        fun u16(at: Long): Long {
            valid(at >= 0 && at + 2 <= archive.size)
            val index = at.toInt()
            return ((archive[index].toInt() and 0xFF) or ((archive[index + 1].toInt() and 0xFF) shl 8)).toLong()
        }
        fun u32(at: Long): Long = u16(at) or (u16(at + 2) shl 16)
        fun slice(from: Long, length: Long): ByteArray {
            valid(from >= 0 && from + length <= archive.size)
            return archive.copyOfRange(from.toInt(), (from + length).toInt())
        }

        valid(archive.size >= 22)
        var end = archive.size - 22L
        val lowest = maxOf(0L, archive.size - 22L - MARKER_16)
        while (end >= lowest && u32(end) != END_SIGNATURE) end--
        valid(end >= lowest)

        val count = u16(end + 10)
        val centralSize = u32(end + 12)
        val centralStart = u32(end + 16)
        valid(
            count != MARKER_16 && count <= MAX_ENTRY_COUNT && centralSize != MARKER_32 &&
                centralStart != MARKER_32 && centralStart + centralSize <= end,
        )

        var cursor = centralStart
        val central = mutableListOf<CentralEntry>()
        val names = mutableSetOf<String>()
        val ranges = mutableListOf<Pair<Long, Long>>()
        repeat(count.toInt()) {
            valid(u32(cursor) == CENTRAL_SIGNATURE)
            val flags = u16(cursor + 8).toInt()
            val method = u16(cursor + 10).toInt()
            val crc = u32(cursor + 16)
            val compressedSize = u32(cursor + 20)
            val size = u32(cursor + 24)
            val nameLength = u16(cursor + 28)
            val extraLength = u16(cursor + 30)
            val commentLength = u16(cursor + 32)
            val localOffset = u32(cursor + 42)
            val nameBytes = slice(cursor + 46, nameLength)
            val name = try {
                // `String(bytes)` would replace bad bytes instead of failing.
                nameBytes.decodeToString(throwOnInvalidSequence = true)
            } catch (_: CharacterCodingException) {
                throw BackupArchiveError.InvalidBackup()
            }
            cursor += 46 + nameLength + extraLength + commentLength

            valid(
                flags and 0x01 == 0 && (method == 0 || method == 8) && size != MARKER_32 &&
                    compressedSize != MARKER_32 && u32(localOffset) == LOCAL_SIGNATURE && names.add(name),
            )
            val localNameLength = u16(localOffset + 26)
            valid(localNameLength == nameLength && slice(localOffset + 30, nameLength).contentEquals(nameBytes))
            val start = localOffset + 30 + localNameLength + u16(localOffset + 28)
            val finish = start + compressedSize
            valid(finish <= centralStart)
            ranges.add(localOffset to finish)
            central.add(CentralEntry(name, method, crc, compressedSize, size, start))
        }
        valid(ranges.sortedBy { it.first }.zipWithNext().all { (previous, next) -> previous.second <= next.first })

        val result = mutableMapOf<String, ByteArray>()
        var inflatedTotal = 0L
        for (entry in central.filter { it.name in expectedEntries }) {
            valid(entry.size <= maxEntryBytes - inflatedTotal)
            val stored = slice(entry.start, entry.compressedSize)
            val data = when {
                entry.method == 0 -> stored
                entry.size == 0L -> ByteArray(0)
                else -> try {
                    Gzip.rawInflate(stored, maxOutputBytes = entry.size.toInt())
                } catch (_: GzipError) {
                    throw BackupArchiveError.InvalidBackup()
                }
            }
            valid(data.size.toLong() == entry.size && Gzip.crc32(data) == entry.crc)
            inflatedTotal += data.size
            result[entry.name] = data
        }
        return result
    }
}
