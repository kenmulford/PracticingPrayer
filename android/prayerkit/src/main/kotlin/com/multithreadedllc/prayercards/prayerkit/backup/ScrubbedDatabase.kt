package com.multithreadedllc.prayercards.prayerkit.backup

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import java.io.File

object ScrubbedDatabase {
    /**
     * Copies the database file at [source] to [destination] and deletes the confidential rows from the
     * copy. Only the main file is copied, so the caller checkpoints [source] first. `secure_delete` zeroes
     * deleted cells and `VACUUM` rebuilds the file, so no confidential text survives in free pages of the
     * exported copy. Blocks, so call it off the main thread.
     */
    fun write(source: File, destination: File, split: ConfidentialExportSplitter.SplitResult) {
        // `java.io`, because `java.nio.file` needs a newer Android than the app's oldest.
        source.copyTo(destination)
        PrayerDatabase(destination.path).use { database ->
            database.read { it.execSQL("PRAGMA secure_delete = ON") }
            database.write { connection ->
                split.confidentialCards.forEach { PrayerCardRecord.delete(connection, it.id) }
                split.confidentialPrayers.forEach { PrayerRequestRecord.delete(connection, it.id) }
                split.confidentialInteractions.forEach { PrayerInteractionRecord.delete(connection, it.id) }
                split.confidentialTagJunctions.forEach { PrayerCardTagRecord.delete(connection, it.id) }
            }
            // `VACUUM` fails inside a transaction, so it cannot be part of the `write`.
            database.read {
                it.execSQL("VACUUM")
                // The copy keeps the journal mode of the source. In write-ahead-log mode the main file,
                // which alone is archived, holds the old text until this.
                it.truncateWriteAheadLog()
            }
        }
        sideFiles(destination).forEach { it.delete() }
    }

    /** The files SQLite may keep beside [database]. */
    internal fun sideFiles(database: File): List<File> =
        listOf("-journal", "-wal", "-shm").map { File(database.path + it) }
}

/**
 * Moves every row of the `-wal` file into the main file and empties it. A database in another journal
 * mode is left as it is. Call it with no transaction open.
 */
internal fun SQLiteConnection.truncateWriteAheadLog() {
    val isBusy = prepare("PRAGMA wal_checkpoint(TRUNCATE)").use {
        it.step()
        it.getLong(0) != 0L
    }
    if (isBusy) throw BackupExporterError.CheckpointBusy()
}
