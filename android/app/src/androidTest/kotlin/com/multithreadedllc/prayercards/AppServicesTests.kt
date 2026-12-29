package com.multithreadedllc.prayercards

import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabaseError
import com.multithreadedllc.prayercards.prayerkit.data.RowCounts
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/** In memory, so that no test writes the app's settings. */
private class MapStore : KeyValueStore {
    val values = mutableMapOf<String, Any>()

    override fun get(key: String): Any? = values[key]

    override fun putBoolean(key: String, value: Boolean) {
        values[key] = value
    }

    override fun putInt(key: String, value: Int) {
        values[key] = value
    }

    override fun putString(key: String, value: String) {
        values[key] = value
    }
}

/** Records the calls, so that no test sets an alarm. */
private class FakeReminderCenter : ReminderCenter {
    val calls = CopyOnWriteArrayList<String>()

    /** One permit for each rebuild that reached the removal. */
    val removals = Semaphore(0)

    /** While set, a removal waits for it. */
    @Volatile
    var hold: CountDownLatch? = null

    @Volatile
    var failure: Exception? = null

    @Volatile
    var removedOnMainThread: Boolean? = null

    override fun removeLegacyRequests() {
        calls += "removeLegacyRequests"
    }

    override fun removeAllPendingRequests() {
        calls += "removeAllPendingRequests"
        removedOnMainThread = Looper.getMainLooper().isCurrentThread
        removals.release()
        hold?.await(10, TimeUnit.SECONDS)
        failure?.let { throw it }
    }

    override fun add(request: ReminderRequest) {
        calls += "add ${request.prayerId}"
    }
}

/** `long-upgraded.db` plans one reminder, for prayer 7. */
private val FIRST_REBUILD = listOf("removeLegacyRequests", "removeAllPendingRequests", "add 7")
private val LATER_REBUILD = listOf("removeAllPendingRequests", "add 7")

@RunWith(AndroidJUnit4::class)
class AppServicesTests {
    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val opens = AtomicInteger()
    private var opened: PrayerDatabase? = null
    private val store = MapStore()
    private val center = FakeReminderCenter()
    private var readPrayerIds: (() -> List<Long>)? = null

    private val file: File
        get() = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
            .resolve("AppServicesTests-${testName.methodName}.db")

    private fun services(beforeOpen: () -> Unit = {}) = AppServices(
        databasePath = file.path,
        scope = scope,
        preferences = AppPreferences(store),
        diagnosticLog = DiagnosticLog(
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.resolve("AppServicesTests"),
        ),
        reminderCenter = { prayerIds ->
            readPrayerIds = prayerIds
            center
        },
        openDatabase = { path ->
            opens.incrementAndGet()
            beforeOpen()
            PrayerDatabase(path).also { opened = it }
        },
    )

    private fun Job.await() = runBlocking { withTimeout(10_000) { join() } }

    private fun createDatabase(vararg tables: String) {
        SQLiteDatabase.openOrCreateDatabase(file, null).use { database ->
            tables.forEach { database.execSQL("CREATE TABLE $it (Id integer primary key)") }
        }
    }

    private fun createPrayerDatabase() = createDatabase("PrayerCard", "PrayerRequest", "PrayerTag", "CardBox")

    private fun copyFixtureDatabase() {
        InstrumentationRegistry.getInstrumentation().context.assets.open("long-upgraded.db").use { from ->
            file.outputStream().use(from::copyTo)
        }
    }

    private fun CountDownLatch.awaitWithin() = assertTrue("timed out", await(10, TimeUnit.SECONDS))

    private fun assertARebuildStarts() = assertTrue(center.removals.tryAcquire(10, TimeUnit.SECONDS))

    private fun assertOpenedConnectionIsClosed() {
        assertThrows(RuntimeException::class.java) {
            opened!!.read { connection -> connection.prepare("SELECT 1").use { it.step() } }
        }
    }

    @Before
    fun removeFile() {
        SQLiteDatabase.deleteDatabase(file)
    }

    @After
    fun tearDown() {
        scope.cancel()
        opened?.close()
        SQLiteDatabase.deleteDatabase(file)
    }

    @Test
    fun aMissingFileFailsAndCreatesNothing() {
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertFalse(file.exists())
        assertThrows(PrayerDatabaseError.FileNotFound::class.java) { PrayerDatabase(file.path) }
    }

    @Test
    fun aFileThatIsNotSqliteFailsAndKeepsItsBytes() {
        val bytes = ByteArray(4096) { 0x41 }
        file.writeBytes(bytes)
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertThrows(PrayerDatabaseError.NotADatabase::class.java) { PrayerDatabase(file.path) }
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test
    fun aZeroLengthFileFailsAndItsConnectionIsClosed() {
        file.writeBytes(ByteArray(0))
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertEquals(0L, file.length())
        assertOpenedConnectionIsClosed()
    }

    @Test
    fun aDatabaseWithoutTheFourTablesFailsAndItsConnectionIsClosed() {
        createDatabase("Something")
        val bytes = file.readBytes()
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertArrayEquals(bytes, file.readBytes())
        assertOpenedConnectionIsClosed()
    }

    @Test
    fun tryingAgainOpensOnceTheFileIsThere() {
        val release = CountDownLatch(1)
        val services = services { if (opens.get() > 1) release.await(10, TimeUnit.SECONDS) }
        services.open().await()
        createPrayerDatabase()

        val retry = services.open()

        assertEquals(AppServices.Phase.Opening, services.phase.value)
        release.countDown()
        retry.await()
        assertEquals(AppServices.Phase.Open(RowCounts(0, 0, 0, 0)), services.phase.value)
    }

    @Test
    fun theDatabaseIsOpenedOffTheMainThread() {
        createPrayerDatabase()
        var onMainThread: Boolean? = null
        val services = services { onMainThread = Looper.getMainLooper().isCurrentThread }

        InstrumentationRegistry.getInstrumentation().runOnMainSync { services.openIfNeeded() }
        services.openIfNeeded().await()

        assertEquals(false, onMainThread)
    }

    @Test
    fun aRunningOrSucceededOpenIsNotRepeated() {
        createPrayerDatabase()
        val release = CountDownLatch(1)
        val services = services { release.await(10, TimeUnit.SECONDS) }

        val first = services.openIfNeeded()
        assertSame(first, services.open())
        assertSame(first, services.openIfNeeded())
        release.countDown()
        first.await()
        services.open().await()

        assertEquals(1, opens.get())
        assertTrue(services.phase.value is AppServices.Phase.Open)
    }

    @Test
    fun openIfNeededDoesNotOpenAgainAfterAFailure() {
        val services = services()
        services.openIfNeeded().await()

        services.openIfNeeded().await()

        assertEquals(1, opens.get())
    }

    @Test
    fun anOpenRebuildsTheRemindersFromTheDatabase() {
        copyFixtureDatabase()

        services().open().await()

        assertEquals(FIRST_REBUILD, center.calls)
        assertEquals(true, store.values["NativeRemindersMigrated"])
        assertEquals((1L..7L).toList(), readPrayerIds!!())
    }

    @Test
    fun withNoDatabaseNoAlarmIsChangedAndTheFlagStaysUnsetUntilTryingAgainOpensIt() {
        val services = services()
        services.open().await()
        services.reconcileReminders().await()
        assertEquals(emptyList<String>(), center.calls)
        assertEquals(emptyMap<String, Any>(), store.values)

        copyFixtureDatabase()
        services.open().await()

        assertEquals(FIRST_REBUILD, center.calls)
    }

    @Test
    fun rebuildsRunOneAtATimeAndNoneIsCancelledWithItsCaller() {
        copyFixtureDatabase()
        val services = services()
        services.open().await()
        center.calls.clear()
        center.removals.drainPermits()
        val release = CountDownLatch(1)
        center.hold = release

        val first = services.reconcileReminders()
        assertARebuildStarts()
        val requested = CountDownLatch(1)
        val caller = CoroutineScope(Dispatchers.Default).launch {
            val rebuild = services.reconcileReminders()
            requested.countDown()
            rebuild.join()
        }
        requested.awaitWithin()
        assertFalse(
            "the second rebuild did not wait for the first",
            center.removals.tryAcquire(500, TimeUnit.MILLISECONDS),
        )
        caller.cancel()
        release.countDown()
        first.await()
        services.reconcileReminders().await()

        assertEquals(LATER_REBUILD + LATER_REBUILD + LATER_REBUILD, center.calls)
    }

    @Test
    fun aRebuildRunsOffTheMainThread() {
        copyFixtureDatabase()
        val services = services()
        services.open().await()
        center.removedOnMainThread = null
        var rebuild: Job? = null

        InstrumentationRegistry.getInstrumentation().runOnMainSync { rebuild = services.reconcileReminders() }
        rebuild!!.await()

        assertEquals(false, center.removedOnMainThread)
    }

    @Test
    fun aFailedRebuildDoesNotEndTheAppAndTheNextOneTriesAgain() {
        copyFixtureDatabase()
        center.failure = IllegalStateException("Heal")
        val services = services()
        services.open().await()
        center.failure = null
        center.calls.clear()

        services.reconcileReminders().await()

        assertEquals(LATER_REBUILD, center.calls)
    }

    @Test
    fun theUpdateRebuildOpensTheDatabaseAndFinishesAfterTheRebuild() {
        copyFixtureDatabase()
        val release = CountDownLatch(1)
        center.hold = release
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterUpdate { finished.countDown() }

        assertARebuildStarts()
        assertFalse("finished during the rebuild", finished.await(500, TimeUnit.MILLISECONDS))
        release.countDown()
        finished.awaitWithin()
        assertEquals(FIRST_REBUILD + LATER_REBUILD, center.calls)
    }

    @Test
    fun theUpdateRebuildFinishesWhenThereIsNoDatabase() {
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterUpdate { finished.countDown() }

        finished.awaitWithin()
        assertEquals(emptyList<String>(), center.calls)
        assertEquals(emptyMap<String, Any>(), store.values)
        assertFalse(file.exists())
    }

    @Test
    fun theUpdateRebuildFinishesWhenTheRebuildFails() {
        copyFixtureDatabase()
        center.failure = IllegalStateException("Heal")
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterUpdate { finished.countDown() }

        finished.awaitWithin()
        assertEquals(2, center.calls.count { it == "removeAllPendingRequests" })
    }
}
