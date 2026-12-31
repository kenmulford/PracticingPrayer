package com.multithreadedllc.prayercards.sharing

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareCodec
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareEncoding
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val PROMPTED = "ShareHandoffPrompted"
private const val STEP = "OnboardingStep"
private const val COMPLETE = "OnboardingComplete"
private const val TIMEOUT_MILLIS = 15_000L

/**
 * The clipboard prompt in the app's shell. Each case has services, a database, settings and a clipboard
 * of its own, so that no queue, share link or prompt of one case reaches another.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ClipboardHandoffTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private class FakePasteboard(private val text: String?) : PasteboardReading {
        @Volatile
        var detectCalls = 0
            private set

        @Volatile
        var stringCalls = 0
            private set

        override fun hasPlainText(): Boolean {
            detectCalls++
            return text != null
        }

        override fun string(): String? {
            stringCalls++
            return text
        }
    }

    /** The real window, with a focus that the test switches. */
    private class SwitchedFocus(real: WindowInfo, private val focus: State<Boolean>) : WindowInfo by real {
        override val isWindowFocused: Boolean get() = focus.value
    }

    private val scope = CoroutineScope(SupervisorJob())
    private val opened = mutableListOf<AppServices>()
    private var shown by mutableStateOf<AppServices?>(null)

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("ClipboardHandoffTests-${testName.methodName}")

    @Before
    fun createDirectory() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
    }

    @After
    fun closeDatabases() {
        scope.cancel()
        opened.forEach { it.database?.close() }
        directory.deleteRecursively()
    }

    private fun services(pasteboard: PasteboardReading, store: MemoryStore = MemoryStore()): AppServices {
        val services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = AppPreferences(store),
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            pasteboard = pasteboard,
        )
        services.notificationAuthorization = FakeNotificationAuthorization()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        opened += services
        return services
    }

    @Composable
    private fun App(focus: State<Boolean>?) {
        PracticingPrayerTheme {
            val services = shown ?: return@PracticingPrayerTheme
            key(services) {
                if (focus == null) {
                    AppShell(services)
                } else {
                    val real = LocalWindowInfo.current
                    val window = remember(real) { SwitchedFocus(real, focus) }
                    CompositionLocalProvider(LocalWindowInfo provides window) { AppShell(services) }
                }
            }
        }
    }

    private fun show(services: AppServices, focus: State<Boolean>? = null) {
        shown = services
        compose.setContent { App(focus) }
    }

    private fun showNext(services: AppServices) {
        compose.runOnIdle { shown = services }
        compose.waitForIdle()
    }

    private fun string(id: Int) = instrumentation.targetContext.getString(id)

    private fun text(id: Int) = compose.onNodeWithText(string(id))

    private fun await(id: Int) = compose.waitUntilAtLeastOneExists(hasText(string(id)), TIMEOUT_MILLIS)

    private fun tap(id: Int) {
        text(id).performClick()
        compose.waitForIdle()
    }

    private fun named(name: String) = "$name ${testName.methodName.take(38)}"

    private fun link(card: String): String {
        val payload = SharePayload.Card(named(card), listOf(SharedPrayer(named("Prayer"), null)))
        return (ShareCodec.encode(payload) as ShareEncoding.Link).url
    }

    private fun awaitImport(card: String) {
        compose.waitUntilAtLeastOneExists(hasSetTextAction() and hasText(named(card)), TIMEOUT_MILLIS)
        text(R.string.confirm_import).assertIsDisplayed()
    }

    private fun awaitPrompt() {
        await(R.string.shared_prayer_question)
        text(R.string.shared_prayer_question).assertIsDisplayed()
        text(R.string.import_from_clipboard).assertIsDisplayed()
        listOf(R.string.cancel, R.string.import_action).forEach {
            text(it).assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        }
    }

    private fun awaitWelcome() {
        await(R.string.welcome)
        text(R.string.welcome).assertIsDisplayed()
        text(R.string.shared_prayer_question).assertDoesNotExist()
    }

    private fun assertHomeBehind() {
        compose.onNode(hasText(compose.activity.getString(R.string.home)) and isSelectable()).assertIsDisplayed()
        text(R.string.welcome).assertDoesNotExist()
    }

    @Test
    fun importWithAShareLinkOpensConfirmImportAndHoldsWelcomeBack() {
        val pasteboard = FakePasteboard("\n  ${link("Pasted")}\nPray for me")
        val store = MemoryStore()
        show(services(pasteboard, store))

        awaitPrompt()
        assertHomeBehind()
        assertEquals(true, store.values[PROMPTED])
        assertEquals(0, pasteboard.stringCalls)

        tap(R.string.import_action)

        awaitImport("Pasted")
        text(R.string.welcome).assertDoesNotExist()
        assertEquals("Welcome", store.values[STEP])
        assertNull(store.values[COMPLETE])
    }

    @Test
    fun cancelBackAndATapOutsideShowWelcomeAndReadNoText() {
        val closes = listOf<Pair<String, () -> Unit>>(
            "Cancel" to { tap(R.string.cancel) },
            "back" to { compose.pressSystemBack() },
            "a tap outside" to { compose.tapOutside() },
        )

        closes.forEachIndexed { index, (name, close) ->
            val pasteboard = FakePasteboard(link("Cancelled"))
            val services = services(pasteboard)
            if (index == 0) show(services) else showNext(services)
            awaitPrompt()

            close()

            awaitWelcome()
            assertEquals(name, 0, pasteboard.stringCalls)
        }
    }

    @Test
    fun anotherSitesAddressShowsNothingFoundAndThenWelcome() {
        show(services(FakePasteboard("https://example.com")))
        awaitPrompt()

        tap(R.string.import_action)

        await(R.string.no_shared_prayer_found)
        text(R.string.tap_received_link).assertIsDisplayed()
        assertHomeBehind()
        text(R.string.ok).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))

        tap(R.string.ok)

        awaitWelcome()
    }

    @Test
    fun aShareLinkThatCannotBeReadShowsUnableToImport() {
        show(services(FakePasteboard("https://practicingprayerapp.com/share/r?v=2&d=z.AAAA")))
        awaitPrompt()

        tap(R.string.import_action)

        await(R.string.invalid_shared_prayer_link)
        text(R.string.unable_to_import).assertIsDisplayed()
    }

    @Test
    fun anEmptyClipboardShowsWelcomeWithNoPrompt() {
        val pasteboard = FakePasteboard(text = null)
        val store = MemoryStore()

        show(services(pasteboard, store))

        awaitWelcome()
        assertEquals(1, pasteboard.detectCalls)
        assertFalse(store.values.containsKey(PROMPTED))
    }

    @Test
    fun aFinishedTourNeverLooksAtTheClipboard() {
        val pasteboard = FakePasteboard(link("Unread"))
        val services = services(pasteboard, MemoryStore(COMPLETE to true))

        show(services)

        compose.waitUntil(TIMEOUT_MILLIS) { services.clipboardHandoff.isFinished.value }
        compose.waitForIdle()
        text(R.string.shared_prayer_question).assertDoesNotExist()
        assertEquals(0, pasteboard.detectCalls)
    }

    @Test
    fun aWindowWithoutFocusReadsNothingAlsoThroughARecreation() {
        val pasteboard = FakePasteboard(link("Later"))
        val focus = mutableStateOf(false)
        val restoration = StateRestorationTester(compose)
        shown = services(pasteboard)
        restoration.setContent { App(focus) }
        compose.waitForIdle()

        assertHomeBehind()
        text(R.string.shared_prayer_question).assertDoesNotExist()
        assertEquals(0, pasteboard.detectCalls)

        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { focus.value = true }

        awaitPrompt()
        assertEquals(1, pasteboard.detectCalls)
    }

    @Test
    fun bothDialogsSurviveARecreation() {
        val restoration = StateRestorationTester(compose)
        shown = services(FakePasteboard("Pray for me"))
        restoration.setContent { App(focus = null) }
        awaitPrompt()

        restoration.emulateSavedInstanceStateRestore()

        awaitPrompt()
        tap(R.string.import_action)
        await(R.string.no_shared_prayer_found)

        restoration.emulateSavedInstanceStateRestore()

        await(R.string.no_shared_prayer_found)
        text(R.string.tap_received_link).assertIsDisplayed()
    }

    @Test
    fun aLinkThatArrivesWhileThePromptShowsWaitsForItToClose() {
        val services = services(FakePasteboard("Pray for me"))
        show(services)
        awaitPrompt()

        compose.runOnUiThread { services.receiveShare(link("Waiting"), mimeType = null) { null } }
        compose.waitUntil(TIMEOUT_MILLIS) {
            services.inboundShare.pendingReads.value == 0 && services.inboundShare.queue.value.isNotEmpty()
        }
        compose.waitForIdle()

        text(R.string.confirm_import).assertDoesNotExist()
        awaitPrompt()

        tap(R.string.cancel)

        awaitImport("Waiting")
    }
}
