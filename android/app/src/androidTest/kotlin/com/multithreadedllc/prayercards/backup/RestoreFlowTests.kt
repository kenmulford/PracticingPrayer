package com.multithreadedllc.prayercards.backup

import android.app.ActivityManager
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialBackupImporter
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialExportPayload
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.prayerIds
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** The cards of `long-upgraded.db`, which the shared backups were made from, in the order of their IDs. */
private val FIXTURE_CARDS = listOf("General", "Fixture Card 1", "Fixture Card 2", "Quick Add")
private val FIXTURE_PRAYERS = (1L..7L).toList()

/** Sets no alarm, records what each rebuild read and holds a rebuild as a test asks. */
private class RecordingReminderCenter : ReminderCenter {
    lateinit var prayerIds: () -> List<Long>

    /** The prayers of the database that each rebuild ran on. */
    val rebuilds = CopyOnWriteArrayList<List<Long>>()

    /** One permit for each rebuild that reached the removal. */
    val removals = Semaphore(0)

    /** While set, a removal waits for it. */
    @Volatile
    var hold: CountDownLatch? = null

    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() {
        rebuilds += prayerIds()
        removals.release()
        hold?.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
    }

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

/** Holds the thread that reaches it until [release]. */
private class Gate {
    private val arrived = CountDownLatch(1)
    private val released = CountDownLatch(1)

    fun hold() {
        arrived.countDown()
        released.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
    }

    fun awaitArrival() = assertTrue("timed out", arrived.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))

    fun release() = released.countDown()
}

/** The last step of a restore, over a database folder of each test's own. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RestoreFlowTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val store = MemoryStore()
    private val preferences = AppPreferences(store)
    private val center = RecordingReminderCenter()
    private val opens = AtomicInteger()
    private val connections = CopyOnWriteArrayList<PrayerDatabase>()
    private val gates = mutableListOf<Gate>()

    /** Run by the next open alone, before it opens. */
    private val nextOpen = AtomicReference<(() -> Unit)?>(null)

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("RestoreFlowTests-${testName.methodName}")

    private val file: File get() = directory.resolve("prayer_app.db")
    private val leftover: File get() = directory.resolve("prayer_app_backup.tmp")
    private val preparedCopy: File get() = directory.resolve("prayer_app_restore.db")
    private val stagedArchive: File get() = directory.resolve("staged.pcrd")

    private fun services() = AppServices(
        databasePath = file.path,
        scope = scope,
        preferences = preferences,
        diagnosticLog = DiagnosticLog(directory),
        reminderCenter = { prayerIds -> center.also { it.prayerIds = prayerIds } },
        openDatabase = { path ->
            opens.incrementAndGet()
            nextOpen.getAndSet(null)?.invoke()
            PrayerDatabase.openOrCreate(path).also { connections += it }
        },
        isOnboardingSuppressed = true,
    ).also { it.notificationAuthorization = FakeNotificationAuthorization() }

    private fun copyAsset(name: String, to: File) {
        instrumentation.context.assets.open(name).use { from -> to.outputStream().use(from::copyTo) }
    }

    private fun asset(name: String): ByteArray = instrumentation.context.assets.open(name).use { it.readBytes() }

    private fun edit(database: File, vararg statements: String) {
        PrayerDatabase(database.path).use { opened ->
            opened.write { connection -> statements.forEach(connection::execSQL) }
        }
    }

    /** A fresh install whose one card is renamed, so that a test can tell it from a restored one. */
    private fun createOriginalDatabase() {
        copyAsset("fresh-install.db", file)
        edit(file, "UPDATE PrayerCard SET Title = 'Original' WHERE Id = 1")
    }

    private fun openOriginal(): AppServices {
        createOriginalDatabase()
        return services().also { it.openIfNeeded().await() }
    }

    /** A backup of the shared contracts, staged as a picked file is. */
    private fun staged(name: String): File = stagedArchive.also { copyAsset(name, it) }

    /** A staged backup of the contract database [name] once [statements] ran on it. */
    private fun stagedBackupOf(name: String, vararg statements: String): File {
        val source = directory.resolve("source.db").also { copyAsset(name, it) }
        edit(source, *statements)
        val backup = BackupArchive.export(source, confidential = null, directory.resolve("exports"))
        return backup.copyTo(stagedArchive, overwrite = true)
    }

    private fun protectedCards(blob: ByteArray): ConfidentialExportPayload =
        ConfidentialBackupImporter.decode(blob, asset("passphrase.txt").decodeToString().trim())

    private fun Job.await() = runBlocking { withTimeout(TIMEOUT_MILLIS) { join() } }

    private fun restore(
        services: AppServices,
        archive: File,
        confidential: ConfidentialExportPayload? = null,
        hasProtectedPart: Boolean = false,
        flow: RestoreFlow = RestoreFlow(services),
    ) {
        val restore = flow.restore(archive, confidential, hasProtectedPart)
        assertNotNull(restore)
        restore!!.await()
    }

    private fun gate() = Gate().also { gates += it }

    private fun AppServices.cardTitles(): List<String> = checkNotNull(database).read { connection ->
        connection.prepare("SELECT Title FROM PrayerCard ORDER BY Id").use { row ->
            buildList { while (row.step()) add(row.getText(0)) }
        }
    }

    private fun AppServices.prayerIds() = checkNotNull(database).prayerIds()

    private fun assertNothingIsLeft() {
        assertFalse(stagedArchive.exists())
        assertFalse(preparedCopy.exists())
        assertFalse(leftover.exists())
    }

    private fun assertNothingWasReplaced(services: AppServices, before: PrayerDatabase?) {
        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertEquals(0, services.databaseGeneration.value)
        assertSame(before, services.database)
        assertEquals(listOf("Original"), services.cardTitles())
        assertNothingIsLeft()
    }

    private fun assertTheOldDataIsBack(services: AppServices) {
        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertEquals(1, services.databaseGeneration.value)
        assertEquals(RestoreFailure.General, services.restoreResult.value)
        assertEquals(listOf("Original"), services.cardTitles())
        assertNothingIsLeft()
    }

    private fun failingTheMoveOf(source: () -> File): (File, File) -> Boolean =
        { from, to -> from.name != source().name && from.renameTo(to) }

    private fun show(services: AppServices) = compose.setContent {
        WithoutKeyboard { PracticingPrayerTheme { AppShell(services) } }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun inDialog(label: Int) = hasText(string(label)) and hasAnyAncestor(isDialog())

    private fun awaitInDialog(label: Int) = compose.waitUntilAtLeastOneExists(inDialog(label), TIMEOUT_MILLIS)

    private fun choose(label: Int) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    @Before
    fun createDirectory() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
    }

    @After
    fun removeWhatTheTestMade() {
        gates.forEach { it.release() }
        center.hold?.countDown()
        scope.cancel()
        connections.forEach { it.close() }
        directory.deleteRecursively()
    }

    @Test
    fun aValidBackupReplacesTheDataAndTheAlarmsAreSetFromIt() {
        val services = openOriginal()
        val original = services.database
        center.rebuilds.clear()

        restore(services, staged("maui-made.pcrd"))

        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertEquals(RestoreCompletion.Everything, services.restoreResult.value)
        assertEquals(1, services.databaseGeneration.value)
        assertNotSame(original, services.database)
        assertEquals(FIXTURE_CARDS, services.cardTitles())
        assertEquals(FIXTURE_PRAYERS, services.prayerIds())
        assertEquals(listOf(FIXTURE_PRAYERS), center.rebuilds)
        assertNothingIsLeft()
    }

    @Test
    fun theNativeBackupRestoresWithoutItsProtectedCards() {
        val services = openOriginal()

        restore(services, staged("native-made.pcrd"), hasProtectedPart = true)

        assertEquals(RestoreCompletion.ProtectedCardsLeftOut, services.restoreResult.value)
        assertEquals(FIXTURE_CARDS, services.cardTitles())
        assertNothingIsLeft()
    }

    // The native archive holds no protected part, and the card of the native blob has an ID that the
    // archive's database already uses.
    @Test
    fun protectedCardsThatCannotBeAddedAreReportedAndTheRestIsRestored() {
        val services = openOriginal()

        restore(
            services,
            staged("native-made.pcrd"),
            confidential = protectedCards(asset("native/confidential.enc")),
            hasProtectedPart = true,
        )

        assertEquals(RestoreCompletion.ProtectedCardsNotAdded, services.restoreResult.value)
        assertEquals(FIXTURE_CARDS, services.cardTitles())
        assertEquals(FIXTURE_PRAYERS, services.prayerIds())
        assertNothingIsLeft()
    }

    @Test
    fun theRightPassphraseRestoresTheProtectedCards() {
        val services = openOriginal()
        val archive = staged("kotlin-made.pcrd")
        val cards = protectedCards(checkNotNull(BackupArchive.inspect(archive).confidentialPayload))

        restore(services, archive, confidential = cards, hasProtectedPart = true)

        assertEquals(RestoreCompletion.Everything, services.restoreResult.value)
        assertEquals(FIXTURE_CARDS, services.cardTitles())
        assertEquals(FIXTURE_PRAYERS, services.prayerIds())
    }

    @Test
    fun protectedCardsThatWereNotGivenAreLeftOut() {
        val services = openOriginal()

        restore(services, staged("kotlin-made.pcrd"), hasProtectedPart = true)

        assertEquals(RestoreCompletion.ProtectedCardsLeftOut, services.restoreResult.value)
        assertEquals(FIXTURE_CARDS - "Fixture Card 1", services.cardTitles())
    }

    @Test
    fun aBackupWithNoCardsAndNoPrayersRestoresEverything() {
        val services = openOriginal()
        val archive = stagedBackupOf("fresh-install.db", "DELETE FROM PrayerCard")

        restore(services, archive)

        assertEquals(RestoreCompletion.Everything, services.restoreResult.value)
        assertEquals(emptyList<Long>(), services.prayerIds())
        assertFalse("Original" in services.cardTitles())
    }

    @Test
    fun onlyTheArchivedCollectionIdChangesInTheSettings() {
        val services = openOriginal()
        preferences.archivedFolderId = 0
        val before = store.values.toMap()

        restore(services, staged("maui-made.pcrd"))

        assertNotEquals(0, preferences.archivedFolderId)
        assertEquals(before - "ArchivedFolderId", store.values - "ArchivedFolderId")
    }

    @Test
    fun aDamagedFileStopsBeforeTheSwap() {
        val services = openOriginal()
        val original = services.database
        stagedArchive.writeText("not a backup")

        restore(services, stagedArchive)

        assertEquals(RestoreFailure.InvalidBackup, services.restoreResult.value)
        assertNothingWasReplaced(services, original)
    }

    @Test
    fun aBackupWithoutItsPrayerTableIsInvalid() {
        val services = openOriginal()
        val original = services.database

        restore(services, stagedBackupOf("long-upgraded.db", "DROP TABLE PrayerRequest"))

        assertEquals(RestoreFailure.InvalidBackup, services.restoreResult.value)
        assertNothingWasReplaced(services, original)
    }

    @Test
    fun aBackupThatCannotOpenKeepsTheOriginalCards() {
        val services = openOriginal()
        val original = services.database
        val archive = stagedBackupOf(
            "long-upgraded.db",
            "DROP TABLE UserColor",
            "CREATE TABLE UserColor (Id integer primary key)",
        )

        restore(services, archive)

        assertTrue(services.restoreResult.value is RestoreFailure)
        assertNothingWasReplaced(services, original)
    }

    @Test
    fun tooLittleOrUnreadableFreeSpaceStopsBeforeTheSwap() {
        val services = openOriginal()
        val original = services.database
        val measured = mutableListOf<File>()
        // The second is what `usableSpace` answers for a path that cannot be read.
        val spaces = listOf<(File) -> Long>(
            { measured.add(it); 0L },
            { it.resolve("missing").usableSpace },
        )

        spaces.forEach { space ->
            services.closeRestoreResult()
            center.rebuilds.clear()

            restore(services, staged("maui-made.pcrd"), flow = RestoreFlow(services, availableBytes = space))

            assertEquals(RestoreFailure.InsufficientStorage, services.restoreResult.value)
            assertNothingWasReplaced(services, original)
            assertEquals(1, center.rebuilds.size)
        }
        assertEquals(listOf(directory), measured)
    }

    @Test
    fun aFailedCloseKeepsTheDatabaseOpenAndResetsNothing() {
        val services = openOriginal()
        val original = services.database
        val flow = RestoreFlow(services, closeDatabase = { error("Heal") })

        restore(services, staged("maui-made.pcrd"), flow = flow)

        assertEquals(RestoreFailure.General, services.restoreResult.value)
        assertNothingWasReplaced(services, original)
    }

    @Test
    fun aFailedSwapPutsTheOldDataBack() {
        val services = openOriginal()
        // The move of the copy into place, after the live database moved aside.
        val flow = RestoreFlow(services, rename = failingTheMoveOf { preparedCopy })

        restore(services, staged("maui-made.pcrd"), flow = flow)

        assertTheOldDataIsBack(services)
    }

    @Test
    fun aFailedOpenPutsTheOldDataBack() {
        val services = openOriginal()
        nextOpen.set { error("Heal") }

        restore(services, staged("maui-made.pcrd"))

        assertTheOldDataIsBack(services)
    }

    @Test
    fun anOldFileThatCannotBeDeletedStillRestores() {
        val services = openOriginal()
        // A folder with a file in it, which the delete of the old file cannot remove.
        nextOpen.set {
            assertTrue(leftover.delete() && leftover.mkdir())
            leftover.resolve("kept").writeText("")
        }

        restore(services, staged("maui-made.pcrd"))

        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertEquals(RestoreCompletion.Everything, services.restoreResult.value)
        assertEquals(FIXTURE_CARDS, services.cardTitles())
        assertTrue(leftover.exists())
    }

    @Test
    fun aFailedPutBackKeepsTheOldFileForTheNextOpen() {
        val services = openOriginal()
        nextOpen.set { error("Heal") }
        val opensBefore = opens.get()
        center.rebuilds.clear()

        restore(
            services,
            staged("maui-made.pcrd"),
            flow = RestoreFlow(services, rename = failingTheMoveOf { leftover }),
        )

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertNull(services.database)
        assertEquals(1, services.databaseGeneration.value)
        assertEquals(RestoreFailure.General, services.restoreResult.value)
        assertTrue(leftover.exists())
        assertFalse(file.exists())
        assertFalse(preparedCopy.exists())
        assertFalse(stagedArchive.exists())
        assertEquals(opensBefore + 1, opens.get())
        assertEquals(emptyList<List<Long>>(), center.rebuilds)

        services.open().await()

        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertEquals(listOf("Original"), services.cardTitles())
        assertFalse(leftover.exists())
    }

    @Test
    fun aDatabaseThatDoesNotReopenAfterAFailedSwapFailsAndCreatesNothing() {
        val services = openOriginal()
        val opensBefore = opens.get()
        // After a failed swap, the next open is the reopen of the old data.
        nextOpen.set { error("Heal") }

        restore(
            services,
            staged("maui-made.pcrd"),
            flow = RestoreFlow(services, rename = failingTheMoveOf { preparedCopy }),
        )

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertNull(services.database)
        assertEquals(1, services.databaseGeneration.value)
        assertEquals(RestoreFailure.General, services.restoreResult.value)
        assertEquals(opensBefore + 1, opens.get())
        assertTrue(file.exists())
        assertNothingIsLeft()

        services.open().await()

        assertEquals(listOf("Original"), services.cardTitles())
    }

    @Test
    fun aSecondRestoreDoesNothingWhileOneRuns() {
        val services = openOriginal()
        val gate = gate()
        val flow = RestoreFlow(services, availableBytes = { gate.hold(); Long.MAX_VALUE })

        val first = flow.restore(staged("maui-made.pcrd"), null, hasProtectedPart = false)

        assertEquals(AppServices.Phase.Restoring, services.phase.value)
        gate.awaitArrival()
        val second = directory.resolve("second.pcrd").also { copyAsset("maui-made.pcrd", it) }
        assertNull(RestoreFlow(services).restore(second, null, hasProtectedPart = false))
        assertTrue(second.exists())
        gate.release()
        first!!.await()
        assertEquals(1, services.databaseGeneration.value)
    }

    @Test
    fun aRestoreWhileTheDatabaseIsNotOpenDoesNothing() {
        file.writeBytes(ByteArray(4096) { 0x41 })
        val services = services()
        val archive = staged("maui-made.pcrd")

        assertNull(RestoreFlow(services).restore(archive, null, hasProtectedPart = false))
        services.open().await()
        assertNull(RestoreFlow(services).restore(archive, null, hasProtectedPart = false))

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertNull(services.restoreResult.value)
        assertTrue(archive.exists())
    }

    @Test
    fun aRunningRebuildFinishesBeforeTheDatabaseCloses() {
        val services = openOriginal()
        center.removals.drainPermits()
        val release = CountDownLatch(1)
        center.hold = release
        services.reconcileReminders()
        assertTrue(center.removals.tryAcquire(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
        val closed = CountDownLatch(1)
        val flow = RestoreFlow(services, closeDatabase = { closed.countDown(); it.close() })

        val restore = flow.restore(staged("maui-made.pcrd"), null, hasProtectedPart = false)

        assertFalse("closed under a rebuild", closed.await(500, TimeUnit.MILLISECONDS))
        release.countDown()
        restore!!.await()
        assertEquals(0L, closed.count)
    }

    @Test
    fun aReceiverDuringARestoreWaitsForItAndRebuildsFromTheRestoredData() {
        val services = openOriginal()
        center.rebuilds.clear()
        val gate = gate()
        // Held here, the database is closed and the copy is in its place.
        nextOpen.set { gate.hold() }
        val restore = RestoreFlow(services).restore(staged("maui-made.pcrd"), null, hasProtectedPart = false)
        gate.awaitArrival()
        val opensBefore = opens.get()
        val alarm = CountDownLatch(1)
        val broadcast = CountDownLatch(1)

        services.rebuildRemindersAfterAlarm(finished = alarm::countDown)
        services.rebuildRemindersAfterBroadcast(broadcast::countDown)

        assertFalse("ended before the restore", alarm.await(500, TimeUnit.MILLISECONDS))
        assertEquals(1L, broadcast.count)
        assertEquals(emptyList<List<Long>>(), center.rebuilds)
        assertEquals(opensBefore, opens.get())
        gate.release()
        assertTrue(alarm.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
        assertTrue(broadcast.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
        restore!!.await()
        // One for each receiver and one for the restore.
        assertEquals(List(3) { FIXTURE_PRAYERS }, center.rebuilds)
    }

    // The service runs the swap in a process of its own and ends it after the first move, which no test
    // can do to its own process.
    @Test
    fun aProcessThatEndsBetweenTheMovesKeepsTheOldDataForTheNextOpen() {
        createOriginalDatabase()
        copyAsset("long-upgraded.db", directory.resolve(RestoreKillService.COPY_NAME))
        val context = instrumentation.targetContext
        val processes = context.getSystemService(ActivityManager::class.java)

        context.startService(
            Intent(context, RestoreKillService::class.java)
                .putExtra(RestoreKillService.EXTRA_FOLDER, directory.path),
        )

        compose.waitUntil(TIMEOUT_MILLIS) {
            leftover.exists() && processes.runningAppProcesses.none { it.processName.endsWith(":restorekill") }
        }
        assertFalse(file.exists())

        val services = services()
        services.open().await()

        assertEquals(listOf("Original"), services.cardTitles())
        assertFalse(leftover.exists())
    }

    @Test
    fun restoringCoversTheAppUntilTheResult() {
        val services = openOriginal()
        val restoration = StateRestorationTester(compose)
        restoration.setContent { WithoutKeyboard { PracticingPrayerTheme { AppShell(services) } } }
        choose(R.string.cards)
        val gate = gate()
        // Held here, the database is closed, so that a screen that read it would fail.
        nextOpen.set { gate.hold() }
        val restore = RestoreFlow(services).restore(staged("maui-made.pcrd"), null, hasProtectedPart = false)
        gate.awaitArrival()
        val restoring = inDialog(R.string.restoring_ellipsis)
        awaitInDialog(R.string.restoring_ellipsis)

        compose.onNode(restoring)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNode(destination(R.string.cards)).assertDoesNotExist()
        compose.pressSystemBack()
        compose.tapOutside()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        restoration.emulateSavedInstanceStateRestore()
        compose.onNode(restoring).assertIsDisplayed()

        gate.release()
        restore!!.await()

        awaitInDialog(R.string.everything_restored)
        compose.onNode(restoring).assertDoesNotExist()
    }

    @Test
    fun aRestoreReturnsEveryDestinationToItsFirstScreenAndShowsTheRestoredData() {
        val services = openOriginal()
        show(services)
        // Visited, so that a screen made on the old database is there to be dropped.
        choose(R.string.prayers)
        choose(R.string.settings)
        compose.onNode(hasText(string(R.string.about))).performClick()
        compose.waitForIdle()
        compose.onNode(hasText(string(R.string.app_settings))).assertDoesNotExist()

        restore(services, staged("maui-made.pcrd"))

        awaitInDialog(R.string.everything_restored)
        compose.onNode(inDialog(R.string.restore_complete)).assertIsDisplayed()
        compose.onNode(inDialog(R.string.ok)).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
        compose.onNode(destination(R.string.home)).assertIsSelected()
        choose(R.string.prayers)
        compose.waitUntilAtLeastOneExists(hasText("Fixture Prayer 1", substring = true), TIMEOUT_MILLIS)
        choose(R.string.settings)
        compose.onNode(hasText(string(R.string.app_settings))).assertIsDisplayed()
    }

    @Test
    fun eachResultIsADialogWithItsTitleAndMessage() {
        val services = openOriginal()
        show(services)
        val results = listOf(
            Triple(RestoreFailure.General, R.string.restore_failed, R.string.restart_and_try_again),
            Triple(RestoreFailure.InsufficientStorage, R.string.restore_failed, R.string.free_up_storage),
            Triple(RestoreFailure.InvalidBackup, R.string.restore_failed, R.string.invalid_backup_file),
            Triple(RestoreCompletion.Everything, R.string.restore_complete, R.string.everything_restored),
            Triple(
                RestoreCompletion.ProtectedCardsLeftOut,
                R.string.restore_complete,
                R.string.protected_cards_not_restored,
            ),
            Triple(
                RestoreCompletion.ProtectedCardsNotAdded,
                R.string.restore_complete,
                R.string.protected_cards_restore_failed,
            ),
        )

        results.forEach { (result, title, message) ->
            compose.runOnIdle { services.showRestoreResult(result) }

            awaitInDialog(message)
            compose.onNode(inDialog(title)).assertIsDisplayed()
            compose.onNode(inDialog(R.string.ok))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        }
    }

    @Test
    fun okBackAndATapOutsideEachCloseAResultForGood() {
        val services = openOriginal()
        show(services)
        val dismissals = listOf<() -> Unit>(
            { compose.onNode(inDialog(R.string.ok)).performClick() },
            { compose.pressSystemBack() },
            { compose.tapOutside() },
        )

        dismissals.forEach { dismiss ->
            compose.runOnIdle { services.showRestoreResult(RestoreFailure.General) }
            awaitInDialog(R.string.restart_and_try_again)

            dismiss()

            compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
            assertNull(services.restoreResult.value)
        }
    }

    @Test
    fun aFailedPutBackShowsRestoreFailedOverCantOpenAndTryAgainBringsTheOldDataBack() {
        val services = openOriginal()
        show(services)
        nextOpen.set { error("Heal") }

        restore(
            services,
            staged("maui-made.pcrd"),
            flow = RestoreFlow(services, rename = failingTheMoveOf { leftover }),
        )

        awaitInDialog(R.string.restart_and_try_again)
        compose.onNode(hasText(string(R.string.cant_open_title))).assertExists()
        compose.onNode(inDialog(R.string.ok)).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
        compose.onNode(hasText(string(R.string.try_again))).performClick()
        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        assertEquals(listOf("Original"), services.cardTitles())
    }
}
