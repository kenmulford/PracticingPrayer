package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrayerDatabaseTests {
    @get:Rule
    val folder = TemporaryFolder()

    private fun file(name: String = "fixture.db") = File(folder.root, name)

    private fun <T> connect(file: File, block: (SQLiteConnection) -> T): T {
        val connection = BundledSQLiteDriver().open(file.path)
        return try {
            block(connection)
        } finally {
            connection.close()
        }
    }

    private fun SQLiteConnection.text(sql: String): String =
        prepare(sql).use {
            it.step()
            it.getText(0)
        }

    private fun makeFixture(file: File) = connect(file) {
        it.execSQL(
            """CREATE TABLE "PrayerRequest" ("Id" integer primary key autoincrement not null , "Title" varchar(100) , "AnsweredAt" bigint , "CreatedAt" bigint )""",
        )
        it.execSQL("""INSERT INTO "PrayerRequest" ("Title", "CreatedAt") VALUES ('Hello', 638460882450000000)""")
        it.execSQL("PRAGMA user_version = 7")
    }

    private fun assertNoSidecars(file: File) {
        for (suffix in listOf("-wal", "-shm", "-journal")) {
            assertFalse(suffix, File(file.path + suffix).exists())
        }
    }

    @Test
    fun opensExistingFileAndReadsRow() {
        val file = file()
        makeFixture(file)

        val title = PrayerDatabase(file.path).use { database ->
            database.read { it.text("SELECT Title FROM PrayerRequest") }
        }

        assertEquals("Hello", title)
    }

    @Test
    fun openCloseKeepsUserVersionAndDeleteJournal() {
        val file = file()
        makeFixture(file)

        val mode = PrayerDatabase(file.path).use { database ->
            database.read { it.text("PRAGMA journal_mode") }
        }

        assertEquals("delete", mode)
        assertEquals("7", connect(file) { it.text("PRAGMA user_version") })
    }

    @Test
    fun openCloseLeavesFileUnchangedWithNoSidecars() {
        val file = file()
        makeFixture(file)
        val before = file.readBytes()

        PrayerDatabase(file.path).use { database ->
            database.read { it.text("SELECT COUNT(*) FROM PrayerRequest") }
        }

        assertArrayEquals(before, file.readBytes())
        assertNoSidecars(file)
    }

    @Test
    fun missingFileThrowsFileNotFoundAndCreatesNothing() {
        val file = file()

        assertThrows(PrayerDatabaseError.FileNotFound::class.java) { PrayerDatabase(file.path) }

        assertFalse(file.exists())
        assertNoSidecars(file)
    }

    @Test
    fun nonSqliteFileThrowsNotADatabase() {
        val file = file()
        val bytes = ByteArray(4096) { 0x41 }
        file.writeBytes(bytes)

        assertThrows(PrayerDatabaseError.NotADatabase::class.java) { PrayerDatabase(file.path) }

        assertArrayEquals(bytes, file.readBytes())
        assertNoSidecars(file)
    }

    /** Each column of each table as `table.name:TYPE`. */
    private fun shape(connection: SQLiteConnection): List<String> {
        val tables = connection.prepare(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name",
        ).use { buildList { while (it.step()) add(it.getText(0)) } }
        return tables.flatMap { table ->
            connection.prepare("""PRAGMA table_info("$table")""").use {
                buildList { while (it.step()) add("$table.${it.getText(1)}:${it.getText(2).uppercase()}") }
            }
        }
    }

    @Test
    fun openOrCreateBuildsTheFreshInstallSchemaOfTheFixture() {
        val file = File(folder.root, "not/yet/there.db")

        PrayerDatabase.openOrCreate(file.path).use { database ->
            SchemaUpkeep.run(database, log = {})

            assertTrue(file.isFile)
            withContractCopy("fresh-install.db") { fixture ->
                assertEquals(connect(fixture, ::shape), database.read(::shape))
            }
            val keys = database.read { connection ->
                connection.prepare("SELECT SystemKey FROM CardBox ORDER BY Id").use {
                    buildList { while (it.step()) add(it.getText(0)) }
                }
            }
            assertEquals(listOf("system", "archived"), keys)
            assertEquals(2L, SchemaUpkeep.archivedBoxId(database))
        }
    }

    @Test
    fun openOrCreateKeepsAnExistingFileUntouched() {
        val file = file()
        makeFixture(file)
        val before = file.readBytes()

        PrayerDatabase.openOrCreate(file.path).close()

        assertArrayEquals(before, file.readBytes())
        assertNoSidecars(file)
    }

    @Test
    fun openOrCreateLeavesAFileThatIsNotSqliteUnchanged() {
        val file = file()
        val bytes = ByteArray(4096) { 0x41 }
        file.writeBytes(bytes)

        assertThrows(PrayerDatabaseError.NotADatabase::class.java) { PrayerDatabase.openOrCreate(file.path) }

        assertArrayEquals(bytes, file.readBytes())
        assertNoSidecars(file)
    }

    @Test
    fun walDatabaseOpensWithTheRowsStillInItsWal() {
        val source = file("source.db")
        val copy = file("copy.db")
        connect(source) { writer ->
            writer.execSQL("PRAGMA journal_mode = WAL")
            writer.execSQL("PRAGMA wal_autocheckpoint = 0")
            for (table in listOf("PrayerCard", "PrayerRequest", "PrayerTag", "CardBox")) {
                writer.execSQL("CREATE TABLE $table (Id integer primary key)")
            }
            writer.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
            writer.execSQL("INSERT INTO PrayerCard DEFAULT VALUES")
            writer.execSQL("INSERT INTO PrayerRequest DEFAULT VALUES")
            writer.execSQL("INSERT INTO PrayerRequest DEFAULT VALUES")
            assertTrue(File(source.path + "-wal").length() > 0)
            // Copied while the writer is open, because closing it moves the rows into the main file.
            source.copyTo(copy)
            File(source.path + "-wal").copyTo(File(copy.path + "-wal"))
        }

        val counts = PrayerDatabase(copy.path).use { it.rowCounts() }

        assertEquals(RowCounts(cards = 1, prayers = 2, tags = 0, collections = 0), counts)
        assertEquals("wal", connect(copy) { it.text("PRAGMA journal_mode") })
        assertEquals("2", connect(copy) { it.text("SELECT COUNT(*) FROM PrayerRequest") })
    }
}
