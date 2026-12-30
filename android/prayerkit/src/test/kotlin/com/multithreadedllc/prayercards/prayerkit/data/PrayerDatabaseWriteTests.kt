package com.multithreadedllc.prayercards.prayerkit.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.AbstractOwnableSynchronizer
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val TIMEOUT_MILLIS = 10_000L

class PrayerDatabaseWriteTests {
    @get:Rule
    val folder = TemporaryFolder()

    private fun open(): PrayerDatabase {
        val file = File(folder.root, "write.db")
        BundledSQLiteDriver().open(file.path).use {
            it.execSQL("CREATE TABLE Entry (Id integer primary key autoincrement, Name TEXT UNIQUE)")
        }
        return PrayerDatabase(file.path)
    }

    private fun PrayerDatabase.insert(name: String) = write {
        it.execSQL("INSERT INTO Entry (Name) VALUES ('$name')")
    }

    private fun PrayerDatabase.names(): List<String> = read { db ->
        db.prepare("SELECT Name FROM Entry ORDER BY Id").use { row ->
            buildList { while (row.step()) add(row.getText(0)) }
        }
    }

    @Test
    fun writeCommitsAndReturnsTheBlocksValue() = open().use { database ->
        val result = database.write {
            it.execSQL("INSERT INTO Entry (Name) VALUES ('a')")
            42
        }

        assertEquals(42, result)
        assertEquals(listOf("a"), database.names())
    }

    @Test
    fun writeThatThrowsLeavesNoRowChangedAndRethrows() = open().use { database ->
        database.insert("a")
        for (failure in listOf(IllegalArgumentException("stop"), AssertionError("stop"))) {
            val thrown = assertThrows(failure.javaClass) {
                database.write {
                    it.execSQL("INSERT INTO Entry (Name) VALUES ('b')")
                    it.execSQL("UPDATE Entry SET Name = 'c' WHERE Name = 'a'")
                    throw failure
                }
            }
            assertSame(failure, thrown)
            assertEquals(listOf("a"), database.names())
        }

        database.insert("d")
        assertEquals(listOf("a", "d"), database.names())
    }

    @Test
    fun eachCommittedWriteRaisesTheCommitCountByOne() = open().use { database ->
        assertEquals(0L, database.commits.value)

        database.insert("a")
        assertEquals(1L, database.commits.value)

        database.insert("b")
        database.names()
        assertEquals(2L, database.commits.value)
    }

    @Test
    fun aWriteThatRollsBackLeavesTheCommitCount() = open().use { database ->
        database.insert("a")

        assertThrows(IllegalStateException::class.java) {
            database.write {
                it.execSQL("INSERT INTO Entry (Name) VALUES ('b')")
                error("stop")
            }
        }
        assertThrows(RuntimeException::class.java) { database.insert("a") }

        assertEquals(1L, database.commits.value)
    }

    @Test
    fun aCollectorOfTheCommitCountCanReadTheDatabase() = open().use { database ->
        var seen = emptyList<String>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        // Resumes on the writing thread, where a read inside the write would throw.
        val collector = scope.launch { database.commits.collect { seen = database.names() } }

        database.insert("a")

        assertEquals(listOf("a"), seen)
        collector.cancel()
    }

    @Test
    fun fullDatabaseThrowsTheFullErrorAndLeavesNoRow() = open().use { database ->
        database.read { it.execSQL("PRAGMA max_page_count = 8") }

        val error = assertThrows(RuntimeException::class.java) {
            database.write { db ->
                repeat(1000) { db.execSQL("INSERT INTO Entry (Name) VALUES (hex(randomblob(2000)))") }
            }
        }

        assertEquals(13, sqliteResultCode(error))
        // SQLite has already rolled back, so a second rollback would add its own error.
        assertEquals(emptyList<Throwable>(), error.suppressed.toList())
        assertEquals(emptyList<String>(), database.names())
        database.insert("a")
        assertEquals(listOf("a"), database.names())
    }

    @Test
    fun writesNeverInterleaveAndAReadWaitsForARunningWrite() = open().use { database ->
        val events = Collections.synchronizedList(mutableListOf<String>())
        val inside = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val first = thread {
            database.write {
                events += "first starts"
                inside.countDown()
                finish.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                events += "first ends"
            }
        }
        assertTrue(inside.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
        val second = thread { database.write { events += "second" } }
        val reader = thread { database.read { events += "read" } }
        awaitQueuedOrDone(second)
        awaitQueuedOrDone(reader)
        assertEquals(listOf("first starts"), events.toList())

        finish.countDown()
        listOf(first, second, reader).forEach { it.join(TIMEOUT_MILLIS) }

        assertEquals(listOf("first starts", "first ends"), events.take(2))
        assertEquals(setOf("second", "read"), events.drop(2).toSet())
    }

    private fun awaitQueuedOrDone(thread: Thread) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MILLIS
        while (thread.state != Thread.State.TERMINATED &&
            LockSupport.getBlocker(thread) !is AbstractOwnableSynchronizer
        ) {
            assertTrue("The thread never reached the lock", System.currentTimeMillis() < deadline)
            Thread.sleep(1)
        }
    }

    @Test
    fun aCallInsideAReadOrWriteBlockThrows() = open().use { database ->
        val calls: List<(() -> Unit) -> Unit> = listOf(
            { body -> database.read { body() } },
            { body -> database.write { body() } },
        )
        for (outer in calls) {
            for (inner in calls + { _ -> database.close() }) {
                assertThrows(IllegalStateException::class.java) { outer { inner {} } }
            }
        }

        database.insert("a")
        assertEquals(listOf("a"), database.names())
    }

    @Test
    fun resultCodeNamesAUniqueViolation() = open().use { database ->
        database.insert("a")

        val error = assertThrows(RuntimeException::class.java) { database.insert("a") }

        assertEquals(2067, sqliteResultCode(error))
    }

    @Test
    fun resultCodeNamesAFileThatIsNotADatabase() {
        val file = File(folder.root, "text.db")
        file.writeBytes(ByteArray(4096) { 0x41 })

        val error = assertThrows(PrayerDatabaseError.NotADatabase::class.java) { PrayerDatabase(file.path) }

        assertEquals(26, sqliteResultCode(error.cause!!))
    }

    @Test
    fun anExceptionWithoutACodeHasNone() {
        assertNull(sqliteResultCode(IllegalStateException("no code")))
        assertNull(sqliteResultCode(RuntimeException()))
        assertNull(sqliteResultCode(Exception("Error code: 5, message: checked")))
        assertNull(sqliteResultCode(RuntimeException("Failed. Error code: 5")))
    }
}
