package com.multithreadedllc.prayercards.confidential

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptState
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptStore
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptStoreError
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptTracker
import com.multithreadedllc.prayercards.prayerkit.confidential.PinHasher
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord as StoredPinRecord
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecordError
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.reminders.SystemReminderCenter
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/** Stands for the process ending where it is thrown, which no `catch (Exception)` may answer. */
private class ProcessStopped : Error()

@RunWith(AndroidJUnit4::class)
class SystemSecItemStoreTests {
    @get:Rule
    val testName = TestName()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    // Each test's own folder, key alias and 1.7.2 file, so the suite never holds a PIN.
    private val prefix get() = "SystemSecItemStoreTests.${testName.methodName}"
    private val alias get() = "$prefix.key"
    private val directory get() = context.noBackupFilesDir.resolve(prefix)
    private val old get() = OldPinFile(context, "$prefix.old")

    private val record = PinHasher.hash("135790")
    private val newRecord = PinHasher.hash("246802")

    @Before
    fun createDirectory() {
        removeEverything()
        assertTrue(directory.mkdirs())
    }

    @After
    fun removeEverything() {
        directory.deleteRecursively()
        androidKeyStore().deleteEntry(alias)
        old.remove()
    }

    private fun store(
        oldRecord: () -> String? = PinRecord(context, old.name)::read,
        readBack: (File) -> ByteArray = File::readBytes,
        folder: File = directory,
    ) = SystemSecItemStore(folder = lazyOf(folder), oldRecord = oldRecord, keyAlias = alias, readBack = readBack)

    /** A store whose 1.7.2 file must not be read, because the app has its own record. */
    private fun storeThatNeverReadsTheOldFile() = store(oldRecord = { throw AssertionError("read the 1.7.2 file") })

    private fun ownFile(account: String = StoredPinRecord.account) =
        directory.resolve("${StoredPinRecord.service}.$account")

    private val attemptsFile get() = ownFile(PinAttemptStore.account)

    private fun writeOldPin() = old.write(PinRecord.account, record)

    private fun tracker(store: SystemSecItemStore) = PinAttemptTracker(
        PinAttemptStore(store),
        monotonic = { 100.0 },
        bootCount = { 1 },
        now = { Instant.parse("2026-01-01T00:00:00Z") },
    )

    @Test
    fun theFirstReadMovesThePinAndItVerifies() {
        writeOldPin()
        val oldBytes = old.file.readBytes()

        val read = StoredPinRecord(store()).read()

        assertEquals(record, read)
        assertTrue(PinHasher.verify("135790", read))
        assertFalse(PinHasher.verify("135791", read))
        assertTrue(ownFile().exists())
        assertArrayEquals(oldBytes, old.file.readBytes())
        assertTrue(androidKeyStore().containsAlias(old.name))
    }

    @Test
    fun aSecondLaunchReadsTheAppsOwnRecordAndNeverTheOldFile() {
        writeOldPin()
        StoredPinRecord(store()).read()

        assertEquals(record, StoredPinRecord(storeThatNeverReadsTheOldFile()).read())
    }

    @Test
    fun aChangedPinIsNotReplacedByTheOldOne() {
        writeOldPin()
        val oldBytes = old.file.readBytes()
        StoredPinRecord(store()).read()

        StoredPinRecord(store()).write(newRecord)

        assertEquals(newRecord, StoredPinRecord(storeThatNeverReadsTheOldFile()).read())
        assertArrayEquals(oldBytes, old.file.readBytes())
        assertTrue(androidKeyStore().containsAlias(old.name))
    }

    @Test
    fun aPinSetBeforeAnyReadLeavesTheOldFileAlone() {
        writeOldPin()
        val oldBytes = old.file.readBytes()

        StoredPinRecord(store()).write(newRecord)

        assertEquals(newRecord, StoredPinRecord(storeThatNeverReadsTheOldFile()).read())
        assertArrayEquals(oldBytes, old.file.readBytes())
    }

    @Test
    fun aPinSetWhileTheOldOneIsStillMovingIsKept() {
        val moving = CountDownLatch(1)
        val release = CountDownLatch(1)
        val isFirstRead = AtomicBoolean(true)
        val store = store(oldRecord = {
            if (isFirstRead.getAndSet(false)) {
                moving.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
            record
        })
        val reader = thread { StoredPinRecord(store).read() }
        assertTrue(moving.await(10, TimeUnit.SECONDS))

        val writer = thread { StoredPinRecord(store).write(newRecord) }
        writer.join(500)
        assertTrue("the write did not wait for the move", writer.isAlive)
        release.countDown()
        reader.join(10_000)
        writer.join(10_000)

        assertEquals(newRecord, StoredPinRecord(storeThatNeverReadsTheOldFile()).read())
    }

    @Test
    fun aMissingOldFileIsNoPinAndNothingIsWritten() {
        assertNull(StoredPinRecord(store()).read())

        assertEquals(emptyList<String>(), directory.list()!!.toList())
        assertFalse(androidKeyStore().containsAlias(alias))
        assertFalse(old.file.exists())
    }

    private fun assertNoPinAndAPinCanBeSet() {
        val oldBytes = old.file.readBytes()

        assertNull(StoredPinRecord(store()).read())

        assertEquals(emptyList<String>(), directory.list()!!.toList())
        assertArrayEquals(oldBytes, old.file.readBytes())
        StoredPinRecord(store()).write(newRecord)
        assertEquals(newRecord, StoredPinRecord(store()).read())
        assertArrayEquals(oldBytes, old.file.readBytes())
    }

    @Test
    fun anOldFileEmptiedOfEntriesIsNoPin() {
        writeOldPin()
        old.removeEveryEntry()

        assertNoPinAndAPinCanBeSet()
    }

    @Test
    fun anOldFileWithNoPinIsNoPin() {
        old.write("another_key", "abc:def")

        assertNoPinAndAPinCanBeSet()
    }

    private fun assertUnreadableAndNoPinCanBeSet() {
        val oldBytes = old.file.readBytes()
        val pinRecord = StoredPinRecord(store())

        assertThrows(PinRecordError.Keychain::class.java) { pinRecord.read() }
        assertThrows(PinRecordError.Keychain::class.java) { pinRecord.write(newRecord) }
        // Tried again, and not remembered as "no PIN".
        assertThrows(PinRecordError.Keychain::class.java) { pinRecord.read() }

        assertEquals(emptyList<String>(), directory.list()!!.toList())
        assertFalse(androidKeyStore().containsAlias(alias))
        assertArrayEquals(oldBytes, old.file.readBytes())
    }

    @Test
    fun anOldFileCutShortIsUnreadableUntilItCanBeReadAgain() {
        writeOldPin()
        val whole = old.file.readBytes()
        old.cutShort()

        assertUnreadableAndNoPinCanBeSet()

        old.replaceStoredBytes(whole)
        assertEquals(record, StoredPinRecord(store()).read())
    }

    @Test
    fun anOldFileWithADamagedValueIsUnreadable() {
        writeOldPin()
        old.damageValue()

        assertUnreadableAndNoPinCanBeSet()
    }

    @Test
    fun anOldFileWhoseMasterKeyIsGoneIsUnreadable() {
        writeOldPin()
        old.deleteMasterKey()

        assertUnreadableAndNoPinCanBeSet()

        assertFalse(androidKeyStore().containsAlias(old.name))
    }

    @Test
    fun aStopBetweenTheWriteAndTheCheckLeavesNoRecordOfTheAppsOwn() {
        writeOldPin()

        assertThrows(ProcessStopped::class.java) {
            StoredPinRecord(store(readBack = { throw ProcessStopped() })).read()
        }

        assertFalse(ownFile().exists())
        assertEquals(record, StoredPinRecord(store()).read())
        assertTrue(ownFile().exists())
    }

    private fun assertNotMovedThenMovedByTheNextRead(readBack: (File) -> ByteArray) {
        writeOldPin()
        val oldBytes = old.file.readBytes()

        assertEquals(record, StoredPinRecord(store(readBack = readBack)).read())

        assertFalse(ownFile().exists())
        assertArrayEquals(oldBytes, old.file.readBytes())
        assertEquals(record, StoredPinRecord(store()).read())
        assertTrue(ownFile().exists())
    }

    @Test
    fun aFailedReadBackAnswersTheOldRecordAndTheNextReadMovesIt() {
        assertNotMovedThenMovedByTheNextRead { throw IOException("read back") }
    }

    @Test
    fun aReadBackThatDiffersIsNotMoved() {
        // Another record under the same key, so that it opens and only the comparison can fail.
        val otherFolder = directory.resolve("other").apply { assertTrue(mkdirs()) }
        StoredPinRecord(store(oldRecord = { null }, folder = otherFolder)).write(newRecord)
        val other = otherFolder.listFiles()!!.single().readBytes()

        assertNotMovedThenMovedByTheNextRead { other }
    }

    @Test
    fun aWriteThatFailsKeepsThePreviousRecord() {
        StoredPinRecord(store(oldRecord = { null })).write(record)

        assertThrows(PinRecordError.Keychain::class.java) {
            StoredPinRecord(store(readBack = { throw IOException("read back") })).write(newRecord)
        }

        assertEquals(record, StoredPinRecord(storeThatNeverReadsTheOldFile()).read())
    }

    @Test
    fun aWriteThatIsCutOffKeepsThePreviousRecord() {
        StoredPinRecord(store(oldRecord = { null })).write(record)

        assertThrows(ProcessStopped::class.java) {
            StoredPinRecord(store(readBack = { throw ProcessStopped() })).write(newRecord)
        }

        assertEquals(record, StoredPinRecord(storeThatNeverReadsTheOldFile()).read())
    }

    /** Writes a record of the app's own, [breaks] it, and checks that nothing reads it, replaces it or goes round it. */
    private fun assertOwnRecordUnreadableAfter(breaks: (ByteArray) -> Unit) {
        writeOldPin()
        StoredPinRecord(store()).read()
        breaks(ownFile().readBytes())
        val broken = ownFile().readBytes()
        val hasKey = androidKeyStore().containsAlias(alias)
        val pinRecord = StoredPinRecord(storeThatNeverReadsTheOldFile())

        assertThrows(PinRecordError.Keychain::class.java) { pinRecord.read() }
        assertThrows(PinRecordError.Keychain::class.java) { pinRecord.write(newRecord) }

        assertArrayEquals(broken, ownFile().readBytes())
        assertEquals(hasKey, androidKeyStore().containsAlias(alias))
    }

    @Test
    fun anOwnRecordWhoseKeyIsGoneIsUnreadable() =
        assertOwnRecordUnreadableAfter { androidKeyStore().deleteEntry(alias) }

    @Test
    fun aDamagedOwnRecordIsUnreadable() = assertOwnRecordUnreadableAfter { bytes ->
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 1).toByte()
        ownFile().writeBytes(bytes)
    }

    @Test
    fun anEmptyOwnRecordIsUnreadable() = assertOwnRecordUnreadableAfter { ownFile().writeBytes(ByteArray(0)) }

    @Test
    fun anOwnRecordCutShortIsUnreadable() =
        assertOwnRecordUnreadableAfter { bytes -> ownFile().writeBytes(bytes.copyOf(bytes.size / 2)) }

    @Test
    fun aNewStoreAndTrackerReadTheSameAttemptState() {
        repeat(PinAttemptTracker.lockoutThreshold) { tracker(storeThatNeverReadsTheOldFile()).recordFailure() }

        val tracker = tracker(storeThatNeverReadsTheOldFile())
        val state = tracker.state()

        assertEquals(PinAttemptTracker.lockoutThreshold, state.failures)
        assertNotNull(tracker.activeLockout(state))
    }

    @Test
    fun withNoSavedAttemptStateThereAreNoFailuresAndNoLockout() {
        assertEquals(PinAttemptState.cleared, tracker(storeThatNeverReadsTheOldFile()).state())
    }

    private fun assertAttemptStateUnreadableAfter(breaks: () -> Unit) {
        tracker(storeThatNeverReadsTheOldFile()).recordFailure()
        breaks()
        val broken = attemptsFile.readBytes()
        val tracker = tracker(storeThatNeverReadsTheOldFile())

        assertThrows(PinAttemptStoreError::class.java) { tracker.state() }
        assertThrows(PinAttemptStoreError::class.java) { tracker.recordFailure() }

        assertArrayEquals(broken, attemptsFile.readBytes())
    }

    @Test
    fun aDamagedAttemptStateIsNotReadAsZero() = assertAttemptStateUnreadableAfter {
        attemptsFile.writeBytes(attemptsFile.readBytes().copyOf(20))
    }

    @Test
    fun anAttemptStateWhoseKeyIsGoneIsNotReadAsZero() =
        assertAttemptStateUnreadableAfter { androidKeyStore().deleteEntry(alias) }

    @Test
    fun noFileHoldsTheRecordOrTheAttemptStateAsPlainText() {
        writeOldPin()
        StoredPinRecord(store()).read()
        tracker(store()).recordFailure()

        val stored = listOf(ownFile(), attemptsFile).map { it.readBytes().toString(Charsets.ISO_8859_1) }

        val plainText = record.split(':') + "failures"
        assertTrue(stored.none { bytes -> plainText.any { it in bytes } })
    }

    private fun services(pinStore: SystemSecItemStore) = AppServices(
        databasePath = directory.resolve("prayer_app.db").path,
        scope = CoroutineScope(SupervisorJob()),
        preferences = AppPreferences(MemoryStore()),
        diagnosticLog = DiagnosticLog(directory),
        reminderCenter = { SystemReminderCenter(context, it) },
        pinStore = pinStore,
        bootCount = { 1 },
    )

    @Test
    fun buildingTheAppServicesTouchesNoFileOrKey() {
        val untouched = SystemSecItemStore(
            folder = lazy { throw AssertionError("asked for the folder") },
            oldRecord = { throw AssertionError("read the 1.7.2 file") },
            keyAlias = alias,
        )

        services(untouched)

        assertFalse(androidKeyStore().containsAlias(alias))
    }

    @Test
    fun theAppServicesLockoutIsTimedFromBootWithSleepIncluded() {
        val services = services(store())
        val before = SystemClock.elapsedRealtime() / 1000.0

        repeat(PinAttemptTracker.lockoutThreshold) { services.pinAttempts.recordFailure() }

        val armed = services.pinAttempts.state().armedMonotonic!!
        assertTrue(armed in before..SystemClock.elapsedRealtime() / 1000.0)
    }
}
