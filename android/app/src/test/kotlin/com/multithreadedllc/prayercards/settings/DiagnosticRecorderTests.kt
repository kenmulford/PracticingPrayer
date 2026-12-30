package com.multithreadedllc.prayercards.settings

import android.app.ApplicationExitInfo.REASON_ANR
import android.app.ApplicationExitInfo.REASON_CRASH
import android.app.ApplicationExitInfo.REASON_CRASH_NATIVE
import android.app.ApplicationExitInfo.REASON_LOW_MEMORY
import android.app.ApplicationExitInfo.REASON_USER_REQUESTED
import java.io.File
import java.io.IOException
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A prayer's title, which must never reach the log. */
private const val TITLE = "Pray for Sarah Mitchell"

private val CURRENT = AppVersions(appVersion = "2.0.0", build = "2000123", osVersion = "16")
private val DIED = AppVersions(appVersion = "1.9.9", build = "2000100", osVersion = "15")
private val NOW = Instant.parse("2026-12-29T10:00:00Z")

private class MemoryExit(override var timestamp: Long = 0) : LastRecordedExit

private class Recording : Thread.UncaughtExceptionHandler {
    val calls = mutableListOf<Pair<Thread, Throwable>>()

    override fun uncaughtException(thread: Thread, error: Throwable) {
        calls += thread to error
    }
}

private class TitledException(cause: Throwable) : RuntimeException(TITLE, cause) {
    override fun toString() = TITLE
    override fun getLocalizedMessage() = TITLE
}

private val ANR_TRACE = """
    ----- pid 4242 at 2026-12-29 10:00:00.000000000+0000 -----
    Cmd line: com.multithreadedllc.prayercards
    Subject: Input dispatching timed out ($TITLE)
    ABI: 'arm64'
    Total memory 1234KB at $TITLE
    DALVIK THREADS (2):
    "$TITLE" prio=5 tid=1 Blocked
      | group="main" sCount=1 ucsCount=0 flags=1 obj=0x72 self=0xb4
      | held mutexes=
      at com.example.Screen.save(Screen.kt:12)
      - waiting to lock <0x0a1b> (a java.lang.Object) held by thread 2
      - locked <0x0c2d> (a java.lang.String "$TITLE")
      native: #00 pc 000000000004c33c  /apex/com.android.runtime/lib64/bionic/libc.so (syscall+28) (BuildId: ab12)
      at java.lang.Thread.sleep(Native method)
      at $TITLE (soon)

    "Signal Catcher" daemon prio=10 tid=4 Runnable
      at $TITLE

    "binder:4242_1" sysTid=4250
        #00 pc 00000000000a1e20  /apex/com.android.runtime/lib64/bionic/libc.so (__ioctl+8)

    ----- end 4242 -----
    $TITLE
""".trimIndent().lines()

class DiagnosticRecorderTests {
    @get:Rule
    val folder = TemporaryFolder()

    private val log by lazy { DiagnosticLog(folder.root) }
    private val last = MemoryExit()
    private val previous = Recording()

    private val recorder by lazy { DiagnosticRecorder(log, "Pixel 10", last) }

    private fun handler(clock: () -> Instant = { NOW }) =
        CrashHandler(log, CURRENT, "Pixel 10", previous, clock)

    private fun exit(
        reason: Int,
        timestamp: Long = NOW.toEpochMilli(),
        status: Int = 11,
        summary: ByteArray? = DIED.encoded(),
        trace: () -> List<String> = { emptyList() },
    ) = ExitRecord(reason, timestamp, status, summary, trace)

    /** Each entry of the log, as its lines without the one that closes it. */
    private fun entries(): List<List<String>> =
        if (!log.file.isFile) {
            emptyList()
        } else {
            log.file.readText().split("\n---\n").filter { it.isNotEmpty() }.map { it.split("\n") }
        }

    private fun frames(error: Throwable) = error.stackTrace.map { "at $it" }

    private fun blockTheLog() {
        log.file.mkdir()
        File(log.file, "inside").writeText("x")
    }

    private fun unblockTheLog() {
        log.file.deleteRecursively()
    }

    private fun thrownWithTheTitle(): Throwable = try {
        try {
            try {
                throw IOException(TITLE)
            } catch (error: IOException) {
                throw TitledException(error)
            }
        } catch (error: TitledException) {
            throw IllegalStateException(TITLE, error).apply { addSuppressed(ArithmeticException(TITLE)) }
        }
    } catch (error: IllegalStateException) {
        error
    }

    @Test
    fun aCrashAddsOneEntryWithTheVersionsTheDeviceTheClassesAndTheFramesAndNoMessage() {
        val error = thrownWithTheTitle()

        handler().uncaughtException(Thread(TITLE), error)

        val titled = error.cause!!
        assertEquals(
            listOf(
                listOf(
                    "[2026-12-29 10:00:00] [Crash]",
                    "App version: 2.0.0",
                    "Build: 2000123",
                    "OS version: 16",
                    "Device type: Pixel 10",
                    "Exception type: java.lang.IllegalStateException",
                    "Call stack:",
                ) + frames(error) +
                    "Caused by: ${TitledException::class.java.name}" + frames(titled) +
                    "Caused by: java.io.IOException" + frames(titled.cause!!),
            ),
            entries(),
        )
        assertFalse(log.file.readText().contains(TITLE))
        assertFalse(log.file.readText().contains("ArithmeticException"))
    }

    @Test
    fun aCauseChainThatLoopsEndsAtTheFirstRepeat() {
        val first = RuntimeException()
        val second = IllegalStateException(first)
        first.initCause(second)

        handler().uncaughtException(Thread.currentThread(), second)

        val lines = entries().single()
        assertEquals(listOf("Caused by: java.lang.RuntimeException"), lines.filter { it.startsWith("Caused by:") })
    }

    @Test
    fun aCrashIsHandedOnAfterItIsWritten() {
        val thread = Thread("worker")
        val error = IllegalStateException(TITLE)
        var writtenFirst = false
        val checking = Thread.UncaughtExceptionHandler { from, what ->
            writtenFirst = log.hasEntries()
            previous.uncaughtException(from, what)
        }

        CrashHandler(log, CURRENT, "Pixel 10", checking) { NOW }.uncaughtException(thread, error)

        assertTrue(writtenFirst)
        assertSame(thread, previous.calls.single().first)
        assertSame(error, previous.calls.single().second)
    }

    @Test
    fun aCrashIsHandedOnWhenTheFileCannotBeWritten() {
        blockTheLog()
        val error = IllegalStateException()

        handler().uncaughtException(Thread.currentThread(), error)

        assertSame(error, previous.calls.single().second)
    }

    @Test
    fun aCrashIsHandedOnWhenTheWriteThrows() {
        val error = IllegalStateException()

        handler { throw StackOverflowError() }.uncaughtException(Thread.currentThread(), error)

        assertSame(error, previous.calls.single().second)
    }

    @Test
    fun newNativeCrashesAndAnrsAreAddedOldestFirstWithTheTimeOfTheExit() {
        val older = Instant.parse("2026-12-27T08:00:00Z").toEpochMilli()
        val newer = Instant.parse("2026-12-28T09:30:00Z").toEpochMilli()

        // The system lists the newest first.
        recorder.record { listOf(exit(REASON_ANR, newer), exit(REASON_CRASH_NATIVE, older)) }

        assertEquals(
            listOf("[2026-12-27 08:00:00] [NativeCrash]", "[2026-12-28 09:30:00] [ANR]"),
            entries().map { it.first() },
        )
        assertEquals(newer, last.timestamp)
    }

    @Test
    fun aNativeCrashEntryHoldsTheStoredVersionsAndTheSignalAndNoCallStack() {
        recorder.record { listOf(exit(REASON_CRASH_NATIVE, status = 6, trace = { ANR_TRACE })) }

        assertEquals(
            listOf("App version: 1.9.9", "Build: 2000100", "OS version: 15", "Device type: Pixel 10", "Signal: 6"),
            entries().single().drop(1),
        )
    }

    @Test
    fun anAnrEntryHoldsOnlyTheFrameLinesThreadByThread() {
        recorder.record { listOf(exit(REASON_ANR, trace = { ANR_TRACE })) }

        assertEquals(
            listOf(
                "App version: 1.9.9",
                "Build: 2000100",
                "OS version: 15",
                "Device type: Pixel 10",
                "Call stack:",
                "at com.example.Screen.save(Screen.kt:12)",
                "native: #00 pc 000000000004c33c  /apex/com.android.runtime/lib64/bionic/libc.so (syscall+28) (BuildId: ab12)",
                "at java.lang.Thread.sleep(Native method)",
                "",
                "#00 pc 00000000000a1e20  /apex/com.android.runtime/lib64/bionic/libc.so (__ioctl+8)",
            ),
            entries().single().drop(1),
        )
        assertFalse(log.file.readText().contains(TITLE))
    }

    @Test
    fun anAnrWithNoTraceOrOneThatCannotBeReadHasNoCallStack() {
        recorder.record {
            listOf(
                exit(REASON_ANR, timestamp = 1000),
                exit(REASON_ANR, timestamp = 2000, trace = { throw IOException(TITLE) }),
                exit(REASON_ANR, timestamp = 3000, trace = { listOf("Subject: $TITLE") }),
            )
        }

        val expected = listOf("App version: 1.9.9", "Build: 2000100", "OS version: 15", "Device type: Pixel 10")
        assertEquals(listOf(expected, expected, expected), entries().map { it.drop(1) })
        assertEquals(3000, last.timestamp)
    }

    @Test
    fun anExitWithNoStoredVersionsLeavesThoseThreeLinesOut() {
        recorder.record {
            listOf(
                exit(REASON_CRASH_NATIVE, timestamp = 1000, summary = null),
                exit(REASON_CRASH_NATIVE, timestamp = 2000, summary = TITLE.toByteArray()),
            )
        }

        val expected = listOf("Device type: Pixel 10", "Signal: 11")
        assertEquals(listOf(expected, expected), entries().map { it.drop(1) })
    }

    @Test
    fun theStoredVersionsAreReadBackFromWithin128Bytes() {
        assertTrue(CURRENT.encoded().size <= 128)
        assertEquals(CURRENT, AppVersions.decoded(CURRENT.encoded()))
        assertNull(AppVersions.decoded(ByteArray(0)))
    }

    @Test
    fun aLaterLaunchAddsOnlyTheExitsAfterTheLastOneRecorded() {
        val first = exit(REASON_ANR, timestamp = 1000)
        recorder.record { listOf(first) }
        val written = log.file.readText()

        DiagnosticRecorder(log, "Pixel 10", last).record { listOf(first) }
        assertEquals(written, log.file.readText())

        DiagnosticRecorder(log, "Pixel 10", last).record { listOf(exit(REASON_ANR, timestamp = 2000), first) }
        assertEquals(2, entries().size)
        assertEquals(2000, last.timestamp)
    }

    @Test
    fun otherReasonsAddNothing() {
        recorder.record {
            listOf(exit(REASON_CRASH), exit(REASON_LOW_MEMORY), exit(REASON_USER_REQUESTED))
        }
        recorder.record { emptyList() }

        assertFalse(log.file.exists())
        assertEquals(0, last.timestamp)
    }

    @Test
    fun anExitThatCannotBeWrittenIsTriedAgainAtTheNextLaunch() {
        blockTheLog()
        val exits = listOf(exit(REASON_ANR, timestamp = 2000), exit(REASON_CRASH_NATIVE, timestamp = 1000))

        recorder.record { exits }
        assertEquals(0, last.timestamp)

        unblockTheLog()
        recorder.record { exits }

        assertEquals(2, entries().size)
        assertEquals(2000, last.timestamp)
    }

    @Test
    fun exitRecordsThatCannotBeReadEndNothingAndAreTriedAgain() {
        recorder.record { throw SecurityException() }
        assertFalse(log.file.exists())

        recorder.record { listOf(exit(REASON_ANR)) }

        assertEquals(1, entries().size)
    }

    @Test
    fun aTrimKeepsTheNewestHundredOfTheEntriesTheRecorderAndTheHandlerWrite() {
        recorder.record { (1L..101L).map { exit(REASON_CRASH_NATIVE, timestamp = it * 1000) } }
        handler().uncaughtException(Thread.currentThread(), IllegalStateException())

        log.trim()

        assertEquals(100, entries().size)
        assertEquals("[1970-01-01 00:00:03] [NativeCrash]", entries().first().first())
        assertEquals("[2026-12-29 10:00:00] [Crash]", entries().last().first())
    }
}
