package com.multithreadedllc.prayercards.prayerkit.backup

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.TICKS
import com.multithreadedllc.prayercards.prayerkit.backupFile
import com.multithreadedllc.prayercards.prayerkit.contractDb
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.holds
import com.multithreadedllc.prayercards.prayerkit.insertPrayer
import com.multithreadedllc.prayercards.prayerkit.rows
import com.multithreadedllc.prayercards.prayerkit.single
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.AbstractOwnableSynchronizer
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val TIMEOUT_MILLIS = 10_000L

private fun SQLiteConnection.everyRow(): Map<String, List<List<String?>>> =
    rows("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name")
        .map { it.single()!! }
        .associateWith { rows("SELECT * FROM $it ORDER BY rowid") }

private fun SQLiteConnection.protectCard(id: Long, mode: Int = 1) =
    execSQL("UPDATE PrayerCard SET ProtectionMode = $mode WHERE Id = $id")

private fun SQLiteConnection.addCollection(id: Long, name: String, mode: CardProtectionMode) {
    val protectsAll = mode != CardProtectionMode.Unprotected
    CardBoxRecord(
        id = id, name = name, isSystem = false, systemKey = null, sortOrder = 0, protectAllCards = protectsAll,
        cardProtectionMode = mode, createdAtTicks = TICKS, updatedAtTicks = TICKS,
    ).insert(this)
}

class BackupExporterTests {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = LocalDateTime.of(2026, 10, 28, 23, 59)
    private val opened = mutableListOf<AutoCloseable>()

    private val live by lazy { contractDb("long-upgraded.db").copyTo(File(folder.root, "live.db")) }
    private val temporary by lazy { folder.newFolder("tmp") }
    private val exports by lazy { File(folder.root, "exports") }
    private val passphrase = backupFile("passphrase.txt").readText().trim()

    @After
    fun closeDatabases() = opened.asReversed().forEach { it.close() }

    private fun open(file: File): PrayerDatabase = PrayerDatabase(file.path).also(opened::add)

    private fun fixture(protectCard: Boolean = false): PrayerDatabase {
        val database = open(live)
        if (protectCard) database.write { it.protectCard(2) }
        return database
    }

    private fun export(
        database: PrayerDatabase,
        passphrase: String?,
        acknowledgingPlaintext: Boolean = false,
    ): File = BackupExporter.export(database, passphrase, exports, temporary, acknowledgingPlaintext, now)

    private fun entryFile(bytes: ByteArray): File = File.createTempFile("entry", ".db", folder.root).apply {
        writeBytes(bytes)
    }

    private fun <T> readEntry(bytes: ByteArray, block: (SQLiteConnection) -> T): T =
        PrayerDatabase(entryFile(bytes).path).use { it.read(block) }

    private fun payload(entries: Map<String, ByteArray>): ConfidentialExportPayload =
        ConfidentialExportPayload.fromJSON(
            ConfidentialBackupCrypto.decrypt(entries.getValue("confidential.enc"), passphrase),
        )

    private fun assertNoScrubFiles() = assertEquals(emptyList<String>(), temporary.list()!!.toList())

    private fun oldBackup(): File {
        exports.mkdirs()
        return File(exports, "old.pcrd").apply { writeText("older") }
    }

    private fun assertOnlyOldBackup(old: File) {
        assertEquals(listOf("old.pcrd"), exports.list()!!.toList())
        assertEquals("older", old.readText())
    }

    private fun writeAheadLog(database: PrayerDatabase) = database.read {
        it.execSQL("PRAGMA journal_mode = WAL")
        it.execSQL("PRAGMA wal_autocheckpoint = 0")
    }

    private fun wal(): File = File(live.path + "-wal")

    @Test
    fun noProtectedCardsReportsNone() {
        assertFalse(BackupExporter.hasConfidentialCards(fixture()))
    }

    @Test
    fun protectedCardIsReported() {
        assertTrue(BackupExporter.hasConfidentialCards(fixture(protectCard = true)))
    }

    @Test
    fun hiddenCardsAndProtectAllCollectionsAreReported() {
        val database = fixture()
        database.write { it.protectCard(3, mode = 2) }
        assertTrue(BackupExporter.hasConfidentialCards(database))

        database.write {
            it.protectCard(3, mode = 0)
            it.execSQL(
                "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, " +
                    "CreatedAt, UpdatedAt) VALUES ('Private', 0, 0, 1, 1, $TICKS, $TICKS)",
            )
        }
        assertFalse(BackupExporter.hasConfidentialCards(database))
        database.write { it.execSQL("UPDATE PrayerCard SET BoxId = last_insert_rowid() WHERE Id = 3") }
        assertTrue(BackupExporter.hasConfidentialCards(database))
    }

    @Test
    fun aDatabaseThatCannotBeReadThrows() {
        val database = fixture()
        database.write { it.execSQL("DROP TABLE CardBox") }

        assertThrows(RuntimeException::class.java) { BackupExporter.hasConfidentialCards(database) }
    }

    @Test
    fun unencryptedExportHoldsOnlyDatabase() {
        val database = fixture(protectCard = true)
        database.read { it.execSQL("PRAGMA user_version = 7") }
        val rows = database.read { it.everyRow() }
        val bytes = live.readBytes()

        val file = export(database, null, acknowledgingPlaintext = true)

        val entries = BackupArchive.entries(file)
        assertEquals(setOf("prayer_app.db"), entries.keys)
        assertEquals(BackupArchive.fileName(now), file.name)
        val copy = entries.getValue("prayer_app.db")
        assertTrue(copy.holds("Fixture details 1."))
        assertEquals(rows, readEntry(copy) { it.everyRow() })
        assertEquals("7", readEntry(copy) { it.single("PRAGMA user_version") })
        assertEquals("delete", readEntry(copy) { it.single("PRAGMA journal_mode") })
        assertArrayEquals(bytes, live.readBytes())
        assertNoScrubFiles()
    }

    @Test
    fun aByteSearchOfTheUnencryptedCopyFindsNoDeletedText() {
        val needles = listOf("GONETITLE-", "gonedetail-", "GONEHIDDEN-", "gonesecret-")
        for (mode in listOf("delete", "wal")) {
            val source = contractDb("long-upgraded.db").copyTo(File(folder.root, "$mode.db"))
            val database = open(source)
            database.read {
                it.execSQL("PRAGMA journal_mode = $mode")
                // This driver zeroes what it deletes, and not every SQLite that writes a file does.
                it.execSQL("PRAGMA secure_delete = OFF")
            }
            database.write { db ->
                db.protectCard(2)
                repeat(100) {
                    db.insertPrayer(3, "GONETITLE-$it", "gonedetail-$it ".repeat(20))
                    db.insertPrayer(2, "GONEHIDDEN-$it", "gonesecret-$it ".repeat(20))
                }
            }
            database.write { it.execSQL("DELETE FROM PrayerRequest WHERE Title LIKE 'GONE%'") }

            val copy = BackupArchive.entries(export(database, null, acknowledgingPlaintext = true))
                .getValue("prayer_app.db")

            val live = source.readBytes()
            for (needle in needles) {
                assertTrue("live $mode $needle", live.holds(needle))
                assertFalse("copy $mode $needle", copy.holds(needle))
            }
            assertEquals(mode, readEntry(copy) { it.single("PRAGMA journal_mode") })
            assertNoScrubFiles()
        }
    }

    @Test
    fun unencryptedExportWithNoProtectedCardNeedsNoAcknowledgment() {
        val file = export(fixture(), null)

        assertEquals("practicing_prayer_2026-10-28.pcrd", file.name)
        assertEquals(setOf("prayer_app.db"), BackupArchive.entries(file).keys)
    }

    @Test
    fun shortPassphraseIsRejected() {
        // A closed database fails every read, so this error shows that nothing was read.
        val database = PrayerDatabase(live.path)
        database.close()

        for (short in listOf("", "short", "elevenchars")) {
            assertThrows(short, BackupExporterError.PassphraseTooShort::class.java) { export(database, short) }
        }
        assertFalse(exports.exists())
        assertNoScrubFiles()
    }

    @Test
    fun unacknowledgedPlaintextRefusesWhenCardsAreProtected() {
        val database = fixture(protectCard = true)
        val old = oldBackup()

        assertThrows(BackupExporterError.ConfidentialCardsPresent::class.java) { export(database, null) }

        assertOnlyOldBackup(old)
    }

    @Test
    fun aCardProtectedAfterTheCallersCheckIsStillRefused() {
        val database = fixture()
        assertFalse(BackupExporter.hasConfidentialCards(database))
        database.write { it.protectCard(2) }

        assertThrows(BackupExporterError.ConfidentialCardsPresent::class.java) { export(database, null) }

        assertFalse(exports.exists())
    }

    @Test
    fun passphraseExportScrubsAndEncrypts() {
        val database = fixture(protectCard = true)
        database.write {
            it.protectCard(4, mode = 2)
            it.execSQL(
                "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, " +
                    "CreatedAt, UpdatedAt) VALUES ('Private', 0, 0, 1, 1, $TICKS, $TICKS)",
            )
            it.execSQL("UPDATE PrayerCard SET BoxId = last_insert_rowid() WHERE Id = 3")
            // Ids 101 to 103: a link of a protected prayer, then two that no prayer owns.
            it.execSQL(
                "INSERT INTO PrayerCardTag (Id, PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) VALUES " +
                    "(101, 2, 1, $TICKS, 5), (102, 2, 1, $TICKS, 0), (103, 2, 1, $TICKS, NULL)",
            )
        }
        val before = database.read { it.everyRow() }

        val entries = BackupArchive.entries(export(database, passphrase))

        assertEquals(setOf("prayer_app.db", "confidential.enc"), entries.keys)
        val kept = readEntry(entries.getValue("prayer_app.db")) { it.everyRow() }
        val payload = payload(entries)
        assertEquals(listOf(2L, 3L, 4L), payload.cards.map { it.id }.sorted())
        assertEquals(listOf(5L, 6L, 7L), payload.prayers.map { it.id }.sorted())
        assertEquals(listOf(1L, 2L, 3L), payload.interactions.map { it.id }.sorted())
        assertTrue(101L in payload.tagJunctions.map { it.id })

        val removed = mapOf(
            "PrayerCard" to payload.cards.map { it.id },
            "PrayerRequest" to payload.prayers.map { it.id },
            "PrayerInteraction" to payload.interactions.map { it.id },
            "PrayerCardTag" to payload.tagJunctions.map { it.id },
        ).mapValues { (_, ids) -> ids.map(Long::toString).toSet() }
        val expected = before.mapValues { (table, rows) ->
            rows.filterNot { it.first() in removed[table].orEmpty() }
        }
        assertEquals(expected, kept)
        val links = kept.getValue("PrayerCardTag").map { it.first() }
        assertTrue(links.containsAll(listOf("102", "103")))
        // `Private` is Locked, so it keeps its name and the payload names no collection.
        val json = ConfidentialBackupCrypto.decrypt(entries.getValue("confidential.enc"), passphrase)
        assertFalse(json.contains("\"Collections\""))
    }

    @Test
    fun passphraseExportKeepsHiddenCollectionNamesOutOfTheDatabase() {
        val database = fixture()
        database.write {
            it.addCollection(3, "SECRETHOLDER", CardProtectionMode.Hidden)
            it.addCollection(4, "SECRETEMPTY", CardProtectionMode.Hidden)
            it.addCollection(5, "Locked collection", CardProtectionMode.LockedVisible)
            it.execSQL("UPDATE PrayerCard SET BoxId = 3 WHERE Id = 3")
        }
        val boxes = database.read { it.rows("SELECT * FROM CardBox ORDER BY Id") }
        val rows = database.read { it.everyRow() }
        val bytes = live.readBytes()
        for (name in listOf("SECRETHOLDER", "SECRETEMPTY")) assertTrue(name, bytes.holds(name))

        val entries = BackupArchive.entries(export(database, passphrase))

        val copy = entries.getValue("prayer_app.db")
        for (name in listOf("SECRETHOLDER", "SECRETEMPTY")) assertFalse(name, copy.holds(name))
        val standIns = mapOf("3" to "Protected", "4" to "Protected 2")
        assertEquals(
            boxes.map { row -> row.toMutableList().also { it[1] = standIns[row[0]] ?: row[1] } },
            readEntry(copy) { it.rows("SELECT * FROM CardBox ORDER BY Id") },
        )
        assertEquals(
            listOf(HiddenCollection(3, "SECRETHOLDER"), HiddenCollection(4, "SECRETEMPTY")),
            payload(entries).collections,
        )
        assertEquals(rows, database.read { it.everyRow() })
        assertArrayEquals(bytes, live.readBytes())

        val plain = BackupArchive.entries(export(database, null, acknowledgingPlaintext = true))
        assertEquals(rows, readEntry(plain.getValue("prayer_app.db")) { it.everyRow() })
    }

    @Test
    fun aStandInSkipsEveryNameThatACollectionHas() {
        val database = fixture()
        database.write {
            it.addCollection(3, "Secret", CardProtectionMode.Hidden)
            it.addCollection(4, "Protected 3", CardProtectionMode.Hidden)
            it.addCollection(5, "Protected", CardProtectionMode.Unprotected)
        }

        val copy = BackupArchive.entries(export(database, passphrase)).getValue("prayer_app.db")

        assertEquals(
            listOf("Protected 2", "Protected 4", "Protected"),
            readEntry(copy) { db -> db.rows("SELECT Name FROM CardBox WHERE Id > 2 ORDER BY Id").map { it.single() } },
        )
    }

    @Test
    fun aHiddenCollectionWithNoCardAsksForNoPassphrase() {
        val database = fixture()
        database.write { it.addCollection(3, "Secret", CardProtectionMode.Hidden) }

        assertFalse(BackupExporter.hasConfidentialCards(database))
    }

    @Test
    fun aByteSearchOfTheCopyFindsNoProtectedText() {
        val database = fixture(protectCard = true)
        // Enough bulk that the deletes free whole pages.
        database.write { db ->
            repeat(300) { db.insertPrayer(2, "LEAKTITLE-$it", "leakdetail-$it ".repeat(20)) }
        }
        val needles = listOf(
            "Fixture Card 1", "Fixture Prayer 1", "Fixture Prayer 2", "Fixture details 1.", "Fixture details 2.",
            "LEAKTITLE-", "leakdetail-",
        )
        val source = live.readBytes()
        for (needle in needles) assertTrue(needle, source.holds(needle))

        val copy = BackupArchive.entries(export(database, passphrase)).getValue("prayer_app.db")

        for (needle in needles) assertFalse(needle, copy.holds(needle))
        assertTrue(copy.holds("Fixture details 3."))
    }

    @Test
    fun passphraseExportWithNoProtectedCardHoldsEveryRow() {
        val database = fixture()

        val entries = BackupArchive.entries(export(database, passphrase))

        assertEquals(setOf("prayer_app.db", "confidential.enc"), entries.keys)
        assertEquals(
            database.read { it.everyRow() },
            readEntry(entries.getValue("prayer_app.db")) { it.everyRow() },
        )
        val payload = payload(entries)
        assertEquals(emptyList<Any>(), payload.cards)
        assertEquals(emptyList<Any>(), payload.prayers)
        assertEquals(emptyList<Any>(), payload.interactions)
        assertEquals(emptyList<Any>(), payload.tagJunctions)
    }

    @Test
    fun passphraseExportLeavesLiveDatabase() {
        val database = fixture(protectCard = true)
        database.read { it.execSQL("PRAGMA user_version = 7") }
        val rows = database.read { it.everyRow() }
        val bytes = live.readBytes()

        export(database, passphrase)

        assertEquals(rows, database.read { it.everyRow() })
        assertEquals("7", database.read { it.single("PRAGMA user_version") })
        assertEquals("delete", database.read { it.single("PRAGMA journal_mode") })
        assertArrayEquals(bytes, live.readBytes())
        assertNoScrubFiles()
    }

    @Test
    fun emptyDatabaseExports() {
        val database = fixture()
        database.write {
            it.execSQL("DELETE FROM PrayerCard")
            it.execSQL("DELETE FROM PrayerRequest")
        }

        BackupArchive.prepare(export(database, null), live, availableBytes = Long.MAX_VALUE)
        val entries = BackupArchive.entries(export(database, passphrase))

        assertEquals(setOf("prayer_app.db", "confidential.enc"), entries.keys)
        assertEquals("0", readEntry(entries.getValue("prayer_app.db")) { it.single("SELECT COUNT(*) FROM PrayerCard") })
    }

    @Test
    fun aDatabaseInWalModeExportsTheRowsStillInItsWal() {
        val database = fixture()
        writeAheadLog(database)
        database.write { it.insertPrayer(3, "WALPRAYER-1", "kept in the log") }
        assertTrue(wal().length() > 0)
        assertFalse(live.readBytes().holds("WALPRAYER-1"))

        val plain = BackupArchive.entries(export(database, null)).getValue("prayer_app.db")

        assertEquals(database.read { it.everyRow() }, readEntry(plain) { it.everyRow() })
        assertTrue(plain.holds("WALPRAYER-1"))
    }

    @Test
    fun theScrubbedCopyOfAWalDatabaseIsCompleteInItsMainFile() {
        val database = fixture()
        writeAheadLog(database)
        database.read { it.execSQL("PRAGMA user_version = 7") }
        database.write { db ->
            db.protectCard(2)
            repeat(100) { db.insertPrayer(2, "LEAKTITLE-$it", "leakdetail-$it ".repeat(20)) }
            db.insertPrayer(3, "WALPRAYER-1", "kept in the log")
        }
        assertTrue(wal().length() > 0)
        assertFalse(live.readBytes().holds("WALPRAYER-1"))
        val rows = database.read { it.everyRow() }

        val entries = BackupArchive.entries(export(database, passphrase))

        val copy = entries.getValue("prayer_app.db")
        for (needle in listOf("Fixture Card 1", "Fixture details 1.", "LEAKTITLE-", "leakdetail-")) {
            assertFalse(needle, copy.holds(needle))
        }
        val removed = payload(entries).prayers.map { it.id.toString() }.toSet()
        assertEquals(102, removed.size)
        assertEquals(
            rows.getValue("PrayerRequest").filterNot { it.first() in removed },
            readEntry(copy) { it.rows("SELECT * FROM PrayerRequest ORDER BY rowid") },
        )
        assertEquals(rows, database.read { it.everyRow() })
        assertEquals("wal", database.read { it.single("PRAGMA journal_mode") })
        assertEquals("7", database.read { it.single("PRAGMA user_version") })
        assertNoScrubFiles()
    }

    @Test
    fun aBusyCheckpointThrowsAndWritesNothing() {
        val database = fixture(protectCard = true)
        writeAheadLog(database)
        database.write { it.insertPrayer(3, "WALPRAYER-1", "kept in the log") }
        val rows = database.read { it.everyRow() }
        val old = oldBackup()

        val reader = BundledSQLiteDriver().open(live.path)
        try {
            reader.execSQL("BEGIN")
            reader.rows("SELECT COUNT(*) FROM PrayerRequest")

            assertThrows(BackupExporterError.CheckpointBusy::class.java) { export(database, passphrase) }
            assertThrows(BackupExporterError.CheckpointBusy::class.java) {
                export(database, null, acknowledgingPlaintext = true)
            }

            assertOnlyOldBackup(old)
            assertNoScrubFiles()
            assertEquals(rows, database.read { it.everyRow() })
            reader.execSQL("END")
        } finally {
            reader.close()
        }
        assertTrue(export(database, passphrase).isFile)
    }

    @Test
    fun aWriteWaitsForARunningExport() {
        val database = fixture()
        val inside = CountDownLatch(1)
        val finish = CountDownLatch(1)
        // The export calls `mkdirs` on its folder before it reads its copy into the archive.
        val paused = object : File(exports.path) {
            override fun mkdirs(): Boolean {
                inside.countDown()
                finish.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                return super.mkdirs()
            }
        }
        var archive: File? = null
        val exporting = thread { archive = BackupExporter.export(database, null, paused, temporary, now = now) }
        assertTrue(inside.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
        var written = false
        val writing = thread {
            database.write {
                it.insertPrayer(3, "LATEPRAYER-1", "written after the export")
                written = true
            }
        }
        val deadline = System.currentTimeMillis() + TIMEOUT_MILLIS
        while (writing.state != Thread.State.TERMINATED &&
            LockSupport.getBlocker(writing) !is AbstractOwnableSynchronizer
        ) {
            assertTrue("The thread never reached the lock", System.currentTimeMillis() < deadline)
            Thread.sleep(1)
        }
        assertFalse(written)

        finish.countDown()
        listOf(exporting, writing).forEach { it.join(TIMEOUT_MILLIS) }

        assertTrue(written)
        assertFalse(BackupArchive.entries(archive!!).getValue("prayer_app.db").holds("LATEPRAYER-1"))
        assertTrue(live.readBytes().holds("LATEPRAYER-1"))
    }

    @Test
    fun aFailedExportKeepsEveryRowAndLeavesNoScrubFile() {
        val database = fixture(protectCard = true)
        writeAheadLog(database)
        val old = oldBackup()

        // The copy carries the trigger, so the scrub of the copy fails.
        database.write {
            it.execSQL(
                "CREATE TRIGGER refuse BEFORE DELETE ON PrayerCard BEGIN SELECT RAISE(ABORT, 'refused'); END",
            )
        }
        val rows = database.read { it.everyRow() }
        assertThrows(RuntimeException::class.java) { export(database, passphrase) }
        assertOnlyOldBackup(old)
        assertNoScrubFiles()
        assertEquals(rows, database.read { it.everyRow() })

        database.write { it.execSQL("DROP TRIGGER refuse") }
        val taken = folder.newFile("taken")
        assertThrows(IOException::class.java) {
            BackupExporter.export(database, passphrase, taken, temporary, now = now)
        }
        assertThrows(IOException::class.java) {
            BackupExporter.export(database, passphrase, exports, taken, now = now)
        }
        assertThrows(IOException::class.java) {
            BackupExporter.export(database, null, exports, taken, acknowledgingPlaintext = true, now = now)
        }
        assertOnlyOldBackup(old)
        assertNoScrubFiles()
        assertEquals(rows, database.read { it.everyRow() })
    }

    @Test
    fun aRowThatCannotBeDecodedFailsTheEncryptedExport() {
        val database = fixture(protectCard = true)
        database.write { it.execSQL("UPDATE PrayerRequest SET Title = NULL WHERE Id = 5") }
        val rows = database.read { it.everyRow() }

        assertThrows(Exception::class.java) { export(database, passphrase) }

        assertNull(exports.list())
        assertNoScrubFiles()
        assertEquals(rows, database.read { it.everyRow() })
    }

    @Test
    fun writeKotlinArchiveFixture() {
        assumeTrue(System.getenv("PP_WRITE_BACKUP_FIXTURES") == "1")
        val archive = export(fixture(protectCard = true), passphrase)
        archive.copyTo(backupFile("kotlin-made.pcrd"), overwrite = true)
    }
}
