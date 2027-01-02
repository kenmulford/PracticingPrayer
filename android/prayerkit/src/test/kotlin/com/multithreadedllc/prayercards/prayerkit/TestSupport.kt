package com.multithreadedllc.prayercards.prayerkit

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** 2025-01-01 00:00 in .NET ticks. */
internal const val TICKS = 638712864000000000L

// Gradle runs a module's tests from the module's directory.
internal fun contractDb(file: String) = File("../../contracts/db", file)

internal fun backupFile(name: String) = File("../../contracts/backup", name)

/** Runs [body] on a temporary copy of a fixture, so that no test opens the committed file. */
internal inline fun <T> withContractCopy(file: String, body: (File) -> T): T {
    val copy = File.createTempFile("pk_contract_", ".db")
    try {
        contractDb(file).copyTo(copy, overwrite = true)
        return body(copy)
    } finally {
        listOf("", "-journal", "-wal", "-shm").forEach { File(copy.path + it).delete() }
    }
}

/** Opens a temporary copy of a fixture, runs [sql] on it in one transaction and then [body]. */
internal fun <T> withDatabase(
    file: String = "long-upgraded.db",
    sql: List<String> = emptyList(),
    body: (PrayerDatabase) -> T,
): T = withContractCopy(file) { copy ->
    PrayerDatabase(copy.path).use { database ->
        database.execute(*sql.toTypedArray())
        body(database)
    }
}

internal fun PrayerDatabase.execute(vararg statements: String) = write { connection ->
    statements.forEach { connection.execSQL(it) }
}

internal fun execute(file: File, vararg sql: String) {
    BundledSQLiteDriver().open(file.path).use { db -> sql.forEach(db::execSQL) }
}

internal fun PrayerDatabase.count(table: String, clause: String = "1"): Int = read { connection ->
    connection.long("SELECT COUNT(*) FROM $table WHERE $clause").toInt()
}

internal fun PrayerDatabase.card(id: Long): PrayerCardRecord =
    read { requireNotNull(PrayerCardRecord.fetch(it, id)) }

internal fun PrayerDatabase.prayersOn(cardId: Long): List<PrayerRequestRecord> = read { connection ->
    PrayerRequestRecord.fetchAll(connection).filter { it.prayerCardId == cardId }.sortedBy { it.id }
}

internal fun PrayerDatabase.allTags() = read { PrayerTagRecord.fetchAll(it) }.sortedBy { it.id }

internal fun PrayerDatabase.allLinks() = read { PrayerCardTagRecord.fetchAll(it) }.sortedBy { it.id }

/** Every row that a card, collection or prayer change can write, to show that a refused or failed call changed none. */
internal fun PrayerDatabase.storedRows(): List<Any> = read { connection ->
    // The collections are read raw, so that a test can hold one that does not decode.
    connection.rows("SELECT * FROM CardBox ORDER BY Id") +
        PrayerCardRecord.fetchAll(connection) +
        PrayerRequestRecord.fetchAll(connection) +
        PrayerCardTagRecord.fetchAll(connection) +
        PrayerInteractionRecord.fetchAll(connection)
}

/** The first column of the first row. */
internal fun SQLiteConnection.long(sql: String): Long = prepare(sql).use {
    it.step()
    it.getLong(0)
}

/** The first column of the first row. */
internal fun SQLiteConnection.text(sql: String): String = prepare(sql).use {
    it.step()
    it.getText(0)
}

internal fun SQLiteConnection.rows(sql: String): List<List<String?>> = prepare(sql).use { row ->
    buildList {
        while (row.step()) add(List(row.getColumnCount()) { if (row.isNull(it)) null else row.getText(it) })
    }
}

internal fun SQLiteConnection.single(sql: String): String? = rows(sql).single().single()

internal fun SQLiteConnection.insertPrayer(cardId: Long, title: String, details: String) {
    prepare(
        "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, " +
            "CreatedAt, UpdatedAt) VALUES (?, ?, ?, 0, 2, 0, $TICKS, $TICKS)",
    ).use {
        it.bindLong(1, cardId)
        it.bindText(2, title)
        it.bindText(3, details)
        it.step()
    }
}

internal fun <T> rows(file: File, sql: String, read: (SQLiteStatement) -> T): List<T> =
    BundledSQLiteDriver().open(file.path).use { db ->
        db.prepare(sql).use { row -> buildList { while (row.step()) add(read(row)) } }
    }

internal fun texts(file: File, sql: String): List<String> = rows(file, sql) { it.getText(0) }

internal fun cardTitles(file: File): List<String> = texts(file, "SELECT Title FROM PrayerCard ORDER BY Id")

internal fun names(directory: File): Set<String> = directory.list()!!.toSet()

internal fun keptNames(directory: File): List<String> =
    names(directory).filter { it.startsWith("prayer_app_kept_") && it.endsWith(".db") }

internal fun ByteArray.holds(text: String): Boolean {
    val needle = text.encodeToByteArray()
    return (0..size - needle.size).any { start -> needle.indices.all { this[start + it] == needle[it] } }
}

internal fun card(id: Long = 1, protectionMode: CardProtectionMode?, boxId: Long? = null) = PrayerCardRecord(
    id = id, title = "Card $id", canNotify = false, prayerFrequency = PrayerFrequency.Weekly,
    isAnswered = false, isFavorite = false, isSystem = null, isImported = null,
    protectionMode = protectionMode, boxId = boxId, preArchiveBoxId = null,
    systemKey = null, createdAtTicks = 0, updatedAtTicks = 0,
)

internal fun box(id: Long = 10, protectAll: Boolean, mode: CardProtectionMode, isSystem: Boolean = false) =
    CardBoxRecord(
        id = id, name = "Box $id", isSystem = isSystem, systemKey = null, sortOrder = 1,
        protectAllCards = protectAll, cardProtectionMode = mode, createdAtTicks = 0, updatedAtTicks = 0,
    )

internal val zone: ZoneId = ZoneId.of("America/New_York")

internal fun date(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): LocalDateTime =
    LocalDateTime.of(year, month, day, hour, minute)

internal fun instant(local: LocalDateTime): Instant = local.atZone(zone).toInstant()

/** The tables of a file that an early version of the MAUI app made. */
internal val legacySchema = listOf(
    """CREATE TABLE "PrayerCard" ("Id" integer primary key autoincrement not null, "Title" varchar(100), "CanNotify" integer, "PrayerFrequency" integer, "IsAnswered" integer, "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "PrayerRequest" ("Id" integer primary key autoincrement not null, "PrayerCardId" integer, "Title" varchar(100), "Details" varchar(1000), "CanNotify" integer, "PrayerFrequency" integer, "IsAnswered" integer, "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "PrayerTag" ("Id" integer primary key autoincrement not null, "Name" varchar(100), "Color" varchar(9), "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "PrayerCardTag" ("Id" integer primary key autoincrement not null, "PrayerCardId" integer, "PrayerTagId" integer, "CreatedAt" bigint)""",
    """CREATE TABLE "PrayerInteraction" ("Id" integer primary key autoincrement not null, "PrayerId" integer, "InteractionType" varchar(50), "InteractionAt" bigint, "CreatedAt" bigint, "UpdatedAt" bigint)""",
    """CREATE TABLE "UserColor" ("Id" integer primary key autoincrement not null, "HexValue" varchar, "CreatedAt" bigint)""",
    """CREATE TABLE "CardBox" ("Id" integer primary key autoincrement not null, "Name" varchar(50), "IsSystem" integer, "SystemKey" varchar(20), "SortOrder" integer, "CreatedAt" bigint, "UpdatedAt" bigint)""",
)

internal class FakeReminderCenter : ReminderCenter {
    val calls = mutableListOf<String>()
    val legacy = mutableSetOf<String>()
    val pending = mutableListOf<ReminderRequest>()
    val refusedIds = mutableSetOf<Long>()
    val posted = mutableListOf<Pair<Long, String>>()
    val unpostableIds = mutableSetOf<Long>()
    var legacyFailure: Exception? = null
    var duringRemoveLegacy: () -> Unit = {}

    /** The shown reminders: each prayer's ID with its text. */
    val shown = mutableMapOf<Long, String?>()
    val removed = mutableListOf<Long>()
    val unremovableIds = mutableSetOf<Long>()
    var listingFailure: Exception? = null

    override fun shownReminders(): List<ShownReminder> {
        listingFailure?.let { throw it }
        return shown.map { (prayerId, body) -> ShownReminder(prayerId, body) }
    }

    override fun removeShown(prayerId: Long) {
        check(prayerId !in unremovableIds) { "Refused the removal for Heal" }
        removed += prayerId
        shown.remove(prayerId)
    }

    override fun removeLegacyRequests() {
        calls += "removeLegacyRequests"
        duringRemoveLegacy()
        legacyFailure?.let { throw it }
        legacy.clear()
    }

    override fun removeAllPendingRequests() {
        calls += "removeAllPendingRequests"
        pending.clear()
    }

    override fun add(request: ReminderRequest) {
        calls += "add ${request.prayerId}"
        check(request.prayerId !in refusedIds) { "Refused the reminder for Heal" }
        // One alarm for each prayer, as the device keeps them.
        pending.removeAll { it.prayerId == request.prayerId }
        pending += request
    }

    override fun recordedRequests(): List<ReminderRequest> = pending.toList()

    override fun post(prayerId: Long, body: String) {
        calls += "post $prayerId"
        check(prayerId !in unpostableIds) { "Refused the notification for Heal" }
        posted += prayerId to body
        shown[prayerId] = body
        pending.removeAll { it.prayerId == prayerId }
    }
}

/** A store in memory that records the keys it was asked to read and to write. */
internal class MapStore : KeyValueStore {
    val values = mutableMapOf<String, Any>()
    val readKeys = mutableSetOf<String>()
    val writtenKeys = mutableListOf<String>()

    override fun get(key: String): Any? {
        readKeys += key
        return values[key]
    }

    override fun putBoolean(key: String, value: Boolean) = put(key, value)

    override fun putInt(key: String, value: Int) = put(key, value)

    override fun putString(key: String, value: String) = put(key, value)

    private fun put(key: String, value: Any) {
        writtenKeys += key
        values[key] = value
    }
}
