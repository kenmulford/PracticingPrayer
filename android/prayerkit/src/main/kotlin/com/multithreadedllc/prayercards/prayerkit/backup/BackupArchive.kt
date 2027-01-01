package com.multithreadedllc.prayercards.prayerkit.backup

import androidx.sqlite.SQLiteConnection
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
import java.time.Instant
import java.time.LocalDateTime
import java.util.UUID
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

class BackupRestoreResult(val confidentialPayload: ByteArray?)

/** [oldFile] is null when there was no live database. */
class BackupSwap internal constructor(internal val databaseFile: File, internal val oldFile: File?)

enum class LeftoverRecovery { NoLeftover, PutBack, KeptBoth, CurrentUnreadable }

/**
 * The `.pcrd` backup container, a ZIP archive shared with the MAUI and iOS apps. Every function
 * blocks, so call it off the main thread.
 */
object BackupArchive {
    const val databaseEntry = "prayer_app.db"
    const val confidentialEntry = "confidential.enc"
    const val maxEntryBytes = 256 * 1024 * 1024

    private const val RESTORE_NAME = "prayer_app_restore.db"
    private const val BACKUP_NAME = "prayer_app_backup.tmp"
    private const val KEPT_PREFIX = "prayer_app_kept_"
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
     * The caller has closed the live database. It is replaced only once [upkeep] has run on the
     * restored one. [rename] is replaced only by a test, to make a move fail.
     */
    fun restore(
        archiveURL: File,
        databaseURL: File,
        rename: (File, File) -> Boolean = File::renameTo,
        upkeep: (PrayerDatabase) -> Unit = { SchemaUpkeep.run(it) },
    ): BackupRestoreResult {
        val inspection = inspect(archiveURL)
        // This signature carries no free-space figure; a full disk still fails the write of the copy.
        val prepared = prepare(archiveURL, databaseURL, availableBytes = Long.MAX_VALUE)
        val swap = swapIn(prepared.copyURL, databaseURL, rename)
        try {
            PrayerDatabase(databaseURL.path).use(upkeep)
        } catch (error: Throwable) {
            putBack(swap, rename)
            throw error
        }
        finish(swap)
        return BackupRestoreResult(inspection.confidentialPayload)
    }

    /**
     * Puts the closed copy at [databaseURL] and keeps the old file until [finish] or [putBack].
     * The caller has closed the live database. On a throw the copy is removed.
     */
    fun swapIn(preparedURL: File, databaseURL: File, rename: (File, File) -> Boolean = File::renameTo): BackupSwap {
        val leftover = leftoverFile(databaseURL)
        try {
            // A leftover can be the only copy of someone's data.
            if (leftover.exists()) moveToKeptName(leftover, rename)
            removeOrphanSidecars(leftover)
            removeOrphanSidecars(databaseURL)
            val oldFile = if (databaseURL.exists()) leftover else null
            if (oldFile != null) move(databaseURL, oldFile, rename)
            val swap = BackupSwap(databaseURL, oldFile)
            try {
                move(preparedURL, databaseURL, rename)
            } catch (error: Throwable) {
                if (oldFile != null) putBack(swap, rename)
                throw error
            }
            return swap
        } catch (error: Throwable) {
            removeDatabaseFiles(preparedURL)
            throw error
        }
    }

    /** Removes the old file. Call it once the restored database has opened. */
    fun finish(swap: BackupSwap) {
        swap.oldFile?.delete()
    }

    /**
     * As [finish], but keeps the old file under a kept name. It does not throw, so that a rename that fails
     * leaves the file as the leftover, which the next launch or swap keeps.
     */
    fun finishKeeping(swap: BackupSwap, rename: (File, File) -> Boolean = File::renameTo) {
        val oldFile = swap.oldFile ?: return
        try {
            moveToKeptName(oldFile, rename)
        } catch (_: IOException) {
        }
    }

    /**
     * Removes the restored database, which the caller has closed, and returns the old file to its
     * place. When the move fails the database path stays empty and the old file keeps its name.
     */
    fun putBack(swap: BackupSwap, rename: (File, File) -> Boolean = File::renameTo) {
        try {
            val oldFile = swap.oldFile
            if (oldFile != null && !oldFile.exists()) throw BackupArchiveError.PutBackFailed()
            // A journal left by the restored database would be replayed into the old one.
            (ScrubbedDatabase.sideFiles(swap.databaseFile) + swap.databaseFile).forEach(::delete)
            if (oldFile != null) move(oldFile, swap.databaseFile, rename)
        } catch (_: IOException) {
            throw BackupArchiveError.PutBackFailed()
        }
    }

    /** Every move of a database file. A rename would replace a file that the destination holds. */
    internal fun move(source: File, destination: File, rename: (File, File) -> Boolean) {
        foldSidecars(source)
        if (destination.exists()) throw IOException("The destination already holds a file")
        if (!rename(source, destination)) throw IOException("A database file could not be renamed")
    }

    internal fun moveToKeptName(file: File, rename: (File, File) -> Boolean = File::renameTo): File {
        val kept = file.resolveSibling("$KEPT_PREFIX${UUID.randomUUID()}.db")
        move(file, kept, rename)
        return kept
    }

    /**
     * The kept files beside [databaseURL], newest first. Each is read from a copy in [workDirectory],
     * which is removed, so the file and its date don't change. Throws when the folder can't be listed.
     */
    fun keptDatabases(databaseURL: File, workDirectory: File): List<KeptDatabase> {
        val files = databaseURL.absoluteFile.parentFile?.listFiles()
            ?: throw IOException("The database folder could not be read")
        return files
            .filter { it.name.startsWith(KEPT_PREFIX) && it.name.endsWith(".db") }
            // Read once for each file, so that the sort and the row agree.
            .map { it to Instant.ofEpochMilli(it.lastModified()) }
            .sortedByDescending { (_, lastChanged) -> lastChanged }
            .map { (file, lastChanged) -> KeptDatabase(file, lastChanged, reading(file, workDirectory)) }
    }

    private fun reading(file: File, workDirectory: File): KeptDatabase.Reading {
        val folder = File(workDirectory, "kept-${UUID.randomUUID()}")
        return try {
            if (!folder.mkdirs()) throw IOException("The folder for the copy could not be created")
            val copy = File(folder, databaseEntry)
            val contents = checkedCopy(copy, write = { file.copyTo(copy) }) { database ->
                database.use {
                    it.read { db ->
                        KeptDatabase.Contents(
                            cards = PrayerCardRecord.fetchAll(db),
                            boxes = CardBoxRecord.fetchAll(db),
                            prayerCardIds = PrayerRequestRecord.fetchAll(db).map { prayer -> prayer.prayerCardId },
                        )
                    }
                }
            }
            KeptDatabase.Reading.Read(contents)
        } catch (_: BackupArchiveError.InvalidBackup) {
            KeptDatabase.Reading.Damaged
        } catch (_: Exception) {
            KeptDatabase.Reading.Unread
        } finally {
            folder.deleteRecursively()
        }
    }

    /**
     * Only the main file of a closed database moves. A `-wal` or journal left at its path would be
     * replayed into the file that takes its place, so SQLite first writes what they hold into the main file.
     */
    private fun foldSidecars(file: File) {
        val sidecars = ScrubbedDatabase.sideFiles(file)
        if (!file.exists() || sidecars.none { it.exists() }) return
        try {
            // Opening rolls back a hot journal. `read`, because a checkpoint cannot run inside a transaction.
            PrayerDatabase(file.path).use { database -> database.read { it.truncateWriteAheadLog() } }
        } catch (error: Exception) {
            throw IOException("The database log could not be folded", error)
        }
        if (File(file.path + "-wal").length() > 0) throw IOException("The database log could not be folded")
        sidecars.forEach(::delete)
    }

    // SQLite would replay a log left here into the file that moves in.
    private fun removeOrphanSidecars(file: File) {
        if (!file.exists()) ScrubbedDatabase.sideFiles(file).forEach(::delete)
    }

    private fun delete(file: File) {
        if (file.exists() && !file.delete()) throw IOException("A database file could not be removed")
    }

    private fun leftoverFile(databaseURL: File): File = databaseURL.resolveSibling(BACKUP_NAME)

    /** Whether there is a database, or a leftover that [recoverLeftover] can put back. */
    fun hasDatabaseToOpen(databaseURL: File): Boolean =
        databaseURL.exists() || leftoverFile(databaseURL).exists()

    /**
     * Run before anything opens or creates the database. A leftover replaces the current database
     * only when that is missing, or holds nothing the person added while the leftover does.
     */
    fun recoverLeftover(databaseURL: File, rename: (File, File) -> Boolean = File::renameTo): LeftoverRecovery {
        val leftover = leftoverFile(databaseURL)
        if (!leftover.exists()) return LeftoverRecovery.NoLeftover
        val hasCurrent = databaseURL.exists()
        if (hasCurrent) {
            val currentHoldsContent = holdsAddedContent(databaseURL) ?: return LeftoverRecovery.CurrentUnreadable
            if (currentHoldsContent) return LeftoverRecovery.KeptBoth
            if (holdsAddedContent(leftover, checkingIntegrity = true) != true) return LeftoverRecovery.KeptBoth
        }
        try {
            // A stop between the two moves leaves no database, so the next run puts the leftover back.
            if (hasCurrent) moveToKeptName(databaseURL, rename)
            move(leftover, databaseURL, rename)
        } catch (_: IOException) {
            throw BackupArchiveError.PutBackFailed()
        }
        return LeftoverRecovery.PutBack
    }

    /**
     * Sets a leftover aside so that no later run puts it back. Run it only after `KeptBoth`, once
     * the current database has opened.
     */
    fun keepLeftover(databaseURL: File, rename: (File, File) -> Boolean = File::renameTo) {
        val leftover = leftoverFile(databaseURL)
        if (leftover.exists()) moveToKeptName(leftover, rename)
    }

    /**
     * Null when the file can't be opened or read. A failed close throws, because no file may move
     * under an open connection.
     */
    private fun holdsAddedContent(file: File, checkingIntegrity: Boolean = false): Boolean? {
        val database = runCatching { PrayerDatabase(file.path) }.getOrNull() ?: return null
        return database.use {
            runCatching {
                it.read { db ->
                    if (checkingIntegrity) check(db.texts("PRAGMA integrity_check") == listOf("ok"))
                    holdsAddedRow(db)
                }
            }.getOrNull()
        }
    }

    // No upkeep has run yet, so a table or its IsSystem column can be missing.
    private fun holdsAddedRow(db: SQLiteConnection): Boolean {
        val tables = db.texts("SELECT name FROM sqlite_master WHERE type = 'table'")
        fun exists(table: String) = tables.any { it.equals(table, ignoreCase = true) }
        fun holdsRow(sql: String) = db.prepare(sql).use { it.step() }

        val prayers = PrayerRequestRecord.databaseTableName
        if (exists(prayers) && holdsRow("SELECT 1 FROM $prayers")) return true
        val flagged = listOf(PrayerCardRecord.databaseTableName, CardBoxRecord.databaseTableName)
        return flagged.filter(::exists).any { table ->
            val hasFlag = db.prepare("PRAGMA table_info($table)").use { column ->
                generateSequence { if (column.step()) column.getText(1) else null }.any { it == "IsSystem" }
            }
            holdsRow("SELECT 1 FROM $table" + if (hasFlag) " WHERE IsSystem IS NOT 1" else "")
        }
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

        requireSpace(bytes.size.toLong(), databaseURL, availableBytes)

        return checkedCopy(copyURL, write = { copyURL.writeBytes(bytes) }, upkeep = upkeep) { database ->
            val leftOut = !add(confidential, database)
            closeAsOneFile(database, copyURL)
            BackupPrepareResult(copyURL, leftOut)
        }
    }

    /**
     * As [prepare], for a kept file, which is only read. Returns the copy, which [swapIn] puts in the place
     * of [databaseURL].
     */
    fun prepareKept(keptFile: File, databaseURL: File, availableBytes: Long): File {
        val copyURL = databaseURL.resolveSibling(RESTORE_NAME)
        removeDatabaseFiles(copyURL)
        requireSpace(keptFile.length(), databaseURL, availableBytes)
        return checkedCopy(copyURL, write = { keptFile.copyTo(copyURL) }) { database ->
            closeAsOneFile(database, copyURL)
            copyURL
        }
    }

    // The copy and the current data exist together during the swap. A missing file counts 0.
    private fun requireSpace(copySize: Long, databaseURL: File, availableBytes: Long) {
        if (availableBytes < copySize + databaseURL.length()) throw BackupArchiveError.InsufficientStorage()
    }

    /** Leaves all of [database] in the main file at [copyURL], which is all that the swap moves. */
    private fun closeAsOneFile(database: PrayerDatabase, copyURL: File) {
        // A write-ahead-log backup keeps its journal mode, so its log is folded into the main file.
        // `read`, because a checkpoint cannot run inside a transaction.
        database.read { it.truncateWriteAheadLog() }
        database.close()
        if (File(copyURL.path + "-wal").length() > 0) throw BackupArchiveError.InvalidBackup()
        ScrubbedDatabase.sideFiles(copyURL).forEach { it.delete() }
    }

    /**
     * Gives [body] the database that [write] puts at [copyFile], checked as a restore checks it and
     * upgraded. [body] closes it. On a throw the copy is closed and removed.
     */
    private fun <T> checkedCopy(
        copyFile: File,
        write: () -> Unit,
        upkeep: (PrayerDatabase) -> Unit = ::prepareUpkeep,
        body: (PrayerDatabase) -> T,
    ): T {
        var copy: PrayerDatabase? = null
        try {
            write()
            val database = PrayerDatabase(copyFile.path).also { copy = it }
            check(database)
            upkeep(database)
            readEveryRow(database)
            return body(database)
        } catch (error: Throwable) {
            runCatching { copy?.close() }.onFailure(error::addSuppressed)
            removeDatabaseFiles(copyFile)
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
        val sound = db.texts("PRAGMA integrity_check") == listOf("ok")
        val tables = db.texts("SELECT name FROM sqlite_master WHERE type = 'table'")
        val required = listOf(PrayerCardRecord.databaseTableName, PrayerRequestRecord.databaseTableName)
        if (!sound || !required.all { name -> tables.any { it.equals(name, ignoreCase = true) } }) {
            throw BackupArchiveError.InvalidBackup()
        }
        // A trigger or a view in a crafted file would run the file's SQL on later reads and writes. What is
        // allowed is named, because SQLite reads the stored type only up to a NUL, so `trigger` with a byte
        // after one still runs.
        val extra = "SELECT 1 FROM sqlite_master WHERE lower(type) NOT IN ('table', 'index')"
        if (db.prepare(extra).use { it.step() }) throw BackupArchiveError.InvalidBackup()
    }

    private fun SQLiteConnection.texts(sql: String): List<String> =
        prepare(sql).use { row -> buildList { while (row.step()) add(row.getText(0)) } }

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

    private fun isFullStorage(error: Throwable): Boolean =
        sqliteResultCode(error) == SQLITE_FULL ||
            (error is IOException && error.message?.contains("No space left on device") == true)

    private fun prepareError(error: Throwable): Throwable = when {
        isFullStorage(error) -> BackupArchiveError.InsufficientStorage()
        sqliteResultCode(error) != null || error is RecordDecodingError ||
            error is PrayerDatabaseError.NotADatabase ||
            error is BackupExporterError.CheckpointBusy -> BackupArchiveError.InvalidBackup()
        else -> error
    }

    private fun removeDatabaseFiles(file: File) {
        (listOf(file) + ScrubbedDatabase.sideFiles(file)).forEach { it.delete() }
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
