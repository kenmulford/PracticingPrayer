package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.TICKS
import com.multithreadedllc.prayercards.prayerkit.contractDb
import com.multithreadedllc.prayercards.prayerkit.count
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.holds
import com.multithreadedllc.prayercards.prayerkit.rows
import com.multithreadedllc.prayercards.prayerkit.single
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private val live by lazy { contractDb("long-upgraded.db").copyTo(File(folder.root, "hidden.db")) }

    private fun cardBoxes(file: File): List<List<String?>> =
        PrayerDatabase(file.path).use { database -> database.read { it.rows("SELECT * FROM CardBox ORDER BY Id") } }

    /** A backup of a Hidden collection that holds card 3 and of an empty one. */
    private fun hiddenCollectionArchive(): File = PrayerDatabase(live.path).use { database ->
        database.execute(
            "INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, " +
                "CreatedAt, UpdatedAt) VALUES (3, 'SECRETHOLDER', 0, 0, 1, 2, $TICKS, $TICKS), " +
                "(4, 'SECRETEMPTY', 0, 0, 1, 2, $TICKS, $TICKS)",
            "UPDATE PrayerCard SET BoxId = 3 WHERE Id = 3",
        )
        BackupExporter.export(database, PASSPHRASE, File(folder.root, "exports"), folder.newFolder("tmp"))
    }

    private fun prepare(archive: File, payload: ConfidentialExportPayload?): BackupPrepareResult {
        val current = contractDb("fresh-install.db").copyTo(File(folder.root, "current.db"))
        return BackupArchive.prepare(archive, current, payload, availableBytes = Long.MAX_VALUE)
    }

    private fun decoded(archive: File): ConfidentialExportPayload =
        ConfidentialBackupImporter.decode(BackupArchive.inspect(archive).confidentialPayload!!, PASSPHRASE)

    private fun withStandIns(boxes: List<List<String?>>): List<List<String?>> {
        val standIns = mapOf("3" to "Protected", "4" to "Protected 2")
        return boxes.map { row -> row.toMutableList().also { it[1] = standIns[row[0]] ?: row[1] } }
    }

    @Test
    fun aRestoreWithThePassphraseReturnsEveryCollectionRow() {
        val archive = hiddenCollectionArchive()

        val result = prepare(archive, decoded(archive))

        assertFalse(result.protectedCardsLeftOut)
        assertEquals(cardBoxes(live), cardBoxes(result.copyURL))
        PrayerDatabase(result.copyURL.path).use { database ->
            assertEquals("3", database.read { it.single("SELECT BoxId FROM PrayerCard WHERE Id = 3") })
        }
    }

    @Test
    fun aRestoreWithoutThePassphraseKeepsTheStandInNames() {
        val archive = hiddenCollectionArchive()

        val result = prepare(archive, null)

        assertEquals(withStandIns(cardBoxes(live)), cardBoxes(result.copyURL))
        val restored = result.copyURL.readBytes()
        for (name in listOf("SECRETHOLDER", "SECRETEMPTY")) assertFalse(name, restored.holds(name))
    }

    @Test
    fun aProtectedPartThatCannotBeAddedLeavesTheStandInNames() {
        val archive = hiddenCollectionArchive()
        val payload = decoded(archive)

        // The second copy of the card cannot be added, after the names were put back.
        val result = prepare(archive, payload.copy(cards = payload.cards + payload.cards.first()))

        assertTrue(result.protectedCardsLeftOut)
        assertEquals(withStandIns(cardBoxes(live)), cardBoxes(result.copyURL))
        PrayerDatabase(result.copyURL.path).use { database ->
            assertEquals(0, database.count("PrayerCard", "Id = 3"))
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
