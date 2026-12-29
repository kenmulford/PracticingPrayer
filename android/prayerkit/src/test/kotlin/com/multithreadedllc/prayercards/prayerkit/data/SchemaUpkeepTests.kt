package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.contractDb
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import java.io.File
import java.time.LocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

internal val legacySchema = listOf(
    """CREATE TABLE "PrayerCard" ("Id" integer primary key autoincrement not null, "Title" varchar(100), "CanNotify" integer, "PrayerFrequency" integer, "IsAnswered" integer, "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "PrayerRequest" ("Id" integer primary key autoincrement not null, "PrayerCardId" integer, "Title" varchar(100), "Details" varchar(1000), "CanNotify" integer, "PrayerFrequency" integer, "IsAnswered" integer, "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "PrayerTag" ("Id" integer primary key autoincrement not null, "Name" varchar(100), "Color" varchar(9), "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "PrayerCardTag" ("Id" integer primary key autoincrement not null, "PrayerCardId" integer, "PrayerTagId" integer, "CreatedAt" bigint)""",
    """CREATE TABLE "PrayerInteraction" ("Id" integer primary key autoincrement not null, "PrayerId" integer, "InteractionType" varchar(50), "InteractionAt" bigint, "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "UserColor" ("Id" integer primary key autoincrement not null, "HexValue" varchar, "CreatedAt" bigint)""",
    """CREATE TABLE "CardBox" ("Id" integer primary key autoincrement not null, "Name" varchar(50), "IsSystem" integer, "SystemKey" varchar(20), "SortOrder" integer, "CreatedAt" bigint, "UpdatedAt" bigint)""",
)

private val tables =
    listOf("PrayerCard", "PrayerRequest", "PrayerTag", "PrayerCardTag", "PrayerInteraction", "UserColor", "CardBox")

private val fixtures = listOf("fresh-install", "long-upgraded", "native-written")

private fun ticks(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
    LocalDateTime.of(year, month, day, hour, minute).ticks

private fun SQLiteConnection.rows(sql: String): List<Map<String, Any?>> =
    prepare(sql).use { row ->
        buildList {
            while (row.step()) {
                add((0 until row.getColumnCount()).associate { row.getColumnName(it) to row.storedValue(it) })
            }
        }
    }

/** The first column of each row. */
private fun SQLiteConnection.values(sql: String): List<Any?> = rows(sql).map { it.values.first() }

private fun PrayerDatabase.rows(sql: String) = read { it.rows(sql) }

private fun PrayerDatabase.values(sql: String) = read { it.values(sql) }

private fun PrayerDatabase.execute(vararg statements: String) = write { db -> statements.forEach(db::execSQL) }

private fun PrayerDatabase.columns(table: String): List<Any?> =
    rows("""PRAGMA table_info("$table")""").map { it["name"] }

private fun SQLiteConnection.tableNames(): List<String> =
    values("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name")
        .map { it as String }

private fun SQLiteConnection.contents(): Map<String, List<Map<String, Any?>>> =
    tableNames().associateWith { rows("""SELECT * FROM "$it" ORDER BY Id""") }

private fun PrayerDatabase.snapshot() = read { db ->
    db.rows("SELECT type, name, tbl_name, sql FROM sqlite_master ORDER BY name") to db.contents()
}

private fun stored(value: JsonPrimitive): Any? = when {
    value is JsonNull -> null
    value.isString -> value.content
    // Never through a Double, which cannot hold today's ticks exactly.
    else -> value.content.toLong()
}

private fun expectedContents(fixture: String): Map<String, List<Map<String, Any?>>> =
    Json.parseToJsonElement(contractDb("$fixture.expected.json").readText()).jsonObject.mapValues { (_, rows) ->
        rows.jsonArray.map { row -> row.jsonObject.mapValues { (_, value) -> stored(value.jsonPrimitive) } }
    }

class SchemaUpkeepTests {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = LocalDateTime.of(2027, 1, 15, 8, 0)

    private fun emptyFile(): File = folder.newFile()

    private fun legacyFile(vararg extra: String): File {
        val file = emptyFile()
        BundledSQLiteDriver().open(file.path).use { connection ->
            (legacySchema + extra).forEach(connection::execSQL)
        }
        return file
    }

    /** Runs the upkeep and fails the test on a step that it would only log. */
    private fun upgrade(database: PrayerDatabase) =
        SchemaUpkeep.run(database, now, log = {}, failed = { throw AssertionError("A step failed", it) })

    private fun <T> upgraded(file: File, body: (PrayerDatabase) -> T): T = PrayerDatabase(file.path).use {
        upgrade(it)
        body(it)
    }

    @Test
    fun emptyFileCreatesTablesAndSeedsTwoBoxes() = upgraded(emptyFile()) { database ->
        assertEquals(tables.toSet(), database.read { it.tableNames() }.toSet())
        val indexes = database.rows("SELECT name, sql FROM sqlite_master WHERE type = 'index' AND sql IS NOT NULL")
        assertEquals(
            setOf(
                "PrayerRequest_PrayerCardId", "PrayerTag_Name", "PrayerCardTag_PrayerCardId",
                "PrayerCardTag_PrayerTagId", "PrayerCardTag_PrayerRequestId", "PrayerInteraction_PrayerId",
                "CardBox_Name",
            ),
            indexes.map { it["name"] }.toSet(),
        )
        assertEquals(
            setOf("PrayerTag_Name", "CardBox_Name"),
            indexes.filter { (it["sql"] as String).startsWith("CREATE UNIQUE") }.map { it["name"] }.toSet(),
        )
        assertEquals(
            listOf(
                mapOf("Name" to "System", "SystemKey" to "system", "SortOrder" to 900L),
                mapOf("Name" to "Archived", "SystemKey" to "archived", "SortOrder" to 999L),
            ),
            database.rows("SELECT Name, SystemKey, SortOrder FROM CardBox ORDER BY SortOrder"),
        )
        for (table in tables - "CardBox") {
            assertEquals(table, listOf(0L), database.values("""SELECT COUNT(*) FROM "$table""""))
        }
    }

    @Test
    fun legacyDatabaseGainsEveryColumnWithDefaults() = upgraded(legacyFile()) { database ->
        val expected = listOf(
            Triple("PrayerCard", "IsFavorite", "0"), Triple("PrayerCard", "ProtectionMode", "0"),
            Triple("PrayerRequest", "AnsweredAt", null), Triple("PrayerCardTag", "PrayerRequestId", "0"),
            Triple("PrayerCard", "IsSystem", "0"), Triple("PrayerCard", "IsImported", "0"),
            Triple("PrayerRequest", "IsImported", "0"), Triple("PrayerCard", "BoxId", "0"),
            Triple("PrayerCard", "SystemKey", null), Triple("PrayerCard", "PreArchiveBoxId", null),
            Triple("CardBox", "ProtectAllCards", "0"), Triple("CardBox", "CardProtectionMode", "0"),
            Triple("UserColor", "IsDefault", "0"), Triple("PrayerTag", "IsSystem", "0"),
            Triple("PrayerRequest", "NotifyHour", "9"), Triple("PrayerRequest", "NotifyMinute", "0"),
            Triple("PrayerRequest", "NotifyDayOfWeek", "-1"), Triple("PrayerRequest", "NotifyDayOfMonth", "-1"),
            Triple("PrayerRequest", "NotifyDate", null),
        )
        assertEquals(19, expected.size)
        for ((table, column, defaultValue) in expected) {
            val info = database.rows("""PRAGMA table_info("$table")""").firstOrNull { it["name"] == column }
            assertTrue("$table.$column missing", info != null)
            assertEquals("$table.$column default", defaultValue, info?.get("dflt_value"))
        }
    }

    @Test
    fun legacyRowsKeptAndOnlyListedDataChanges() {
        val file = legacyFile(
            "INSERT INTO PrayerCard (Id, Title) VALUES (1, 'Quick Add'), (2, 'Plain')",
            "INSERT INTO PrayerRequest (Id, PrayerCardId, Title, PrayerFrequency, CreatedAt) VALUES (1, 2, 'p', 1, 638000000000000000)",
            "INSERT INTO PrayerTag (Id, Name) VALUES (1, 'a')",
            "INSERT INTO PrayerInteraction (Id, PrayerId) VALUES (1, 1)",
            "INSERT INTO UserColor (Id, HexValue) VALUES (1, '#123456')",
            "INSERT INTO CardBox (Id, Name, IsSystem, SystemKey, SortOrder) VALUES (1, 'Mine', 0, NULL, 1)",
        )

        upgraded(file) { database ->
            for (table in listOf("PrayerCard", "PrayerRequest", "PrayerTag", "PrayerInteraction", "UserColor")) {
                assertEquals(table, listOf(1L), database.values("""SELECT Id FROM "$table" WHERE Id = 1"""))
            }
            assertEquals(listOf(2L), database.values("SELECT COUNT(*) FROM PrayerCard"))
            assertEquals(listOf(1L), database.values("SELECT Id FROM CardBox WHERE Name = 'Mine'"))
            val systemBox = database.values("SELECT Id FROM CardBox WHERE SystemKey = 'system'").single()
            assertEquals(
                mapOf("IsSystem" to 1L, "SystemKey" to "quick_add", "BoxId" to systemBox),
                database.rows("SELECT IsSystem, SystemKey, BoxId FROM PrayerCard WHERE Id = 1").single(),
            )
            assertEquals(listOf(0L), database.values("SELECT BoxId FROM PrayerCard WHERE Id = 2"))
        }
    }

    @Test
    fun aPersonsQuickAddCardStaysTheirsOnceACardHoldsTheKey() = upgraded(emptyFile()) { database ->
        database.execute(
            """
            INSERT INTO PrayerCard (Id, Title, IsSystem, IsImported, BoxId, SystemKey) VALUES
            (1, 'Quick Add', 1, 0, 0, 'quick_add'), (2, 'Quick Add', 0, 0, 0, NULL),
            (3, 'Shared with me', 0, 0, 0, NULL), (4, 'Imported', 0, 1, 0, NULL)
            """,
        )

        upgrade(database)

        val systemBox = database.values("SELECT Id FROM CardBox WHERE SystemKey = 'system'").single()
        assertEquals(
            listOf(
                mapOf("IsSystem" to 1L, "SystemKey" to "quick_add", "BoxId" to systemBox),
                mapOf("IsSystem" to 0L, "SystemKey" to null, "BoxId" to 0L),
                mapOf("IsSystem" to 1L, "SystemKey" to "shared_with_me", "BoxId" to systemBox),
                mapOf("IsSystem" to 0L, "SystemKey" to null, "BoxId" to systemBox),
            ),
            database.rows("SELECT IsSystem, SystemKey, BoxId FROM PrayerCard ORDER BY Id"),
        )
    }

    @Test
    fun dropsPrayerRequestTagWhenPresent() {
        val file = legacyFile("""CREATE TABLE "PrayerRequestTag" ("Id" integer primary key, "PrayerRequestId" integer)""")

        upgraded(file) { database ->
            assertEquals(
                emptyList<Any?>(),
                database.values("SELECT name FROM sqlite_master WHERE name = 'PrayerRequestTag'"),
            )
        }
    }

    @Test
    fun orphanCleanupsDeleteOnlyOrphans() = upgraded(emptyFile()) { database ->
        database.execute(
            "INSERT INTO PrayerRequest (Id, Title) VALUES (1, 'p')",
            "INSERT INTO PrayerInteraction (Id, PrayerId) VALUES (1, 1), (2, 99)",
            "INSERT INTO PrayerCardTag (Id, PrayerTagId, PrayerRequestId) VALUES (1, 1, 1), (2, 1, 99), (3, 1, 0)",
        )

        database.write {
            SchemaUpkeep.cleanOrphanInteractions(it)
            SchemaUpkeep.cleanOrphanCardTags(it)
        }

        assertEquals(listOf(1L), database.values("SELECT Id FROM PrayerInteraction ORDER BY Id"))
        assertEquals(listOf(1L, 3L), database.values("SELECT Id FROM PrayerCardTag ORDER BY Id"))
    }

    @Test
    fun promotesLegacyCardTagsPerPrayer() = upgraded(emptyFile()) { database ->
        database.execute(
            "INSERT INTO PrayerRequest (Id, PrayerCardId, Title) VALUES (1, 5, 'a'), (2, 5, 'b')",
            "INSERT INTO PrayerCardTag (Id, PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) VALUES (1, 5, 7, 1, 1), (2, 5, 7, 0, 42)",
        )

        database.write(SchemaUpkeep::promoteCardTags)

        val rows = database.rows(
            "SELECT PrayerRequestId, PrayerCardId, PrayerTagId, CreatedAt FROM PrayerCardTag ORDER BY PrayerRequestId",
        )
        assertEquals(
            listOf(
                mapOf("PrayerRequestId" to 1L, "PrayerCardId" to 5L, "PrayerTagId" to 7L, "CreatedAt" to 1L),
                mapOf("PrayerRequestId" to 2L, "PrayerCardId" to 5L, "PrayerTagId" to 7L, "CreatedAt" to 42L),
            ),
            rows,
        )
    }

    @Test
    fun promotedCardTagsKeepNullAsNull() = upgraded(emptyFile()) { database ->
        database.execute(
            "INSERT INTO PrayerRequest (Id, PrayerCardId) VALUES (1, 5)",
            "INSERT INTO PrayerCardTag (Id, PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) VALUES (1, 5, NULL, 0, NULL)",
        )

        database.write(SchemaUpkeep::promoteCardTags)

        assertEquals(
            listOf(mapOf("PrayerRequestId" to 1L, "PrayerCardId" to 5L, "PrayerTagId" to null, "CreatedAt" to null)),
            database.rows("SELECT PrayerRequestId, PrayerCardId, PrayerTagId, CreatedAt FROM PrayerCardTag"),
        )
    }

    @Test
    fun backfillsNotifyDateForOneTimeAndYearly() = upgraded(emptyFile()) { database ->
        val night = ticks(2026, 4, 17, 21, 45)
        val morning = ticks(2026, 4, 17, 8, 0)
        database.execute(
            """
            INSERT INTO PrayerRequest (Id, PrayerFrequency, CreatedAt, NotifyHour, NotifyMinute, NotifyDate) VALUES
            (1, 0, $night, 9, 0, NULL), (2, 4, $night, 9, 0, NULL), (3, 1, $night, 9, 0, NULL),
            (4, 0, $night, 9, 0, 123), (5, 0, $morning, 9, 0, NULL), (6, 0, $morning, NULL, NULL, NULL)
            """,
        )

        database.write { SchemaUpkeep.backfillNotifyDates(it, now) }

        val nextDay = ticks(2026, 4, 18, 0, 0)
        val sameDay = ticks(2026, 4, 17, 0, 0)
        assertEquals(
            listOf(nextDay, nextDay, null, 123L, sameDay, sameDay),
            database.values("SELECT NotifyDate FROM PrayerRequest ORDER BY Id"),
        )
    }

    @Test
    fun notifyDateDefaultsOutOfRangeTimesAndAMissingCreatedAt() = upgraded(emptyFile()) { database ->
        val morning = ticks(2026, 4, 17, 8, 0)
        // Each time sits so that the default and the stored value give different days.
        database.execute(
            """
            INSERT INTO PrayerRequest (Id, PrayerFrequency, CreatedAt, NotifyHour, NotifyMinute) VALUES
            (1, 0, $morning, 24, 0), (2, 0, $morning, -30, 0), (3, 0, $morning, 8, 60), (4, 0, $morning, 9, -90),
            (5, 0, $morning, 8, 1), (6, 0, NULL, 9, 0), (7, 0, NULL, 7, 0)
            """,
        )

        database.write { SchemaUpkeep.backfillNotifyDates(it, now) }

        val sameDay = ticks(2026, 4, 17, 0, 0)
        val nextDay = ticks(2026, 4, 18, 0, 0)
        assertEquals(
            listOf(sameDay, sameDay, nextDay, sameDay, sameDay, ticks(2027, 1, 15, 0, 0), ticks(2027, 1, 16, 0, 0)),
            database.values("SELECT NotifyDate FROM PrayerRequest ORDER BY Id"),
        )
    }

    @Test
    fun aFractionalNotifyTimeIsTruncatedTowardZeroAsSwiftReadsIt() = upgraded(emptyFile()) { database ->
        val morning = ticks(2026, 4, 17, 8, 0)
        database.execute(
            """
            INSERT INTO PrayerRequest (Id, PrayerFrequency, CreatedAt, NotifyHour, NotifyMinute) VALUES
            (1, 0, $morning, 7.5, 0), (2, 0, $morning, -0.5, 0), (3, 0, $morning, 24.5, 0),
            (4, 0, $morning, 8, 0.9), (5, 0, $morning, 8, 30.5), (6, 0, $morning, 9, -0.5)
            """,
        )
        assertEquals(
            listOf(6L),
            database.values("SELECT COUNT(*) FROM PrayerRequest WHERE 'real' IN (typeof(NotifyHour), typeof(NotifyMinute))"),
        )

        database.write { SchemaUpkeep.backfillNotifyDates(it, now) }

        val sameDay = ticks(2026, 4, 17, 0, 0)
        val nextDay = ticks(2026, 4, 18, 0, 0)
        assertEquals(
            listOf(nextDay, nextDay, sameDay, nextDay, sameDay, sameDay),
            database.values("SELECT NotifyDate FROM PrayerRequest ORDER BY Id"),
        )
    }

    @Test
    fun aNotifyTimeThatSwiftCannotReadFailsTheBackfill() {
        for (column in listOf("NotifyHour", "NotifyMinute")) {
            for (value in listOf("'nine'", "x'39'", "9e999", "-9e999", "1e19")) {
                upgraded(emptyFile()) { database ->
                    database.execute(
                        "INSERT INTO PrayerRequest (Id, PrayerFrequency, CreatedAt) VALUES (1, 0, 1)",
                        "INSERT INTO PrayerRequest (Id, PrayerFrequency, CreatedAt, $column) VALUES (2, 0, 1, $value)",
                    )
                    val messages = mutableListOf<String>()

                    SchemaUpkeep.run(database, now, log = { messages += it })

                    val case = "$column = $value"
                    assertEquals(case, listOf("backfillNotifyDates: InvalidValue"), messages)
                    assertEquals(
                        case,
                        listOf(null, null),
                        database.values("SELECT NotifyDate FROM PrayerRequest ORDER BY Id"),
                    )
                }
            }
        }
    }

    @Test
    fun marksSeedColorsDefault() {
        val file = legacyFile("INSERT INTO UserColor (Id, HexValue) VALUES (1, '#b84040'), (2, '#123456')")

        upgraded(file) { database ->
            assertEquals(listOf(1L, 0L), database.values("SELECT IsDefault FROM UserColor ORDER BY Id"))
        }
    }

    @Test
    fun marksEachOfTheEightSeedColorsInAnyCase() {
        val colors = listOf(
            "#b84040", "#b35a20", "#7a4020", "#1e7870", "#2E5a9A", "#663c8c", "#8c3860", "#505050",
        )
        val file = legacyFile(
            "INSERT INTO UserColor (HexValue) VALUES ${colors.joinToString { "('$it')" }}",
        )

        upgraded(file) { database ->
            assertEquals(List(8) { 1L }, database.values("SELECT IsDefault FROM UserColor ORDER BY Id"))
        }
    }

    @Test
    fun nullBecomesZeroInTheColumnsThatSqliteNetReadAsZero() = upgraded(emptyFile()) { database ->
        database.execute(
            "INSERT INTO CardBox (Id, Name) VALUES (10, 'n')",
            "INSERT INTO PrayerCard (Id) VALUES (10)",
            "INSERT INTO PrayerRequest (Id) VALUES (10)",
            "INSERT INTO PrayerTag (Id) VALUES (10)",
            "INSERT INTO UserColor (Id) VALUES (10)",
        )

        upgrade(database)

        val columns = mapOf(
            "CardBox" to listOf("IsSystem", "SortOrder", "ProtectAllCards", "CardProtectionMode"),
            "PrayerCard" to listOf(
                "CanNotify", "PrayerFrequency", "IsAnswered", "IsFavorite", "IsSystem", "IsImported", "ProtectionMode",
            ),
            "PrayerRequest" to listOf("CanNotify", "PrayerFrequency", "IsAnswered", "IsImported"),
            "PrayerTag" to listOf("IsSystem"),
            "UserColor" to listOf("IsDefault"),
        )
        for ((table, names) in columns) {
            val row = database.rows("SELECT * FROM $table WHERE Id = 10").single()
            assertEquals(table, names.associateWith { 0L }, names.associateWith { row[it] })
        }
    }

    @Test
    fun failingStepIsLoggedAndRunContinues() {
        val file = legacyFile(
            "INSERT INTO PrayerRequest (Id, PrayerFrequency, CreatedAt) VALUES (1, 0, 'abc')",
            "INSERT INTO UserColor (Id, HexValue) VALUES (1, '#B84040')",
        )
        val messages = mutableListOf<String>()
        val failures = mutableListOf<Exception>()

        PrayerDatabase(file.path).use { database ->
            SchemaUpkeep.run(database, now, log = { messages += it }, failed = { failures += it })

            assertEquals(listOf("backfillNotifyDates: InvalidValue"), messages)
            assertEquals(listOf<Exception>(TicksDateError.InvalidValue("CreatedAt")), failures)
            assertEquals(listOf(1L), database.values("SELECT IsDefault FROM UserColor WHERE Id = 1"))
            assertEquals(listOf(0L), database.values("SELECT IsAnswered FROM PrayerRequest WHERE Id = 1"))
        }
    }

    @Test
    fun tableCreationFailurePropagates() {
        val file = legacyFile("INSERT INTO PrayerTag (Id, Name) VALUES (1, 'a'), (2, 'a')")
        val messages = mutableListOf<String>()

        PrayerDatabase(file.path).use { database ->
            assertThrows(RuntimeException::class.java) {
                SchemaUpkeep.run(database, now, log = { messages += it })
            }

            assertEquals(emptyList<String>(), messages)
            assertEquals(emptyList<Any?>(), database.values("SELECT name FROM sqlite_master WHERE type = 'index'"))
            assertTrue("IsFavorite" !in database.columns("PrayerCard"))
        }
    }

    @Test
    fun collectionSeedFailureThrowsAndRunsNoLaterStep() {
        // "Archived" is seeded second, so it also shows that the "System" row is rolled back.
        for (name in listOf("System", "Archived")) {
            val file = legacyFile("INSERT INTO CardBox (Id, Name) VALUES (1, '$name')")
            val messages = mutableListOf<String>()

            PrayerDatabase(file.path).use { database ->
                assertThrows(RuntimeException::class.java) {
                    SchemaUpkeep.run(database, now, log = { messages += it })
                }

                assertEquals(emptyList<String>(), messages)
                assertEquals(name, listOf(name), database.values("SELECT Name FROM CardBox"))
                assertTrue("IsSystem" in database.columns("PrayerCard"))
                assertTrue("BoxId" !in database.columns("PrayerCard"))
            }
        }
    }

    @Test
    fun secondRunChangesNothing() {
        for (fixture in fixtures) {
            withContractCopy("$fixture.db") { copy ->
                upgraded(copy) { database ->
                    val first = database.snapshot()

                    upgrade(database)

                    assertEquals(fixture, first, database.snapshot())
                }
            }
        }
    }

    @Test
    fun preservesUnknownSchemaAndUserVersion() {
        val file = legacyFile(
            """ALTER TABLE "PrayerCard" ADD COLUMN "Extra" text""",
            "INSERT INTO PrayerCard (Id, Title, Extra) VALUES (1, 'x', 'kept')",
            """CREATE TABLE "Foreign" ("Id" integer primary key, "Value" text)""",
            """INSERT INTO "Foreign" (Id, Value) VALUES (1, 'alien')""",
            "PRAGMA user_version = 7",
        )

        upgraded(file) { database ->
            assertEquals(listOf("kept"), database.values("SELECT Extra FROM PrayerCard WHERE Id = 1"))
            assertEquals(listOf("alien"), database.values("""SELECT Value FROM "Foreign" WHERE Id = 1"""))
            assertEquals(listOf(7L), database.values("PRAGMA user_version"))
            assertEquals(listOf("delete"), database.values("PRAGMA journal_mode"))
        }
    }

    @Test
    fun aWalFileKeepsItsJournalModeAndUserVersion() {
        val file = legacyFile("PRAGMA journal_mode = WAL", "PRAGMA user_version = 7")

        upgraded(file) {}

        PrayerDatabase(file.path).use { database ->
            assertEquals(listOf("wal"), database.values("PRAGMA journal_mode"))
            assertEquals(listOf(7L), database.values("PRAGMA user_version"))
            assertEquals(2L, SchemaUpkeep.archivedBoxId(database))
        }
    }

    @Test
    fun fixturesKeepRowCounts() {
        for (fixture in listOf("fresh-install", "long-upgraded")) {
            withContractCopy("$fixture.db") { copy ->
                PrayerDatabase(copy.path).use { database ->
                    val before = database.rowCounts()

                    upgrade(database)

                    assertEquals(fixture, before, database.rowCounts())
                }
            }
        }
    }

    private fun PrayerDatabase.tagNames() = values("SELECT Name FROM PrayerTag ORDER BY Id")

    private fun PrayerDatabase.colorCount() = values("SELECT COUNT(*) FROM UserColor").single()

    // Only the columns that name a row, because the upkeep fills the NULLs of an upgraded file.
    private fun PrayerDatabase.tagsAndColors() =
        rows("SELECT Id, Name FROM PrayerTag ORDER BY Id") to rows("SELECT Id, HexValue FROM UserColor ORDER BY Id")

    private fun PrayerDatabase.assertNothingSeeded() {
        assertEquals(emptyList<Any?>(), tagNames())
        assertEquals(0L, colorCount())
    }

    @Test
    fun runAtLaunchRunsTheUpkeepThenBeforeSeedsThenTheSeeds() = PrayerDatabase(emptyFile().path).use { database ->
        var startedSeeds = 0L

        SchemaUpkeep.runAtLaunch(database, beforeSeeds = {
            // Fails unless the upkeep has created the tables, and no seed has run yet.
            database.assertNothingSeeded()
            startedSeeds = LocalDateTime.now().ticks
        })

        assertEquals(listOf("Recently Notified"), database.tagNames())
        assertEquals(8L, database.colorCount())
        val stamps = database.values("SELECT CreatedAt FROM PrayerTag UNION ALL SELECT CreatedAt FROM UserColor")
        assertEquals(List(9) { stamps.first() }, stamps)
        assertTrue(stamps.first() as Long >= startedSeeds)
    }

    @Test
    fun runAtLaunchAddsNoTagAndNoColorToTheFixtures() {
        for (fixture in listOf("fresh-install", "long-upgraded")) {
            withContractCopy("$fixture.db") { copy ->
                PrayerDatabase(copy.path).use { database ->
                    val before = database.tagsAndColors()

                    SchemaUpkeep.runAtLaunch(database, failed = { throw AssertionError("A step failed", it) })

                    assertEquals(fixture, before, database.tagsAndColors())
                }
            }
        }
    }

    @Test
    fun aSecondRunAtLaunchAddsAndChangesNothing() {
        for (file in listOf(emptyFile(), legacyFile())) {
            PrayerDatabase(file.path).use { database ->
                SchemaUpkeep.runAtLaunch(database)
                val first = database.snapshot()

                SchemaUpkeep.runAtLaunch(database)

                assertEquals(first, database.snapshot())
            }
        }
    }

    @Test
    fun aThrowFromTheUpkeepRunsNoSeed() = upgraded(emptyFile()) { database ->
        // The tables can take both seeds, but a "System" collection with no key makes the upkeep throw.
        database.execute("DELETE FROM CardBox", "INSERT INTO CardBox (Name) VALUES ('System')")
        var ranBeforeSeeds = false

        assertThrows(RuntimeException::class.java) {
            SchemaUpkeep.runAtLaunch(database, beforeSeeds = { ranBeforeSeeds = true })
        }

        assertEquals(false, ranBeforeSeeds)
        database.assertNothingSeeded()
    }

    @Test
    fun aThrowFromBeforeSeedsRunsNoSeed() = PrayerDatabase(emptyFile().path).use { database ->
        val refusal = IllegalStateException("refused")

        val thrown = assertThrows(IllegalStateException::class.java) {
            SchemaUpkeep.runAtLaunch(database, beforeSeeds = { throw refusal })
        }

        assertSame(refusal, thrown)
        database.assertNothingSeeded()
    }

    @Test
    fun aFailedSeedThrowsAndAFailedTagSeedRunsNoColorSeed() {
        for ((table, tags) in listOf("PrayerTag" to emptyList(), "UserColor" to listOf("Recently Notified"))) {
            PrayerDatabase(emptyFile().path).use { database ->
                assertThrows(table, RuntimeException::class.java) {
                    SchemaUpkeep.runAtLaunch(database, beforeSeeds = {
                        database.execute(
                            "CREATE TRIGGER fail BEFORE INSERT ON $table BEGIN SELECT RAISE(ABORT, 'refused'); END",
                        )
                    })
                }

                assertEquals(table, tags, database.tagNames())
                assertEquals(table, 0L, database.colorCount())
            }
        }
    }

    @Test
    fun aLoggedStepStopsTheSeedsOnlyWhenBeforeSeedsThrows() {
        val file = legacyFile("INSERT INTO PrayerRequest (Id, PrayerFrequency, CreatedAt) VALUES (1, 0, 'abc')")

        PrayerDatabase(file.path).use { database ->
            val failures = mutableListOf<Exception>()

            assertThrows(IllegalStateException::class.java) {
                SchemaUpkeep.runAtLaunch(
                    database,
                    failed = { failures += it },
                    beforeSeeds = { check(failures.isEmpty()) },
                )
            }
            assertEquals(listOf<Exception>(TicksDateError.InvalidValue("CreatedAt")), failures)
            database.assertNothingSeeded()

            SchemaUpkeep.runAtLaunch(database, failed = { failures += it })

            assertEquals(2, failures.size)
            assertEquals(listOf("Recently Notified"), database.tagNames())
            assertEquals(8L, database.colorCount())
        }
    }

    @Test
    fun upgradedFixturesEqualTheSwiftResult() {
        for (fixture in fixtures) {
            withContractCopy("$fixture.db") { copy ->
                upgraded(copy) { database ->
                    val expected = expectedContents(fixture)
                    val actual = database.read { it.contents() }

                    assertEquals(fixture, expected.keys, actual.keys)
                    for ((table, rows) in expected) {
                        val found = actual.getValue(table)
                        assertEquals("$fixture $table rows", rows.size, found.size)
                        rows.indices.forEach { assertEquals("$fixture $table row $it", rows[it], found[it]) }
                    }
                }
            }
        }
    }
}
