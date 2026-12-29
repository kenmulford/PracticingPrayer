package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.backup.BackupExporter
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.homeMetrics
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// A database that began as an early MAUI install. sqlite-net's auto-migration added each later column with
// `ALTER TABLE ADD COLUMN` and no default, so existing rows hold NULL there, and 1.7.2 read NULL as false/0.
private val agedSchema = listOf(
    """CREATE TABLE "PrayerCard" ("Id" integer primary key autoincrement not null, "Title" varchar(100), "CanNotify" integer, "PrayerFrequency" integer, "IsAnswered" integer, "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "PrayerRequest" ("Id" integer primary key autoincrement not null, "PrayerCardId" integer, "Title" varchar(100), "Details" varchar(1000), "CanNotify" integer, "PrayerFrequency" integer, "IsAnswered" integer, "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "PrayerTag" ("Id" integer primary key autoincrement not null, "Name" varchar(100), "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "PrayerCardTag" ("Id" integer primary key autoincrement not null, "PrayerCardId" integer, "PrayerTagId" integer, "CreatedAt" bigint)""",
    """CREATE TABLE "PrayerInteraction" ("Id" integer primary key autoincrement not null, "PrayerId" integer, "InteractionType" varchar(50), "InteractionAt" bigint, "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "UserColor" ("Id" integer primary key autoincrement not null, "HexValue" varchar, "CreatedAt" bigint)""",
    """CREATE TABLE "CardBox" ("Id" integer primary key autoincrement not null, "Name" varchar(50), "CreatedAt" bigint, "UpdatedAt" bigint)""",
)

private val laterColumns = listOf(
    Triple("PrayerCard", "IsFavorite", "integer"), Triple("PrayerCard", "IsSystem", "integer"),
    Triple("PrayerCard", "IsImported", "integer"), Triple("PrayerCard", "ProtectionMode", "integer"),
    Triple("PrayerCard", "BoxId", "integer"), Triple("PrayerCard", "PreArchiveBoxId", "integer"),
    Triple("PrayerCard", "SystemKey", "varchar(20)"),
    Triple("PrayerRequest", "AnsweredAt", "bigint"), Triple("PrayerRequest", "IsImported", "integer"),
    Triple("PrayerRequest", "NotifyHour", "integer"), Triple("PrayerRequest", "NotifyMinute", "integer"),
    Triple("PrayerRequest", "NotifyDayOfWeek", "integer"), Triple("PrayerRequest", "NotifyDayOfMonth", "integer"),
    Triple("PrayerRequest", "NotifyDate", "bigint"),
    Triple("PrayerTag", "Color", "varchar(9)"), Triple("PrayerTag", "IsSystem", "integer"),
    Triple("PrayerCardTag", "PrayerRequestId", "integer"),
    Triple("UserColor", "IsDefault", "integer"),
    Triple("CardBox", "IsSystem", "integer"), Triple("CardBox", "SystemKey", "varchar(20)"),
    Triple("CardBox", "SortOrder", "integer"), Triple("CardBox", "ProtectAllCards", "integer"),
    Triple("CardBox", "CardProtectionMode", "integer"),
)

private val now = LocalDateTime.of(2027, 1, 15, 8, 0)

private fun SQLiteConnection.seedAged() {
    val t = now.ticks
    agedSchema.forEach(::execSQL)
    execute("INSERT INTO CardBox (Name, CreatedAt, UpdatedAt) VALUES ('Family', ?, ?)", listOf(t, t))
    execute(
        "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, CreatedAt, UpdatedAt) " +
            "VALUES ('Mom', 0, 1, 0, ?, ?), ('Work', 1, 2, 0, ?, ?)",
        listOf(t, t, t, t),
    )
    execute(
        "INSERT INTO PrayerRequest (PrayerCardId, Title, CanNotify, PrayerFrequency, IsAnswered, CreatedAt, UpdatedAt) " +
            "VALUES (1, 'Health', 0, 1, 0, ?, ?), (2, 'Deadline', 1, 0, 0, ?, ?)",
        listOf(t, t, t, t),
    )
    execute("INSERT INTO PrayerTag (Name, CreatedAt, UpdatedAt) VALUES ('Urgent', ?, ?)", listOf(t, t))
    execute("INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, CreatedAt) VALUES (1, 1, ?)", listOf(t))
    execute(
        "INSERT INTO PrayerInteraction (PrayerId, InteractionType, InteractionAt, CreatedAt, UpdatedAt) " +
            "VALUES (1, 'Prayed', ?, ?, ?)",
        listOf(t, t, t),
    )
    execute("INSERT INTO UserColor (HexValue, CreatedAt) VALUES ('#112233', ?)", listOf(t))
    for ((table, column, type) in laterColumns) execSQL("""ALTER TABLE "$table" ADD COLUMN "$column" $type""")
}

class AgedDatabaseTests {
    @get:Rule
    val folder = TemporaryFolder()

    private fun withAgedDatabase(upkeep: Boolean, body: (PrayerDatabase) -> Unit) {
        val file = folder.newFile()
        BundledSQLiteDriver().open(file.path).use { it.seedAged() }
        PrayerDatabase(file.path).use { database ->
            if (upkeep) {
                SchemaUpkeep.run(
                    database,
                    now,
                    log = {},
                    failed = { throw AssertionError("An upkeep step failed", it) },
                )
            }
            body(database)
        }
    }

    private fun assertReads(database: PrayerDatabase) {
        val prayers = PrayerStore(database)
        for (unlocked in listOf(false, true)) {
            val metrics = database.homeMetrics(now, isSessionUnlocked = unlocked)
            assertEquals(2, metrics.activeCards)
            assertEquals(2, metrics.unanswered)

            val list = database.cardList(isSessionUnlocked = unlocked)
            assertEquals(2, list.totalMatchCount)
            // The Swift store lists archived cards too.
            fun listed(segment: PrayerSegment) =
                prayers.prayers(segment, isSessionUnlocked = unlocked, includesArchived = true)
            assertEquals(2, listed(PrayerSegment.Active).size)
            assertTrue(listed(PrayerSegment.Answered).isEmpty())
            assertEquals(1, TagStore(database).tags(isSessionUnlocked = unlocked).size)
        }

        val family = CollectionStore(database).collections().first { it.name == "Family" }
        assertFalse(family.protectAllCards)
        assertEquals(CardProtectionMode.Unprotected, family.cardProtectionMode)
        assertEquals(0L, family.sortOrder)

        val color = UserColorStore(database).colors().first { it.hexValue == "#112233" }
        assertFalse(color.isDefault)

        val card = checkNotNull(database.read { PrayerCardRecord.fetch(it, 1) })
        assertFalse(card.isFavorite)
        assertEquals(PrayerFrequency.Daily, card.prayerFrequency)

        val file = BackupExporter.export(
            database,
            passphrase = "correct horse battery staple",
            exportDirectory = folder.newFolder(),
            temporaryDirectory = folder.newFolder(),
            now = now,
        )
        assertEquals("pcrd", file.extension)
        assertTrue(file.isFile)
    }

    @Test
    fun decodesNullColumnsWithoutUpkeep() = withAgedDatabase(upkeep = false, ::assertReads)

    @Test
    fun readsAfterUpkeepBackfill() = withAgedDatabase(upkeep = true, ::assertReads)

    @Test
    fun upkeepBackfillsNullFlagsAndModes() = withAgedDatabase(upkeep = true) { database ->
        val nulls = database.read { connection ->
            listOf(
                "SELECT COUNT(*) FROM CardBox WHERE ProtectAllCards IS NULL OR CardProtectionMode IS NULL OR SortOrder IS NULL OR IsSystem IS NULL",
                "SELECT COUNT(*) FROM PrayerCard WHERE CanNotify IS NULL OR IsAnswered IS NULL OR IsFavorite IS NULL OR IsSystem IS NULL OR IsImported IS NULL OR ProtectionMode IS NULL OR PrayerFrequency IS NULL",
                "SELECT COUNT(*) FROM PrayerRequest WHERE CanNotify IS NULL OR IsAnswered IS NULL OR IsImported IS NULL OR PrayerFrequency IS NULL",
                "SELECT COUNT(*) FROM PrayerTag WHERE IsSystem IS NULL",
                "SELECT COUNT(*) FROM UserColor WHERE IsDefault IS NULL",
            ).map { sql ->
                connection.prepare(sql).use {
                    it.step()
                    it.getLong(0)
                }
            }
        }
        assertEquals(listOf(0L, 0L, 0L, 0L, 0L), nulls)
    }
}
