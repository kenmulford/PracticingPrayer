package com.multithreadedllc.prayercards.settings

import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.TimeZone
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticLogTests {
    @get:Rule
    val folder = TemporaryFolder()

    private val log by lazy { DiagnosticLog(folder.root) }
    private val at = Instant.parse("2026-12-29T23:59:58.900Z")

    private fun entries(count: Int, body: (Int) -> String = { "line" }) =
        (1..count).joinToString("") { "[Entry$it]\n${body(it)}\n---\n" }

    @Test
    fun theFileIsDiagnosticsLogInTheFolder() {
        assertEquals(File(folder.root, "diagnostics.log"), log.file)
    }

    @Test
    fun anEntryHoldsTheUtcTimeTheCategoryTheLinesAndTheClosingLine() {
        val zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"))
        try {
            log.log("Test", listOf("first", "Å second"), at)
        } finally {
            TimeZone.setDefault(zone)
        }

        assertEquals("[2026-12-29 23:59:58] [Test]\nfirst\nÅ second\n---\n", log.file.readText())
        assertTrue(log.hasEntries())
    }

    @Test
    fun anEntryIsAddedAfterWhatIsThere() {
        val older = "[2026-01-01 10:00:00] [Crash] IOException: x\n   at A.B()\n---\n"
        log.file.writeText(older)

        log.log("Test", listOf("line"), at)

        assertEquals(older + "[2026-12-29 23:59:58] [Test]\nline\n---\n", log.file.readText())
    }

    @Test
    fun withNoFileThereAreNoEntriesAndATrimCreatesNone() {
        assertFalse(log.hasEntries())

        log.trim()

        assertFalse(log.file.exists())
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test
    fun anEmptyFileHasNoEntries() {
        log.file.writeText("")

        assertFalse(log.hasEntries())
    }

    @Test
    fun aFileThatCannotBeReadHasNoEntries() {
        log.file.writeText("entry\n---\n")
        log.file.setReadable(false)
        assumeFalse("the user reads any file", log.file.canRead())

        assertFalse(log.hasEntries())
    }

    @Test
    fun aFolderAtTheLogsPathHasNoEntriesAndAWriteThrows() {
        log.file.mkdir()
        File(log.file, "inside").writeText("x")

        assertThrows(IOException::class.java) { log.log("Test", listOf("line"), at) }
        log.trim()

        assertFalse(log.hasEntries())
        assertTrue(log.file.isDirectory)
    }

    @Test
    fun aTrimKeepsTheNewestHundredEntries() {
        log.file.writeText(entries(105))

        log.trim()

        assertEquals(entries(105).substring(entries(5).length), log.file.readText())
        assertEquals(listOf("diagnostics.log"), folder.root.list()!!.toList())
    }

    @Test
    fun aHundredEntriesAreLeftAsTheyAre() {
        log.file.writeText(entries(100) + "unfinished")

        log.trim()

        assertEquals(entries(100) + "unfinished", log.file.readText())
    }

    @Test
    fun onlyALineThatIsExactlyThreeHyphensEndsAnEntry() {
        val stack = { number: Int ->
            "--- End of stack trace from previous location ---\n   at A$number.B() ---\n---- \n ---\n\u0085---"
        }
        log.file.writeText(entries(101, stack))

        log.trim()

        assertEquals(entries(101, stack).substring(entries(1, stack).length), log.file.readText())
    }

    @Test
    fun aTrimKeepsTheBytesOfWhatItKeeps() {
        // Not UTF-8, as a write cut off inside a character leaves it, and a last line with no end.
        val damaged = byteArrayOf(0xC3.toByte(), 0x0A, 0xFF.toByte(), 0x85.toByte(), 0x0A)
        val kept = entries(99).toByteArray() + damaged + "---\n[2026-01-01 10:00:00.000] [Perf] x".toByteArray()
        log.file.writeBytes("oldest\n---\n".toByteArray() + kept)

        log.trim()

        assertArrayEquals(kept, log.file.readBytes())
    }

    @Test
    fun aTrimThatFailsLeavesTheFileAsItWas() {
        log.file.writeText(entries(105))
        // A folder where the temporary file goes.
        File(folder.root, "diagnostics.log.tmp").mkdir()
        File(folder.root, "diagnostics.log.tmp/inside").writeText("x")

        log.trim()

        assertEquals(entries(105), log.file.readText())
    }

    @Test
    fun anEntryWrittenWhileATrimRunsIsKept() {
        log.file.writeText(entries(100) { "old" })
        val writers = (0..3).map { writer ->
            thread { repeat(25) { log.log("Writer$writer-$it", listOf("line"), at) } }
        }
        val trimmer = thread { while (writers.any { it.isAlive }) log.trim() }

        writers.forEach { it.join() }
        trimmer.join()
        log.trim()

        val text = log.file.readText()
        for (writer in 0..3) {
            repeat(25) { assertTrue("Writer$writer-$it was lost", text.contains("[Writer$writer-$it]")) }
        }
        assertFalse(text.contains("old"))
    }
}
