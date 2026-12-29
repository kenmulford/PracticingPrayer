package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

private const val FRESH = "fresh-install.db"
private const val LONG_UPGRADED = "long-upgraded.db"
private const val NATIVE_WRITTEN = "native-written.db"
private const val TABLE = "PrayerRequest"

private val dateColumns = listOf("AnsweredAt", "NotifyDate", "CreatedAt", "UpdatedAt")
private val otherColumns = listOf(
    "Id", "PrayerCardId", "Title", "Details", "CanNotify", "PrayerFrequency", "IsAnswered",
    "NotifyHour", "NotifyMinute", "NotifyDayOfWeek", "NotifyDayOfMonth", "IsImported",
)

// Gradle runs a module's tests from the module's directory.
private fun contractDb(file: String) = File("../../contracts/db", file)

private fun <T> withCopy(file: String, body: (SQLiteConnection, File) -> T): T {
    val copy = File.createTempFile("pk_records_", ".db")
    try {
        contractDb(file).copyTo(copy, overwrite = true)
        return BundledSQLiteDriver().open(copy.path).use { body(it, copy) }
    } finally {
        listOf("", "-journal", "-wal", "-shm").forEach { File(copy.path + it).delete() }
    }
}

private fun <T> SQLiteConnection.rows(read: (SQLiteStatement) -> T): List<T> =
    prepare("SELECT * FROM $TABLE ORDER BY Id").use { statement ->
        buildList { while (statement.step()) add(read(statement)) }
    }

private fun SQLiteConnection.records() = rows(::PrayerRequestRecord)

/** Each column with its storage class, read without the code under test. */
private fun SQLiteConnection.rawRows(): List<Map<String, Pair<Int, Any?>>> = rows { statement ->
    (0 until statement.getColumnCount()).associate { index ->
        val type = statement.getColumnType(index)
        val value: Any? = when (type) {
            SQLITE_DATA_NULL -> null
            SQLITE_DATA_INTEGER -> statement.getLong(index)
            SQLITE_DATA_TEXT -> statement.getText(index)
            else -> error("The fixtures hold no other storage class")
        }
        statement.getColumnName(index) to (type to value)
    }
}

/** Copies the table without its constraints, so that any column can hold any value. */
private fun SQLiteConnection.dropConstraints() {
    execSQL("ALTER TABLE $TABLE RENAME TO Constrained")
    execSQL("CREATE TABLE $TABLE AS SELECT * FROM Constrained")
}

private fun decodingError(db: SQLiteConnection): RecordDecodingError =
    assertThrows(RecordDecodingError::class.java) { db.records() }

class RecordRoundTripTests {
    @Test
    fun malformedTicksThrows() = withCopy(LONG_UPGRADED) { db, _ ->
        db.execSQL("UPDATE $TABLE SET CreatedAt = 'abc' WHERE Id = (SELECT MIN(Id) FROM $TABLE)")
        assertEquals(RecordDecodingError.InvalidDate(TABLE, "CreatedAt"), decodingError(db))
    }

    @Test
    fun everyRowReadsAsStored() {
        for (file in listOf(LONG_UPGRADED, NATIVE_WRITTEN)) {
            withCopy(file) { db, _ ->
                val records = db.records()
                assertEquals(file, 7, records.size)
                for ((record, raw) in records.zip(db.rawRows())) {
                    val stored = raw.mapValues { it.value.second }
                    assertEquals(stored["Id"], record.id)
                    assertEquals(stored["PrayerCardId"], record.prayerCardId)
                    assertEquals(stored["Title"], record.title)
                    assertEquals(stored["Details"], record.details)
                    assertEquals(stored["CanNotify"], record.canNotify.toStored())
                    assertEquals(stored["PrayerFrequency"], record.prayerFrequency.rawValue)
                    assertEquals(stored["IsAnswered"], record.isAnswered.toStored())
                    assertEquals(stored["AnsweredAt"], record.answeredAtTicks)
                    assertEquals(stored["NotifyHour"], record.notifyHour)
                    assertEquals(stored["NotifyMinute"], record.notifyMinute)
                    assertEquals(stored["NotifyDayOfWeek"], record.notifyDayOfWeek)
                    assertEquals(stored["NotifyDayOfMonth"], record.notifyDayOfMonth)
                    assertEquals(stored["NotifyDate"], record.notifyDateTicks)
                    assertEquals(stored["IsImported"], record.isImported?.toStored())
                    assertEquals(stored["CreatedAt"], record.createdAtTicks)
                    assertEquals(stored["UpdatedAt"], record.updatedAtTicks)
                }
            }
        }
    }

    // The fixtures leave most reminder columns NULL, which would hide two swapped columns.
    @Test
    fun everyColumnReadsIntoItsOwnField() = withCopy(LONG_UPGRADED) { db, _ ->
        db.execSQL(
            """
            UPDATE $TABLE SET PrayerCardId = 11, Title = 'title', Details = 'details', CanNotify = 1,
                PrayerFrequency = 4, IsAnswered = 1, AnsweredAt = 101, NotifyHour = 12, NotifyMinute = 13,
                NotifyDayOfWeek = 5, NotifyDayOfMonth = 28, NotifyDate = 102, IsImported = 0,
                CreatedAt = 103, UpdatedAt = 104
            WHERE Id = 1
            """,
        )
        assertEquals(
            PrayerRequestRecord(
                id = 1, prayerCardId = 11, title = "title", details = "details", canNotify = true,
                prayerFrequency = PrayerFrequency.Yearly, isAnswered = true, answeredAtTicks = 101,
                notifyHour = 12, notifyMinute = 13, notifyDayOfWeek = 5, notifyDayOfMonth = 28,
                notifyDateTicks = 102, isImported = false, createdAtTicks = 103, updatedAtTicks = 104,
            ),
            db.records().first(),
        )
    }

    @Test
    fun committedNativeDbMatchesLongUpgraded() {
        val expected = withCopy(LONG_UPGRADED) { db, _ -> db.records() }
        val actual = withCopy(NATIVE_WRITTEN) { db, _ -> db.records() }
        assertEquals(expected, actual)
    }

    @Test
    fun freshInstallReadsAsEmpty() = withCopy(FRESH) { db, _ ->
        assertEquals(emptyList<PrayerRequestRecord>(), db.records())
    }

    @Test
    fun reminderNumbersReadUnchanged() = withCopy(LONG_UPGRADED) { db, _ ->
        db.execSQL(
            """
            UPDATE $TABLE SET NotifyDayOfWeek = -1, NotifyDayOfMonth = -1,
                NotifyHour = 3000000000, NotifyMinute = -3000000000 WHERE Id = 1
            """,
        )
        val (set, unset) = db.records()
        assertEquals(-1L, set.notifyDayOfWeek)
        assertEquals(-1L, set.notifyDayOfMonth)
        assertEquals(3_000_000_000L, set.notifyHour)
        assertEquals(-3_000_000_000L, set.notifyMinute)
        assertEquals(null, unset.notifyDayOfWeek)
        assertEquals(null, unset.notifyDayOfMonth)
    }

    @Test
    fun nullColumnsReadAsDefaults() = withCopy(LONG_UPGRADED) { db, _ ->
        db.execSQL(
            """
            UPDATE $TABLE SET CanNotify = NULL, IsAnswered = NULL, PrayerFrequency = NULL,
                AnsweredAt = NULL, NotifyDate = NULL, Details = NULL, IsImported = NULL
            """,
        )
        for (record in db.records()) {
            assertFalse(record.canNotify)
            assertFalse(record.isAnswered)
            assertEquals(PrayerFrequency.OneTime, record.prayerFrequency)
            assertEquals(null, record.answeredAtTicks)
            assertEquals(null, record.notifyDateTicks)
            assertEquals(null, record.details)
            assertEquals(null, record.isImported)
        }
    }

    @Test
    fun textAffinityAnsweredAtReadsAsTicks() = withCopy(FRESH) { db, _ ->
        db.execSQL("DROP TABLE $TABLE")
        db.execSQL(
            """
            CREATE TABLE "PrayerRequest" (
            "Id" integer primary key autoincrement not null,
            "PrayerCardId" integer, "Title" varchar(100), "Details" varchar(1000),
            "CanNotify" integer, "PrayerFrequency" integer, "IsAnswered" integer,
            "AnsweredAt" TEXT, "CreatedAt" bigint, "UpdatedAt" bigint,
            "NotifyHour" integer, "NotifyMinute" integer, "NotifyDayOfWeek" integer,
            "NotifyDayOfMonth" integer, "NotifyDate" bigint, "IsImported" integer)
            """,
        )
        db.execSQL(
            """
            INSERT INTO $TABLE (Id, PrayerCardId, Title, CanNotify, PrayerFrequency,
                IsAnswered, AnsweredAt, CreatedAt, UpdatedAt)
            VALUES (1, 1, 'Text ticks', 0, 0, 1, '638460882450000000', 638460882450000000, 638460882450000000)
            """,
        )
        assertEquals(SQLITE_DATA_TEXT, db.rawRows().single().getValue("AnsweredAt").first)
        assertEquals(638_460_882_450_000_000L, db.records().single().answeredAtTicks)
    }

    @Test
    fun nullCreatedAtOrUpdatedAtThrows() {
        for (column in listOf("CreatedAt", "UpdatedAt")) {
            withCopy(LONG_UPGRADED) { db, _ ->
                db.execSQL("UPDATE $TABLE SET $column = NULL")
                assertEquals(RecordDecodingError.InvalidDate(TABLE, column), decodingError(db))
            }
        }
    }

    @Test
    fun missingDateColumnThrows() {
        for (column in dateColumns) {
            withCopy(LONG_UPGRADED) { db, _ ->
                db.execSQL("ALTER TABLE $TABLE RENAME COLUMN $column TO Renamed")
                assertEquals(RecordDecodingError.InvalidDate(TABLE, column), decodingError(db))
            }
        }
    }

    @Test
    fun invalidValueInAnyDateColumnThrows() {
        for (column in dateColumns) {
            for (value in listOf("'2024-03-15'", "''", "1.5", "x'01'", "-1", "3155378976000000000")) {
                withCopy(LONG_UPGRADED) { db, _ ->
                    db.execSQL("UPDATE $TABLE SET $column = $value")
                    assertEquals("$column = $value", RecordDecodingError.InvalidDate(TABLE, column), decodingError(db))
                }
            }
        }
    }

    @Test
    fun nullRequiredColumnThrows() {
        for (column in listOf("Id", "PrayerCardId", "Title")) {
            withCopy(LONG_UPGRADED) { db, _ ->
                db.dropConstraints()
                db.execSQL("UPDATE $TABLE SET $column = NULL")
                assertEquals(RecordDecodingError.InvalidValue(TABLE, column), decodingError(db))
            }
        }
    }

    @Test
    fun missingColumnThrows() {
        for (column in otherColumns) {
            withCopy(LONG_UPGRADED) { db, _ ->
                db.dropConstraints()
                db.execSQL("ALTER TABLE $TABLE RENAME COLUMN $column TO Renamed")
                val error = assertThrows(RecordDecodingError::class.java) {
                    // Not `records()`, which orders by the renamed Id.
                    db.prepare("SELECT * FROM $TABLE").use {
                        it.step()
                        PrayerRequestRecord(it)
                    }
                }
                assertEquals(RecordDecodingError.InvalidValue(TABLE, column), error)
            }
        }
    }

    @Test
    fun otherStorageTypeInAColumnThrows() {
        // A text column turns a number into text, so only a BLOB is another storage type there.
        val text = setOf("Title", "Details")
        for (column in otherColumns) {
            val values = if (column in text) listOf("x'01'") else listOf("'nine'", "1.5", "x'01'")
            for (value in values) {
                withCopy(LONG_UPGRADED) { db, _ ->
                    db.dropConstraints()
                    db.execSQL("UPDATE $TABLE SET $column = $value")
                    assertEquals("$column = $value", RecordDecodingError.InvalidValue(TABLE, column), decodingError(db))
                }
            }
        }
    }

    @Test
    fun unknownPrayerRequestFrequencyThrows() {
        for (value in listOf(5L, -1L, 4_294_967_296L)) {
            withCopy(LONG_UPGRADED) { db, _ ->
                db.execSQL("UPDATE $TABLE SET PrayerFrequency = $value")
                assertEquals(
                    RecordDecodingError.UnknownEnumValue(TABLE, "PrayerFrequency", value),
                    decodingError(db),
                )
            }
        }
    }

    @Test
    fun prayerFrequencyKeepsItsStoredNumbers() {
        assertEquals(
            mapOf(
                PrayerFrequency.OneTime to 0L,
                PrayerFrequency.Daily to 1L,
                PrayerFrequency.Weekly to 2L,
                PrayerFrequency.Monthly to 3L,
                PrayerFrequency.Yearly to 4L,
            ),
            PrayerFrequency.entries.associateWith { it.rawValue },
        )
    }

    @Test
    fun decodingErrorsHoldNoStoredValue() {
        for (column in listOf("NotifyHour", "CreatedAt")) {
            withCopy(LONG_UPGRADED) { db, _ ->
                db.execSQL("UPDATE $TABLE SET $column = 'secret 7777'")
                val trace = decodingError(db).stackTraceToString()
                assertFalse(trace, trace.contains("7777"))
            }
        }
    }

    @Test
    fun readingLeavesRowsAndTypesUnchanged() {
        for (file in listOf(FRESH, LONG_UPGRADED, NATIVE_WRITTEN)) {
            withCopy(file) { db, copy ->
                val before = db.rawRows()
                db.records()
                assertEquals(file, before, db.rawRows())
                assertArrayEquals(file, contractDb(file).readBytes(), copy.readBytes())
            }
        }
    }

    private fun Boolean.toStored(): Long = if (this) 1L else 0L
}
