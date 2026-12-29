package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.contractDb
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.single
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val PASSPHRASE = "correct horse battery"

class ConfidentialBackupImporterTests {
    @get:Rule
    val folder = TemporaryFolder()

    private fun exportedArchive(): File {
        val live = contractDb("long-upgraded.db").copyTo(File(folder.root, "live.db"))
        return PrayerDatabase(live.path).use { database ->
            database.write { db ->
                db.prepare("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2").use { it.step() }
            }
            BackupExporter.export(database, PASSPHRASE, File(folder.root, "exports"), folder.newFolder("tmp"))
        }
    }

    @Test
    fun roundTripRestoresProtectedCard() {
        val archive = exportedArchive()
        val target = contractDb("fresh-install.db").copyTo(File(folder.root, "target.db"))

        val result = BackupArchive.restore(archive, target) {}
        val payload = ConfidentialBackupImporter.decode(result.confidentialPayload!!, PASSPHRASE)
        PrayerDatabase(target.path).use { database ->
            ConfidentialBackupImporter.insert(payload, database)

            database.read { db ->
                assertEquals("1", db.single("SELECT ProtectionMode FROM PrayerCard WHERE Id = 2"))
                assertTrue(payload.prayers.isNotEmpty())
                assertEquals(
                    "${payload.prayers.size}",
                    db.single("SELECT COUNT(*) FROM PrayerRequest WHERE PrayerCardId = 2"),
                )
            }
        }
    }

    @Test
    fun wrongPassphraseThrows() {
        val blob = BackupArchive.inspect(exportedArchive()).confidentialPayload!!

        assertThrows(ConfidentialBackupError.AuthenticationFailed::class.java) {
            ConfidentialBackupImporter.decode(blob, "another passphrase!")
        }
    }
}
