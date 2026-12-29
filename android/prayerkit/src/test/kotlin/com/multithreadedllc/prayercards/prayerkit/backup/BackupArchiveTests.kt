package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.contractDb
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// Gradle runs a module's tests from the module's directory.
private fun contractBackup(file: String) = File("../../contracts/backup", file)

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

class BackupArchiveTests {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = LocalDateTime.of(2026, 10, 28, 23, 59)
    private val sample = ByteArray(400) { (it % 251).toByte() }

    private fun databaseCopy(): File = contractDb("long-upgraded.db").copyTo(File(folder.root, "live.db"))

    private fun archiveOf(vararg entries: Pair<String, ByteArray>) = BackupArchive.archive(entries.toList())

    private fun written(name: String, bytes: ByteArray): File = File(folder.root, name).apply { writeBytes(bytes) }

    private fun names(directory: File): Set<String> = directory.list()!!.toSet()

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
            val copy = contractBackup(name).copyTo(File(folder.root, name))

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

    @Test
    fun writeNativeArchiveFixture() {
        assumeTrue(System.getenv("PP_WRITE_BACKUP_FIXTURES") == "1")
        val database = contractDb("native-written.db").readBytes()
        contractBackup("native-made.pcrd").writeBytes(archiveOf("prayer_app.db" to database))
    }
}
