package com.multithreadedllc.prayercards.backup

import android.net.Uri
import android.text.format.DateFormat
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.HighPriorityAnnouncementHost
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.RestoringOverlay
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.assertUncut
import com.multithreadedllc.prayercards.imeHeight
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val SETTLE_MILLIS = 300L
private const val SHORT_REFUSAL = "At least 12 characters."
private const val WRONG_REFUSAL = "That passphrase isn't right. Nothing was replaced. Try again."

/** Holds each passphrase check until the test runs it. */
private class HeldCheck : CoroutineDispatcher() {
    private val held = LinkedBlockingQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        held.add(block)
    }

    fun take(): Runnable = checkNotNull(held.poll(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) { "no check was started" }
}

/**
 * Backup and restore for a screen reader and at the largest sizes, each test over a database folder of its
 * own, whose protected card carries the test's name, so that no restore replaces what another test reads.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class BackupAccessibilityTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val picker = SavePicker()
    private val passphrase = TextFieldState()
    private val said = CopyOnWriteArrayList<String>()
    private val held = CountDownLatch(1)
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("BackupAccessibilityTests-${testName.methodName}")

    @Before
    fun createDirectory() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
    }

    @After
    fun deleteTheDatabase() {
        held.countDown()
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    private fun openServices(): AppServices {
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
        )
        opened.notificationAuthorization = FakeNotificationAuthorization()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        CardMutations(checkNotNull(opened.database), preferences).create(
            CardDraft("Guarded ${testName.methodName}", protectionMode = CardProtectionMode.LockedVisible),
            LocalDateTime.now(),
        )
        services = opened
        return opened
    }

    private fun showApp(dark: Boolean = false): AppServices {
        val opened = openServices()
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                PracticingPrayerTheme(darkTheme = dark) { AppShell(opened) }
            }
        }
        compose.waitForIdle()
        return opened
    }

    private fun copyAsset(name: String, to: File): File {
        instrumentation.context.assets.open(name).use { from -> to.outputStream().use(from::copyTo) }
        return to
    }

    private fun newFlow(services: AppServices, checks: CoroutineDispatcher = Dispatchers.Default) = RestoreFlow(
        services = services,
        directory = directory.resolve("Restore"),
        resolver = instrumentation.targetContext.contentResolver,
        resources = instrumentation.targetContext.resources,
        savedState = SavedStateHandle(),
        availableBytes = {
            held.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            Long.MAX_VALUE
        },
        checkDispatcher = checks,
        announce = { said += it },
    )

    private fun <T> onMain(action: () -> T): T = runBlocking(Dispatchers.Main) { action() }

    private fun RestoreFlow.pickProtected() {
        val backup = copyAsset("kotlin-made.pcrd", directory.resolve("picked.pcrd"))
        onMain {
            start()
            assertTrue(confirm())
            onPickerResult(Uri.fromFile(backup))
        }
        runBlocking { withTimeout(TIMEOUT_MILLIS) { step.first { it == RestoreStep.PromptingPassphrase } } }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun inDialog(label: Int) = hasText(string(label)) and hasAnyAncestor(isDialog())

    private fun dialogButton(label: Int) = compose.onNode(inDialog(label) and hasClickAction())

    private fun heading(label: Int) =
        compose.onNode(hasText(string(label)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

    private fun field() = compose.onNode(hasSetTextAction())

    private fun await(label: Int) = compose.waitUntilAtLeastOneExists(hasText(string(label)), TIMEOUT_MILLIS)

    private fun awaitFocus() = compose.waitUntil(TIMEOUT_MILLIS) {
        compose.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().size == 1
    }

    private fun openPageFromHome() {
        compose.onNode(destination(R.string.home)).performClick()
        compose.onNode(destination(R.string.settings)).performClick()
        compose.waitForIdle()
        compose.onNode(hasText(string(R.string.backup_and_restore)) and hasClickAction())
            .performScrollTo()
            .performClick()
        compose.waitForIdle()
    }

    @Test
    fun theGroupTitlesAndTheSheetTitleAreHeadings() {
        showApp()
        openPageFromHome()

        heading(R.string.backup).assertExists()
        heading(R.string.restore).assertExists()

        button(R.string.back_up_now).performClick()
        await(R.string.backup_includes_confidential_cards)

        heading(R.string.backup_includes_confidential_cards).assertExists()
    }

    @Test
    fun eachButtonIsOneElementThatReadsAsDisabledWhileItRuns() {
        var isBackingUp by mutableStateOf(false)
        var isChecking by mutableStateOf(false)
        compose.setContent {
            PracticingPrayerTheme {
                BackupRestoreContent(
                    isBusy = isBackingUp,
                    isRunning = isBackingUp,
                    onBackUpNow = {},
                    onNavigateUp = {},
                    restoreGroup = { RestoreGroup(isBusy = isChecking, isChecking = isChecking, onRestore = {}) },
                )
            }
        }
        val progress = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)
        val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        listOf(R.string.back_up_now, R.string.restore_from_backup_ellipsis).forEach {
            button(it).assertIsEnabled().assert(isButton)
        }
        compose.onAllNodes(progress).assertCountEquals(0)

        listOf<Pair<Int, (Boolean) -> Unit>>(
            R.string.back_up_now to { isBackingUp = it },
            R.string.restore_from_backup_ellipsis to { isChecking = it },
        ).forEach { (label, run) ->
            compose.runOnIdle { run(true) }

            button(label).assertIsNotEnabled().assert(isButton)
            // The indicator is no element of its own, so the one that tells of progress is the button.
            compose.onAllNodes(progress).assertCountEquals(1)
            button(label).assert(progress)

            compose.runOnIdle { run(false) }
        }
    }

    @Test
    fun aShortEntryIsRefusedAloudEachTimeFromDoneAndEnter() {
        compose.setContent {
            WithoutKeyboard {
                PracticingPrayerTheme {
                    PassphraseSheet(
                        Use.ProtectBackup,
                        passphrase,
                        onConfirm = {},
                        onClose = {},
                        announce = { said += it },
                    )
                }
            }
        }
        awaitFocus()
        field().performTextInput("too short")

        field().performImeAction()
        compose.runOnIdle { assertEquals(listOf(SHORT_REFUSAL), said.toList()) }
        field().performKeyInput { pressKey(Key.Enter) }

        compose.runOnIdle { assertEquals(listOf(SHORT_REFUSAL, SHORT_REFUSAL), said.toList()) }
        field().assertIsFocused()
    }

    @Test
    fun anAcceptedPassphraseAndAnEmptyEntryInEnterPassphraseSayNothing() {
        var use by mutableStateOf(Use.ProtectBackup)
        val confirmed = mutableListOf<String>()
        compose.setContent {
            WithoutKeyboard {
                PracticingPrayerTheme {
                    PassphraseSheet(
                        use,
                        passphrase,
                        onConfirm = { confirmed += it },
                        onClose = {},
                        announce = { said += it },
                    )
                }
            }
        }
        awaitFocus()
        field().performTextInput("Morning by the lake")
        field().performImeAction()

        compose.runOnIdle {
            assertEquals(listOf("Morning by the lake"), confirmed)
            use = Use.EnterPassphrase
            passphrase.clearText()
        }
        field().performImeAction()
        field().performKeyInput { pressKey(Key.Enter) }

        compose.runOnIdle {
            assertEquals(1, confirmed.size)
            assertEquals(emptyList<String>(), said.toList())
        }
    }

    @Test
    fun aRefusalAfterARecreationIsSaidInTheDialog() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            WithoutKeyboard {
                PracticingPrayerTheme {
                    // The page's own host, which is composed together with the dialog after the recreation.
                    HighPriorityAnnouncementHost()
                    PassphraseSheet(Use.ProtectBackup, passphrase, onConfirm = {}, onClose = {})
                }
            }
        }
        awaitFocus()

        restoration.emulateSavedInstanceStateRestore()
        awaitFocus()
        field().performImeAction()
        compose.waitForIdle()

        compose.onNode(hasContentDescription(SHORT_REFUSAL) and hasAnyAncestor(isDialog())).assertExists()
    }

    @Test
    fun eachWrongPassphraseIsSaidOnce() {
        val flow = newFlow(openServices())
        flow.pickProtected()

        listOf("not the right passphrase", "not the right passphrase").forEachIndexed { index, wrong ->
            onMain { flow.checkPassphrase(wrong) }
            runBlocking { withTimeout(TIMEOUT_MILLIS) { flow.passphraseCheck.first { it.refusals == index + 1 } } }
            // Behind the turn of the main thread that says it.
            onMain {}

            assertEquals(List(index + 1) { WRONG_REFUSAL }, said.toList())
        }
    }

    @Test
    fun aCheckWhoseDialogWasClosedSaysNothing() {
        val checks = HeldCheck()
        val flow = newFlow(openServices(), checks)
        flow.pickProtected()
        onMain { flow.checkPassphrase("not the right passphrase") }
        val check = checks.take()

        onMain {
            // Run to its end while the main thread is held, so that its failure waits behind the close.
            thread { check.run() }.join()
            flow.cancel()
        }
        onMain {}

        assertEquals(emptyList<String>(), said.toList())
    }

    @Test
    fun aWarningIconStandsBesideAWrongPassphraseInTheErrorColorAndSaysNothing() {
        var isWrong by mutableStateOf(false)
        var error = Color.Unspecified
        compose.setContent {
            WithoutKeyboard {
                PracticingPrayerTheme(darkTheme = false) {
                    error = MaterialTheme.colorScheme.error
                    PassphraseForm(
                        use = Use.EnterPassphrase,
                        passphrase = passphrase,
                        isShown = false,
                        isRefused = false,
                        onToggleShown = {},
                        onConfirm = {},
                        onClose = {},
                        isWrongPassphrase = isWrong,
                    )
                }
            }
        }
        compose.onNodeWithTag(WARNING_ICON_TAG, useUnmergedTree = true).assertDoesNotExist()

        compose.runOnIdle { isWrong = true }

        val icon = compose.onNodeWithTag(WARNING_ICON_TAG, useUnmergedTree = true)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Text))
        val message = compose.onNodeWithText(WRONG_REFUSAL, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(icon.fetchSemanticsNode().boundsInRoot.right <= message.boundsInRoot.left)
        val pixels = icon.captureToImage().toPixelMap()
        val isDrawn = (0 until pixels.width).any { x ->
            (0 until pixels.height).any { y ->
                val pixel = pixels[x, y]
                listOf(pixel.red - error.red, pixel.green - error.green, pixel.blue - error.blue)
                    .all { abs(it) <= 2f / 255f }
            }
        }
        assertTrue("the icon is not drawn in $error", isDrawn)
    }

    @Test
    fun aScreenReaderFindsNothingUnderRestoring() {
        val opened = showApp()
        openPageFromHome()
        val archive = copyAsset("maui-made.pcrd", directory.resolve("staged.pcrd"))

        val restore = checkNotNull(newFlow(opened).restore(archive, null, hasProtectedPart = false))
        compose.waitUntilAtLeastOneExists(inDialog(R.string.restoring_ellipsis), TIMEOUT_MILLIS)

        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertCountEquals(0)
        compose.onNode(destination(R.string.home)).assertDoesNotExist()

        held.countDown()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { restore.join() } }
        compose.waitUntilAtLeastOneExists(inDialog(R.string.restore_complete), TIMEOUT_MILLIS)
        dialogButton(R.string.ok).performClick()
        compose.waitForIdle()
        compose.onNode(destination(R.string.home)).assertExists()
    }

    @Test
    fun restoringIsSaidOnceForEachRestoreAndNotAgainAfterARecreation() {
        var isRestoring by mutableStateOf(false)
        val restoring = string(R.string.restoring)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            PracticingPrayerTheme { if (isRestoring) RestoringOverlay(announce = { said += it }) }
        }

        compose.runOnIdle { isRestoring = true }
        compose.runOnIdle { assertEquals(listOf(restoring), said.toList()) }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { assertEquals(listOf(restoring), said.toList()) }

        compose.runOnIdle { isRestoring = false }
        compose.waitForIdle()
        compose.runOnIdle { isRestoring = true }

        compose.runOnIdle { assertEquals(listOf(restoring, restoring), said.toList()) }
    }

    private fun assertWhole(interaction: SemanticsNodeInteraction, text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        interaction.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        assertUncut(text, layouts.single())
    }

    /** The node that draws [label], which in a button is not the button. */
    private fun words(label: Int, isInDialog: Boolean = false) = words(string(label), isInDialog)

    private fun words(shown: String, isInDialog: Boolean = false): SemanticsNodeInteraction {
        val draws = hasText(shown) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
        return compose.onNode(if (isInDialog) draws and hasAnyAncestor(isDialog()) else draws, useUnmergedTree = true)
    }

    private fun assertScrollsIntoViewWhole(label: Int) {
        words(label).performScrollTo()
        compose.assertOnScreen(words(label))
        assertWhole(words(label), string(label))
    }

    /** The open alert dialog's title, its message scrolled to its last line, and each of its buttons. */
    private fun assertAlert(
        title: Int,
        message: Int?,
        vararg buttons: Int,
        shownMessage: String? = message?.let(::string),
    ) {
        await(title)
        assertWhole(words(title, isInDialog = true), string(title))
        if (shownMessage != null) {
            val text = words(shownMessage, isInDialog = true)
            // The title and the message scroll as one.
            val words = compose.onNode(
                hasScrollAction() and hasAnyAncestor(isDialog()) and hasAnyDescendant(hasText(shownMessage)),
            )
            words.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
            compose.waitForIdle()
            val scroll = words.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            assertEquals(scroll.maxValue(), scroll.value(), 1f)
            assertWhole(text, shownMessage)
        }
        buttons.forEach {
            compose.assertOnScreen(dialogButton(it))
            assertWhole(words(it, isInDialog = true), string(it))
        }
    }

    private fun thePageTheSheetAndTheAlertsShowInFull(dark: Boolean) {
        val opened = showApp(dark)
        openPageFromHome()
        listOf(
            R.string.backup,
            R.string.back_up_now,
            R.string.export_data_description,
            R.string.restore,
            R.string.restore_from_backup_ellipsis,
            R.string.replace_data_description,
        ).forEach(::assertScrollsIntoViewWhole)

        button(R.string.back_up_now).performScrollTo().performClick()
        await(R.string.backup_includes_confidential_cards)
        listOf(
            R.string.backup_includes_confidential_cards,
            R.string.protect_with_passphrase,
            R.string.continue_unencrypted,
            R.string.cancel,
        ).forEach(::assertScrollsIntoViewWhole)

        picker.isMissing = true
        button(R.string.continue_unencrypted).performScrollTo().performClick()
        assertAlert(R.string.backup_failed, null, R.string.ok)
        dialogButton(R.string.ok).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)

        button(R.string.restore_from_backup_ellipsis).performScrollTo().performClick()
        assertAlert(
            R.string.restore_backup_title,
            R.string.restore_replaces_data_warning,
            R.string.restore,
            R.string.cancel,
        )
        dialogButton(R.string.cancel).performClick()
        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)

        listOf(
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
            Triple(RestoreFailure.DamagedEarlierData, R.string.restore_failed, R.string.earlier_data_damaged),
            Triple(RestoreCompletion.EarlierData, R.string.restore_complete, R.string.earlier_data_is_back),
        ).forEach { (result, title, message) ->
            compose.runOnIdle { opened.showRestoreResult(result) }
            assertAlert(title, message, R.string.ok)
            dialogButton(R.string.ok).performClick()
            compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
        }
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesThePageTheSheetAndTheAlertsShowInFullInLight() {
        thePageTheSheetAndTheAlertsShowInFull(dark = false)
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesThePageTheSheetAndTheAlertsShowInFullInDark() {
        thePageTheSheetAndTheAlertsShowInFull(dark = true)
    }

    private fun anEarlierDataRowAndItsQuestionShowInFull(dark: Boolean) {
        val kept = copyAsset("fresh-install.db", directory.resolve("prayer_app_kept_a.db"))
        showApp(dark)
        openPageFromHome()
        val changed = Date(kept.lastModified())
        val dateAndTime = compose.activity.getString(
            R.string.date_at_time,
            DateFormat.getMediumDateFormat(compose.activity).format(changed),
            DateFormat.getTimeFormat(compose.activity).format(changed),
        )
        await(R.string.get_back)

        words(dateAndTime).performScrollTo()
        assertWhole(words(dateAndTime), dateAndTime)
        assertScrollsIntoViewWhole(R.string.get_back)

        button(R.string.get_back).performClick()
        assertAlert(
            R.string.get_back_this_data,
            R.string.get_back_message,
            R.string.get_back,
            R.string.cancel,
            shownMessage = compose.activity.getString(R.string.get_back_message, dateAndTime),
        )
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesAnEarlierDataRowAndItsQuestionShowInFullInLight() {
        anEarlierDataRowAndItsQuestionShowInFull(dark = false)
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesAnEarlierDataRowAndItsQuestionShowInFullInDark() {
        anEarlierDataRowAndItsQuestionShowInFull(dark = true)
    }

    /** The view of the passphrase dialog's window. */
    private fun view(): View = (field().fetchSemanticsNode().root as ViewRootForTest).view

    /** With the keyboard open, scrolls the dialog to its end and finds all of [last] above the keyboard. */
    private fun assertScrollsAboveTheKeyboard(last: Int) {
        awaitFocus()
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(view()) > 0 }
        // A keyboard that still opens resizes the list, which then scrolls back to the focused field.
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        val column = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
            hasAnyDescendant(hasSetTextAction())
        compose.onNode(column).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()

        val screen = compose.activity.windowManager.maximumWindowMetrics.bounds
        val node = words(last).fetchSemanticsNode()
        val bottom = node.positionInRoot.y + node.size.height
        assertTrue("$bottom", bottom <= screen.height() - imeHeight(view()))
        assertWhole(words(last), string(last))
    }

    /** One line, cut where it does not fit, and all of it for a screen reader. */
    private fun assertBarTitle(title: Int) {
        val layouts = mutableListOf<TextLayoutResult>()
        words(title).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        assertEquals(1, layouts.single().lineCount)
        assertEquals(TextOverflow.Ellipsis, layouts.single().layoutInput.overflow)
    }

    private fun thePassphraseDialogsAndTheOverlayShowInFull(dark: Boolean) {
        var use by mutableStateOf<Use?>(Use.ProtectBackup)
        val content: @Composable () -> Unit = {
            PracticingPrayerTheme(darkTheme = dark) {
                val shown = use
                if (shown == null) {
                    RestoringOverlay(announce = {})
                } else {
                    PassphraseSheet(
                        shown,
                        passphrase,
                        onConfirm = {},
                        onClose = {},
                        onRestoreWithoutProtected = if (shown == Use.EnterPassphrase) {
                            {}
                        } else {
                            null
                        },
                    )
                }
            }
        }
        compose.setContent(content)

        assertScrollsAboveTheKeyboard(R.string.passphrase_requirement)
        assertBarTitle(R.string.protect_backup)
        compose.assertOnScreen(button(R.string.save))
        compose.assertOnScreen(compose.onNode(hasContentDescription(string(R.string.close))))

        compose.runOnIdle { use = Use.EnterPassphrase }
        assertScrollsAboveTheKeyboard(R.string.restore_without_passphrase_warning)
        assertBarTitle(R.string.enter_passphrase)
        assertWhole(words(R.string.restore_without_protected_cards), string(R.string.restore_without_protected_cards))
        compose.assertOnScreen(button(R.string.restore))
        compose.assertOnScreen(compose.onNode(hasContentDescription(string(R.string.close))))

        compose.runOnIdle { use = null }
        await(R.string.restoring_ellipsis)
        assertScrollsIntoViewWhole(R.string.restoring_ellipsis)
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesThePassphraseDialogsAndTheOverlayShowInFullInLight() {
        thePassphraseDialogsAndTheOverlayShowInFull(dark = false)
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesThePassphraseDialogsAndTheOverlayShowInFullInDark() {
        thePassphraseDialogsAndTheOverlayShowInFull(dark = true)
    }
}
