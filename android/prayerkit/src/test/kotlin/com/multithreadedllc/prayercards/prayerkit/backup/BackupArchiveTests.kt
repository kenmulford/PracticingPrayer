package com.multithreadedllc.prayercards.prayerkit.backup

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.backupFile
import com.multithreadedllc.prayercards.prayerkit.cardTitles
import com.multithreadedllc.prayercards.prayerkit.contractDb
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.keptNames
import com.multithreadedllc.prayercards.prayerkit.legacySchema
import com.multithreadedllc.prayercards.prayerkit.names
import com.multithreadedllc.prayercards.prayerkit.rows
import com.multithreadedllc.prayercards.prayerkit.texts
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabaseError
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private fun le16(data: ByteArray, at: Int): Int =
    (data[at].toInt() and 0xFF) or ((data[at + 1].toInt() and 0xFF) shl 8)

private fun le32(data: ByteArray, at: Int): Int = le16(data, at) or (le16(data, at + 2) shl 16)

private fun put16(data: ByteArray, at: Int, value: Int) {
    for (shift in 0..1) data[at + shift] = (value shr (8 * shift)).toByte()
}

private fun put32(data: ByteArray, at: Int, value: Long) {
    for (shift in 0..3) data[at + shift] = (value shr (8 * shift)).toByte()
}

/** Offsets of each central-directory header in an archive with no extra fields and no comments. */
private fun centralHeaders(data: ByteArray): List<Int> {
    var cursor = le32(data, data.size - 22 + 16)
    return List(le16(data, data.size - 22 + 10)) {
        cursor.also { cursor += 46 + le16(data, cursor + 28) }
    }
}

private fun patched(data: ByteArray, edit: (ByteArray) -> Unit): ByteArray = data.copyOf().also(edit)

private fun assertInvalid(
    data: ByteArray,
    message: String = "",
    maxEntryBytes: Int = BackupArchive.maxEntryBytes,
) {
    assertThrows(message, BackupArchiveError.InvalidBackup::class.java) {
        BackupArchive.entries(data, maxEntryBytes)
    }
}

private val copyNames = listOf("", "-journal", "-wal", "-shm").map { "prayer_app_restore.db$it" }
private const val ORIGINAL_TITLE = "Original card"
private val keptBackup = "kept".encodeToByteArray()
private const val plantedTrigger =
    "CREATE TRIGGER planted AFTER INSERT ON PrayerCard BEGIN DELETE FROM PrayerRequest; END"
private const val plantedView = "CREATE VIEW planted AS SELECT * FROM PrayerCard"
private val sevenTables = listOf(
    "PrayerCard", "PrayerRequest", "PrayerTag", "PrayerCardTag", "PrayerInteraction", "UserColor", "CardBox",
)

private class ForcedFailure : Exception()

private fun protectedPayload(prayerId: Long = 900, title: String = "Protected card"): ConfidentialExportPayload {
    val ticks = 638_000_000_000_000_000
    return ConfidentialExportPayload(
        cards = listOf(
            PrayerCardRecord(
                id = 900, title = title, canNotify = false, prayerFrequency = PrayerFrequency.Daily,
                isAnswered = false, isFavorite = false, isSystem = false, isImported = false,
                protectionMode = CardProtectionMode.LockedVisible, boxId = 0, preArchiveBoxId = null,
                systemKey = null, createdAtTicks = ticks, updatedAtTicks = ticks,
            ),
        ),
        prayers = listOf(
            PrayerRequestRecord(
                id = prayerId, prayerCardId = 900, title = "Protected prayer", details = null, canNotify = false,
                prayerFrequency = PrayerFrequency.Daily, isAnswered = false, answeredAtTicks = null,
                notifyHour = 9, notifyMinute = 0, notifyDayOfWeek = -1, notifyDayOfMonth = -1,
                notifyDateTicks = null, isImported = false, createdAtTicks = ticks, updatedAtTicks = ticks,
            ),
        ),
        interactions = listOf(
            PrayerInteractionRecord(
                id = 900, prayerId = prayerId, interactionType = "Prayed", interactionAtTicks = ticks,
                createdAtTicks = ticks, updatedAtTicks = ticks,
            ),
        ),
        tagJunctions = listOf(
            PrayerCardTagRecord(
                id = 900, prayerCardId = 0, prayerTagId = 1, prayerRequestId = prayerId, createdAtTicks = ticks,
            ),
        ),
    )
}

private fun everyRow(file: File): List<List<List<String?>>> =
    BundledSQLiteDriver().open(file.path).use { db -> sevenTables.map { db.rows("SELECT * FROM $it ORDER BY Id") } }

/** A rename that fails for the files that [fails] picks, as a file that cannot be moved does. */
private fun renameExcept(fails: (from: File, to: File) -> Boolean): (File, File) -> Boolean =
    { from, to -> !fails(from, to) && from.renameTo(to) }

private fun number(file: File, sql: String): Long = rows(file, sql) { it.getLong(0) }.single()

private fun cardsAndPrayers(file: File): List<List<Pair<Long, String>>> =
    listOf("PrayerCard", "PrayerRequest").map { table ->
        rows(file, "SELECT Id, Title FROM $table ORDER BY Id") { it.getLong(0) to it.getText(1) }
    }

/** Stops the database from growing, so the next write that needs a new page fails with `SQLITE_FULL`. */
private fun capPages(database: PrayerDatabase) = database.read { db ->
    val pages = db.prepare("PRAGMA page_count").use {
        it.step()
        it.getLong(0)
    }
    db.execSQL("PRAGMA max_page_count = $pages")
}

class BackupArchiveTests {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = LocalDateTime.of(2026, 10, 28, 23, 59)
    private val sample = ByteArray(400) { (it % 251).toByte() }

    private fun databaseCopy(): File = contractDb("long-upgraded.db").copyTo(File(folder.root, "live.db"))

    private fun archiveOf(vararg entries: Pair<String, ByteArray>) = BackupArchive.archive(entries.toList())

    private fun written(name: String, bytes: ByteArray): File = File(folder.root, name).apply { writeBytes(bytes) }

    private fun assertRejectedFile(file: File) {
        assertThrows(file.name, BackupArchiveError.InvalidBackup::class.java) { BackupArchive.inspect(file) }
    }

    @Test
    fun exportWritesDatabaseOnlyArchive() {
        val source = databaseCopy()
        val exports = folder.newFolder("exports")

        assertEquals("practicing_prayer_2026-10-28.pcrd", BackupArchive.fileName(now))
        val file = BackupArchive.export(source, null, exports, now)

        assertEquals(File(exports, "practicing_prayer_2026-10-28.pcrd"), file)
        val entries = BackupArchive.entries(file.readBytes())
        assertEquals(setOf("prayer_app.db"), entries.keys)
        assertArrayEquals(source.readBytes(), entries.getValue("prayer_app.db"))
    }

    @Test
    fun exportCreatesTheMissingFolder() {
        val exports = File(folder.root, "cache/exports")

        val file = BackupArchive.export(databaseCopy(), null, exports)

        assertEquals(exports, file.parentFile)
        assertTrue(file.isFile)
    }

    @Test
    fun exportIncludesConfidentialEntry() {
        val payload = ByteArray(300) { (it % 251).toByte() }

        val file = BackupArchive.export(databaseCopy(), payload, folder.newFolder("exports"), now)

        val entries = BackupArchive.entries(file.readBytes())
        assertArrayEquals(payload, entries.getValue("confidential.enc"))
        assertTrue("prayer_app.db" in entries)
    }

    @Test
    fun exportRemovesStalePcrdFiles() {
        val exports = folder.newFolder("exports")
        for (name in listOf(
            "old.pcrd",
            BackupArchive.fileName(now),
            "practicing_prayer_2026-10-27.pcrd.tmp",
            "keep.txt",
            "keep.pcrd.bak",
            "keep.tmp",
        )) {
            File(exports, name).writeBytes(byteArrayOf(1))
        }
        val outside = folder.newFile("outside.pcrd")

        val file = BackupArchive.export(databaseCopy(), null, exports, now)

        assertEquals(setOf(file.name, "keep.txt", "keep.pcrd.bak", "keep.tmp"), names(exports))
        assertTrue(outside.exists())
        assertEquals(setOf("prayer_app.db"), BackupArchive.entries(file).keys)
    }

    @Test
    fun theNameUsesWesternDigitsAndTheGregorianYearUnderEveryLocale() {
        val before = Locale.getDefault()
        try {
            for (tag in listOf("ar-EG", "th-TH", "th-TH-u-ca-buddhist-nu-thai", "fa-IR", "en-US")) {
                Locale.setDefault(Locale.forLanguageTag(tag))
                assertEquals(
                    tag,
                    "practicing_prayer_2026-01-02.pcrd",
                    BackupArchive.fileName(LocalDateTime.of(2026, 1, 2, 0, 0)),
                )
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun exportThrowsAndLeavesNoArchiveWhenTheDatabaseCannotBeRead() {
        val locked = databaseCopy()
        assertTrue(locked.setReadable(false))
        try {
            val sources = listOf(File(folder.root, "missing.db"), folder.newFolder("directory.db"), locked)
            for (source in sources) {
                val exports = folder.newFolder("exports-${source.name}")
                File(exports, "old.pcrd").writeBytes(byteArrayOf(1))

                assertThrows(source.name, IOException::class.java) {
                    BackupArchive.export(source, null, exports, now)
                }

                assertEquals(source.name, emptySet<String>(), names(exports))
            }
        } finally {
            locked.setReadable(true)
        }
    }

    @Test
    fun exportThrowsWhenTheFolderCannotBeCreated() {
        val source = databaseCopy()
        val taken = folder.newFile("exports").apply { writeText("not a folder") }

        assertThrows(IOException::class.java) { BackupArchive.export(source, null, taken, now) }
        assertThrows(IOException::class.java) { BackupArchive.export(source, null, File(taken, "inside"), now) }

        assertEquals("not a folder", taken.readText())
    }

    @Test
    fun aFailedWriteLeavesNoArchive() {
        val source = databaseCopy()
        val exports = folder.newFolder("exports")
        assertTrue(exports.setWritable(false))
        try {
            assertThrows(IOException::class.java) { BackupArchive.export(source, null, exports, now) }

            assertEquals(emptySet<String>(), names(exports))
        } finally {
            exports.setWritable(true)
        }
    }

    @Test
    fun aFailedRenameLeavesNoTemporaryFile() {
        val destination = folder.newFolder("taken.pcrd")
        File(destination, "child").writeText("x")

        assertThrows(IOException::class.java) { BackupArchive.writeWhole(byteArrayOf(1), destination) }

        assertEquals(setOf("taken.pcrd"), names(folder.root))
        assertEquals(setOf("child"), names(destination))
    }

    @Test
    fun everyEntryIsDeflatedAndReadsBack() {
        val items = listOf("prayer_app.db" to sample, "confidential.enc" to ByteArray(0))
        val file = written("written.pcrd", BackupArchive.archive(items))

        ZipFile(file).use { zip ->
            assertEquals(items.map { it.first }, zip.entries().asSequence().map { it.name }.toList())
            for ((name, data) in items) {
                val entry = zip.getEntry(name)
                assertEquals(name, ZipEntry.DEFLATED, entry.method)
                assertArrayEquals(name, data, zip.getInputStream(entry).use { it.readBytes() })
            }
        }
        val read = BackupArchive.entries(file.readBytes())
        assertEquals(items.map { it.first }.toSet(), read.keys)
        for ((name, data) in items) assertArrayEquals(name, data, read.getValue(name))
    }

    @Test
    fun readsStoredEntries() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val entry = ZipEntry("prayer_app.db")
            entry.method = ZipEntry.STORED
            entry.size = sample.size.toLong()
            entry.crc = CRC32().apply { update(sample) }.value
            zip.putNextEntry(entry)
            zip.write(sample)
            zip.closeEntry()
        }

        assertArrayEquals(sample, BackupArchive.entries(out.toByteArray()).getValue("prayer_app.db"))
    }

    @Test
    fun theContractArchivesOpen() {
        for (name in listOf("maui-made.pcrd", "native-made.pcrd")) {
            val copy = backupFile(name).copyTo(File(folder.root, name))

            val entries = BackupArchive.entries(copy)

            assertEquals(name, setOf("prayer_app.db"), entries.keys)
            assertArrayEquals(
                name,
                "SQLite format 3\u0000".encodeToByteArray(),
                entries.getValue("prayer_app.db").copyOf(16),
            )
            assertNull(name, BackupArchive.inspect(copy).confidentialPayload)
        }
    }

    @Test
    fun inspectRejectsNonZip() {
        assertRejectedFile(written("not-a-backup.pcrd", "not a backup".encodeToByteArray()))
        assertRejectedFile(written("text.pcrd", "not a zip at all, just a longer text".encodeToByteArray()))
    }

    @Test
    fun inspectRejectsAMissingUnreadableOrShortFile() {
        assertRejectedFile(File(folder.root, "missing.pcrd"))
        assertRejectedFile(folder.newFolder("directory.pcrd"))
        assertRejectedFile(written("short.pcrd", archiveOf().copyOf(21)))
        val locked = written("locked.pcrd", archiveOf("prayer_app.db" to sample))
        assertTrue(locked.setReadable(false))
        try {
            assertRejectedFile(locked)
        } finally {
            locked.setReadable(true)
        }
    }

    @Test
    fun inspectRejectsZipWithoutDatabaseEntry() {
        assertRejectedFile(written("no-db.pcrd", archiveOf("confidential.enc" to "sealed".encodeToByteArray())))
        assertRejectedFile(written("empty.pcrd", archiveOf()))
    }

    @Test
    fun inspectReturnsConfidentialPayload() {
        val payload = "sealed-bytes".encodeToByteArray()
        val file = BackupArchive.export(databaseCopy(), payload, folder.newFolder("exports"), now)

        assertArrayEquals(payload, BackupArchive.inspect(file).confidentialPayload)
    }

    @Test
    fun inspectWritesNoFileAndOpensNoDatabase() {
        // The database entry is no database, so opening it would fail.
        val file = written("plain.pcrd", archiveOf("prayer_app.db" to sample))
        val bytes = file.readBytes()

        assertNull(BackupArchive.inspect(file).confidentialPayload)

        assertEquals(setOf("plain.pcrd"), names(folder.root))
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test
    fun inspectRejectsAFileTooLargeForMemory() {
        val file = File(folder.root, "huge.pcrd")
        RandomAccessFile(file, "rw").use { it.setLength(Int.MAX_VALUE + 2L) }

        assertRejectedFile(file)
    }

    @Test
    fun rejectsEntryAboveLimit() {
        val data = archiveOf("prayer_app.db" to ByteArray(64) { 7 })

        assertInvalid(data, maxEntryBytes = 10)

        assertArrayEquals(ByteArray(64) { 7 }, BackupArchive.entries(data)["prayer_app.db"])
        assertEquals(256 * 1024 * 1024, BackupArchive.maxEntryBytes)
        val only = centralHeaders(data)[0]
        assertInvalid(patched(data) { put32(it, only + 24, BackupArchive.maxEntryBytes + 1L) })
    }

    @Test
    fun entriesIgnoresUnexpectedNames() {
        val data = archiveOf(
            "junk.bin" to ByteArray(100) { 1 },
            "prayer_app.db" to ByteArray(64) { 2 },
            "confidential.enc" to ByteArray(32) { 3 },
            "zzz.txt" to ByteArray(10) { 4 },
        )

        val entries = BackupArchive.entries(data)

        assertEquals(setOf("prayer_app.db", "confidential.enc"), entries.keys)
        assertArrayEquals(ByteArray(64) { 2 }, entries["prayer_app.db"])
    }

    @Test
    fun anUnexpectedEntryIsNeverInflatedButItsHeadersAreChecked() {
        val data = archiveOf("junk.bin" to sample, "prayer_app.db" to sample)
        val junk = centralHeaders(data)[0]
        val junkData = 30 + "junk.bin".length
        val damaged = patched(data) {
            it[junkData] = 0x07
            put32(it, junk + 16, 0)
            put32(it, junk + 24, Int.MAX_VALUE.toLong())
        }

        assertEquals(setOf("prayer_app.db"), BackupArchive.entries(damaged).keys)

        assertInvalid(patched(data) { put16(it, junk + 8, le16(it, junk + 8) or 1) })
        assertInvalid(patched(data) { put16(it, junk + 10, 12) })
        assertInvalid(patched(data) { it[30] = 'q'.code.toByte() })
    }

    @Test
    fun rejectsMoreThanSixteenEntries() {
        fun withExtras(count: Int) = BackupArchive.archive(
            listOf("prayer_app.db" to byteArrayOf(9)) +
                (0 until count).map { "extra$it.txt" to byteArrayOf(it.toByte()) },
        )

        assertInvalid(withExtras(16))

        assertTrue("prayer_app.db" in BackupArchive.entries(withExtras(15)))
    }

    @Test
    fun rejectsLocalNameThatDiffersFromCentralName() {
        val data = archiveOf("prayer_app.db" to ByteArray(64) { 5 })

        assertInvalid(patched(data) { it[30] = 'q'.code.toByte() })
    }

    @Test
    fun rejectsALocalNameOfAnotherLength() {
        val data = archiveOf("prayer_app.db" to sample)

        assertInvalid(patched(data) { put16(it, 26, "prayer_app.db".length - 1) })
    }

    @Test
    fun rejectsTwoEntriesWithTheSameName() {
        val data = archiveOf("prayer_app.db" to sample, "prayer_app.dc" to sample)
        val second = centralHeaders(data)[1]
        val lastLetter = "prayer_app.db".length - 1

        assertInvalid(
            patched(data) {
                it[second + 46 + lastLetter] = 'b'.code.toByte()
                it[le32(it, second + 42) + 30 + lastLetter] = 'b'.code.toByte()
            },
        )
    }

    @Test
    fun rejectsANameThatIsNotUtf8() {
        val data = archiveOf("prayer_app.db" to sample, "junk.bin" to sample)
        val junk = centralHeaders(data)[1]

        assertInvalid(
            patched(data) {
                it[junk + 46] = 0xFF.toByte()
                it[le32(it, junk + 42) + 30] = 0xFF.toByte()
            },
        )
    }

    @Test
    fun rejectsEntryRangesThatOverlap() {
        val data = archiveOf("prayer_app.db" to sample, "confidential.enc" to ByteArray(200) { 1 })
        val first = centralHeaders(data)[0]

        assertInvalid(patched(data) { put32(it, first + 20, le32(it, first + 20) + 40L) })
    }

    @Test
    fun rejectsEntryRangeThatReachesCentralDirectory() {
        val data = archiveOf("prayer_app.db" to sample)
        val only = centralHeaders(data)[0]

        // 16 bytes of data descriptor sit between the data and the central directory.
        assertInvalid(patched(data) { put32(it, only + 20, le32(it, only + 20) + 26L) })
    }

    @Test
    fun rejectsTheEncryptedFlagAndOtherMethods() {
        val data = archiveOf("prayer_app.db" to sample)
        val only = centralHeaders(data)[0]

        assertInvalid(patched(data) { put16(it, only + 8, le16(it, only + 8) or 1) })
        for (method in listOf(1, 9, 12, 99)) {
            assertInvalid(patched(data) { put16(it, only + 10, method) }, "method $method")
        }
    }

    @Test
    fun rejectsZip64Markers() {
        val data = archiveOf("prayer_app.db" to sample)
        val only = centralHeaders(data)[0]
        val end = data.size - 22

        assertInvalid(patched(data) { put16(it, end + 10, 0xFFFF) }, "count")
        assertInvalid(patched(data) { put32(it, end + 12, 0xFFFFFFFF) }, "central size")
        assertInvalid(patched(data) { put32(it, end + 16, 0xFFFFFFFF) }, "central offset")
        assertInvalid(patched(data) { put32(it, only + 20, 0xFFFFFFFF) }, "compressed size")
        assertInvalid(patched(data) { put32(it, only + 24, 0xFFFFFFFF) }, "size")
        assertInvalid(patched(data) { put32(it, only + 42, 0xFFFFFFFF) }, "local offset")
    }

    @Test
    fun rejectsAWrongChecksumSizeOrDeflateStream() {
        val data = archiveOf("prayer_app.db" to sample)
        val only = centralHeaders(data)[0]
        val start = 30 + "prayer_app.db".length

        assertInvalid(patched(data) { it[only + 16] = (it[only + 16] + 1).toByte() }, "crc")
        assertInvalid(patched(data) { put32(it, only + 24, sample.size - 1L) }, "smaller")
        assertInvalid(patched(data) { put32(it, only + 24, sample.size + 1L) }, "larger")
        assertInvalid(patched(data) { put32(it, only + 24, 0) }, "none")
        assertInvalid(patched(data) { put32(it, only + 20, le32(it, only + 20) / 2L) }, "truncated")
        assertInvalid(patched(data) { put32(it, only + 20, 0) }, "no data")
        // Block type 3 is reserved.
        assertInvalid(patched(data) { it[start] = 0x07 }, "damaged")
    }

    @Test
    fun rejectsNumbersThatPointOutsideTheFile() {
        val data = archiveOf("prayer_app.db" to sample, "confidential.enc" to sample)
        val first = centralHeaders(data)[0]
        val end = data.size - 22
        val wide = listOf(end + 12, end + 16, first + 20, first + 24, first + 42)
        val narrow = listOf(end + 10, first + 28, first + 30, first + 32, 26, 28)

        for (at in wide) {
            for (value in listOf(data.size.toLong(), 0x7FFFFFFFL, 0x80000000L, 0xFFFFFFFEL)) {
                assertInvalid(patched(data) { put32(it, at, value) }, "$at = $value", Int.MAX_VALUE)
            }
        }
        for (at in narrow) {
            assertInvalid(patched(data) { put16(it, at, 0xFFFE) }, "$at")
        }
    }

    @Test
    fun keepsRunningTotalOfInflatedBytes() {
        val data = archiveOf("prayer_app.db" to ByteArray(600) { 1 }, "confidential.enc" to ByteArray(600) { 2 })

        assertInvalid(data, maxEntryBytes = 1000)

        assertEquals(2, BackupArchive.entries(data, maxEntryBytes = 1200).size)
    }

    @Test
    fun bombEntryUnderDeclaredCapIsRejected() {
        val data = archiveOf("prayer_app.db" to ByteArray(8 * 1_048_576))
        assertTrue(data.size < 100_000)
        val only = centralHeaders(data)[0]

        assertInvalid(patched(data) { put32(it, only + 24, 1000) }, maxEntryBytes = 1_048_576)
    }

    @Test
    fun opensAnArchiveThatEndsWithAComment() {
        val data = archiveOf("prayer_app.db" to sample)

        for (length in listOf(1, 65_535)) {
            val commented = data + ByteArray(length) { 'c'.code.toByte() }
            put16(commented, data.size - 2, length)

            assertArrayEquals("$length", sample, BackupArchive.entries(commented)["prayer_app.db"])
        }
    }

    private fun prepare(
        archive: File,
        current: File,
        confidential: ConfidentialExportPayload? = null,
        availableBytes: Long = Long.MAX_VALUE,
    ) = BackupArchive.prepare(archive, current, confidential, availableBytes)

    private fun currentDatabase(directory: File = folder.root, leftover: Boolean = true): File {
        val current = contractDb("fresh-install.db").copyTo(File(directory, "prayer_app.db"))
        execute(current, "UPDATE PrayerCard SET Title = '$ORIGINAL_TITLE'")
        if (leftover) File(directory, "prayer_app_backup.tmp").writeBytes(keptBackup)
        return current
    }

    /** A closed copy where the prepare step leaves it, changed by [sql]. */
    private fun preparedCopy(vararg sql: String): File {
        val copy = contractDb("long-upgraded.db").copyTo(File(folder.root, "prayer_app_restore.db"))
        execute(copy, *sql)
        return copy
    }

    private val leftover get() = File(folder.root, "prayer_app_backup.tmp")

    private val mauiMade get() = backupFile("maui-made.pcrd")

    /** The rows of the long-upgraded fixture as the prepare step leaves them. */
    private fun preparedRows(): List<List<List<String?>>> {
        val reference = source()
        PrayerDatabase(reference.path).use(BackupArchive::prepareUpkeep)
        return everyRow(reference)
    }

    @Test
    fun restoresMauiMadeFixture() {
        val current = currentDatabase(leftover = false)

        val result = BackupArchive.restore(mauiMade, current) {}

        assertNull(result.confidentialPayload)
        assertEquals(preparedRows(), everyRow(current))
        assertFalse(leftover.exists())
    }

    @Test
    fun restoreReturnsConfidentialPayload() {
        val payload = "sealed-bytes".encodeToByteArray()
        val archive = BackupArchive.export(source(), payload, folder.newFolder("exports"), now)

        val result = BackupArchive.restore(archive, currentDatabase(leftover = false)) {}

        assertArrayEquals(payload, result.confidentialPayload)
    }

    private fun assertRestoreRejects(bytes: ByteArray) {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()
        val archive = written("bad.pcrd", bytes)

        assertThrows(BackupArchiveError.InvalidBackup::class.java) { BackupArchive.restore(archive, current) {} }

        assertArrayEquals(before, current.readBytes())
        assertEquals(setOf("prayer_app.db", "bad.pcrd"), names(folder.root))
    }

    @Test
    fun rejectsNonZip() = assertRestoreRejects("not a zip at all, just text".encodeToByteArray())

    @Test
    fun rejectsZipWithoutDatabaseEntry() =
        assertRestoreRejects(archiveOf("confidential.enc" to byteArrayOf(1, 2, 3)))

    @Test
    fun restoreIgnoresUnexpectedEntry() {
        val archive = written(
            "extra.pcrd",
            archiveOf("readme.txt" to "hello".encodeToByteArray(), "prayer_app.db" to source().readBytes()),
        )
        val current = currentDatabase(leftover = false)

        val result = BackupArchive.restore(archive, current) {}

        assertNull(result.confidentialPayload)
        assertEquals(preparedRows(), everyRow(current))
    }

    @Test
    fun restoreKeepsTheOldFileUntilUpkeepHasRun() {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()
        var old: ByteArray? = null
        var opened = emptyList<String>()

        BackupArchive.restore(mauiMade, current) { restored ->
            old = leftover.readBytes()
            opened = restored.read { db -> db.rows("SELECT Title FROM PrayerCard ORDER BY Id").map { it[0]!! } }
        }

        assertArrayEquals(before, old)
        assertEquals(cardTitles(source()), opened)
        assertEquals(setOf("prayer_app.db"), names(folder.root).filter { it.startsWith("prayer_app") }.toSet())
    }

    @Test
    fun failureAfterSwapRestoresOriginal() {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()

        for (failure in listOf(ForcedFailure(), AssertionError("forced"), IOException("forced"))) {
            val thrown = assertThrows(failure.javaClass) {
                BackupArchive.restore(mauiMade, current) { throw failure }
            }

            assertSame(failure, thrown)
            assertArrayEquals(before, current.readBytes())
            assertEquals(setOf("prayer_app.db"), names(folder.root))
        }
    }

    @Test
    fun aRestoredFileThatDoesNotOpenPutsTheOldFileBack() {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()
        val damaging = { from: File, to: File ->
            val moved = from.renameTo(to)
            if (from.name == "prayer_app_restore.db") to.writeText("not a database")
            moved
        }
        var ran = false

        assertThrows(PrayerDatabaseError.NotADatabase::class.java) {
            BackupArchive.restore(mauiMade, current, damaging) { ran = true }
        }

        assertFalse(ran)
        assertArrayEquals(before, current.readBytes())
        assertEquals(setOf("prayer_app.db"), names(folder.root))
    }

    @Test
    fun `Restore keeps a leftover backup under a kept name`() {
        val current = currentDatabase()

        BackupArchive.restore(mauiMade, current)

        val kept = keptNames(folder.root)
        assertEquals(1, kept.size)
        assertArrayEquals(keptBackup, File(folder.root, kept.single()).readBytes())
        assertFalse(leftover.exists())
    }

    @Test
    fun `A restore that cannot put back keeps the old file and creates no database`() {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()
        val rename = renameExcept { from, _ -> from == leftover }

        assertThrows(BackupArchiveError.PutBackFailed::class.java) {
            BackupArchive.restore(mauiMade, current, rename) { throw ForcedFailure() }
        }

        assertFalse(current.exists())
        assertArrayEquals(before, leftover.readBytes())
        assertEquals(listOf(ORIGINAL_TITLE), cardTitles(leftover))
    }

    @Test
    fun `Swap-in keeps the old file until finish`() {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()
        val prepared = preparedCopy()
        val restored = prepared.readBytes()

        val swap = BackupArchive.swapIn(prepared, current)

        assertArrayEquals(restored, current.readBytes())
        assertArrayEquals(before, leftover.readBytes())
        assertFalse(prepared.exists())

        BackupArchive.finish(swap)

        assertEquals(setOf("prayer_app.db"), names(folder.root))
        assertArrayEquals(restored, current.readBytes())
    }

    /** A copy taken while the writer is open holds its commit only in the -wal, as a killed app leaves it. */
    private fun databaseWithItsLog(): File {
        val source = currentDatabase(folder.newFolder("elsewhere"), leftover = false)
        val current = File(folder.root, "prayer_app.db")
        BundledSQLiteDriver().open(source.path).use { writer ->
            writer.execSQL("PRAGMA journal_mode = WAL")
            writer.execSQL("PRAGMA wal_autocheckpoint = 0")
            writer.execSQL("UPDATE PrayerCard SET Title = 'Only in the log'")
            for (suffix in listOf("", "-wal")) File(source.path + suffix).copyTo(File(current.path + suffix))
        }
        return current
    }

    @Test
    fun `A live write-ahead log is folded into the old file and left beside neither database`() {
        val current = databaseWithItsLog()
        val prepared = preparedCopy()
        val restored = prepared.readBytes()

        val swap = BackupArchive.swapIn(prepared, current)

        assertEquals(setOf("elsewhere", "prayer_app.db", "prayer_app_backup.tmp"), names(folder.root))
        assertArrayEquals(restored, current.readBytes())
        val alone = leftover.copyTo(File(folder.newFolder("alone"), "old.db"))
        assertEquals(listOf("Only in the log"), cardTitles(alone))
        alone.parentFile!!.deleteRecursively()

        BackupArchive.putBack(swap)

        assertEquals(setOf("elsewhere", "prayer_app.db"), names(folder.root))
        assertEquals(listOf("Only in the log"), cardTitles(current))
    }

    @Test
    fun `Put-back returns the original cards`() {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()
        val swap = BackupArchive.swapIn(preparedCopy(), current)
        // A journal the restored database left behind would be replayed into the old one.
        val stale = ScrubbedDatabase.sideFiles(current).onEach { it.writeText("stale") }
        var besideAtTheMove = stale

        BackupArchive.putBack(swap) { from, to ->
            besideAtTheMove = stale.filter { it.exists() }
            from.renameTo(to)
        }

        assertEquals(emptyList<File>(), besideAtTheMove)
        assertEquals(setOf("prayer_app.db"), names(folder.root))
        assertArrayEquals(before, current.readBytes())
        assertEquals(listOf(ORIGINAL_TITLE), cardTitles(current))
    }

    @Test
    fun `A swap with no live database makes no old file`() {
        val current = File(folder.root, "prayer_app.db")

        val finished = BackupArchive.swapIn(preparedCopy(), current)
        assertEquals(setOf("prayer_app.db"), names(folder.root))
        BackupArchive.finish(finished)
        assertEquals(setOf("prayer_app.db"), names(folder.root))

        assertTrue(current.delete())
        val putBack = BackupArchive.swapIn(preparedCopy(), current)
        BackupArchive.putBack(putBack)
        assertEquals(emptySet<String>(), names(folder.root))
    }

    @Test
    fun `Swap-in renames a leftover and no step touches it`() {
        val current = currentDatabase()
        val earlier = File(folder.root, "prayer_app_kept_earlier.db").apply { writeText("earlier") }

        val first = BackupArchive.swapIn(preparedCopy(), current)
        val kept = keptNames(folder.root).single { it != earlier.name }
        BackupArchive.finish(first)
        val second = BackupArchive.swapIn(preparedCopy(), current)
        BackupArchive.putBack(second)

        assertEquals(setOf("prayer_app.db", kept, earlier.name), names(folder.root))
        assertArrayEquals(keptBackup, File(folder.root, kept).readBytes())
        assertEquals("earlier", earlier.readText())
    }

    @Test
    fun `Kept names never repeat`() {
        val kept = listOf("first", "second").map { contents ->
            leftover.writeText(contents)
            BackupArchive.moveToKeptName(leftover)
        }

        assertNotEquals(kept[0], kept[1])
        assertEquals(listOf("first", "second"), kept.map { it.readText() })
        assertEquals(kept.map { it.name }.toSet(), names(folder.root))
        for (file in kept) {
            assertTrue(file.name, Regex("prayer_app_kept_[0-9a-fA-F-]{36}\\.db").matches(file.name))
        }
    }

    @Test
    fun `Swap-in throws when the leftover cannot be renamed`() {
        val current = currentDatabase()
        val before = current.readBytes()
        val prepared = preparedCopy()

        assertThrows(IOException::class.java) {
            BackupArchive.swapIn(prepared, current, renameExcept { from, _ -> from == leftover })
        }

        assertEquals(setOf("prayer_app.db", "prayer_app_backup.tmp"), names(folder.root))
        expectUntouched(current, before)
    }

    @Test
    fun `Swap-in puts the old file back when the copy cannot be moved`() {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()
        val missing = File(folder.root, "prayer_app_restore.db")

        assertThrows(IOException::class.java) { BackupArchive.swapIn(missing, current) }

        assertEquals(setOf("prayer_app.db"), names(folder.root))
        assertArrayEquals(before, current.readBytes())

        val prepared = preparedCopy()
        val rename = renameExcept { from, _ ->
            // Written here, so that the fold before the move does not clear them.
            if (from == prepared) ScrubbedDatabase.sideFiles(prepared).forEach { it.writeText("stale") }
            from == prepared
        }

        assertThrows(IOException::class.java) { BackupArchive.swapIn(prepared, current, rename) }

        assertEquals(setOf("prayer_app.db"), names(folder.root))
        assertArrayEquals(before, current.readBytes())
        assertEquals(listOf(ORIGINAL_TITLE), cardTitles(current))
    }

    @Test
    fun `A put-back that cannot move the old file keeps it`() {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()
        val swap = BackupArchive.swapIn(preparedCopy(), current)

        assertThrows(BackupArchiveError.PutBackFailed::class.java) {
            BackupArchive.putBack(swap) { _, _ -> false }
        }

        assertEquals(setOf("prayer_app_backup.tmp"), names(folder.root))
        assertArrayEquals(before, leftover.readBytes())
    }

    @Test
    fun `Put-back leaves the restored database when the old file is missing`() {
        val current = currentDatabase(leftover = false)
        val prepared = preparedCopy()
        val restored = prepared.readBytes()
        val swap = BackupArchive.swapIn(prepared, current)
        assertTrue(leftover.delete())

        assertThrows(BackupArchiveError.PutBackFailed::class.java) { BackupArchive.putBack(swap) }

        assertArrayEquals(restored, current.readBytes())
    }

    @Test
    fun `Put-back after an open step fails returns the original cards`() {
        val damages = listOf(
            "PrayerTag" to arrayOf(
                "DELETE FROM PrayerTag WHERE LOWER(Name) = 'recently notified'",
                "ALTER TABLE PrayerTag DROP COLUMN UpdatedAt",
            ),
            "UserColor" to arrayOf("DELETE FROM UserColor", "ALTER TABLE UserColor DROP COLUMN CreatedAt"),
        )
        for ((table, damage) in damages) {
            val current = File(folder.root, "prayer_app.db")
            current.delete()
            currentDatabase(leftover = false)
            val originals = cardsAndPrayers(current)
            val swap = BackupArchive.swapIn(preparedCopy(*damage), current)

            val failure = PrayerDatabase(current.path).use { restored ->
                SchemaUpkeep.run(restored)
                assertThrows(RuntimeException::class.java) {
                    if (table == "PrayerTag") {
                        TagStore(restored).seedSystemTags(now)
                    } else {
                        UserColorStore(restored).seedDefaults(now)
                    }
                }
            }
            BackupArchive.putBack(swap)

            assertTrue(failure.message, failure.message!!.contains(table))
            assertEquals(table, originals, cardsAndPrayers(current))
            assertEquals(table, listOf(ORIGINAL_TITLE), cardTitles(current))
        }
    }

    @Test
    fun `A log that another connection holds stops the swap before a file moves`() {
        val current = currentDatabase(leftover = false)
        execute(current, "PRAGMA journal_mode = WAL")
        val prepared = preparedCopy()
        val log = File(current.path + "-wal")
        BundledSQLiteDriver().open(current.path).use { writer ->
            writer.execSQL("PRAGMA wal_autocheckpoint = 0")
            writer.execSQL("UPDATE PrayerCard SET Title = 'Only in the log'")
            BundledSQLiteDriver().open(current.path).use { reader ->
                reader.execSQL("BEGIN")
                reader.rows("SELECT * FROM PrayerCard")
                val logged = log.readBytes()
                var moves = 0

                assertThrows(IOException::class.java) {
                    BackupArchive.swapIn(prepared, current) { from, to ->
                        moves++
                        from.renameTo(to)
                    }
                }

                assertEquals(0, moves)
                assertArrayEquals(logged, log.readBytes())
                assertFalse(prepared.exists())
                assertFalse(leftover.exists())
            }
        }

        assertEquals(listOf("Only in the log"), cardTitles(current))
    }

    @Test
    fun `Side files with no database are removed before a file moves to their path`() {
        for (hasCurrent in listOf(false, true)) {
            val directory = folder.newFolder("current-$hasCurrent")
            val current = File(directory, "prayer_app.db")
            val old = File(directory, "prayer_app_backup.tmp")
            if (hasCurrent) currentDatabase(directory, leftover = false)
            for (file in listOfNotNull(old, current.takeUnless { hasCurrent })) {
                ScrubbedDatabase.sideFiles(file).forEach { it.writeText("stale") }
            }
            val prepared = contractDb("long-upgraded.db").copyTo(File(directory, "prayer_app_restore.db"))
            val restored = prepared.readBytes()

            BackupArchive.swapIn(prepared, current) { from, to ->
                assertEquals(to.name, emptyList<File>(), ScrubbedDatabase.sideFiles(to).filter { it.exists() })
                from.renameTo(to)
            }

            val expected = listOfNotNull("prayer_app.db", old.name.takeIf { hasCurrent })
            assertEquals(expected.toSet(), names(directory))
            assertArrayEquals(restored, current.readBytes())
        }
    }

    @Test
    fun `A move never replaces a file`() {
        val source = written("source.db", "source".encodeToByteArray())
        val destination = written("destination.db", "destination".encodeToByteArray())

        assertThrows(IOException::class.java) { BackupArchive.move(source, destination, File::renameTo) }

        assertEquals("source", source.readText())
        assertEquals("destination", destination.readText())
    }

    @Test
    fun restoredOlderSchemaGainsColumns() {
        val legacy = File(folder.root, "legacy.db")
        BundledSQLiteDriver().open(legacy.path).use { db -> legacySchema.forEach(db::execSQL) }
        val archive = BackupArchive.export(legacy, null, folder.newFolder("exports"), now)
        val current = currentDatabase(leftover = false)

        BackupArchive.restore(archive, current)

        val columns = texts(current, "SELECT name FROM pragma_table_info('PrayerRequest')")
        assertTrue("NotifyDate" in columns)
    }

    /** A copy of the long-upgraded fixture, changed by [sql]. */
    private fun source(vararg sql: String): File {
        val source = contractDb("long-upgraded.db").copyTo(File.createTempFile("source", ".db", folder.root), true)
        execute(source, *sql)
        return source
    }

    private fun backup(database: ByteArray): File =
        File.createTempFile("backup", ".pcrd", folder.root)
            .apply { writeBytes(archiveOf("prayer_app.db" to database)) }

    private fun backup(database: File): File = backup(database.readBytes())

    private fun copyFiles(directory: File = folder.root): List<String> =
        copyNames.filter { File(directory, it).exists() }

    private fun expectUntouched(current: File, before: ByteArray) {
        assertArrayEquals(before, current.readBytes())
        assertEquals(listOf(ORIGINAL_TITLE), cardsAndPrayers(current)[0].map { it.second })
        assertArrayEquals(keptBackup, File(current.parentFile, "prayer_app_backup.tmp").readBytes())
    }

    private inline fun <reified E : Throwable> expectFailure(
        current: File,
        message: String = "",
        crossinline attempt: () -> Unit,
    ): E {
        val before = current.readBytes()
        val error = assertThrows(message, E::class.java) { attempt() }
        assertEquals(message, emptyList<String>(), copyFiles())
        expectUntouched(current, before)
        return error
    }

    private fun expectInvalid(current: File, archive: File, message: String = "") {
        expectFailure<BackupArchiveError.InvalidBackup>(current, message) { prepare(archive, current) }
    }

    @Test
    fun `Refuses a database with a trigger or a view before upkeep`() {
        val current = currentDatabase()
        var upkeepRan = false
        for (sql in listOf(plantedTrigger, plantedView)) {
            val archive = backup(source(sql))
            for (payload in listOf(null, protectedPayload())) {
                expectFailure<BackupArchiveError.InvalidBackup>(current, "$sql, payload ${payload != null}") {
                    BackupArchive.prepare(archive, current, payload, Long.MAX_VALUE) { upkeepRan = true }
                }
            }
            expectFailure<BackupArchiveError.InvalidBackup>(current, sql) {
                BackupArchive.restore(archive, current) { upkeepRan = true }
            }
        }
        assertFalse(upkeepRan)
    }

    @Test
    fun `Refuses a trigger or a view whose type is stored in another form`() {
        val current = currentDatabase()
        // SQLite compares the stored type without case and only up to a NUL, and still runs each of these.
        for ((sql, type) in listOf(
            plantedTrigger to "'TRIGGER'",
            plantedView to "'View'",
            plantedTrigger to "CAST(X'7472696767657200' AS TEXT)",
        )) {
            val crafted = source(
                sql,
                "PRAGMA writable_schema = ON",
                "UPDATE sqlite_master SET type = $type WHERE name = 'planted'",
            )

            expectInvalid(current, backup(crafted), type)
        }
    }

    @Test
    fun `Prepares a contract backup`() {
        for (name in listOf(
            "maui-made.pcrd", "native-made.pcrd", "kotlin-made.pcrd",
            "fresh-install.db", "long-upgraded.db", "native-written.db",
        )) {
            val directory = folder.newFolder(name.replace('.', '-'))
            val current = currentDatabase(directory)
            val before = current.readBytes()
            val archive = if (name.endsWith(".db")) {
                File(directory, "made.pcrd").apply {
                    writeBytes(archiveOf("prayer_app.db" to contractDb(name).readBytes()))
                }
            } else {
                backupFile(name).copyTo(File(directory, name))
            }
            val source = File(directory, "source.db")
            source.writeBytes(BackupArchive.entries(archive).getValue("prayer_app.db"))

            val result = prepare(archive, current)

            assertEquals(name, File(directory, "prayer_app_restore.db"), result.copyURL)
            assertFalse(name, result.protectedCardsLeftOut)
            assertEquals(name, listOf("prayer_app_restore.db"), copyFiles(directory))
            assertEquals(name, cardsAndPrayers(source), cardsAndPrayers(result.copyURL))
            expectUntouched(current, before)
        }
    }

    @Test
    fun `Prepares a backup with no cards or prayers`() {
        val current = currentDatabase()
        val before = current.readBytes()
        val empty = source(
            "DELETE FROM PrayerCard",
            "DELETE FROM PrayerRequest",
            "DELETE FROM PrayerCardTag",
            "DELETE FROM PrayerInteraction",
        )

        val result = prepare(backup(empty), current)

        assertEquals(listOf(emptyList<Any>(), emptyList()), cardsAndPrayers(result.copyURL))
        expectUntouched(current, before)
    }

    @Test
    fun `Prepares an older backup`() {
        val current = currentDatabase()
        for (tableCount in listOf(2, legacySchema.size)) {
            val older = File(folder.root, "older-$tableCount.db")
            BundledSQLiteDriver().open(older.path).use { db ->
                legacySchema.take(tableCount).forEach(db::execSQL)
                db.execSQL(
                    "INSERT INTO PrayerCard VALUES (1, 'Old card', 0, 1, 0, 638000000000000000, 638000000000000000)",
                )
                db.execSQL(
                    "INSERT INTO PrayerRequest VALUES " +
                        "(1, 1, 'Old prayer', NULL, 0, 1, 0, 638000000000000000, 638000000000000000)",
                )
            }

            val result = prepare(backup(older), current)

            assertEquals("$tableCount", cardsAndPrayers(older), cardsAndPrayers(result.copyURL))
            val columns = texts(result.copyURL, "SELECT name FROM pragma_table_info('PrayerRequest')")
            assertTrue("$tableCount", "NotifyDate" in columns)
            val tables = texts(result.copyURL, "SELECT name FROM sqlite_master WHERE type = 'table'")
            assertTrue("$tableCount", tables.containsAll(sevenTables))
        }
    }

    @Test
    fun `Adds protected cards to the copy`() {
        val current = currentDatabase()
        val before = current.readBytes()
        val payload = protectedPayload()

        val result = prepare(backup(source()), current, payload)

        assertFalse(result.protectedCardsLeftOut)
        PrayerDatabase(result.copyURL.path).use { copy ->
            copy.read { db ->
                assertEquals(payload.cards.single(), PrayerCardRecord.fetch(db, 900))
                assertEquals(payload.prayers.single(), PrayerRequestRecord.fetch(db, 900))
                assertEquals(payload.interactions.single(), PrayerInteractionRecord.fetch(db, 900))
                assertEquals(payload.tagJunctions.single(), PrayerCardTagRecord.fetch(db, 900))
            }
        }
        expectUntouched(current, before)
    }

    @Test
    fun `Leaves protected cards out when they cannot be added`() {
        val current = currentDatabase()
        val before = current.readBytes()
        val source = source()

        // Prayer 1 is already in the backup, so the insert fails after card 900 went in.
        val result = prepare(backup(source), current, protectedPayload(prayerId = 1))

        assertTrue(result.protectedCardsLeftOut)
        assertEquals(cardsAndPrayers(source), cardsAndPrayers(result.copyURL))
        assertEquals(listOf("prayer_app_restore.db"), copyFiles())
        expectUntouched(current, before)
    }

    @Test
    fun `Refuses an archive that holds no database`() {
        val current = currentDatabase()
        val contents = listOf(
            "not a zip at all, just text".encodeToByteArray(),
            archiveOf("confidential.enc" to byteArrayOf(1, 2, 3)),
            archiveOf("prayer_app.db" to "not a database".encodeToByteArray()),
            archiveOf("prayer_app.db" to ByteArray(8192) { 7 }),
        )
        contents.forEachIndexed { index, bytes ->
            expectInvalid(current, written("bad-$index.pcrd", bytes), "$index")
        }
    }

    @Test
    fun `Refuses a damaged card page`() {
        val current = currentDatabase()
        val source = source()
        val pageSize = number(source, "PRAGMA page_size").toInt()
        val rootPage = number(source, "SELECT rootpage FROM sqlite_master WHERE name = 'PrayerCard'").toInt()
        val bytes = source.readBytes()
        bytes.fill(0xAB.toByte(), (rootPage - 1) * pageSize, rootPage * pageSize)

        expectInvalid(current, backup(bytes))
    }

    @Test
    fun `Refuses a zero-byte database`() {
        expectInvalid(currentDatabase(), backup(ByteArray(0)))
    }

    @Test
    fun `Refuses a database without a required table`() {
        val current = currentDatabase()
        for (sql in listOf(
            "ALTER TABLE PrayerCard RENAME TO OtherCard",
            "ALTER TABLE PrayerRequest RENAME TO OtherRequest",
        )) {
            expectInvalid(current, backup(source(sql)), sql)
        }
    }

    @Test
    fun `Refuses a row that its record cannot read`() {
        val current = currentDatabase()
        for (sql in listOf(
            "UPDATE PrayerCard SET Title = NULL",
            "UPDATE PrayerCard SET PrayerFrequency = 99",
            "ALTER TABLE PrayerCard RENAME COLUMN CreatedAt TO Created",
            "UPDATE PrayerRequest SET CreatedAt = 'never'",
            "UPDATE PrayerTag SET Name = NULL",
            "UPDATE PrayerCardTag SET CreatedAt = NULL",
            "UPDATE PrayerInteraction SET InteractionAt = NULL",
            "UPDATE UserColor SET HexValue = NULL",
            "UPDATE CardBox SET CardProtectionMode = 9",
        )) {
            expectInvalid(current, backup(source(sql)), sql)
        }
    }

    @Test
    fun `Requires room for the copy and the current database`() {
        val current = currentDatabase()
        val source = source()
        val archive = backup(source)
        val required = source.length() + current.length()

        expectFailure<BackupArchiveError.InsufficientStorage>(current) {
            prepare(archive, current, availableBytes = required - 1)
        }
        prepare(archive, current, availableBytes = required)
    }

    @Test
    fun `Full storage in a logged upkeep step is insufficient storage`() {
        val current = currentDatabase()
        // Upkeep has to create this index again, which needs a new page.
        val unindexed = source("DROP INDEX PrayerCardTag_PrayerRequestId", "VACUUM")
        val archive = backup(unindexed)

        expectFailure<BackupArchiveError.InsufficientStorage>(current) {
            BackupArchive.prepare(archive, current, availableBytes = Long.MAX_VALUE) {
                capPages(it)
                BackupArchive.prepareUpkeep(it)
            }
        }

        // Launch calls `run` without `failed`, and keeps logging and continuing.
        PrayerDatabase(unindexed.path).use { database ->
            capPages(database)
            val logged = mutableListOf<String>()
            SchemaUpkeep.run(database, log = { logged += it })
            assertEquals(1, logged.size)
            assertTrue(logged.single(), logged.single().startsWith("PrayerCardTag_PrayerRequestId:"))
        }
    }

    @Test
    fun `Full storage while adding protected cards is insufficient storage`() {
        val current = currentDatabase()
        val archive = backup(source())

        expectFailure<BackupArchiveError.InsufficientStorage>(current) {
            BackupArchive.prepare(
                archive, current, protectedPayload(title = "x".repeat(100_000)), Long.MAX_VALUE,
            ) {
                BackupArchive.prepareUpkeep(it)
                capPages(it)
            }
        }
    }

    @Test
    fun `A full storage error is insufficient storage`() {
        val current = currentDatabase()
        val archive = backup(source())
        for (failure in listOf(
            RuntimeException("Error code: 13, message: database or disk is full"),
            IOException("write failed: ENOSPC (No space left on device)"),
        )) {
            expectFailure<BackupArchiveError.InsufficientStorage>(current, failure.message!!) {
                BackupArchive.prepare(archive, current, availableBytes = Long.MAX_VALUE) { throw failure }
            }
        }
    }

    @Test
    fun `Rethrows other errors and removes only the copy`() {
        val current = currentDatabase()
        val before = current.readBytes()
        val archive = backup(source())
        val others = names(folder.root)

        for (failure in listOf(ForcedFailure(), IOException("Permission denied"), AssertionError("forced"))) {
            for (name in copyNames) written(name, "stale".encodeToByteArray())

            val thrown = assertThrows(failure.javaClass) {
                BackupArchive.prepare(archive, current, availableBytes = Long.MAX_VALUE) { throw failure }
            }

            assertSame(failure, thrown)
            assertEquals(others, names(folder.root))
            expectUntouched(current, before)
        }
    }

    @Test
    fun `Replaces files left by an earlier run`() {
        val current = currentDatabase()
        val source = source()
        val archive = backup(source)
        for (name in copyNames) written(name, "stale".encodeToByteArray())
        var duringUpkeep = emptyList<String>()

        val result = BackupArchive.prepare(archive, current, availableBytes = Long.MAX_VALUE) {
            duringUpkeep = copyFiles()
        }

        assertEquals(listOf("prayer_app_restore.db"), duringUpkeep)
        assertEquals(listOf("prayer_app_restore.db"), copyFiles())
        assertEquals(cardsAndPrayers(source), cardsAndPrayers(result.copyURL))
    }

    @Test
    fun `Closes a write-ahead-log backup without sidecars`() {
        val current = currentDatabase()
        val source = source("PRAGMA journal_mode = WAL", "PRAGMA user_version = 7")
        val expected = cardsAndPrayers(source)

        val result = prepare(backup(source), current, protectedPayload())

        assertEquals(listOf("prayer_app_restore.db"), copyFiles())
        // The main file alone, so that no row can come from a log.
        val alone = result.copyURL.copyTo(File(folder.newFolder("alone"), "copy.db"))
        val rows = cardsAndPrayers(alone)
        assertEquals(expected[0] + (900L to "Protected card"), rows[0])
        assertEquals(expected[1] + (900L to "Protected prayer"), rows[1])
        assertEquals(listOf("wal"), texts(alone, "PRAGMA journal_mode"))
        assertEquals(7L, number(alone, "PRAGMA user_version"))
    }

    @Test
    fun aCheckpointThatAnswersBusyIsAnInvalidBackup() {
        val current = currentDatabase()
        val archive = backup(source("PRAGMA journal_mode = WAL"))
        var reader: SQLiteConnection? = null
        try {
            expectFailure<BackupArchiveError.InvalidBackup>(current) {
                BackupArchive.prepare(archive, current, protectedPayload(), Long.MAX_VALUE) {
                    BackupArchive.prepareUpkeep(it)
                    // Its snapshot is older than the protected cards, so the log cannot be folded.
                    reader = BundledSQLiteDriver().open(File(folder.root, "prayer_app_restore.db").path).apply {
                        execSQL("BEGIN")
                        prepare("SELECT * FROM PrayerCard").use { row -> row.step() }
                    }
                }
            }
        } finally {
            reader?.close()
        }
    }

    @Test
    fun aLogThatAnotherConnectionKeepsOpenIsRemovedOnceItIsEmpty() {
        val current = currentDatabase()
        val archive = backup(source("PRAGMA journal_mode = WAL"))
        var other: SQLiteConnection? = null
        try {
            BackupArchive.prepare(archive, current, availableBytes = Long.MAX_VALUE) {
                BackupArchive.prepareUpkeep(it)
                other = BundledSQLiteDriver().open(File(folder.root, "prayer_app_restore.db").path).apply {
                    prepare("SELECT * FROM PrayerCard").use { row -> row.step() }
                }
            }

            assertEquals(listOf("prayer_app_restore.db"), copyFiles())
        } finally {
            other?.close()
        }
    }

    @Test
    fun `Text in a notify hour only fails the date backfill`() {
        val current = currentDatabase()
        val archive = backup(
            source("UPDATE PrayerRequest SET NotifyHour = 'noon', NotifyDate = NULL, PrayerFrequency = 0"),
        )

        val result = prepare(archive, current)

        PrayerDatabase(result.copyURL.path).use { copy ->
            val prayers = copy.read { PrayerRequestRecord.fetchAll(it) }
            assertEquals(setOf<Long?>(0L), prayers.map { it.notifyHour }.toSet())
            assertEquals(setOf<Long?>(null), prayers.map { it.notifyDateTicks }.toSet())
        }
    }

    @Test
    fun `Out-of-range reminder times in a backup fall back to nine o'clock`() {
        val current = currentDatabase()
        // Created at 08:00, so only an hour of nine keeps the reminder on the same day.
        val archive = backup(
            source(
                "UPDATE PrayerRequest SET NotifyHour = ${Long.MAX_VALUE}, NotifyMinute = ${Long.MAX_VALUE}, " +
                    "NotifyDate = NULL, PrayerFrequency = 0, CreatedAt = 637999488000000000",
            ),
        )

        val result = prepare(archive, current)

        val dates = PrayerDatabase(result.copyURL.path).use { copy ->
            copy.read { PrayerRequestRecord.fetchAll(it) }.map { it.notifyDateTicks }.toSet()
        }
        assertEquals(setOf<Long?>(637_999_200_000_000_000), dates)
    }

    @Test
    fun `Prepares when there is no current database`() {
        val source = source()
        val current = File(folder.root, "prayer_app.db")

        val result = prepare(backup(source), current, availableBytes = source.length())

        assertEquals(cardsAndPrayers(source), cardsAndPrayers(result.copyURL))
        assertFalse(current.exists())
        assertFalse(File(folder.root, "prayer_app_backup.tmp").exists())
    }

    /** A kept file that is a copy of the long-upgraded fixture, changed by [sql]. */
    private fun keptFile(vararg sql: String): File = source(*sql).copyTo(File(folder.root, "prayer_app_kept_a.db"))

    private fun prepareKept(kept: File, current: File, availableBytes: Long = Long.MAX_VALUE) =
        BackupArchive.prepareKept(kept, current, availableBytes)

    @Test
    fun `Prepares a kept file, which is only read`() {
        val current = currentDatabase()
        val before = current.readBytes()
        val kept = keptFile()
        val bytes = kept.readBytes()
        assertTrue(kept.setLastModified(1_797_772_440_000))
        for (name in copyNames) written(name, "stale".encodeToByteArray())

        val copy = prepareKept(kept, current)

        assertEquals("prayer_app_restore.db", copy.name)
        assertEquals(listOf("prayer_app_restore.db"), copyFiles())
        assertEquals(preparedRows(), everyRow(copy))
        assertArrayEquals(bytes, kept.readBytes())
        assertEquals(1_797_772_440_000, kept.lastModified())
        expectUntouched(current, before)
    }

    @Test
    fun `Refuses a damaged kept file and leaves it`() {
        val current = currentDatabase()
        val kept = File(folder.root, "prayer_app_kept_a.db")
        val damages = listOf(
            ByteArray(8192) { 7 },
            ByteArray(0),
            source("ALTER TABLE PrayerRequest RENAME TO OtherRequest").readBytes(),
            source(plantedTrigger).readBytes(),
            source("UPDATE PrayerCard SET Title = NULL").readBytes(),
        )
        for (bytes in damages) {
            kept.writeBytes(bytes)

            expectFailure<BackupArchiveError.InvalidBackup>(current) { prepareKept(kept, current) }

            assertArrayEquals(bytes, kept.readBytes())
        }
    }

    @Test
    fun `A kept file needs room for its copy and the current database`() {
        val current = currentDatabase()
        val kept = keptFile()
        val required = kept.length() + current.length()

        expectFailure<BackupArchiveError.InsufficientStorage>(current) {
            prepareKept(kept, current, availableBytes = required - 1)
        }
        prepareKept(kept, current, availableBytes = required)
    }

    @Test
    fun `A finish that keeps moves the old file to a kept name`() {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()
        val swap = BackupArchive.swapIn(preparedCopy(), current)

        BackupArchive.finishKeeping(swap)

        val kept = keptNames(folder.root).single()
        assertEquals(setOf("prayer_app.db", kept), names(folder.root))
        assertArrayEquals(before, File(folder.root, kept).readBytes())
    }

    @Test
    fun `A finish that cannot rename leaves the leftover, which the next swap keeps`() {
        val current = currentDatabase(leftover = false)
        val before = current.readBytes()
        val swap = BackupArchive.swapIn(preparedCopy(), current)

        BackupArchive.finishKeeping(swap) { _, _ -> false }

        assertEquals(setOf("prayer_app.db", "prayer_app_backup.tmp"), names(folder.root))
        assertArrayEquals(before, leftover.readBytes())

        BackupArchive.finish(BackupArchive.swapIn(preparedCopy(), current))

        val kept = keptNames(folder.root).single()
        assertArrayEquals(before, File(folder.root, kept).readBytes())
    }

    @Test
    fun `A finish that keeps does nothing with no old file`() {
        val current = File(folder.root, "prayer_app.db")

        BackupArchive.finishKeeping(BackupArchive.swapIn(preparedCopy(), current))

        assertEquals(setOf("prayer_app.db"), names(folder.root))
    }

    @Test
    fun decodeReturnsTheContractPayload() {
        val blob = backupFile("native/confidential.enc").readBytes()

        val payload = ConfidentialBackupImporter.decode(blob, backupFile("passphrase.txt").readText().trim())

        assertEquals(ConfidentialExportPayload.fromJSON(backupFile("payload.json").readText()), payload)
    }

    @Test
    fun decodeRefusesAWrongPassphrase() {
        val blob = backupFile("native/confidential.enc").readBytes()

        assertThrows(ConfidentialBackupError.AuthenticationFailed::class.java) {
            ConfidentialBackupImporter.decode(blob, "not the passphrase")
        }
    }

    @Test
    fun writeNativeArchiveFixture() {
        assumeTrue(System.getenv("PP_WRITE_BACKUP_FIXTURES") == "1")
        val database = contractDb("native-written.db").readBytes()
        backupFile("native-made.pcrd").writeBytes(archiveOf("prayer_app.db" to database))
    }
}
