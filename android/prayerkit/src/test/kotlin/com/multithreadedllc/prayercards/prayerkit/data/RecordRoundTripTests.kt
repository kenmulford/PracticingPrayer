package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.contractDb
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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

private val castColumns = listOf("NotifyHour", "NotifyMinute")

private fun <T> withCopy(file: String, body: (SQLiteConnection, File) -> T): T =
    withContractCopy(file) { copy -> BundledSQLiteDriver().open(copy.path).use { body(it, copy) } }

private fun <T> SQLiteConnection.rows(table: String, read: (SQLiteStatement) -> T): List<T> =
    prepare("SELECT * FROM $table ORDER BY Id").use { statement ->
        buildList { while (statement.step()) add(read(statement)) }
    }

private fun SQLiteConnection.records() = rows(TABLE, ::PrayerRequestRecord)

/** Each column with its storage class, read without the code under test. */
private fun SQLiteConnection.rawRows(table: String = TABLE): List<Map<String, Pair<Int, Any?>>> = rows(table) { statement ->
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
private fun SQLiteConnection.dropConstraints(table: String = TABLE) {
    execSQL("ALTER TABLE $table RENAME TO Constrained")
    execSQL("CREATE TABLE $table AS SELECT * FROM Constrained")
}

/** `AnsweredAt` in a `TEXT` column, as an upgraded file can hold it, with one row. */
private fun SQLiteConnection.makeTextAnsweredAt() {
    execSQL("ALTER TABLE $TABLE RENAME TO Replaced")
    execSQL(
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
    execSQL(
        """
        INSERT INTO $TABLE (Id, PrayerCardId, Title, CanNotify, PrayerFrequency,
            IsAnswered, AnsweredAt, CreatedAt, UpdatedAt)
        VALUES (1, 1, 'Text ticks', 0, 0, 1, '638460882450000000', 638460882450000000, 638460882450000000)
        """,
    )
}

private fun decodingError(db: SQLiteConnection): RecordDecodingError =
    assertThrows(RecordDecodingError::class.java) { db.records() }

private val tableNames = listOf(
    "PrayerCard", "PrayerRequest", "PrayerTag", "PrayerCardTag",
    "PrayerInteraction", "UserColor", "CardBox",
)

private val recordTables: List<RecordTable<out DatabaseRecord>> = listOf(
    PrayerCardRecord, PrayerRequestRecord, PrayerTagRecord, PrayerCardTagRecord,
    PrayerInteractionRecord, UserColorRecord, CardBoxRecord,
)

private val freshCounts = listOf(1, 0, 1, 0, 0, 8, 2)
private val longUpgradedCounts = listOf(4, 7, 6, 2, 3, 8, 2)

private data class AllRecords(
    val cards: List<PrayerCardRecord>,
    val requests: List<PrayerRequestRecord>,
    val tags: List<PrayerTagRecord>,
    val cardTags: List<PrayerCardTagRecord>,
    val interactions: List<PrayerInteractionRecord>,
    val colors: List<UserColorRecord>,
    val boxes: List<CardBoxRecord>,
) {
    val lists: List<List<DatabaseRecord>>
        get() = listOf(cards, requests, tags, cardTags, interactions, colors, boxes)

    val counts: List<Int> get() = lists.map { it.size }

    fun update(db: SQLiteConnection) = lists.flatten().forEach { it.update(db) }

    fun insert(db: SQLiteConnection) = lists.flatten().forEach { it.insert(db) }

    companion object {
        fun fetch(db: SQLiteConnection) = AllRecords(
            cards = PrayerCardRecord.fetchAll(db).sortedBy { it.id },
            requests = PrayerRequestRecord.fetchAll(db).sortedBy { it.id },
            tags = PrayerTagRecord.fetchAll(db).sortedBy { it.id },
            cardTags = PrayerCardTagRecord.fetchAll(db).sortedBy { it.id },
            interactions = PrayerInteractionRecord.fetchAll(db).sortedBy { it.id },
            colors = UserColorRecord.fetchAll(db).sortedBy { it.id },
            boxes = CardBoxRecord.fetchAll(db).sortedBy { it.id },
        )
    }
}

private fun <T> withDatabase(file: String, body: (PrayerDatabase) -> T): T =
    withContractCopy(file) { copy -> PrayerDatabase(copy.path).use(body) }

private fun PrayerDatabase.allRecords(): AllRecords = read { AllRecords.fetch(it) }

private fun PrayerDatabase.allRawRows() = read { db -> tableNames.associateWith { db.rawRows(it) } }

private fun longUpgradedRecords(): AllRecords = withDatabase(LONG_UPGRADED) { it.allRecords() }

private fun emptyAllTables(db: SQLiteConnection) {
    for (table in tableNames) db.execSQL("DELETE FROM $table")
    db.execSQL("DELETE FROM sqlite_sequence")
}

private fun SQLiteConnection.single(sql: String): String =
    prepare(sql).use {
        it.step()
        it.getText(0)
    }

/** The columns each record maps, split by what a bad value in one of them throws. */
private class Shape(
    val table: String,
    val decode: (SQLiteStatement) -> DatabaseRecord,
    val requiredDates: List<String>,
    val required: List<String>,
    val optional: List<String>,
    val text: Set<String> = emptySet(),
    val optionalDates: List<String> = emptyList(),
    /** Columns that take any storage type, as the integer SQLite casts it to. */
    val cast: Set<String> = emptySet(),
)

private val shapes = listOf(
    Shape(
        table = "PrayerCard",
        decode = { PrayerCardRecord(it) },
        requiredDates = listOf("CreatedAt", "UpdatedAt"),
        required = listOf("Id", "Title"),
        optional = listOf(
            "CanNotify", "PrayerFrequency", "IsAnswered", "IsFavorite", "IsSystem", "IsImported",
            "ProtectionMode", "BoxId", "PreArchiveBoxId", "SystemKey",
        ),
        text = setOf("Title", "SystemKey"),
    ),
    Shape(
        table = "PrayerRequest",
        decode = { PrayerRequestRecord(it) },
        requiredDates = listOf("CreatedAt", "UpdatedAt"),
        required = listOf("Id", "PrayerCardId", "Title"),
        optional = listOf(
            "Details", "CanNotify", "PrayerFrequency", "IsAnswered", "NotifyHour", "NotifyMinute",
            "NotifyDayOfWeek", "NotifyDayOfMonth", "IsImported",
        ),
        text = setOf("Title", "Details"),
        optionalDates = listOf("AnsweredAt", "NotifyDate"),
        cast = setOf("NotifyHour", "NotifyMinute"),
    ),
    Shape(
        table = "PrayerTag",
        decode = { PrayerTagRecord(it) },
        requiredDates = listOf("CreatedAt", "UpdatedAt"),
        required = listOf("Id", "Name"),
        optional = listOf("Color", "IsSystem"),
        text = setOf("Name", "Color"),
    ),
    Shape(
        table = "PrayerCardTag",
        decode = { PrayerCardTagRecord(it) },
        requiredDates = listOf("CreatedAt"),
        required = listOf("Id", "PrayerCardId", "PrayerTagId"),
        optional = listOf("PrayerRequestId"),
    ),
    Shape(
        table = "PrayerInteraction",
        decode = { PrayerInteractionRecord(it) },
        requiredDates = listOf("InteractionAt", "CreatedAt", "UpdatedAt"),
        required = listOf("Id", "PrayerId", "InteractionType"),
        optional = emptyList(),
        text = setOf("InteractionType"),
    ),
    Shape(
        table = "UserColor",
        decode = { UserColorRecord(it) },
        requiredDates = listOf("CreatedAt"),
        required = listOf("Id", "HexValue"),
        optional = listOf("IsDefault"),
        text = setOf("HexValue"),
    ),
    Shape(
        table = "CardBox",
        decode = { CardBoxRecord(it) },
        requiredDates = listOf("CreatedAt", "UpdatedAt"),
        required = listOf("Id", "Name"),
        optional = listOf("IsSystem", "SystemKey", "SortOrder", "ProtectAllCards", "CardProtectionMode"),
        text = setOf("Name", "SystemKey"),
    ),
)

/** Decodes one row of a long-upgraded copy after [change], and returns what that threw. */
private fun Shape.errorAfter(change: String): RecordDecodingError = withCopy(LONG_UPGRADED) { db, _ ->
    db.dropConstraints(table)
    db.execSQL(change)
    assertThrows("$table: $change", RecordDecodingError::class.java) {
        db.prepare("SELECT * FROM $table").use<SQLiteStatement, DatabaseRecord> {
            it.step()
            decode(it)
        }
    }
}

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
        val actual = withDatabase(NATIVE_WRITTEN) { it.allRecords() }
        assertEquals(longUpgradedRecords(), actual)
    }

    @Test
    fun everyRowDecodes() {
        for ((file, counts) in listOf(FRESH to freshCounts, LONG_UPGRADED to longUpgradedCounts)) {
            withDatabase(file) { assertEquals(file, counts, it.allRecords().counts) }
        }
    }

    @Test
    fun writeBackLeavesRowsEqual() {
        for (file in listOf(FRESH, LONG_UPGRADED)) {
            withDatabase(file) { database ->
                val before = database.allRawRows()
                val decoded = database.allRecords()
                database.write { decoded.update(it) }
                assertEquals(file, before, database.allRawRows())
                assertEquals(file, decoded, database.allRecords())
            }
        }
    }

    @Test
    fun textAnsweredAtKeepsTextStorage() = withDatabase(FRESH) { database ->
        database.write { it.makeTextAnsweredAt() }
        val decoded = database.read { PrayerRequestRecord.fetchAll(it) }
        assertEquals(638_460_882_450_000_000L, decoded.single().answeredAtTicks)

        database.write { db -> decoded.forEach { it.update(db) } }

        val stored = database.read { it.rawRows().single().getValue("AnsweredAt") }
        assertEquals(SQLITE_DATA_TEXT to "638460882450000000", stored)
        assertEquals(decoded, database.read { PrayerRequestRecord.fetchAll(it) })
    }

    @Test
    fun emptyTablesDecodeToEmpty() = withDatabase(FRESH) { database ->
        database.write { emptyAllTables(it) }
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 0), database.allRecords().counts)
    }

    @Test
    fun unknownPrayerFrequencyThrows() = withDatabase(LONG_UPGRADED) { database ->
        database.write {
            it.execSQL("UPDATE PrayerCard SET PrayerFrequency = 99 WHERE Id = (SELECT MIN(Id) FROM PrayerCard)")
        }
        val error = assertThrows(RecordDecodingError::class.java) {
            database.read { PrayerCardRecord.fetchAll(it) }
        }
        assertEquals(RecordDecodingError.UnknownEnumValue("PrayerCard", "PrayerFrequency", 99), error)
    }

    @Test
    fun unknownCardProtectionModeThrows() = withDatabase(LONG_UPGRADED) { database ->
        database.write {
            it.execSQL("UPDATE CardBox SET CardProtectionMode = 7 WHERE Id = (SELECT MIN(Id) FROM CardBox)")
            it.execSQL("UPDATE PrayerCard SET ProtectionMode = 3 WHERE Id = (SELECT MIN(Id) FROM PrayerCard)")
        }
        val box = assertThrows(RecordDecodingError::class.java) { database.read { CardBoxRecord.fetchAll(it) } }
        val card = assertThrows(RecordDecodingError::class.java) { database.read { PrayerCardRecord.fetchAll(it) } }
        assertEquals(RecordDecodingError.UnknownEnumValue("CardBox", "CardProtectionMode", 7), box)
        assertEquals(RecordDecodingError.UnknownEnumValue("PrayerCard", "ProtectionMode", 3), card)
    }

    @Test
    fun cardProtectionModeKeepsItsStoredNumbers() {
        assertEquals(
            mapOf(
                CardProtectionMode.Unprotected to 0L,
                CardProtectionMode.LockedVisible to 1L,
                CardProtectionMode.Hidden to 2L,
            ),
            CardProtectionMode.entries.associateWith { it.rawValue },
        )
    }

    @Test
    fun unmappedColumnUntouchedOnWrite() = withDatabase(LONG_UPGRADED) { database ->
        database.write { db ->
            for (table in tableNames) {
                db.execSQL("ALTER TABLE $table ADD COLUMN FutureColumn TEXT")
                db.execSQL("UPDATE $table SET FutureColumn = 'kept'")
            }
        }
        val records = database.allRecords()

        database.write { records.update(it) }

        for ((table, rows) in database.allRawRows()) {
            assertTrue(table, rows.isNotEmpty())
            assertTrue(table, rows.all { it.getValue("FutureColumn").second == "kept" })
        }
    }

    @Test
    fun writeBackKeepsUserVersionAndJournal() {
        for (file in listOf(FRESH, LONG_UPGRADED)) {
            withCopy(file) { probe, copy ->
                probe.execSQL("PRAGMA user_version = 7")
                PrayerDatabase(copy.path).use { database ->
                    val records = database.allRecords()
                    database.write { records.update(it) }
                    assertEquals(file, "7", database.read { it.single("PRAGMA user_version") })
                    assertEquals(file, "delete", database.read { it.single("PRAGMA journal_mode") })
                }
            }
        }
    }

    @Test
    fun nativeWriteMatchesLongUpgraded() {
        val expected = longUpgradedRecords()
        withDatabase(FRESH) { database ->
            database.write { db ->
                emptyAllTables(db)
                expected.insert(db)
            }
            assertEquals(expected, database.allRecords())
        }
    }

    @Test
    fun writeNativeContractDb() {
        assumeTrue(System.getenv("PRAYERKIT_WRITE_CONTRACT_DB") == "1")
        val expected = longUpgradedRecords()
        val target = contractDb(NATIVE_WRITTEN)
        withContractCopy(FRESH) { work ->
            PrayerDatabase(work.path).use { database ->
                database.write { db ->
                    emptyAllTables(db)
                    expected.insert(db)
                }
            }
            work.copyTo(target, overwrite = true)
        }
        assertFalse(File(target.path + "-journal").exists())
    }

    @Test
    fun nullColumnsReadAndWriteBackAsSwiftDoes() = withCopy(LONG_UPGRADED) { db, _ ->
        val zeros = mapOf(
            "PrayerCard" to listOf("CanNotify", "PrayerFrequency", "IsAnswered", "IsFavorite"),
            "PrayerRequest" to listOf("CanNotify", "PrayerFrequency", "IsAnswered"),
            "UserColor" to listOf("IsDefault"),
            "CardBox" to listOf("IsSystem", "SortOrder", "ProtectAllCards", "CardProtectionMode"),
        )
        val nulls = mapOf(
            "PrayerCard" to listOf(
                "IsSystem", "IsImported", "ProtectionMode", "BoxId", "PreArchiveBoxId", "SystemKey",
            ),
            "PrayerTag" to listOf("Color", "IsSystem"),
            "PrayerCardTag" to listOf("PrayerRequestId"),
            "CardBox" to listOf("SystemKey"),
        )
        for (table in tableNames) {
            // Without its constraints a copied table takes the NULLs, and the next table needs the name.
            db.dropConstraints(table)
            db.execSQL("ALTER TABLE Constrained RENAME TO Original$table")
            val columns = zeros[table].orEmpty() + nulls[table].orEmpty()
            for (column in columns) db.execSQL("UPDATE $table SET $column = NULL")
        }

        val records = AllRecords.fetch(db)

        for (card in records.cards) {
            assertFalse(card.canNotify)
            assertFalse(card.isAnswered)
            assertFalse(card.isFavorite)
            assertEquals(PrayerFrequency.OneTime, card.prayerFrequency)
            assertNull(card.isSystem)
            assertNull(card.isImported)
            assertNull(card.protectionMode)
            assertNull(card.boxId)
            assertNull(card.preArchiveBoxId)
            assertNull(card.systemKey)
        }
        for (tag in records.tags) {
            assertNull(tag.color)
            assertNull(tag.isSystem)
        }
        for (cardTag in records.cardTags) assertNull(cardTag.prayerRequestId)
        for (color in records.colors) assertFalse(color.isDefault)
        for (box in records.boxes) {
            assertFalse(box.isSystem)
            assertFalse(box.protectAllCards)
            assertEquals(0L, box.sortOrder)
            assertEquals(CardProtectionMode.Unprotected, box.cardProtectionMode)
            assertNull(box.systemKey)
        }

        records.update(db)

        for (table in tableNames) {
            for (row in db.rawRows(table)) {
                for (column in zeros[table].orEmpty()) {
                    assertEquals("$table.$column", SQLITE_DATA_INTEGER to 0L, row.getValue(column))
                }
                for (column in nulls[table].orEmpty()) {
                    assertEquals("$table.$column", SQLITE_DATA_NULL to null, row.getValue(column))
                }
            }
        }
    }

    @Test
    fun everyTableRejectsABadDateColumn() {
        for (shape in shapes) {
            for (column in shape.requiredDates + shape.optionalDates) {
                val expected = RecordDecodingError.InvalidDate(shape.table, column)
                assertEquals(expected, shape.errorAfter("ALTER TABLE ${shape.table} RENAME COLUMN $column TO Renamed"))
                for (value in listOf("'secret 7777'", "1.5")) {
                    val error = shape.errorAfter("UPDATE ${shape.table} SET $column = $value")
                    assertEquals(expected, error)
                    assertFalse(error.stackTraceToString().contains("7777"))
                }
            }
            for (column in shape.requiredDates) {
                assertEquals(
                    RecordDecodingError.InvalidDate(shape.table, column),
                    shape.errorAfter("UPDATE ${shape.table} SET $column = NULL"),
                )
            }
        }
    }

    @Test
    fun everyTableRejectsABadColumn() {
        for (shape in shapes) {
            for (column in shape.required) {
                assertEquals(
                    RecordDecodingError.InvalidValue(shape.table, column),
                    shape.errorAfter("UPDATE ${shape.table} SET $column = NULL"),
                )
            }
            for (column in shape.required + shape.optional) {
                val expected = RecordDecodingError.InvalidValue(shape.table, column)
                assertEquals(expected, shape.errorAfter("ALTER TABLE ${shape.table} RENAME COLUMN $column TO Renamed"))
                if (column in shape.cast) continue
                // A text column turns a number into text, so only a BLOB is another storage type there.
                val values = if (column in shape.text) listOf("x'37373737'") else listOf("'secret 7777'", "1.5", "x'01'")
                for (value in values) {
                    val error = shape.errorAfter("UPDATE ${shape.table} SET $column = $value")
                    assertEquals(expected, error)
                    assertFalse(error.stackTraceToString().contains("7777"))
                }
            }
        }
    }

    @Test
    fun updateOfAMissingIdThrowsAndInsertsNothing() = withCopy(LONG_UPGRADED) { db, _ ->
        val records = AllRecords.fetch(db)
        for (table in tableNames) db.execSQL("DELETE FROM $table")

        for ((table, list) in tableNames.zip(records.lists)) {
            val error = assertThrows(RecordError.RecordNotFound::class.java) { list.first().update(db) }
            assertEquals(table, error.table)
            assertEquals(table, emptyList<Any>(), db.rawRows(table))
        }
    }

    @Test
    fun fetchAndDeleteFindARowByItsId() = withCopy(LONG_UPGRADED) { db, _ ->
        for (table in recordTables) {
            val name = table.databaseTableName
            val first = table.fetchAll(db).minBy { it.id }
            val count = db.rawRows(name).size
            assertEquals(name, first, table.fetch(db, first.id))
            assertNull(name, table.fetch(db, 999_999))
            assertFalse(name, table.delete(db, 999_999))
            assertEquals(name, count, db.rawRows(name).size)
            assertTrue(name, table.delete(db, first.id))
            assertNull(name, table.fetch(db, first.id))
            assertEquals(name, count - 1, db.rawRows(name).size)
        }
    }

    @Test
    fun lastInsertedRowIdIsTheNewRowsId() = withCopy(LONG_UPGRADED) { db, _ ->
        db.execSQL("INSERT INTO UserColor (HexValue, IsDefault, CreatedAt) VALUES ('#123456', 0, 1)")
        val added = UserColorRecord.fetch(db, lastInsertedRowId(db))
        assertEquals("#123456", added?.hexValue)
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
    fun textInAReminderTimeReadsAsTheNumberSQLiteCastsItTo() {
        val cases = listOf("'noon'" to 0L, "'12 noon'" to 12L, "1.5" to 1L, "x'39'" to 9L)
        for (column in castColumns) {
            for ((value, number) in cases) {
                withCopy(LONG_UPGRADED) { db, _ ->
                    db.dropConstraints()
                    db.execSQL("UPDATE $TABLE SET $column = $value")
                    for (record in db.records()) {
                        val read = if (column == "NotifyHour") record.notifyHour else record.notifyMinute
                        assertEquals("$column = $value", number, read)
                    }
                }
            }
        }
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
        db.makeTextAnsweredAt()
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
        for (column in otherColumns - castColumns) {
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
        for (column in listOf("NotifyDayOfWeek", "CreatedAt")) {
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
