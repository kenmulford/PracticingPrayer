package com.multithreadedllc.prayercards

import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.backup.PreparedRestore
import com.multithreadedllc.prayercards.backup.RestoreCompletion
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabaseError
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.data.prayerIds
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import java.io.File
import java.time.Instant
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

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

    @Volatile
    var recorded = emptyList<ReminderRequest>()

    override fun shownReminders(): List<ShownReminder> = emptyList()

    override fun removeShown(prayerId: Long) = Unit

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

    override fun recordedRequests(): List<ReminderRequest> {
        calls += "recordedRequests"
        return recorded
    }

    override fun post(prayerId: Long, body: String) {
        calls += "post $prayerId"
    }
}

/** `long-upgraded.db` plans one reminder, for prayer 7. */
private val FIRST_REBUILD =
    listOf("recordedRequests", "removeLegacyRequests", "removeAllPendingRequests", "add 7")
private val LATER_REBUILD = listOf("recordedRequests", "removeAllPendingRequests", "add 7")

@RunWith(AndroidJUnit4::class)
class AppServicesTests {
    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val opens = AtomicInteger()
    private var opened: PrayerDatabase? = null
    private val store = MemoryStore()
    private val center = FakeReminderCenter()
    private var readPrayerIds: (() -> List<Long>)? = null

    /** One for each test, because a restore's leftover sits beside the database. */
    private val directory: File
        get() = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
            .resolve("AppServicesTests-${testName.methodName}")

    private val file: File
        get() = directory.resolve("prayer_app.db")

    private val leftover: File
        get() = directory.resolve("prayer_app_backup.tmp")

    private val diagnosticLog = DiagnosticLog(
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.resolve("AppServicesTests"),
    )

    private fun services(beforeOpen: () -> Unit = {}) = AppServices(
        databasePath = file.path,
        scope = scope,
        preferences = AppPreferences(store),
        diagnosticLog = diagnosticLog,
        reminderCenter = { prayerIds ->
            readPrayerIds = prayerIds
            center
        },
        openDatabase = { path ->
            opens.incrementAndGet()
            beforeOpen()
            PrayerDatabase.openOrCreate(path).also { opened = it }
        },
    )

    private fun Job.await() = runBlocking { withTimeout(10_000) { join() } }

    private fun rebuildAndWait(services: AppServices) =
        runBlocking { withTimeout(10_000) { services.reminders.reconcile() } }

    private fun createDatabase(vararg tables: String) {
        SQLiteDatabase.openOrCreateDatabase(file, null).use { database ->
            tables.forEach { database.execSQL("CREATE TABLE $it (Id integer primary key)") }
        }
    }

    private fun createPrayerDatabase() =
        PrayerDatabase.openOrCreate(file.path).use { SchemaUpkeep.runAtLaunch(it) }

    private fun writeUnreadableFile() = file.writeBytes(ByteArray(4096) { 0x41 })

    private fun copyFixtureDatabase(to: File = file) {
        InstrumentationRegistry.getInstrumentation().context.assets.open("long-upgraded.db").use { from ->
            to.outputStream().use(from::copyTo)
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
    fun createDirectory() {
        removeDirectory()
        assertTrue(directory.mkdirs())
    }

    @After
    fun tearDown() {
        scope.cancel()
        opened?.close()
        removeDirectory()
    }

    private fun removeDirectory() {
        directory.setWritable(true)
        directory.deleteRecursively()
    }

    @Test
    fun aMissingFileIsCreatedAndUpgraded() {
        // The default `openDatabase`, which is the one the app runs.
        val services = AppServices(
            databasePath = file.path,
            scope = scope,
            preferences = AppPreferences(store),
            diagnosticLog = diagnosticLog,
            reminderCenter = { center },
        )

        services.open().await()

        assertEquals(AppServices.Phase.Open, services.phase.value)
        val archived = SchemaUpkeep.archivedBoxId(services.database!!)!!
        assertEquals(archived.toInt(), store.values["ArchivedFolderId"])
        services.database!!.close()
    }

    @Test
    fun aFileThatIsNotSqliteFailsAndKeepsItsBytes() {
        writeUnreadableFile()
        val bytes = file.readBytes()
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertThrows(PrayerDatabaseError.NotADatabase::class.java) { PrayerDatabase(file.path) }
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test
    fun aFailedUpgradeClosesTheConnection() {
        // The upkeep cannot create its index under a name that a table holds.
        createDatabase("PrayerRequest_PrayerCardId")
        val bytes = file.readBytes()
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertArrayEquals(bytes, file.readBytes())
        assertOpenedConnectionIsClosed()
    }

    @Test
    fun aLeftoverIsPutBackBeforeADatabaseIsCreated() {
        copyFixtureDatabase(to = leftover)
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertEquals((1L..7L).toList(), services.database!!.prayerIds())
        assertFalse(leftover.exists())
    }

    @Test
    fun aLeftoverThatCannotBePutBackFailsWithNothingOpenedOrCreated() {
        copyFixtureDatabase(to = leftover)
        assertTrue(directory.setWritable(false))
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertEquals(0, opens.get())
        assertFalse(file.exists())
        assertTrue(leftover.exists())
    }

    @Test
    fun aLeftoverBesideAUsedDatabaseIsSetAsideOnceThatOpens() {
        copyFixtureDatabase()
        copyFixtureDatabase(to = leftover)
        val services = services()

        services.open().await()

        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertFalse(leftover.exists())
    }

    @Test
    fun aRestoreHoldsTheRebuildsUntilItEnds() {
        copyFixtureDatabase()
        val services = services()
        services.open().await()
        center.calls.clear()

        services.beginRestore()
        assertEquals(AppServices.Phase.Restoring, services.phase.value)
        services.reconcileReminders().await()
        services.open().await()
        assertEquals(emptyList<String>(), center.calls)
        assertEquals(1, opens.get())

        services.endRestoreBeforeSwap()
        assertEquals(AppServices.Phase.Open, services.phase.value)
        services.reconcileReminders().await()
        assertEquals(LATER_REBUILD, center.calls)
    }

    @Test
    fun eachReplacedDatabaseRaisesTheGeneration() {
        val services = services()
        assertEquals(0, services.databaseGeneration.value)

        services.didReplaceDatabase()
        services.didReplaceDatabase()

        assertEquals(2, services.databaseGeneration.value)
    }

    @Test
    fun reopeningAfterAReplacementStoresTheArchivedCollectionIdAgain() {
        copyFixtureDatabase()
        val services = services()
        services.open().await()
        val copy = directory.resolve("copy.db")
        copyFixtureDatabase(to = copy)
        store.values["ArchivedFolderId"] = 0

        services.replaceData(PrayerDatabase::close, File::renameTo) {
            PreparedRestore(copy, RestoreCompletion.Everything)
        }!!.await()

        assertNotEquals(0, store.values["ArchivedFolderId"])
    }

    @Test
    fun tryingAgainOpensOnceTheFileCanBeRead() {
        writeUnreadableFile()
        val release = CountDownLatch(1)
        val services = services { if (opens.get() > 1) release.await(10, TimeUnit.SECONDS) }
        services.open().await()
        assertTrue(file.delete())
        createPrayerDatabase()

        val retry = services.open()

        assertEquals(AppServices.Phase.Opening, services.phase.value)
        release.countDown()
        retry.await()
        assertEquals(AppServices.Phase.Open, services.phase.value)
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
        assertEquals(AppServices.Phase.Open, services.phase.value)
    }

    @Test
    fun openIfNeededDoesNotOpenAgainAfterAFailure() {
        writeUnreadableFile()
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
    fun withNoOpenDatabaseNoAlarmIsChangedAndTheFlagStaysUnsetUntilTryingAgainOpensIt() {
        writeUnreadableFile()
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
    fun aWaitedForRebuildThatFailsThrowsToItsCallerAndTheNextOneStillRuns() {
        copyFixtureDatabase()
        val services = services()
        services.open().await()
        center.failure = IllegalStateException("Heal")

        val thrown = assertThrows(IllegalStateException::class.java) { rebuildAndWait(services) }

        assertEquals("Heal", thrown.message)
        center.failure = null
        center.calls.clear()
        rebuildAndWait(services)
        assertEquals(LATER_REBUILD, center.calls)
    }

    @Test
    fun cancellingACallerThatWaitsLeavesItsRebuildRunning() {
        copyFixtureDatabase()
        val services = services()
        services.open().await()
        center.calls.clear()
        center.removals.drainPermits()
        val release = CountDownLatch(1)
        center.hold = release
        val caller = CoroutineScope(Dispatchers.Default).launch { services.reminders.reconcile() }
        assertARebuildStarts()

        caller.cancel()
        caller.await()
        release.countDown()
        services.reconcileReminders().await()

        assertEquals(LATER_REBUILD + LATER_REBUILD, center.calls)
    }

    @Test
    fun aRebuildWithNoReminderTurnedOnLeavesNothingPending() {
        createPrayerDatabase()

        services().open().await()

        assertEquals(listOf("recordedRequests", "removeLegacyRequests", "removeAllPendingRequests"), center.calls)
    }

    @Test
    fun aRebuildWithNotificationsOffLeavesNothingPending() {
        copyFixtureDatabase()
        AppPreferences(store).allowNotifications = false

        services().open().await()

        assertEquals(listOf("removeLegacyRequests", "removeAllPendingRequests"), center.calls)
    }

    @Test
    fun turningNotificationsOffStoresFalseAndRemovesThePendingAndTheShownOnes() {
        copyFixtureDatabase()
        val services = services()
        services.open().await()
        center.calls.clear()
        val cleared = AtomicInteger()

        services.turnNotificationsOff { cleared.incrementAndGet() }.await()

        assertEquals(false, store.values["AllowNotifications"])
        // The rebuild's removal, between the one before it is waited for and the one after.
        assertEquals(List(3) { "removeAllPendingRequests" }, center.calls)
        assertEquals(2, cleared.get())
    }

    @Test
    fun aRebuildAlreadyRunningCannotBringBackWhatTurningOffRemoved() {
        copyFixtureDatabase()
        val services = services()
        services.open().await()
        center.calls.clear()
        center.removals.drainPermits()
        val release = CountDownLatch(1)
        center.hold = release
        val running = services.reconcileReminders()
        assertARebuildStarts()

        val off = services.turnNotificationsOff {}
        assertARebuildStarts()
        release.countDown()
        running.await()
        off.await()

        assertEquals(1, center.calls.count { it == "add 7" })
        assertTrue(center.calls.lastIndexOf("removeAllPendingRequests") > center.calls.indexOf("add 7"))
    }

    @Test
    fun aBroadcastRebuildOpensTheDatabaseAndFinishesAfterTheRebuild() {
        copyFixtureDatabase()
        val release = CountDownLatch(1)
        center.hold = release
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterBroadcast { finished.countDown() }

        assertARebuildStarts()
        assertFalse("finished during the rebuild", finished.await(500, TimeUnit.MILLISECONDS))
        release.countDown()
        finished.awaitWithin()
        assertEquals(FIRST_REBUILD + LATER_REBUILD, center.calls)
    }

    @Test
    fun aBroadcastRebuildChangesNoAlarmAndFinishesWhenTheDatabaseDoesNotOpen() {
        writeUnreadableFile()
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterBroadcast { finished.countDown() }

        finished.awaitWithin()
        assertEquals(emptyList<String>(), center.calls)
        assertEquals(emptyMap<String, Any>(), store.values)
    }

    @Test
    fun aFiredAlarmWithNoDatabaseAndNoLeftoverOpensNothingAndFinishes() {
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterAlarm { finished.countDown() }

        finished.awaitWithin()
        assertFalse(file.exists())
        assertEquals(0, opens.get())
        assertEquals(emptyList<String>(), center.calls)
        assertEquals(emptyMap<String, Any>(), store.values)
    }

    @Test
    fun aFiredAlarmOpensTheDatabaseAndFinishesAfterTheRebuild() {
        copyFixtureDatabase()
        val release = CountDownLatch(1)
        center.hold = release
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterAlarm { finished.countDown() }

        assertARebuildStarts()
        assertFalse("finished during the rebuild", finished.await(500, TimeUnit.MILLISECONDS))
        release.countDown()
        finished.awaitWithin()
        assertEquals(FIRST_REBUILD + LATER_REBUILD, center.calls)
    }

    @Test
    fun aFiredAlarmPutsARestoreLeftoverBackAndRebuilds() {
        copyFixtureDatabase(to = leftover)
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterAlarm { finished.countDown() }

        finished.awaitWithin()
        assertTrue(file.exists())
        assertEquals(FIRST_REBUILD + LATER_REBUILD, center.calls)
    }

    @Test
    fun aFiredAlarmPostsItsDuePrayerAndChangesNoOtherAlarmWhenTheDatabaseDoesNotOpen() {
        writeUnreadableFile()
        center.recorded = listOf(ReminderRequest(7, Instant.now()), ReminderRequest(8, Instant.now()))
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterAlarm(7) { finished.countDown() }

        finished.awaitWithin()
        assertEquals(listOf("recordedRequests", "post 7"), center.calls)
        assertEquals(emptyMap<String, Any>(), store.values)
    }

    @Test
    fun aFiredAlarmFinishesWhenTheRebuildFails() {
        copyFixtureDatabase()
        center.failure = IllegalStateException("Heal")
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterAlarm { finished.countDown() }

        finished.awaitWithin()
        assertEquals(2, center.calls.count { it == "removeAllPendingRequests" })
    }

    @Test
    fun aBroadcastRebuildFinishesWhenTheRebuildFails() {
        copyFixtureDatabase()
        center.failure = IllegalStateException("Heal")
        val finished = CountDownLatch(1)

        services().rebuildRemindersAfterBroadcast { finished.countDown() }

        finished.awaitWithin()
        assertEquals(2, center.calls.count { it == "removeAllPendingRequests" })
    }
}
