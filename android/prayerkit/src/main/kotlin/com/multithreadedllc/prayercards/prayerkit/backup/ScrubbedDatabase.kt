package com.multithreadedllc.prayercards.prayerkit.backup

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.execute
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import java.io.File

object ScrubbedDatabase {
    /**
     * Copies the database file at [source] to [destination], deletes the confidential rows from the copy
     * and gives each Hidden collection a stand-in name. Only the main file is copied, so the caller
     * checkpoints [source] first. `secure_delete` zeroes deleted cells and `VACUUM` rebuilds the file, so
     * no confidential text survives in free pages of the exported copy. Blocks, so call it off the main
     * thread.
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
                standInNames(connection, split.hiddenCollections)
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

    // A restore puts the real names back one row at a time and `CardBox_Name` allows one row per name, so
    // no stand-in may be a name that any collection has.
    private fun standInNames(connection: SQLiteConnection, hidden: List<CardBoxRecord>) {
        if (hidden.isEmpty()) return
        val taken = CardBoxRecord.fetchAll(connection).mapTo(mutableSetOf()) { it.name }
        val standIns = generateSequence(1) { it + 1 }
            .map { if (it == 1) ProtectionPolicy.maskedTitle else "${ProtectionPolicy.maskedTitle} $it" }
            .filterNot { it in taken }
            .iterator()
        hidden.sortedBy { it.id }.forEach {
            connection.execute("UPDATE CardBox SET Name = ? WHERE Id = ?", listOf(standIns.next(), it.id))
        }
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
