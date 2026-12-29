package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import java.time.LocalDateTime
import java.util.logging.Logger

private const val TICKS_PER_SECOND = 10_000_000L
private const val TICKS_PER_DAY = 864_000_000_000L

private val seedColorHexes = listOf(
    "#B84040", "#B35A20", "#7A4020", "#1E7870",
    "#2E5A9A", "#663C8C", "#8C3860", "#505050",
)

// sqlite-net's `ALTER TABLE ADD COLUMN` left NULL on rows that predate a column, and it read NULL as false/0.
private val nullDefaults = listOf(
    "CardBox" to listOf("IsSystem", "SortOrder", "ProtectAllCards", "CardProtectionMode"),
    "PrayerCard" to listOf(
        "CanNotify", "PrayerFrequency", "IsAnswered", "IsFavorite", "IsSystem", "IsImported", "ProtectionMode",
    ),
    "PrayerRequest" to listOf("CanNotify", "PrayerFrequency", "IsAnswered", "IsImported"),
    "PrayerTag" to listOf("IsSystem"),
    "UserColor" to listOf("IsDefault"),
)

/**
 * The MAUI `DBService.UpdateSchema` upkeep, ported step for step. Every step is idempotent so it can run on
 * each open. Table creation and the collection seed throw; every other step logs and lets the run continue,
 * as the MAUI app does.
 */
object SchemaUpkeep {
    /**
     * Everything a launch runs on an opened database, and a restore on its copy. [beforeSeeds] runs first
     * because a seed can fail on a table that a skipped step left incomplete.
     */
    fun runAtLaunch(
        database: PrayerDatabase,
        failed: (Exception) -> Unit = {},
        beforeSeeds: () -> Unit = {},
    ) {
        run(database, failed = failed)
        beforeSeeds()
        val now = LocalDateTime.now()
        TagStore(database).seedSystemTags(now)
        UserColorStore(database).seedDefaults(now)
    }

    fun run(
        database: PrayerDatabase,
        now: LocalDateTime = LocalDateTime.now(),
        log: (String) -> Unit = ::logError,
        failed: (Exception) -> Unit = {},
    ) {
        fun step(name: String, body: (SQLiteConnection) -> Unit) {
            try {
                database.write(body)
            } catch (error: Exception) {
                // The class only, because an exception's message can quote a prayer.
                log("$name: ${error.javaClass.simpleName}")
                failed(error)
            }
        }
        fun column(table: String, name: String, definition: String) =
            step("$table.$name") { addColumnIfMissing(it, table, name, definition) }

        database.write(::createTables)

        column("PrayerCard", "IsFavorite", "INTEGER DEFAULT 0")
        column("PrayerCard", "ProtectionMode", "INTEGER DEFAULT 0")
        column("PrayerRequest", "AnsweredAt", "TEXT")
        column("PrayerCardTag", "PrayerRequestId", "INTEGER DEFAULT 0")
        step("PrayerCardTag_PrayerRequestId") {
            it.execSQL(
                """CREATE INDEX IF NOT EXISTS "PrayerCardTag_PrayerRequestId" ON "PrayerCardTag"("PrayerRequestId")""",
            )
        }
        step("promoteCardTags", ::promoteCardTags)

        column("PrayerCard", "IsSystem", "INTEGER DEFAULT 0")
        column("PrayerCard", "IsImported", "INTEGER DEFAULT 0")
        column("PrayerRequest", "IsImported", "INTEGER DEFAULT 0")

        step("IsSystem title backfill") { db ->
            for ((_, title) in titleBackfills(db)) {
                db.execute("UPDATE PrayerCard SET IsSystem = 1 WHERE Title = ? AND IsSystem = 0", listOf(title))
            }
        }

        database.write { seedBoxes(it, now) }
        column("PrayerCard", "BoxId", "INTEGER DEFAULT 0")
        column("PrayerCard", "SystemKey", "TEXT")
        column("PrayerCard", "PreArchiveBoxId", "INTEGER")
        step("moveSystemCardsToSystemBox") { db ->
            val systemBoxId = collectionId(db, "system") ?: return@step
            db.execute(
                "UPDATE PrayerCard SET BoxId = ? WHERE BoxId = 0 AND (IsSystem = 1 OR IsImported = 1)",
                listOf(systemBoxId),
            )
        }
        step("SystemKey backfill") { db ->
            for ((key, title) in titleBackfills(db)) {
                db.execute(
                    "UPDATE PrayerCard SET SystemKey = ? WHERE IsSystem = 1 AND Title = ? AND SystemKey IS NULL",
                    listOf(key, title),
                )
            }
        }

        column("CardBox", "ProtectAllCards", "INTEGER DEFAULT 0")
        column("CardBox", "CardProtectionMode", "INTEGER DEFAULT 0")

        step("PrayerRequestTag removal") { it.execSQL("DROP TABLE IF EXISTS PrayerRequestTag") }

        step("cleanOrphanInteractions", ::cleanOrphanInteractions)
        step("cleanOrphanCardTags", ::cleanOrphanCardTags)

        column("UserColor", "IsDefault", "INTEGER DEFAULT 0")
        column("PrayerTag", "IsSystem", "INTEGER DEFAULT 0")

        column("PrayerRequest", "NotifyHour", "INTEGER DEFAULT 9")
        column("PrayerRequest", "NotifyMinute", "INTEGER DEFAULT 0")
        column("PrayerRequest", "NotifyDayOfWeek", "INTEGER DEFAULT -1")
        column("PrayerRequest", "NotifyDayOfMonth", "INTEGER DEFAULT -1")
        column("PrayerRequest", "NotifyDate", "INTEGER")

        step("backfillNotifyDates") { backfillNotifyDates(it, now) }
        step("backfillDefaultColors", ::backfillDefaultColors)
        // Last, so that the steps above, which test `= 0`, see the data that MAUI's upkeep saw.
        step("backfillNullDefaults", ::backfillNullDefaults)
    }

    /** The id that `AppPreferences.archivedFolderId` mirrors, as `DBService.EnsureCardBoxMigrationAsync` writes it. */
    fun archivedBoxId(database: PrayerDatabase): Long? = database.read { collectionId(it, "archived") }

    fun logError(message: String) = Logger.getLogger("PrayerKit.SchemaUpkeep").severe(message)

    /** Mirrors the DDL that `contracts/db/fresh-install.db` carries, which is what sqlite-net writes. */
    private fun createTables(db: SQLiteConnection) {
        listOf(
            """CREATE TABLE IF NOT EXISTS "PrayerCard" ("Id" integer primary key autoincrement not null, "Title" varchar(100), "CanNotify" integer, "PrayerFrequency" integer, "IsAnswered" integer, "IsFavorite" integer, "IsSystem" integer, "IsImported" integer, "ProtectionMode" integer, "BoxId" integer, "PreArchiveBoxId" integer, "SystemKey" varchar(20), "CreatedAt" bigint, "UpdatedAt" bigint)""",
            """CREATE TABLE IF NOT EXISTS "PrayerRequest" ("Id" integer primary key autoincrement not null, "PrayerCardId" integer, "Title" varchar(100), "Details" varchar(1000), "CanNotify" integer, "PrayerFrequency" integer, "NotifyHour" integer, "NotifyMinute" integer, "NotifyDayOfWeek" integer, "NotifyDayOfMonth" integer, "NotifyDate" bigint, "IsImported" integer, "IsAnswered" integer, "AnsweredAt" bigint, "CreatedAt" bigint, "UpdatedAt" bigint)""",
            """CREATE TABLE IF NOT EXISTS "PrayerTag" ("Id" integer primary key autoincrement not null, "Name" varchar(100), "Color" varchar(9), "IsSystem" integer, "CreatedAt" bigint, "UpdatedAt" bigint)""",
            """CREATE TABLE IF NOT EXISTS "PrayerCardTag" ("Id" integer primary key autoincrement not null, "PrayerCardId" integer, "PrayerTagId" integer, "PrayerRequestId" integer, "CreatedAt" bigint)""",
            """CREATE TABLE IF NOT EXISTS "PrayerInteraction" ("Id" integer primary key autoincrement not null, "PrayerId" integer, "InteractionType" varchar(50), "InteractionAt" bigint, "CreatedAt" bigint, "UpdatedAt" bigint)""",
            """CREATE TABLE IF NOT EXISTS "UserColor" ("Id" integer primary key autoincrement not null, "HexValue" varchar, "IsDefault" integer, "CreatedAt" bigint)""",
            """CREATE TABLE IF NOT EXISTS "CardBox" ("Id" integer primary key autoincrement not null, "Name" varchar(50), "IsSystem" integer, "SystemKey" varchar(20), "SortOrder" integer, "ProtectAllCards" integer, "CardProtectionMode" integer, "CreatedAt" bigint, "UpdatedAt" bigint)""",
            """CREATE INDEX IF NOT EXISTS "PrayerRequest_PrayerCardId" ON "PrayerRequest"("PrayerCardId")""",
            """CREATE UNIQUE INDEX IF NOT EXISTS "PrayerTag_Name" ON "PrayerTag"("Name")""",
            """CREATE INDEX IF NOT EXISTS "PrayerCardTag_PrayerCardId" ON "PrayerCardTag"("PrayerCardId")""",
            """CREATE INDEX IF NOT EXISTS "PrayerCardTag_PrayerTagId" ON "PrayerCardTag"("PrayerTagId")""",
            """CREATE INDEX IF NOT EXISTS "PrayerInteraction_PrayerId" ON "PrayerInteraction"("PrayerId")""",
            """CREATE UNIQUE INDEX IF NOT EXISTS "CardBox_Name" ON "CardBox"("Name")""",
        ).forEach(db::execSQL)
    }

    /**
     * The system cards still found by title. Quick Add saves to the lowest `Id` with its key, so once a card
     * holds it, a person's own "Quick Add" card must not gain it too.
     */
    private fun titleBackfills(db: SQLiteConnection): List<Pair<String, String>> {
        val all = listOf("quick_add" to "Quick Add", "shared_with_me" to "Shared with me")
        // An old database reaches the first backfill before it has the SystemKey column.
        val isQuickAddHeld = "SystemKey" in columnNames(db, "PrayerCard") &&
            db.exists("SELECT EXISTS(SELECT 1 FROM PrayerCard WHERE SystemKey = 'quick_add')")
        return if (isQuickAddHeld) all.filter { (key, _) -> key != "quick_add" } else all
    }

    private fun addColumnIfMissing(db: SQLiteConnection, table: String, column: String, definition: String) {
        if (column in columnNames(db, table)) return
        db.execSQL("""ALTER TABLE "$table" ADD COLUMN "$column" $definition""")
    }

    internal fun promoteCardTags(db: SQLiteConnection) {
        if ("PrayerRequestId" !in columnNames(db, "PrayerCardTag")) return
        val legacyRows = db.storedRows(
            "SELECT Id, PrayerCardId, PrayerTagId, CreatedAt FROM PrayerCardTag WHERE PrayerRequestId = 0",
        )
        // The values are bound as stored, so NULL stays NULL.
        for ((id, cardId, tagId, createdAt) in legacyRows) {
            for (requestId in db.longs("SELECT Id FROM PrayerRequest WHERE PrayerCardId = ?", cardId)) {
                val exists = db.exists(
                    "SELECT EXISTS(SELECT 1 FROM PrayerCardTag WHERE PrayerRequestId = ? AND PrayerTagId = ?)",
                    requestId,
                    tagId,
                )
                if (exists) continue
                db.execute(
                    "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) VALUES (?, ?, ?, ?)",
                    listOf(cardId, tagId, requestId, createdAt),
                )
            }
            db.execute("DELETE FROM PrayerCardTag WHERE Id = ?", listOf(id))
        }
    }

    private fun seedBoxes(db: SQLiteConnection, now: LocalDateTime) {
        val columns = columnNames(db, "CardBox")
        val hasProtection = "ProtectAllCards" in columns && "CardProtectionMode" in columns
        val stamp = now.ticks
        val boxes = listOf(Triple("system", "System", 900L), Triple("archived", "Archived", 999L))
        for ((key, name, sortOrder) in boxes) {
            if (db.exists("SELECT EXISTS(SELECT 1 FROM CardBox WHERE SystemKey = ?)", key)) continue
            val sql = if (hasProtection) {
                "INSERT INTO CardBox (Name, IsSystem, SystemKey, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) VALUES (?, 1, ?, ?, 0, 0, ?, ?)"
            } else {
                "INSERT INTO CardBox (Name, IsSystem, SystemKey, SortOrder, CreatedAt, UpdatedAt) VALUES (?, 1, ?, ?, ?, ?)"
            }
            db.execute(sql, listOf(name, key, sortOrder, stamp, stamp))
        }
    }

    internal fun cleanOrphanInteractions(db: SQLiteConnection) {
        db.execSQL("DELETE FROM PrayerInteraction WHERE PrayerId NOT IN (SELECT Id FROM PrayerRequest)")
    }

    internal fun cleanOrphanCardTags(db: SQLiteConnection) {
        db.execSQL(
            "DELETE FROM PrayerCardTag WHERE PrayerRequestId > 0 AND PrayerRequestId NOT IN (SELECT Id FROM PrayerRequest)",
        )
    }

    /** Ticks arithmetic matches `NotificationHelper.GetFirstFireTime`, which is zone-free. */
    internal fun backfillNotifyDates(db: SQLiteConnection, now: LocalDateTime) {
        val rows = db.storedRows(
            "SELECT Id, CreatedAt, NotifyHour, NotifyMinute FROM PrayerRequest WHERE PrayerFrequency IN (0, 4) AND NotifyDate IS NULL",
        )
        for ((id, createdAt, notifyHour, notifyMinute) in rows) {
            val created = TicksDate.decodeTicks(createdAt, "CreatedAt") ?: now.ticks
            val storedHour = wholeNumber(notifyHour, "NotifyHour") ?: 9L
            val storedMinute = wholeNumber(notifyMinute, "NotifyMinute") ?: 0L
            // A damaged backup's huge number would overflow the tick arithmetic.
            val hour = if (storedHour in 0L..23L) storedHour else 9L
            val minute = if (storedMinute in 0L..59L) storedMinute else 0L
            val day = created - created % TICKS_PER_DAY
            val sameDay = day + (hour * 3600 + minute * 60) * TICKS_PER_SECOND
            val fire = if (created < sameDay) sameDay else sameDay + TICKS_PER_DAY
            db.execute("UPDATE PrayerRequest SET NotifyDate = ? WHERE Id = ?", listOf(fire - fire % TICKS_PER_DAY, id))
        }
    }

    // A REAL is cut toward zero and text or a BLOB fails, as GRDB reads an `Int64` on iOS. The range is
    // checked first, because `toLong` clamps a REAL that a Long cannot hold.
    private fun wholeNumber(value: Any?, column: String): Long? = when {
        value == null -> null
        value is Long -> value
        value is Double && value >= Long.MIN_VALUE.toDouble() && value < Long.MAX_VALUE.toDouble() -> value.toLong()
        else -> throw RecordDecodingError.InvalidValue(PrayerRequestRecord.databaseTableName, column)
    }

    private fun backfillNullDefaults(db: SQLiteConnection) {
        for ((table, columns) in nullDefaults) {
            val existing = columnNames(db, table)
            for (column in columns.filter { it in existing }) {
                db.execSQL("""UPDATE "$table" SET "$column" = 0 WHERE "$column" IS NULL""")
            }
        }
    }

    private fun backfillDefaultColors(db: SQLiteConnection) {
        for (hex in seedColorHexes) {
            db.execute("UPDATE UserColor SET IsDefault = 1 WHERE UPPER(HexValue) = ?", listOf(hex.uppercase()))
        }
    }

    private fun collectionId(db: SQLiteConnection, key: String): Long? =
        db.longs("SELECT Id FROM CardBox WHERE SystemKey = ?", key).firstOrNull()
}

// `table_info` only reads, unlike the `PRAGMA` statements that set a value.
private fun columnNames(db: SQLiteConnection, table: String): Set<String> =
    db.storedRows("""PRAGMA table_info("$table")""").mapTo(mutableSetOf()) { it[1] as String }

/** Every row, each value in the type that it is stored in. */
private fun SQLiteConnection.storedRows(sql: String, vararg values: Any?): List<List<Any?>> =
    prepare(sql).use { statement ->
        values.forEachIndexed { index, value -> statement.bind(index + 1, value) }
        buildList {
            while (statement.step()) add((0 until statement.getColumnCount()).map { statement.storedValue(it) })
        }
    }

private fun SQLiteConnection.longs(sql: String, vararg values: Any?): List<Long> =
    storedRows(sql, *values).map { it.first() as Long }

private fun SQLiteConnection.exists(sql: String, vararg values: Any?): Boolean = longs(sql, *values).first() != 0L
