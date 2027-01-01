package com.multithreadedllc.prayercards.backup

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val PAGE_TAG = "backup-page"

/** Takes each save file picker in the system's place, so that none opens. */
internal class SavePicker : ActivityResultRegistryOwner {
    val names = mutableListOf<String>()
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
            this@SavePicker.requestCode = requestCode
            names += input as String
        }
    }

    /** Call on the main thread. */
    fun answer(uri: Uri?) {
        activityResultRegistry.dispatchResult(requestCode, uri)
    }
}

/**
 * The page with states that a test names, and Back Up Now through the app over a database of the test's
 * own, whose protected card carries the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class BackupRestoreViewTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val picker = SavePicker()
    private val calls = mutableListOf<String>()
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("BackupRestoreViewTests-${testName.methodName}")

    private val copies: File
        get() = instrumentation.targetContext.cacheDir.resolve("Backups")

    @After
    fun closeDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    private fun openServices(): AppServices {
        directory.deleteRecursively()
        directory.mkdirs()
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
        services = opened
        return opened
    }

    private fun AppServices.addProtectedCard() {
        CardMutations(checkNotNull(database), preferences).create(
            CardDraft("Guarded ${testName.methodName}", protectionMode = CardProtectionMode.LockedVisible),
            LocalDateTime.now(),
        )
    }

    @Composable
    private fun Shell(services: AppServices) {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
            PracticingPrayerTheme { AppShell(services) }
        }
    }

    private fun showApp(isProtected: Boolean = true) {
        val services = openServices()
        if (isProtected) services.addProtectedCard()
        compose.setContent { Shell(services) }
    }

    private fun showPage(isBusy: Boolean = false, isRunning: Boolean = false, width: Int = 400) =
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(width.dp, 800.dp))) {
                PracticingPrayerTheme {
                    BackupRestoreContent(
                        isBusy = isBusy,
                        isRunning = isRunning,
                        onBackUpNow = { calls += "backUp" },
                        onNavigateUp = { calls += "up" },
                        modifier = Modifier.testTag(PAGE_TAG),
                    )
                }
            }
        }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun backUpNow() = button(R.string.back_up_now)

    private fun sheetTitle() = hasText(string(R.string.backup_includes_confidential_cards))

    private fun openPageFromHome() {
        compose.onNode(destination(R.string.home)).assertIsSelected()
        compose.onNode(destination(R.string.settings)).performClick()
        compose.waitForIdle()
        compose.onNode(hasText(string(R.string.backup_and_restore)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun askAboutProtectedCards() {
        backUpNow().performClick()
        compose.waitUntilAtLeastOneExists(sheetTitle(), TIMEOUT_MILLIS)
    }

    private fun awaitPicker() = compose.waitUntil(TIMEOUT_MILLIS) { picker.names.isNotEmpty() }

    private fun answerPicker(uri: Uri?) {
        compose.runOnUiThread { picker.answer(uri) }
        compose.waitForIdle()
    }

    private fun awaitSheetGone() = compose.waitUntilDoesNotExist(sheetTitle(), TIMEOUT_MILLIS)

    @Test
    fun aProtectedBackupContinuesUnencryptedAndAClosedPickerLeavesThePageReady() {
        showApp()
        openPageFromHome()

        askAboutProtectedCards()
        backUpNow().assertIsNotEnabled()
        assertTrue(picker.names.isEmpty())
        button(R.string.continue_unencrypted).performClick()
        awaitPicker()

        awaitSheetGone()
        assertTrue(picker.names.single(), picker.names.single().startsWith("practicing_prayer_"))
        backUpNow().assertIsNotEnabled()
        backUpNow().assert(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate).not())

        answerPicker(null)

        backUpNow().assertIsEnabled()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(emptyList<String>(), copies.list().orEmpty().toList())
    }

    @Test
    fun cancelBackATapOutsideAndASwipeDownEachCloseTheQuestion() {
        showApp()
        openPageFromHome()

        listOf<() -> Unit>(
            { button(R.string.cancel).performClick() },
            { compose.pressSystemBack() },
            { compose.tapOutside(heightFraction = 0.1f) },
            { compose.onNode(sheetTitle()).performTouchInput { swipeDown(endY = bottom + 1500f) } },
        ).forEach { leave ->
            askAboutProtectedCards()
            compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
            leave()
            awaitSheetGone()
            compose.waitUntil(TIMEOUT_MILLIS) { compose.activity.hasWindowFocus() }
            backUpNow().assertIsEnabled()
        }

        assertTrue(picker.names.isEmpty())
    }

    @Test
    fun protectWithAPassphraseClosesTheQuestionAndWritesNothing() {
        showApp()
        openPageFromHome()
        askAboutProtectedCards()

        button(R.string.protect_with_passphrase).performClick()

        awaitSheetGone()
        backUpNow().assertIsNotEnabled()
        assertTrue(picker.names.isEmpty())
    }

    @Test
    fun noAppThatCanShowThePickerShowsTheFailure() {
        picker.isMissing = true
        showApp(isProtected = false)
        openPageFromHome()

        backUpNow().performClick()

        compose.waitUntilAtLeastOneExists(hasText(string(R.string.backup_failed)), TIMEOUT_MILLIS)
        button(R.string.ok).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.backup_failed)).assertDoesNotExist()
        backUpNow().assertIsEnabled()
    }

    @Test
    fun theQuestionAndTheOpenPickerSurviveRestorationWithNoSecondPicker() {
        val services = openServices()
        services.addProtectedCard()
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Shell(services) }
        openPageFromHome()
        askAboutProtectedCards()

        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntilAtLeastOneExists(sheetTitle(), TIMEOUT_MILLIS)
        button(R.string.continue_unencrypted).performClick()
        awaitPicker()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        assertEquals(1, picker.names.size)
        backUpNow().assertIsNotEnabled()

        answerPicker(null)

        backUpNow().assertIsEnabled()
    }

    @Test
    fun thePageHasItsBarItsGroupAndItsNoteUnderTheButton() {
        showPage()

        compose.onNodeWithText(string(R.string.backup_and_restore)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.backup))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        backUpNow()
            .assertHeightIsAtLeast(56.dp)
            .assertIsEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        val button = backUpNow().fetchSemanticsNode().boundsInRoot
        val note = compose.onNodeWithText(string(R.string.export_data_description)).fetchSemanticsNode()
        assertTrue(note.boundsInRoot.top >= button.bottom - 1f)
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()

        assertEquals(listOf("backUp", "up"), calls)
    }

    @Test
    fun whileItRunsTheButtonIsOneDisabledNodeWithProgress() {
        showPage(isBusy = true, isRunning = true)

        backUpNow()
            .assertIsNotEnabled()
            .assert(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assert(hasText(string(R.string.back_up_now)))
    }

    @Test
    fun aWideWindowCentersTheContentAt600() {
        showPage(width = 900)

        val page = compose.onNodeWithTag(PAGE_TAG).fetchSemanticsNode().boundsInRoot
        val button = backUpNow().fetchSemanticsNode().boundsInRoot

        assertTrue("${button.width} px", button.width <= with(compose.density) { 600.dp.toPx() })
        assertEquals(page.center.x, button.center.x, 2f)
    }

    @Test
    fun navigateUpAndSystemBackReturnToSettings() {
        showApp(isProtected = false)
        openPageFromHome()
        compose.onNode(destination(R.string.settings)).assertIsSelected()

        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        compose.waitForIdle()
        backUpNow().assertDoesNotExist()

        compose.onNode(hasText(string(R.string.backup_and_restore)) and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.pressSystemBack()
        backUpNow().assertDoesNotExist()
        compose.onNodeWithText(string(R.string.help)).assertIsDisplayed()
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesThePageAndTheSheetScrollToTheirLastItem() {
        showApp()
        openPageFromHome()

        compose.onNodeWithText(string(R.string.export_data_description)).performScrollTo().assertIsDisplayed()
        backUpNow().performScrollTo()
        askAboutProtectedCards()

        compose.assertOnScreen(button(R.string.cancel).performScrollTo())
        button(R.string.cancel).performClick()
        awaitSheetGone()
    }
}
