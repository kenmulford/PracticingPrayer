package com.multithreadedllc.prayercards.backup

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.BackupExporter
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** The cards of the shared backups' database, in the order of their IDs. */
private val CARDS = listOf("General", "Fixture Card 1", "Fixture Card 2", "Quick Add")

/** Takes each open file picker in the system's place, so that none opens. */
private class OpenPicker : ActivityResultRegistryOwner {
    /** The types that each picker was asked to offer. */
    val requests = mutableListOf<List<String>>()
    var isMissing = false
    private var requestCode = 0

    override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            if (isMissing) throw ActivityNotFoundException()
            this@OpenPicker.requestCode = requestCode
            requests += (input as Array<*>).map { it as String }
        }
    }

    /** Call on the main thread. */
    fun answer(uri: Uri?) {
        activityResultRegistry.dispatchResult(requestCode, uri)
    }
}

/**
 * Restore from Backup through the app, each test over a database of its own, whose one card carries the
 * test's name, so that no restore replaces what another test reads.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RestoreUiTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val picker = OpenPicker()
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("RestoreUiTests-${testName.methodName}")

    private val copies: File
        get() = instrumentation.targetContext.cacheDir.resolve("Restore")

    private val originalCard: String
        get() = "Original ${testName.methodName}"

    @Before
    fun showTheApp() {
        directory.deleteRecursively()
        directory.mkdirs()
        val database = directory.resolve("prayer_app.db")
        copyAsset("fresh-install.db", database)
        PrayerDatabase(database.path).use { opened ->
            opened.write { it.execSQL("UPDATE PrayerCard SET Title = '$originalCard' WHERE Id = 1") }
        }
        services = AppServices(
            databasePath = database.path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
        )
        services.notificationAuthorization = FakeNotificationAuthorization()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    @After
    fun deleteTheDatabase() {
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
    }

    // One value for every setContent, because saved state is restored by where the content is set from.
    private val app: @Composable () -> Unit = { Shell() }

    // With no on-screen keyboard, so that the first Back is the dialog's own.
    @Composable
    private fun Shell() = WithoutKeyboard {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
            PracticingPrayerTheme { AppShell(services) }
        }
    }

    private fun copyAsset(name: String, to: File): File {
        instrumentation.context.assets.open(name).use { from -> to.outputStream().use(from::copyTo) }
        return to
    }

    /** A shared backup where the picker would find it. */
    private fun shared(name: String): File = copyAsset(name, directory.resolve(name))

    private fun passphrase(): String =
        instrumentation.context.assets.open("passphrase.txt").use { it.readBytes().decodeToString().trim() }

    /** A backup of the database inside the shared backup [name], with one card protected. */
    private fun protectedExportOf(name: String): File {
        val source = directory.resolve("source.db")
        ZipFile(shared(name)).use { zip ->
            zip.getInputStream(zip.getEntry(BackupArchive.databaseEntry)).use { entry ->
                source.outputStream().use { entry.copyTo(it) }
            }
        }
        val exports = directory.resolve("exports").apply { mkdirs() }
        return PrayerDatabase(source.path).use { database ->
            database.write { it.execSQL("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2") }
            BackupExporter.export(
                database,
                passphrase = passphrase(),
                exportDirectory = exports,
                temporaryDirectory = exports,
            )
        }
    }

    private fun cardTitles(): List<String> = checkNotNull(services.database).read { connection ->
        connection.prepare("SELECT Title FROM PrayerCard ORDER BY Id").use { row ->
            buildList { while (row.step()) add(row.getText(0)) }
        }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun inDialog(label: Int) = hasText(string(label)) and hasAnyAncestor(isDialog())

    private fun dialogButton(label: Int) = compose.onNode(inDialog(label) and hasClickAction())

    private fun restoreFromBackup() = button(R.string.restore_from_backup_ellipsis)

    private fun field() = compose.onNode(hasSetTextAction())

    private fun passphraseTitle() = hasText(string(R.string.enter_passphrase))

    private fun await(label: Int) = compose.waitUntilAtLeastOneExists(hasText(string(label)), TIMEOUT_MILLIS)

    private fun openPageFromHome() {
        compose.onNode(destination(R.string.home)).assertIsSelected()
        compose.onNode(destination(R.string.settings)).performClick()
        compose.waitForIdle()
        compose.onNode(hasText(string(R.string.backup_and_restore)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun openPicker() {
        val before = picker.requests.size
        restoreFromBackup().performScrollTo().performClick()
        dialogButton(R.string.restore).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { picker.requests.size > before }
    }

    private fun answerPicker(uri: Uri?) {
        compose.runOnUiThread { picker.answer(uri) }
        compose.waitForIdle()
    }

    private fun pick(file: File) {
        openPicker()
        answerPicker(Uri.fromFile(file))
    }

    private fun pickProtected(file: File) {
        pick(file)
        await(R.string.enter_passphrase)
    }

    private fun confirm(passphrase: String) {
        field().performTextInput(passphrase)
        dialogButton(R.string.restore).performClick()
    }

    /** The result's title and message, then "OK", after which the app is back on Home. */
    private fun closeResult(title: Int, message: Int) {
        await(message)
        compose.onNode(inDialog(title)).assertIsDisplayed()
        dialogButton(R.string.ok).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
        compose.onNode(destination(R.string.home)).assertIsSelected()
    }

    private fun assertNoCopyIsKept() = assertEquals(emptyList<String>(), copies.list().orEmpty().toList())

    private fun assertNothingWasReplaced() {
        assertEquals(0, services.databaseGeneration.value)
        assertEquals(listOf(originalCard), cardTitles())
    }

    private fun assertAnEmptyHiddenField() {
        field().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.onNodeWithContentDescription(string(R.string.show_passphrase)).assertIsDisplayed()
        dialogButton(R.string.restore).assertIsNotEnabled()
    }

    @Test
    fun theRestoreGroupIsBelowTheBackupGroup() {
        openPageFromHome()

        compose.onNode(hasText(string(R.string.restore)))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        restoreFromBackup()
            .assertIsEnabled()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val backup = compose.onNodeWithText(string(R.string.export_data_description)).fetchSemanticsNode()
        val heading = compose.onNodeWithText(string(R.string.restore)).fetchSemanticsNode()
        val restore = restoreFromBackup().fetchSemanticsNode()
        val note = compose.onNodeWithText(string(R.string.replace_data_description)).fetchSemanticsNode()
        assertTrue(heading.boundsInRoot.top >= backup.boundsInRoot.bottom - 1f)
        assertTrue(restore.boundsInRoot.top >= heading.boundsInRoot.bottom - 1f)
        assertTrue(note.boundsInRoot.top >= restore.boundsInRoot.bottom - 1f)
    }

    @Test
    fun cancelBackAndATapOutsideEachCloseTheWarningAndChangeNothing() {
        openPageFromHome()

        listOf<() -> Unit>(
            { dialogButton(R.string.cancel).performClick() },
            { compose.pressSystemBack() },
            { compose.tapOutside() },
        ).forEach { leave ->
            restoreFromBackup().performClick()
            await(R.string.restore_backup_title)
            compose.onNode(inDialog(R.string.restore_replaces_data_warning)).assertIsDisplayed()
            dialogButton(R.string.restore).assertIsDisplayed()

            leave()

            compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
            restoreFromBackup().assertIsEnabled()
        }

        assertTrue(picker.requests.isEmpty())
        assertNothingWasReplaced()
    }

    @Test
    fun thePickerOffersEveryFileAndClosingItShowsNothing() {
        openPageFromHome()

        openPicker()

        assertEquals(listOf(listOf("*/*")), picker.requests)
        restoreFromBackup().assertIsNotEnabled()
        compose.onNode(isDialog()).assertDoesNotExist()

        answerPicker(null)

        restoreFromBackup().assertIsEnabled()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertDoesNotExist()
        assertNothingWasReplaced()
    }

    @Test
    fun aRecreationWhileThePickerIsOpenStillReceivesTheFile() {
        openPageFromHome()
        openPicker()

        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { activity -> activity.setContent(content = app) }
        compose.waitForIdle()
        restoreFromBackup().assertIsNotEnabled()
        answerPicker(Uri.fromFile(shared("maui-made.pcrd")))

        closeResult(R.string.restore_complete, R.string.everything_restored)
        assertEquals(CARDS, cardTitles())
        assertEquals(1, picker.requests.size)
    }

    @Test
    fun aDeviceWithNoPickerShowsRestoreFailed() {
        picker.isMissing = true
        openPageFromHome()

        restoreFromBackup().performClick()
        dialogButton(R.string.restore).performClick()

        await(R.string.invalid_backup_file)
        compose.onNode(inDialog(R.string.restore_failed)).assertIsDisplayed()
        dialogButton(R.string.ok).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
        restoreFromBackup().assertIsEnabled()
        assertNothingWasReplaced()
    }

    @Test
    fun aFileThatIsNotABackupShowsRestoreFailed() {
        openPageFromHome()

        pick(directory.resolve("not-a-backup.pcrd").apply { writeText("not a backup") })

        await(R.string.invalid_backup_file)
        compose.onNode(inDialog(R.string.restore_failed)).assertIsDisplayed()
        dialogButton(R.string.ok).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
        restoreFromBackup().assertIsEnabled()
        assertNothingWasReplaced()
        assertNoCopyIsKept()
    }

    private fun restoresWithNoPassphraseDialog(name: String) {
        openPageFromHome()

        pick(shared(name))

        await(R.string.everything_restored)
        compose.onNode(passphraseTitle()).assertDoesNotExist()
        closeResult(R.string.restore_complete, R.string.everything_restored)
        assertEquals(CARDS, cardTitles())
        assertNoCopyIsKept()
    }

    @Test
    fun theMauiBackupRestoresWithNoPassphraseDialog() = restoresWithNoPassphraseDialog("maui-made.pcrd")

    @Test
    fun theNativeBackupRestoresWithNoPassphraseDialog() = restoresWithNoPassphraseDialog("native-made.pcrd")

    private fun restoresAProtectedExport(name: String) {
        val backup = protectedExportOf(name)
        openPageFromHome()
        pickProtected(backup)
        restoreFromBackup().assertIsNotEnabled()
        compose.onNode(inDialog(R.string.backup_needs_passphrase), useUnmergedTree = true).assertIsDisplayed()
        assertAnEmptyHiddenField()
        field().assertIsFocused()

        repeat(2) { attempt ->
            confirm("not the right passphrase $attempt")

            await(R.string.wrong_passphrase)
            // The dialog's host is the last one composed. Each refusal posts to it once.
            compose.runOnIdle {
                val host = HighPriorityAnnouncement.hosts.last()
                assertEquals(attempt + 1, host.posts)
                // The two regions take turns, and the one not in use is empty.
                assertEquals(string(R.string.wrong_passphrase), host.first + host.second)
            }
            field().assert(
                SemanticsMatcher.expectValue(SemanticsProperties.Error, string(R.string.wrong_passphrase)),
            )
            assertAnEmptyHiddenField()
            field().assertIsFocused()
            assertNothingWasReplaced()
        }

        confirm(passphrase())

        closeResult(R.string.restore_complete, R.string.everything_restored)
        assertEquals(CARDS, cardTitles())
        assertNoCopyIsKept()

        openPageFromHome()
        pickProtected(backup)
        assertAnEmptyHiddenField()
        compose.onNodeWithText(string(R.string.wrong_passphrase)).assertDoesNotExist()
        field().performTextInput("whatever")

        dialogButton(R.string.restore_without_protected_cards).performScrollTo().performClick()

        closeResult(R.string.restore_complete, R.string.protected_cards_not_restored)
        assertEquals(CARDS - "Fixture Card 1", cardTitles())
        assertNoCopyIsKept()
    }

    @Test
    fun aProtectedExportOfTheMauiBackupRestoresWithAndWithoutItsPassphrase() =
        restoresAProtectedExport("maui-made.pcrd")

    @Test
    fun aProtectedExportOfTheNativeBackupRestoresWithAndWithoutItsPassphrase() =
        restoresAProtectedExport("native-made.pcrd")

    @Test
    fun closeAndBackStopTheRestoreAndTheNextOneStartsEmptyAndHidden() {
        openPageFromHome()
        val backup = shared("kotlin-made.pcrd")

        listOf<() -> Unit>(
            { compose.onNodeWithContentDescription(string(R.string.close)).performClick() },
            { compose.pressSystemBack() },
        ).forEach { leave ->
            pickProtected(backup)
            assertAnEmptyHiddenField()
            field().performTextInput("half typed")
            compose.onNodeWithContentDescription(string(R.string.show_passphrase)).performClick()
            compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }

            leave()

            compose.waitUntilDoesNotExist(passphraseTitle(), TIMEOUT_MILLIS)
            compose.onNode(isDialog()).assertDoesNotExist()
            restoreFromBackup().assertIsEnabled()
            assertNothingWasReplaced()
            assertNoCopyIsKept()
        }
        pickProtected(backup)
        assertAnEmptyHiddenField()
    }

    @Test
    fun aStopAndARecreationKeepTheDialogItsTextAndItsMessageAndSaveNoPassphrase() {
        val typed = "Restore ui test passphrase"
        openPageFromHome()
        pickProtected(shared("kotlin-made.pcrd"))
        confirm("not the right passphrase")
        await(R.string.wrong_passphrase)
        field().performTextInput(typed)
        compose.onNodeWithContentDescription(string(R.string.show_passphrase)).performClick()

        fun assertKept() {
            compose.onNode(passphraseTitle()).assertIsDisplayed()
            compose.onNodeWithText(string(R.string.wrong_passphrase), useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithContentDescription(string(R.string.hide_passphrase)).assertIsDisplayed()
            field().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(typed)))
        }

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertKept()

        val saved = compose.savedState()
        // The shown choice is saved, so the search reaches the values of the screen.
        assertTrue(saved, "MutableState" in saved)
        assertFalse(typed in saved)

        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { activity -> activity.setContent(content = app) }
        compose.waitUntilAtLeastOneExists(passphraseTitle(), TIMEOUT_MILLIS)
        assertKept()
        assertNothingWasReplaced()
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesThePageTheWarningAndTheDialogScrollToTheirLastItem() {
        openPageFromHome()
        val note = compose.onNodeWithText(string(R.string.replace_data_description))
        compose.assertOnScreen(note.performScrollTo())

        restoreFromBackup().performScrollTo().performClick()
        // The title and the message scroll as one.
        compose.onNode(hasScrollAction() and hasAnyAncestor(isDialog()))
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        compose.assertOnScreen(dialogButton(R.string.restore))
        compose.assertOnScreen(dialogButton(R.string.cancel))
        dialogButton(R.string.cancel).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)

        pickProtected(shared("kotlin-made.pcrd"))

        compose.assertOnScreen(
            compose.onNode(inDialog(R.string.restore_without_passphrase_warning)).performScrollTo(),
        )
    }
}
