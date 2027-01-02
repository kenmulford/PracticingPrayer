package com.multithreadedllc.prayercards.backup

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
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
import androidx.lifecycle.SavedStateHandle
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialBackupCrypto
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialBackupImporter
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialExportPayload
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.prayerIds
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
import org.junit.ClassRule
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

    override fun shownReminders(): List<ShownReminder> = emptyList()

    override fun removeShown(prayerId: Long) = Unit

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

/** Holds each passphrase check until the test runs it. */
private class HeldDispatcher : CoroutineDispatcher() {
    private val held = LinkedBlockingQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        held.add(block)
    }

    fun take(): Runnable = checkNotNull(held.poll(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) { "no check was started" }
}

/** A restore from the warning to its end, over a database folder of each test's own. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RestoreFlowTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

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

    private val restoreFolder: File get() = directory.resolve("Restore")
    private val cachedCopy: File get() = restoreFolder.resolve("restore-import.pcrd")
    private val resolver get() = instrumentation.targetContext.contentResolver

    private fun newFlow(
        services: AppServices,
        savedState: SavedStateHandle = SavedStateHandle(),
        availableBytes: (File) -> Long = File::getUsableSpace,
        closeDatabase: (PrayerDatabase) -> Unit = PrayerDatabase::close,
        rename: (File, File) -> Boolean = File::renameTo,
        openPicked: (Uri) -> InputStream? = resolver::openInputStream,
        checkDispatcher: CoroutineDispatcher = Dispatchers.Default,
    ) = RestoreFlow(
        services = services,
        directory = restoreFolder,
        resolver = resolver,
        resources = instrumentation.targetContext.resources,
        savedState = savedState,
        availableBytes = availableBytes,
        closeDatabase = closeDatabase,
        rename = rename,
        openPicked = openPicked,
        checkDispatcher = checkDispatcher,
    )

    private fun <T> onMain(action: () -> T): T = runBlocking(Dispatchers.Main) { action() }

    private fun RestoreFlow.awaitStep(expected: RestoreStep) {
        runBlocking { withTimeout(TIMEOUT_MILLIS) { step.first { it == expected } } }
        // The step changes a moment before what the same main thread task writes after it, such as a result.
        onMain {}
    }

    private fun RestoreFlow.awaitRefusals(count: Int) {
        runBlocking { withTimeout(TIMEOUT_MILLIS) { passphraseCheck.first { it.refusals == count } } }
    }

    private fun RestoreFlow.openPicker() = onMain {
        start()
        assertTrue(confirm())
    }

    private fun RestoreFlow.pick(file: File) {
        openPicker()
        onMain { onPickerResult(Uri.fromFile(file)) }
    }

    /** Picks a backup with a protected part and waits for the question about its passphrase. */
    private fun RestoreFlow.pickProtected(file: File = picked("kotlin-made.pcrd")) {
        pick(file)
        awaitStep(RestoreStep.PromptingPassphrase)
    }

    /** A shared backup where the picker would find it, outside the restore's own folder. */
    private fun picked(name: String): File = directory.resolve("picked.pcrd").also { copyAsset(name, it) }

    private fun passphrase(): String = asset("passphrase.txt").decodeToString().trim()

    private fun assertNoCopyIsKept() = assertEquals(emptyList<String>(), restoreFolder.list().orEmpty().toList())

    private fun assertStopped(flow: RestoreFlow, services: AppServices, before: PrayerDatabase?) {
        assertEquals(RestoreStep.Idle, flow.step.value)
        assertEquals(PassphraseCheck(), flow.passphraseCheck.value)
        assertEquals("", flow.passphrase.text.toString())
        assertEquals(0, services.databaseGeneration.value)
        assertSame(before, services.database)
        assertEquals(listOf("Original"), services.cardTitles())
        assertNoCopyIsKept()
    }

    private fun assertRefused(flow: RestoreFlow, services: AppServices, before: PrayerDatabase?) {
        assertEquals(RestoreFailure.InvalidBackup, services.restoreResult.value)
        assertStopped(flow, services, before)
    }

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
    private fun stagedBackupOf(name: String, vararg statements: String, protectedPart: ByteArray? = null): File {
        val source = directory.resolve("source.db").also { copyAsset(name, it) }
        edit(source, *statements)
        val backup = BackupArchive.export(source, confidential = protectedPart, directory.resolve("exports"))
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
        flow: RestoreFlow = newFlow(services),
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
    fun aPickedFileThatIsNotABackupIsRefused() {
        val services = openOriginal()
        val original = services.database
        val flow = newFlow(services)

        flow.pick(directory.resolve("picked.pcrd").apply { writeText("not a backup") })
        flow.awaitStep(RestoreStep.Idle)

        assertRefused(flow, services, original)
    }

    @Test
    fun aFileThatCannotBeReadOrCopiedIsRefused() {
        val services = openOriginal()
        val original = services.database
        val unreadable = listOf<(Uri) -> InputStream?>(
            { null },
            { throw FileNotFoundException() },
            { throw SecurityException() },
            {
                object : InputStream() {
                    override fun read(): Int = throw IOException()
                }
            },
        )

        unreadable.forEach { open ->
            services.closeRestoreResult()
            val flow = newFlow(services, openPicked = open)

            flow.pick(picked("maui-made.pcrd"))
            flow.awaitStep(RestoreStep.Idle)

            assertRefused(flow, services, original)
        }
    }

    @Test
    fun aPickerThatCannotOpenIsRefused() {
        val services = openOriginal()
        val original = services.database
        val flow = newFlow(services)
        flow.openPicker()

        onMain { flow.pickerFailed() }

        assertRefused(flow, services, original)
    }

    @Test
    fun aClosedPickerChangesNothingAndShowsNothing() {
        val services = openOriginal()
        val original = services.database
        val flow = newFlow(services)
        flow.openPicker()

        onMain { flow.onPickerResult(null) }

        assertNull(services.restoreResult.value)
        assertStopped(flow, services, original)
    }

    @Test
    fun cancelBeforeAnyFileChangesNothing() {
        val services = openOriginal()
        val original = services.database
        val flow = newFlow(services)

        onMain {
            flow.start()
            assertEquals(RestoreStep.Confirming, flow.step.value)
            flow.cancel()
            assertFalse(flow.confirm())
            flow.onPickerResult(Uri.fromFile(picked("maui-made.pcrd")))
            flow.pickerFailed()
            flow.checkPassphrase(passphrase())
            flow.restoreWithoutProtected()
        }

        assertNull(services.restoreResult.value)
        assertStopped(flow, services, original)
    }

    @Test
    fun aBackupWithNoProtectedPartRestoresAtOnce() {
        val services = openOriginal()
        val flow = newFlow(services)

        listOf("maui-made.pcrd", "native-made.pcrd").forEachIndexed { index, name ->
            services.closeRestoreResult()

            flow.pick(picked(name))
            flow.awaitStep(RestoreStep.Idle)

            assertEquals(name, RestoreCompletion.Everything, services.restoreResult.value)
            assertEquals(name, index + 1, services.databaseGeneration.value)
            assertEquals(name, FIXTURE_CARDS, services.cardTitles())
            assertNoCopyIsKept()
        }
    }

    @Test
    fun aRestoreStaysBusyWhileItsFileIsRead() {
        val services = openOriginal()
        val gate = gate()
        val flow = newFlow(services, openPicked = { gate.hold(); resolver.openInputStream(it) })

        flow.pick(picked("maui-made.pcrd"))
        gate.awaitArrival()

        onMain {
            flow.start()
            assertFalse(flow.confirm())
            flow.cancel()
        }
        assertEquals(RestoreStep.Checking, flow.step.value)
        gate.release()
        flow.awaitStep(RestoreStep.Idle)
        assertEquals(RestoreCompletion.Everything, services.restoreResult.value)
    }

    @Test
    fun aRestoreThatStopsBeforeTheSwapDeletesItsCopy() {
        val services = openOriginal()
        val original = services.database
        val flow = newFlow(services, availableBytes = { 0L })

        flow.pick(picked("maui-made.pcrd"))
        flow.awaitStep(RestoreStep.Idle)

        assertEquals(RestoreFailure.InsufficientStorage, services.restoreResult.value)
        assertStopped(flow, services, original)
    }

    @Test
    fun aProtectedBackupAsksForItsPassphraseAndReplacesNothing() {
        val services = openOriginal()
        val original = services.database
        val flow = newFlow(services)

        flow.pickProtected()

        onMain {
            flow.start()
            assertFalse(flow.confirm())
        }
        assertEquals(RestoreStep.PromptingPassphrase, flow.step.value)
        assertEquals(PassphraseCheck(), flow.passphraseCheck.value)
        assertTrue(cachedCopy.exists())
        assertSame(original, services.database)
    }

    @Test
    fun aWrongPassphraseReplacesNothingAndARightOneThenRestoresEverything() {
        val services = openOriginal()
        val flow = newFlow(services)
        flow.pickProtected()

        listOf("not the right passphrase", "still not the passphrase").forEachIndexed { index, wrong ->
            onMain {
                flow.passphrase.setTextAndPlaceCursorAtEnd(wrong)
                flow.checkPassphrase(wrong)
            }
            flow.awaitRefusals(index + 1)

            assertEquals(PassphraseCheck(isWrong = true, refusals = index + 1), flow.passphraseCheck.value)
            assertEquals(RestoreStep.PromptingPassphrase, flow.step.value)
            assertEquals("", flow.passphrase.text.toString())
            assertEquals(0, services.databaseGeneration.value)
            assertEquals(listOf("Original"), services.cardTitles())
            assertNull(services.restoreResult.value)
        }

        onMain { flow.checkPassphrase(passphrase()) }
        flow.awaitStep(RestoreStep.Idle)

        assertEquals(RestoreCompletion.Everything, services.restoreResult.value)
        assertEquals(FIXTURE_CARDS, services.cardTitles())
        assertEquals(PassphraseCheck(), flow.passphraseCheck.value)
        assertNoCopyIsKept()
    }

    @Test
    fun restoreWithoutProtectedCardsLeavesThemOut() {
        val services = openOriginal()
        val flow = newFlow(services)
        flow.pickProtected()

        onMain {
            flow.passphrase.setTextAndPlaceCursorAtEnd("anything")
            flow.restoreWithoutProtected()
        }
        flow.awaitStep(RestoreStep.Idle)

        assertEquals(RestoreCompletion.ProtectedCardsLeftOut, services.restoreResult.value)
        assertEquals(FIXTURE_CARDS - "Fixture Card 1", services.cardTitles())
        assertEquals("", flow.passphrase.text.toString())
        assertNoCopyIsKept()
    }

    @Test
    fun closingAtThePassphraseReplacesNothingAndTheNextRestoreStartsEmpty() {
        val services = openOriginal()
        val original = services.database
        val flow = newFlow(services)
        flow.pickProtected()
        onMain { flow.checkPassphrase("not the right passphrase") }
        flow.awaitRefusals(1)
        onMain { flow.passphrase.setTextAndPlaceCursorAtEnd("half typed") }

        onMain { flow.cancel() }

        assertNull(services.restoreResult.value)
        assertStopped(flow, services, original)
        flow.pickProtected()
        assertEquals(PassphraseCheck(), flow.passphraseCheck.value)
        assertEquals("", flow.passphrase.text.toString())
    }

    @Test
    fun aRunningCheckIgnoresASecondOneAndRestoreWithoutProtectedCards() {
        val services = openOriginal()
        val checks = HeldDispatcher()
        val flow = newFlow(services, checkDispatcher = checks)
        flow.pickProtected()

        onMain {
            flow.checkPassphrase(passphrase())
            flow.checkPassphrase("another")
            flow.restoreWithoutProtected()
        }

        assertEquals(PassphraseCheck(isRunning = true), flow.passphraseCheck.value)
        assertEquals(RestoreStep.PromptingPassphrase, flow.step.value)
        assertEquals(0, services.databaseGeneration.value)
        checks.take().run()
        flow.awaitStep(RestoreStep.Idle)
        assertEquals(RestoreCompletion.Everything, services.restoreResult.value)
    }

    @Test
    fun aCheckThatEndsAfterCloseHasNoEffect() {
        val services = openOriginal()
        val original = services.database

        listOf(passphrase(), "not the right passphrase").forEach { entered ->
            val checks = HeldDispatcher()
            val flow = newFlow(services, checkDispatcher = checks)
            flow.pickProtected()
            onMain { flow.checkPassphrase(entered) }
            val check = checks.take()

            onMain {
                // Run to its end while the main thread is held, so that its result waits behind the close.
                thread { check.run() }.join()
                flow.cancel()
            }
            onMain {}

            assertNull(services.restoreResult.value)
            assertStopped(flow, services, original)
        }
    }

    @Test
    fun aCheckFromAClosedDialogLeavesANewRestoreAlone() {
        val services = openOriginal()
        val checks = HeldDispatcher()
        val flow = newFlow(services, checkDispatcher = checks)
        flow.pickProtected()
        onMain { flow.checkPassphrase("not the right passphrase") }
        val oldCheck = checks.take()
        onMain { flow.cancel() }
        flow.pickProtected()

        oldCheck.run()
        onMain {}

        assertEquals(RestoreStep.PromptingPassphrase, flow.step.value)
        assertEquals(PassphraseCheck(), flow.passphraseCheck.value)
        assertEquals(0, services.databaseGeneration.value)
        assertNull(services.restoreResult.value)
        assertTrue(cachedCopy.exists())
    }

    @Test
    fun aDamagedProtectedPartReplacesNothing() {
        val services = openOriginal()
        val original = services.database
        val damaged = listOf(
            byteArrayOf(1, 2, 3),
            ConfidentialBackupCrypto.encrypt("not a payload", passphrase()),
        )

        damaged.forEach { protectedPart ->
            services.closeRestoreResult()
            val flow = newFlow(services)
            flow.pickProtected(stagedBackupOf("long-upgraded.db", protectedPart = protectedPart))

            onMain { flow.checkPassphrase(passphrase()) }
            flow.awaitStep(RestoreStep.Idle)

            assertRefused(flow, services, original)
        }
    }

    @Test
    fun protectedCardsThatCannotBeAddedAreReportedAfterTheRightPassphrase() {
        val services = openOriginal()
        val flow = newFlow(services)
        // The card of the native blob has an ID that this database already uses.
        flow.pickProtected(stagedBackupOf("long-upgraded.db", protectedPart = asset("native/confidential.enc")))

        onMain { flow.checkPassphrase(passphrase()) }
        flow.awaitStep(RestoreStep.Idle)

        assertEquals(RestoreCompletion.ProtectedCardsNotAdded, services.restoreResult.value)
        assertEquals(FIXTURE_CARDS, services.cardTitles())
        assertNoCopyIsKept()
    }

    @Test
    fun anAppWithNoCardsAndNoPrayersRestoresABackupWithNone() {
        createOriginalDatabase()
        edit(file, "DELETE FROM PrayerCard")
        val services = services().also { it.openIfNeeded().await() }
        val flow = newFlow(services)

        flow.pick(stagedBackupOf("fresh-install.db", "DELETE FROM PrayerCard"))
        flow.awaitStep(RestoreStep.Idle)

        assertEquals(RestoreCompletion.Everything, services.restoreResult.value)
        assertEquals(emptyList<Long>(), services.prayerIds())
    }

    @Test
    fun aNewFlowDeletesACopyThatAnEndedProcessLeft() {
        assertTrue(restoreFolder.mkdirs())
        cachedCopy.writeText("left behind")

        newFlow(services())

        compose.waitUntil(TIMEOUT_MILLIS) { !cachedCopy.exists() }
    }

    @Test
    fun aNewFlowLeavesTheCopyWhileARestoreRuns() {
        val services = openOriginal()
        val gate = gate()
        nextOpen.set { gate.hold() }
        val restore = newFlow(services).restore(staged("maui-made.pcrd"), null, hasProtectedPart = false)
        gate.awaitArrival()
        assertTrue(restoreFolder.mkdirs() || restoreFolder.isDirectory)
        cachedCopy.writeText("in use")

        newFlow(services)

        // A deletion starts on another thread as the flow is made, so it is given time to happen.
        Thread.sleep(500)
        assertTrue(cachedCopy.exists())
        gate.release()
        restore!!.await()
    }

    @Test
    fun aFilePickedAfterTheProcessEndedIsCheckedAndRestoredOnceTheDatabaseOpens() {
        createOriginalDatabase()
        val services = services()
        val savedState = SavedStateHandle()
        newFlow(services, savedState).openPicker()

        val flow = newFlow(services, savedState)
        assertEquals(RestoreStep.Picking, flow.step.value)
        onMain { flow.onPickerResult(Uri.fromFile(picked("maui-made.pcrd"))) }
        flow.awaitStep(RestoreStep.Restoring)

        assertEquals(AppServices.Phase.Opening, services.phase.value)
        assertNull(services.restoreResult.value)
        assertTrue(cachedCopy.exists())

        services.openIfNeeded().await()
        flow.awaitStep(RestoreStep.Idle)

        assertEquals(RestoreCompletion.Everything, services.restoreResult.value)
        assertEquals(FIXTURE_CARDS, services.cardTitles())
        assertNoCopyIsKept()
    }

    @Test
    fun aDatabaseThatFailsToOpenEndsTheRestoreAndDeletesTheCopy() {
        file.writeBytes(ByteArray(4096) { 0x41 })
        val services = services()
        val flow = newFlow(services)
        flow.pick(picked("maui-made.pcrd"))
        flow.awaitStep(RestoreStep.Restoring)

        services.open().await()
        flow.awaitStep(RestoreStep.Idle)

        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertNull(services.restoreResult.value)
        assertNoCopyIsKept()
    }

    @Test
    fun aProcessThatEndedAtThePassphraseResumesNothing() {
        val services = openOriginal()
        val original = services.database
        val savedState = SavedStateHandle()
        newFlow(services, savedState).pickProtected()

        val flow = newFlow(services, savedState)

        compose.waitUntil(TIMEOUT_MILLIS) { !cachedCopy.exists() }
        assertStopped(flow, services, original)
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
        // The rebuild after the swap keeps a set time for each reminder of the restored database.
        assertEquals(
            before - "ArchivedFolderId" - "ReminderSetTicks",
            store.values - "ArchivedFolderId" - "ReminderSetTicks",
        )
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

            restore(services, staged("maui-made.pcrd"), flow = newFlow(services, availableBytes = space))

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
        val flow = newFlow(services, closeDatabase = { error("Heal") })

        restore(services, staged("maui-made.pcrd"), flow = flow)

        assertEquals(RestoreFailure.General, services.restoreResult.value)
        assertNothingWasReplaced(services, original)
    }

    @Test
    fun aFailedSwapPutsTheOldDataBack() {
        val services = openOriginal()
        // The move of the copy into place, after the live database moved aside.
        val flow = newFlow(services, rename = failingTheMoveOf { preparedCopy })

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
            flow = newFlow(services, rename = failingTheMoveOf { leftover }),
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
            flow = newFlow(services, rename = failingTheMoveOf { preparedCopy }),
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
        val flow = newFlow(services, availableBytes = { gate.hold(); Long.MAX_VALUE })

        val first = flow.restore(staged("maui-made.pcrd"), null, hasProtectedPart = false)

        assertEquals(AppServices.Phase.Restoring, services.phase.value)
        gate.awaitArrival()
        val second = directory.resolve("second.pcrd").also { copyAsset("maui-made.pcrd", it) }
        assertNull(newFlow(services).restore(second, null, hasProtectedPart = false))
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

        assertNull(newFlow(services).restore(archive, null, hasProtectedPart = false))
        services.open().await()
        assertNull(newFlow(services).restore(archive, null, hasProtectedPart = false))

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
        val flow = newFlow(services, closeDatabase = { closed.countDown(); it.close() })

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
        val restore = newFlow(services).restore(staged("maui-made.pcrd"), null, hasProtectedPart = false)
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
        val restore = newFlow(services).restore(staged("maui-made.pcrd"), null, hasProtectedPart = false)
        gate.awaitArrival()
        val restoring = inDialog(R.string.restoring_ellipsis)
        awaitInDialog(R.string.restoring_ellipsis)

        // The overlay's host is the last one composed.
        compose.runOnIdle {
            val host = HighPriorityAnnouncement.hosts.last()
            assertEquals(1, host.posts)
            assertEquals(string(R.string.restoring), host.first)
        }
        compose.onNode(destination(R.string.cards)).assertDoesNotExist()
        compose.pressSystemBack()
        compose.tapOutside()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        restoration.emulateSavedInstanceStateRestore()
        compose.onNode(restoring).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, HighPriorityAnnouncement.hosts.last().posts) }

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
            flow = newFlow(services, rename = failingTheMoveOf { leftover }),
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
