package com.multithreadedllc.prayercards.prayerkit.backup

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.cardTitles
import com.multithreadedllc.prayercards.prayerkit.contractDb
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.keptNames
import com.multithreadedllc.prayercards.prayerkit.names
import com.multithreadedllc.prayercards.prayerkit.rows
import com.multithreadedllc.prayercards.prayerkit.texts
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import java.io.File
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val LIVE = "prayer_app.db"
private const val LEFTOVER = "prayer_app_backup.tmp"

private const val ADDED_CARD = "INSERT INTO PrayerCard (Title, IsSystem) VALUES ('Added card', 0)"
private const val ADDED_PRAYER =
    "INSERT INTO PrayerRequest (PrayerCardId, Title) " +
        "VALUES ((SELECT Id FROM PrayerCard WHERE IsSystem = 1), 'Added prayer')"
private const val ADDED_COLLECTION = "INSERT INTO CardBox (Name, IsSystem) VALUES ('Added collection', 0)"
private val deleteEverythingAdded = arrayOf(
    "DELETE FROM PrayerRequest",
    "DELETE FROM PrayerCard WHERE IsSystem IS NOT 1",
    "DELETE FROM CardBox WHERE IsSystem IS NOT 1",
)

class LeftoverRecoveryTests {
    @get:Rule
    val folder = TemporaryFolder()

    private fun fixtureCopy(file: String, destination: File) {
        contractDb(file).copyTo(destination)
    }

    /** What a fresh install holds, a system card included, then [sql]. */
    private fun freshDatabase(file: File, vararg sql: String) {
        PrayerDatabase.openOrCreate(file.path).use { database ->
            SchemaUpkeep.runAtLaunch(database)
            database.write { db ->
                db.execSQL("INSERT INTO PrayerCard (Title, IsSystem) VALUES ('Quick Add', 1)")
                sql.forEach(db::execSQL)
            }
        }
    }

    private fun kept(directory: File): List<File> = keptNames(directory).map { File(directory, it) }

    private fun expectBothKeptAsTheyWere(expected: LeftoverRecovery, directory: File) {
        val live = File(directory, LIVE)
        val leftover = File(directory, LEFTOVER)
        val liveBefore = live.readBytes()
        val leftoverBefore = leftover.readBytes()

        val result = BackupArchive.recoverLeftover(live)

        assertEquals(expected, result)
        assertEquals(setOf(LIVE, LEFTOVER), names(directory))
        assertArrayEquals(liveBefore, live.readBytes())
        assertArrayEquals(leftoverBefore, leftover.readBytes())
    }

    @Test
    fun `A missing current database gets the leftover back`() {
        val live = File(folder.root, LIVE)
        val leftover = File(folder.root, LEFTOVER)
        fixtureCopy("long-upgraded.db", leftover)
        val titles = cardTitles(leftover)

        val result = BackupArchive.recoverLeftover(live)

        assertEquals(LeftoverRecovery.PutBack, result)
        assertEquals(setOf(LIVE), names(folder.root))
        assertTrue(titles.isNotEmpty())
        assertEquals(titles, cardTitles(live))
    }

    @Test
    fun `An empty current database is replaced by a leftover holding one added thing`() {
        listOf(ADDED_CARD, ADDED_PRAYER, ADDED_COLLECTION).forEachIndexed { index, added ->
            val directory = folder.newFolder("$index")
            val live = File(directory, LIVE)
            val leftover = File(directory, LEFTOVER)
            freshDatabase(live)
            freshDatabase(leftover, added)
            val empty = live.readBytes()
            val old = leftover.readBytes()

            val result = BackupArchive.recoverLeftover(live)

            assertEquals(added, LeftoverRecovery.PutBack, result)
            assertArrayEquals(added, old, live.readBytes())
            val kept = kept(directory)
            assertEquals(added, 1, kept.size)
            assertArrayEquals(added, empty, kept.single().readBytes())
            assertEquals(added, setOf(LIVE, kept.single().name), names(directory))
        }
    }

    @Test
    fun `A current database with one added thing keeps both files`() {
        val additions = listOf(
            ADDED_CARD,
            ADDED_PRAYER,
            ADDED_COLLECTION,
            "INSERT INTO PrayerCard (Title, IsSystem) VALUES ('Card of unknown kind', NULL)",
            "INSERT INTO CardBox (Name, IsSystem) VALUES ('Collection of unknown kind', NULL)",
        )
        additions.forEachIndexed { index, added ->
            val directory = folder.newFolder("$index")
            freshDatabase(File(directory, LIVE), added)
            fixtureCopy("long-upgraded.db", File(directory, LEFTOVER))

            expectBothKeptAsTheyWere(LeftoverRecovery.KeptBoth, directory)
        }
    }

    @Test
    fun `A table without IsSystem counts every row as added`() {
        for (table in listOf("PrayerCard", "CardBox")) {
            val directory = folder.newFolder(table)
            execute(
                File(directory, LIVE),
                "CREATE TABLE $table (Id integer primary key, Name text)",
                "INSERT INTO $table (Name) VALUES ('Old')",
            )
            fixtureCopy("long-upgraded.db", File(directory, LEFTOVER))

            expectBothKeptAsTheyWere(LeftoverRecovery.KeptBoth, directory)
        }
    }

    @Test
    fun `A current database with no tables is replaced`() {
        val live = File(folder.root, LIVE).apply { writeBytes(ByteArray(0)) }
        fixtureCopy("long-upgraded.db", File(folder.root, LEFTOVER))

        assertEquals(LeftoverRecovery.PutBack, BackupArchive.recoverLeftover(live))
        assertEquals(listOf(0L), kept(folder.root).map { it.length() })
    }

    @Test
    fun `A write-ahead log of the current database stays out of the leftover put in its place`() {
        val live = File(folder.root, LIVE)
        val leftover = File(folder.root, LEFTOVER)
        freshDatabase(live)
        execute(live, "PRAGMA journal_mode = WAL", "UPDATE PrayerCard SET Title = 'Quick Add'")
        fixtureCopy("long-upgraded.db", leftover)
        val old = leftover.readBytes()

        assertEquals(LeftoverRecovery.PutBack, BackupArchive.recoverLeftover(live))

        assertArrayEquals(old, live.readBytes())
        assertEquals(setOf(LIVE) + keptNames(folder.root), names(folder.root))
    }

    @Test
    fun `A card that is only in the current write-ahead log counts as added`() {
        val elsewhere = File(folder.newFolder("elsewhere"), LIVE)
        freshDatabase(elsewhere)
        val live = File(folder.root, LIVE)
        BundledSQLiteDriver().open(elsewhere.path).use { writer ->
            writer.execSQL("PRAGMA journal_mode = WAL")
            writer.execSQL("PRAGMA wal_autocheckpoint = 0")
            writer.execSQL(ADDED_CARD)
            // A copy taken while the writer is open, as a killed app leaves it.
            for (suffix in listOf("", "-wal")) File(elsewhere.path + suffix).copyTo(File(live.path + suffix))
        }
        val leftover = File(folder.root, LEFTOVER)
        fixtureCopy("long-upgraded.db", leftover)
        val old = leftover.readBytes()

        assertEquals(LeftoverRecovery.KeptBoth, BackupArchive.recoverLeftover(live))

        assertArrayEquals(old, leftover.readBytes())
        assertEquals(emptyList<String>(), keptNames(folder.root))
        assertTrue("Added card" in cardTitles(live))
    }

    @Test
    fun `An unreadable current database keeps both files`() {
        val contents = listOf("not a database".encodeToByteArray(), ByteArray(8192) { 7 })
        contents.forEachIndexed { index, bytes ->
            val directory = folder.newFolder("$index")
            File(directory, LIVE).writeBytes(bytes)
            fixtureCopy("long-upgraded.db", File(directory, LEFTOVER))

            expectBothKeptAsTheyWere(LeftoverRecovery.CurrentUnreadable, directory)
        }
    }

    /**
     * The damage is in an index the added-content read never touches, so only the integrity check
     * can notice it.
     */
    @Test
    fun `A damaged leftover is not put back over an empty database`() {
        freshDatabase(File(folder.root, LIVE))
        val leftover = File(folder.root, LEFTOVER)
        fixtureCopy("long-upgraded.db", leftover)
        val pageSize = texts(leftover, "PRAGMA page_size").single().toInt()
        val rootPage =
            texts(leftover, "SELECT rootpage FROM sqlite_master WHERE name = 'PrayerTag_Name'").single().toInt()
        val bytes = leftover.readBytes()
        bytes.fill(0xAB.toByte(), (rootPage - 1) * pageSize, rootPage * pageSize)
        leftover.writeBytes(bytes)
        assertTrue(cardTitles(leftover).isNotEmpty())

        expectBothKeptAsTheyWere(LeftoverRecovery.KeptBoth, folder.root)
    }

    @Test
    fun `An unreadable or blank leftover is not put back`() {
        val contents = listOf("not a database".encodeToByteArray(), ByteArray(0))
        contents.forEachIndexed { index, bytes ->
            val directory = folder.newFolder("$index")
            freshDatabase(File(directory, LIVE))
            File(directory, LEFTOVER).writeBytes(bytes)

            expectBothKeptAsTheyWere(LeftoverRecovery.KeptBoth, directory)
        }
    }

    @Test
    fun `A leftover with nothing added leaves the empty database`() {
        freshDatabase(File(folder.root, LIVE))
        freshDatabase(File(folder.root, LEFTOVER))

        expectBothKeptAsTheyWere(LeftoverRecovery.KeptBoth, folder.root)
    }

    @Test
    fun `No leftover changes nothing`() {
        for (hasCurrent in listOf(true, false)) {
            val directory = folder.newFolder("current-$hasCurrent")
            val live = File(directory, LIVE)
            if (hasCurrent) freshDatabase(live)
            val names = names(directory)
            val before = if (hasCurrent) live.readBytes() else ByteArray(0)

            assertEquals(LeftoverRecovery.NoLeftover, BackupArchive.recoverLeftover(live))
            BackupArchive.keepLeftover(live)

            assertEquals(names, names(directory))
            assertArrayEquals(before, if (hasCurrent) live.readBytes() else ByteArray(0))
        }
    }

    @Test
    fun `A kept leftover does not come back once every card is deleted`() {
        val live = File(folder.root, LIVE)
        val leftover = File(folder.root, LEFTOVER)
        freshDatabase(live, ADDED_CARD)
        fixtureCopy("long-upgraded.db", leftover)
        val old = leftover.readBytes()

        assertEquals(LeftoverRecovery.KeptBoth, BackupArchive.recoverLeftover(live))
        BackupArchive.keepLeftover(live)

        val kept = kept(folder.root)
        assertEquals(1, kept.size)
        assertArrayEquals(old, kept.single().readBytes())
        assertEquals(setOf(LIVE, kept.single().name), names(folder.root))

        execute(live, *deleteEverythingAdded)
        val emptied = live.readBytes()

        assertEquals(LeftoverRecovery.NoLeftover, BackupArchive.recoverLeftover(live))
        assertArrayEquals(emptied, live.readBytes())
        assertArrayEquals(old, kept.single().readBytes())
    }

    @Test
    fun `A failed put-back throws and a later run puts the leftover back`() {
        for (hasCurrent in listOf(true, false)) {
            val directory = folder.newFolder("current-$hasCurrent")
            val live = File(directory, LIVE)
            val leftover = File(directory, LEFTOVER)
            if (hasCurrent) freshDatabase(live)
            fixtureCopy("long-upgraded.db", leftover)
            val names = names(directory)
            val old = leftover.readBytes()

            assertThrows(BackupArchiveError.PutBackFailed::class.java) {
                BackupArchive.recoverLeftover(live) { _, _ -> false }
            }

            assertEquals(names, names(directory))
            assertArrayEquals(old, leftover.readBytes())
            assertEquals(LeftoverRecovery.PutBack, BackupArchive.recoverLeftover(live))
            assertArrayEquals(old, live.readBytes())
        }
    }

    @Test
    fun `A second move that fails leaves no database for the next run to fill`() {
        val live = File(folder.root, LIVE)
        val leftover = File(folder.root, LEFTOVER)
        freshDatabase(live)
        fixtureCopy("long-upgraded.db", leftover)
        val empty = live.readBytes()
        val old = leftover.readBytes()

        assertThrows(BackupArchiveError.PutBackFailed::class.java) {
            BackupArchive.recoverLeftover(live) { from, to -> from != leftover && from.renameTo(to) }
        }

        assertFalse(live.exists())
        assertArrayEquals(old, leftover.readBytes())
        assertArrayEquals(empty, kept(folder.root).single().readBytes())
        assertEquals(LeftoverRecovery.PutBack, BackupArchive.recoverLeftover(live))
        assertArrayEquals(old, live.readBytes())
        assertArrayEquals(empty, kept(folder.root).single().readBytes())
    }

    @Test
    fun `A log of the current database that cannot be folded moves nothing`() {
        val live = File(folder.root, LIVE)
        val leftover = File(folder.root, LEFTOVER)
        freshDatabase(live)
        execute(live, "PRAGMA journal_mode = WAL")
        fixtureCopy("long-upgraded.db", leftover)
        val old = leftover.readBytes()
        BundledSQLiteDriver().open(live.path).use { writer ->
            writer.execSQL("PRAGMA wal_autocheckpoint = 0")
            // A value that differs, because SQLite logs no page for a write that changes nothing.
            writer.execSQL("UPDATE PrayerCard SET Title = 'Renamed' WHERE IsSystem = 1")
            BundledSQLiteDriver().open(live.path).use { reader ->
                reader.execSQL("BEGIN")
                reader.rows("SELECT * FROM PrayerCard")
                var moves = 0

                assertThrows(BackupArchiveError.PutBackFailed::class.java) {
                    BackupArchive.recoverLeftover(live) { from, to ->
                        moves++
                        from.renameTo(to)
                    }
                }

                assertEquals(0, moves)
                assertTrue(live.exists())
                assertTrue(File(live.path + "-wal").length() > 0)
                assertArrayEquals(old, leftover.readBytes())
                assertEquals(emptyList<String>(), keptNames(folder.root))
            }
        }
    }

    @Test
    fun `Keeping a leftover throws when the rename fails`() {
        val live = File(folder.root, LIVE)
        val leftover = File(folder.root, LEFTOVER)
        fixtureCopy("long-upgraded.db", leftover)
        val old = leftover.readBytes()

        assertThrows(IOException::class.java) { BackupArchive.keepLeftover(live) { _, _ -> false } }

        assertEquals(setOf(LEFTOVER), names(folder.root))
        assertArrayEquals(old, leftover.readBytes())
    }
}
