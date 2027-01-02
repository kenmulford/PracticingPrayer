package com.multithreadedllc.prayercards.prayerkit.backup

import androidx.sqlite.SQLiteConnection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import java.io.File
import java.time.LocalDateTime
import java.util.UUID

// No message holds the passphrase or a row's text, because a failure may be logged.
sealed class BackupExporterError(message: String) : Exception(message) {
    class PassphraseTooShort : BackupExporterError("The passphrase is too short")

    /** A protected card exists and the caller did not acknowledge a plaintext export. */
    class ConfidentialCardsPresent : BackupExporterError("A protected card would be exported in readable form")

    /** Another connection kept rows in the `-wal` file, which a copy of the database file would miss. */
    class CheckpointBusy : BackupExporterError("The database is in use")
}

/**
 * Builds a `.pcrd` from a rebuilt copy of the live database, moving confidential rows and the names of
 * Hidden collections into an encrypted blob when asked.
 * Every function blocks, so call it off the main thread.
 */
object BackupExporter {
    fun hasConfidentialCards(database: PrayerDatabase): Boolean = database.read(::containsConfidentialCards)

    private fun containsConfidentialCards(connection: SQLiteConnection): Boolean =
        ConfidentialExportSplitter.split(
            cards = PrayerCardRecord.fetchAll(connection),
            boxes = CardBoxRecord.fetchAll(connection),
            prayers = emptyList(),
            interactions = emptyList(),
            tagJunctions = emptyList(),
        ).confidentialCards.isNotEmpty()

    /**
     * Runs inside one read so no write lands mid-export. No row of the live database is written. A
     * plaintext export re-checks for protected cards in that read (one may have appeared since the
     * caller's check) and refuses unless [acknowledgingPlaintext], the user's explicit "Continue
     * Unencrypted".
     *
     * Every `.pcrd` file in [exportDirectory] is removed, so it needs a folder of its own. The copy is
     * made in [temporaryDirectory], which in the app is its cache folder, and is removed again.
     */
    fun export(
        database: PrayerDatabase,
        passphrase: String?,
        exportDirectory: File,
        temporaryDirectory: File,
        acknowledgingPlaintext: Boolean = false,
        now: LocalDateTime = LocalDateTime.now(),
    ): File {
        if (passphrase != null && !PassphrasePolicy.meetsMinimumLength(passphrase)) {
            throw BackupExporterError.PassphraseTooShort()
        }
        return database.read { connection ->
            // The copy takes the main file alone.
            connection.truncateWriteAheadLog()
            val databaseFile = mainFile(connection)
            var split = ConfidentialExportSplitter.SplitResult(
                emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
            )
            var blob: ByteArray? = null
            if (passphrase == null) {
                if (!acknowledgingPlaintext && containsConfidentialCards(connection)) {
                    throw BackupExporterError.ConfidentialCardsPresent()
                }
            } else {
                split = ConfidentialExportSplitter.split(
                    cards = PrayerCardRecord.fetchAll(connection),
                    boxes = CardBoxRecord.fetchAll(connection),
                    prayers = PrayerRequestRecord.fetchAll(connection),
                    interactions = PrayerInteractionRecord.fetchAll(connection),
                    tagJunctions = PrayerCardTagRecord.fetchAll(connection),
                )
                val payload = ConfidentialExportPayload(
                    cards = split.confidentialCards,
                    prayers = split.confidentialPrayers,
                    interactions = split.confidentialInteractions,
                    tagJunctions = split.confidentialTagJunctions,
                    collections = split.hiddenCollections.map { HiddenCollection(it.id, it.name) },
                )
                blob = ConfidentialBackupCrypto.encrypt(payload.toJSON(), passphrase)
            }
            // The live file can hold the text of deleted rows, so only a rebuilt copy is archived.
            val copy = File(temporaryDirectory, "prayer_app_scrub_${UUID.randomUUID()}.db")
            try {
                ScrubbedDatabase.write(databaseFile, copy, split)
                BackupArchive.export(copy, blob, exportDirectory, now)
            } finally {
                // After a failure the copy may still hold the protected rows.
                (ScrubbedDatabase.sideFiles(copy) + copy).forEach { it.delete() }
            }
        }
    }

    // The connection names the file it opened, so no caller can pair it with another file.
    private fun mainFile(connection: SQLiteConnection): File =
        connection.prepare("SELECT file FROM pragma_database_list WHERE name = 'main'").use {
            it.step()
            File(it.getText(0))
        }
}
