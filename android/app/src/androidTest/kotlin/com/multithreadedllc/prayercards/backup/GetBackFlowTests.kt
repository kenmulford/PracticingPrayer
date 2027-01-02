package com.multithreadedllc.prayercards.backup

import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.LocalScreenReader
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ScreenReader
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.data.prayerIds
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** Sets no alarm and records what each rebuild read. */
private class RebuildRecorder : ReminderCenter {
    lateinit var prayerIds: () -> List<Long>
    val rebuilds = CopyOnWriteArrayList<List<Long>>()

    override fun shownReminders(): List<ShownReminder> = emptyList()

    override fun removeShown(prayerId: Long) = Unit

    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() {
        rebuilds += prayerIds()
    }

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

/** Stands in for TalkBack, which no test turns on. */
private class TalkBack : ScreenReader {
    override val isOn = true
    var focused: String? = null

    override fun focusedName(): String? = focused
}

/** Getting an earlier database back, from its row to the result, over a database folder of each test's own. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class GetBackFlowTests {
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
    private val preferences = AppPreferences(MemoryStore())
    private val center = RebuildRecorder()

    /** The reason of each owner check. */
    private val reasons = CopyOnWriteArrayList<Int>()
    private var answer: suspend () -> DeviceOwnerAuthOutcome = { DeviceOwnerAuthOutcome.Success }

    /** Run by the next open alone, before it opens. */
    private var nextOpen: (() -> Unit)? = null
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("GetBackFlowTests-${testName.methodName}")

    private val file: File get() = directory.resolve("prayer_app.db")
    private val leftover: File get() = directory.resolve("prayer_app_backup.tmp")
    private val preparedCopy: File get() = directory.resolve("prayer_app_restore.db")

    @Before
    fun createDirectory() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
    }

    @After
    fun deleteTheDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    private fun copyAsset(name: String, to: File): File {
        instrumentation.context.assets.open(name).use { from -> to.outputStream().use(from::copyTo) }
        return to
    }

    private fun edit(database: File, vararg statements: String) {
        PrayerDatabase(database.path).use { opened ->
            opened.write { connection -> statements.forEach(connection::execSQL) }
        }
    }

    /** A fresh install whose one card is renamed to [title]. */
    private fun databaseTitled(title: String, to: File): File {
        copyAsset("fresh-install.db", to)
        edit(to, "UPDATE PrayerCard SET Title = '$title' WHERE Id = 1")
        return to
    }

    private fun addLockedCard(database: PrayerDatabase) {
        CardMutations(database, preferences).create(
            CardDraft("Guarded", protectionMode = CardProtectionMode.LockedVisible),
            LocalDateTime.now(),
        )
    }

    /** A kept file last changed [daysAgo], so that each row of a test has a date of its own. */
    private fun kept(id: String, daysAgo: Int, build: (File) -> Unit = { databaseTitled("Earlier", it) }): File {
        val kept = directory.resolve("prayer_app_kept_$id.db")
        build(kept)
        assertTrue(kept.setLastModified(System.currentTimeMillis() - daysAgo * 86_400_000L))
        return kept
    }

    private fun lockedKept(id: String, daysAgo: Int): File = kept(id, daysAgo) { kept ->
        databaseTitled("Earlier", kept)
        PrayerDatabase(kept.path).use {
            SchemaUpkeep.runAtLaunch(it)
            addLockedCard(it)
        }
    }

    private fun damagedKept(id: String, daysAgo: Int): File =
        kept(id, daysAgo) { it.writeText("This is not a database.") }

    private fun openServices(): AppServices {
        databaseTitled("Original", file)
        val opened = AppServices(
            databasePath = file.path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { prayerIds -> center.also { it.prayerIds = prayerIds } },
            openDatabase = { path ->
                val before = nextOpen
                nextOpen = null
                before?.invoke()
                PrayerDatabase.openOrCreate(path)
            },
            isOnboardingSuppressed = true,
            authenticator = { reason ->
                reasons += reason
                answer()
            },
        )
        opened.notificationAuthorization = FakeNotificationAuthorization()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        services = opened
        return opened
    }

    private fun AppServices.cardTitles(): List<String> = checkNotNull(database).read { connection ->
        connection.prepare("SELECT Title FROM PrayerCard ORDER BY Id").use { row ->
            buildList { while (row.step()) add(row.getText(0)) }
        }
    }

    private fun keptFiles(): List<String> =
        directory.list().orEmpty().filter { it.startsWith("prayer_app_kept_") && it.endsWith(".db") }.sorted()

    private fun <T> onMain(action: () -> T): T = runBlocking(Dispatchers.Main) { action() }

    private fun row(kept: File) = EarlierDataRow(kept, Instant.ofEpochMilli(kept.lastModified()), counts = null)

    private fun newFlow(
        services: AppServices,
        availableBytes: (File) -> Long = File::getUsableSpace,
        closeDatabase: (PrayerDatabase) -> Unit = PrayerDatabase::close,
        rename: (File, File) -> Boolean = File::renameTo,
    ) = GetBackFlow(services, directory.resolve("GetBack"), availableBytes, closeDatabase, rename)

    private fun GetBackFlow.getBack(kept: File) {
        onMain {
            start(row(kept))
            confirm()
        }
        runBlocking { withTimeout(TIMEOUT_MILLIS) { step.first { it == GetBackStep.Idle } } }
        onMain {}
    }

    private fun failingTheMoveOf(source: () -> File): (File, File) -> Boolean =
        { from, to -> from.name != source().name && from.renameTo(to) }

    private fun string(id: Int, vararg values: Any) = compose.activity.getString(id, *values)

    private fun dateAndTime(kept: File): String {
        val date = Date(kept.lastModified())
        return string(
            R.string.date_at_time,
            DateFormat.getMediumDateFormat(compose.activity).format(date),
            DateFormat.getTimeFormat(compose.activity).format(date),
        )
    }

    private fun getBackLabel(kept: File) =
        hasContentDescription(string(R.string.get_back_date, dateAndTime(kept))) and hasClickAction()

    private fun getBackButton(kept: File) = compose.onNode(getBackLabel(kept))

    private fun inDialog(text: String) = hasText(text) and hasAnyAncestor(isDialog())

    private fun inDialog(label: Int) = inDialog(string(label))

    private fun dialogButton(label: Int) = compose.onNode(inDialog(label) and hasClickAction())

    private fun awaitInDialog(label: Int) = compose.waitUntilAtLeastOneExists(inDialog(label), TIMEOUT_MILLIS)

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun openPageFromHome() {
        compose.onNode(destination(R.string.home)).performClick()
        compose.onNode(destination(R.string.settings)).performClick()
        compose.waitForIdle()
        compose.onNode(hasText(string(R.string.backup_and_restore)) and hasClickAction())
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
    }

    private fun show(services: AppServices) {
        compose.setContent { WithoutKeyboard { PracticingPrayerTheme { AppShell(services) } } }
        openPageFromHome()
    }

    private fun tapGetBack(kept: File) {
        compose.waitUntilAtLeastOneExists(getBackLabel(kept), TIMEOUT_MILLIS)
        getBackButton(kept).performScrollTo().performClick()
        awaitInDialog(R.string.get_back_this_data)
    }

    private fun assertNothingChanged(services: AppServices, before: PrayerDatabase?) {
        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertEquals(0, services.databaseGeneration.value)
        assertTrue(before === services.database)
        assertFalse(leftover.exists())
        assertFalse(preparedCopy.exists())
    }

    @Test
    fun eachRowADamagedOneToo_hasAGetBackButtonNamedByItsDate() {
        val good = kept("a", daysAgo = 1)
        val damaged = damagedKept("b", daysAgo = 2)
        show(openServices())

        listOf(good, damaged).forEach {
            compose.waitUntilAtLeastOneExists(getBackLabel(it), TIMEOUT_MILLIS)
            getBackButton(it).performScrollTo().assertIsEnabled()
            val touch = getBackButton(it).fetchSemanticsNode().touchBoundsInRoot.height
            assertTrue("$touch", touch >= with(compose.density) { 48.dp.toPx() } - 1f)
        }
    }

    @Test
    fun withNoKeptFileThereIsNoGetBackButton() {
        show(openServices())
        compose.waitForIdle()

        compose.onAllNodes(hasText(string(R.string.get_back))).assertCountEquals(0)
    }

    @Test
    fun cancelSystemBackAndATapOutsideEachCloseTheQuestionWithNothingChanged() {
        val kept = kept("a", daysAgo = 1)
        val services = openServices()
        val before = services.database
        show(services)
        val dismissals = listOf<() -> Unit>(
            { dialogButton(R.string.cancel).performClick() },
            { compose.pressSystemBack() },
            { compose.tapOutside() },
        )

        dismissals.forEach { dismiss ->
            tapGetBack(kept)
            compose.onNode(inDialog(string(R.string.get_back_message, dateAndTime(kept)))).assertExists()
            dialogButton(R.string.get_back).assertExists()

            dismiss()

            compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
            assertNothingChanged(services, before)
            assertNull(services.restoreResult.value)
            assertEquals(listOf(kept.name), keptFiles())
        }
        assertEquals(emptyList<Int>(), reasons.toList())
    }

    @Test
    fun talkBackIsBroughtBackToTheRowsButtonAfterTheQuestionCloses() {
        val kept = kept("a", daysAgo = 1)
        val services = openServices()
        val talkBack = TalkBack()
        compose.setContent {
            CompositionLocalProvider(LocalScreenReader provides talkBack) {
                PracticingPrayerTheme { AppShell(services) }
            }
        }
        openPageFromHome()
        val name = "get-back-${kept.name}"
        compose.waitUntilAtLeastOneExists(getBackLabel(kept), TIMEOUT_MILLIS)
        val dismissals = listOf<() -> Unit>(
            { dialogButton(R.string.cancel).performClick() },
            { compose.pressSystemBack() },
        )

        dismissals.forEach { dismiss ->
            talkBack.focused = name
            tapGetBack(kept)
            compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
            talkBack.focused = null

            dismiss()

            compose.waitUntilAtLeastOneExists(hasTestTag(name) and isFocused(), TIMEOUT_MILLIS)
        }
    }

    @Test
    fun theQuestionStaysWithItsDateWhenTheScreenIsBuiltAgain() {
        val kept = kept("a", daysAgo = 1)
        val services = openServices()
        val restoration = StateRestorationTester(compose)
        restoration.setContent { WithoutKeyboard { PracticingPrayerTheme { AppShell(services) } } }
        openPageFromHome()
        tapGetBack(kept)

        restoration.emulateSavedInstanceStateRestore()

        awaitInDialog(R.string.get_back_this_data)
        compose.onNode(inDialog(string(R.string.get_back_message, dateAndTime(kept)))).assertExists()
    }

    @Test
    fun gettingBackReplacesTheDataOpensHomeAndKeepsBothFiles() {
        val kept = kept("a", daysAgo = 3) { copyAsset("long-upgraded.db", it) }
        val bytes = kept.readBytes()
        val changed = kept.lastModified()
        val services = openServices()
        show(services)
        tapGetBack(kept)

        dialogButton(R.string.get_back).performClick()

        awaitInDialog(R.string.earlier_data_is_back)
        compose.onNode(inDialog(R.string.restore_complete)).assertExists()
        dialogButton(R.string.ok).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
        compose.onNode(destination(R.string.home)).assertIsSelected()
        assertTrue("Fixture Card 1" in services.cardTitles())
        // The result shows before the rebuild that follows it.
        val restored = checkNotNull(services.database).prayerIds()
        compose.waitUntil(TIMEOUT_MILLIS) { center.rebuilds.lastOrNull() == restored }
        assertArrayEquals(bytes, kept.readBytes())
        assertEquals(changed, kept.lastModified())
        assertFalse(leftover.exists())
        assertFalse(preparedCopy.exists())
        val replaced = keptFiles().single { it != kept.name }

        openPageFromHome()
        listOf(kept, directory.resolve(replaced)).forEach {
            compose.waitUntilAtLeastOneExists(getBackLabel(it), TIMEOUT_MILLIS)
        }
    }

    @Test
    fun aDamagedFileIsRefusedOverThePageAndNothingChanges() {
        val damaged = damagedKept("a", daysAgo = 1)
        val bytes = damaged.readBytes()
        val services = openServices()
        val before = services.database
        show(services)
        tapGetBack(damaged)

        dialogButton(R.string.get_back).performClick()

        awaitInDialog(R.string.earlier_data_damaged)
        compose.onNode(inDialog(R.string.restore_failed)).assertExists()
        compose.onNode(hasText(string(R.string.earlier_data_found))).assertExists()
        assertNothingChanged(services, before)
        assertEquals(listOf("Original"), services.cardTitles().filter { it == "Original" })
        assertArrayEquals(bytes, damaged.readBytes())
        assertEquals(listOf(damaged.name), keptFiles())
        // A file that can't be read counts as holding nothing protected.
        assertEquals(emptyList<Int>(), reasons.toList())
    }

    @Test
    fun aLockedSessionWithProtectedCurrentDataAsksForTheOwnerAndStaysLocked() {
        val kept = kept("a", daysAgo = 1)
        val services = openServices()
        addLockedCard(checkNotNull(services.database))

        newFlow(services).getBack(kept)

        assertEquals(listOf(R.string.get_back_earlier_data), reasons.toList())
        assertEquals(RestoreCompletion.EarlierData, services.restoreResult.value)
        assertTrue("Earlier" in services.cardTitles())
        assertFalse(services.confidential.isUnlocked.value)
    }

    @Test
    fun aProtectedCardInAnyKeptFileAsksForTheOwner() {
        val plain = kept("a", daysAgo = 1)
        lockedKept("b", daysAgo = 2)
        val services = openServices()

        newFlow(services).getBack(plain)

        assertEquals(listOf(R.string.get_back_earlier_data), reasons.toList())
        assertEquals(RestoreCompletion.EarlierData, services.restoreResult.value)
        assertFalse(services.confidential.isUnlocked.value)
    }

    @Test
    fun aRefusedOwnerCheckChangesNothingAndSaysNothing() {
        val kept = lockedKept("a", daysAgo = 1)
        val services = openServices()
        val before = services.database
        answer = { DeviceOwnerAuthOutcome.Failed }

        newFlow(services).getBack(kept)

        assertEquals(listOf(R.string.get_back_earlier_data), reasons.toList())
        assertNull(services.restoreResult.value)
        assertNothingChanged(services, before)
        assertEquals(listOf(kept.name), keptFiles())
    }

    @Test
    fun anUnlockedSessionIsNotAsked() {
        val kept = lockedKept("a", daysAgo = 1)
        val services = openServices()
        runBlocking(Dispatchers.Main) { services.confidential.authenticate(R.string.show_confidential_cards) }
        reasons.clear()

        newFlow(services).getBack(kept)

        assertEquals(emptyList<Int>(), reasons.toList())
        assertEquals(RestoreCompletion.EarlierData, services.restoreResult.value)
    }

    @Test
    fun withNothingProtectedNoOwnerCheckIsAsked() {
        val kept = kept("a", daysAgo = 1)
        damagedKept("b", daysAgo = 2)
        val services = openServices()

        newFlow(services).getBack(kept)

        assertEquals(emptyList<Int>(), reasons.toList())
        assertEquals(RestoreCompletion.EarlierData, services.restoreResult.value)
    }

    @Test
    fun everyButtonIsDisabledWhileAGetBackRuns() {
        val kept = lockedKept("a", daysAgo = 1)
        val other = kept("b", daysAgo = 2)
        val services = openServices()
        val held = CompletableDeferred<DeviceOwnerAuthOutcome>()
        answer = { held.await() }
        show(services)
        tapGetBack(kept)

        dialogButton(R.string.get_back).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { reasons.isNotEmpty() }

        getBackButton(kept).assertIsNotEnabled()
        getBackButton(other).assertIsNotEnabled()
        button(R.string.back_up_now).assertIsNotEnabled()
        button(R.string.restore_from_backup_ellipsis).assertIsNotEnabled()

        held.complete(DeviceOwnerAuthOutcome.Failed)
        compose.waitForIdle()

        getBackButton(kept).assertIsEnabled()
        button(R.string.back_up_now).assertIsEnabled()
        button(R.string.restore_from_backup_ellipsis).assertIsEnabled()
    }

    @Test
    fun getBackIsDisabledWhileABackupOrARestoreRuns() {
        val kept = kept("a", daysAgo = 1)
        val services = openServices()
        // So that Back Up Now stops at its question, and opens no system save picker.
        addLockedCard(checkNotNull(services.database))
        show(services)
        compose.waitUntilAtLeastOneExists(getBackLabel(kept), TIMEOUT_MILLIS)

        button(R.string.restore_from_backup_ellipsis).performScrollTo().performClick()
        awaitInDialog(R.string.restore_backup_title)
        getBackButton(kept).assertIsNotEnabled()
        dialogButton(R.string.cancel).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
        getBackButton(kept).assertIsEnabled()

        button(R.string.back_up_now).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(
            hasText(string(R.string.backup_includes_confidential_cards)),
            TIMEOUT_MILLIS,
        )
        getBackButton(kept).assertIsNotEnabled()
    }

    @Test
    fun tooLittleFreeSpaceLeavesEverythingAsItWas() {
        val kept = kept("a", daysAgo = 1)
        val services = openServices()
        val before = services.database

        newFlow(services, availableBytes = { kept.length() + file.length() - 1 }).getBack(kept)

        assertEquals(RestoreFailure.InsufficientStorage, services.restoreResult.value)
        assertNothingChanged(services, before)
        assertEquals(listOf(kept.name), keptFiles())
    }

    @Test
    fun aFailureBeforeTheCurrentDataMovesLeavesItInPlace() {
        val kept = kept("a", daysAgo = 1)
        val services = openServices()
        val before = services.database

        newFlow(services, closeDatabase = { error("Held open") }).getBack(kept)

        assertEquals(RestoreFailure.General, services.restoreResult.value)
        assertNothingChanged(services, before)
    }

    @Test
    fun aFailureDuringTheReplacementPutsTheCurrentDataBack() {
        val kept = kept("a", daysAgo = 1)
        val services = openServices()

        newFlow(services, rename = failingTheMoveOf { preparedCopy }).getBack(kept)

        assertEquals(RestoreFailure.General, services.restoreResult.value)
        assertEquals(AppServices.Phase.Open, services.phase.value)
        assertEquals(1, services.databaseGeneration.value)
        assertTrue("Original" in services.cardTitles())
        assertEquals(listOf(kept.name), keptFiles())
        assertFalse(leftover.exists())
    }

    @Test
    fun whenTheCurrentDataCannotBePutBackNothingIsDeletedAndTryAgainBringsItBack() {
        val kept = kept("a", daysAgo = 1)
        val services = openServices()
        nextOpen = { error("Heal") }

        newFlow(services, rename = failingTheMoveOf { leftover }).getBack(kept)

        assertEquals(RestoreFailure.General, services.restoreResult.value)
        assertEquals(AppServices.Phase.Failed, services.phase.value)
        assertTrue(leftover.exists())
        assertTrue(kept.exists())

        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.open().join() } }

        assertTrue("Original" in services.cardTitles())
        assertTrue(kept.exists())
    }

    @Test
    fun aReplacedFileThatCannotBeRenamedStaysAsTheLeftover() {
        val kept = kept("a", daysAgo = 1)
        val services = openServices()

        newFlow(services, rename = failingTheMoveOf { leftover }).getBack(kept)

        assertEquals(RestoreCompletion.EarlierData, services.restoreResult.value)
        assertTrue("Earlier" in services.cardTitles())
        assertTrue(leftover.exists())
        assertEquals(listOf(kept.name), keptFiles())
    }
}
