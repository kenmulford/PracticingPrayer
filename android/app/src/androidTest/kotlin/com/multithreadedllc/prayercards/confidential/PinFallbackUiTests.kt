package com.multithreadedllc.prayercards.confidential

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.confidential.PinHasher
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.security.KeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val PIN = "246810"
private const val WRONG = "000000"

/**
 * The PIN screens through the app on a device with no screen lock, over a database and a PIN store of the
 * test's own, both deleted afterwards.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PinFallbackUiTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val caller = MainScope()
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PinFallbackUiTests-${testName.methodName}")

    private val keyAlias: String
        get() = "PinFallbackUiTests-${testName.methodName}"

    @Before
    fun showTheAppOnHome() {
        directory.deleteRecursively()
        directory.mkdirs()
        services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = AppPreferences(MemoryStore()),
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
            pinStore = SystemSecItemStore(
                folder = lazy { directory.resolve("pin").apply { mkdirs() } },
                oldRecord = { null },
                keyAlias = keyAlias,
            ),
            authenticator = StubDeviceOwnerAuthenticator(DeviceOwnerAuthOutcome.PasscodeNotSet),
        )
        services.notificationAuthorization = FakeNotificationAuthorization()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
        compose.onNode(destination(R.string.home)).assertIsSelected()
    }

    @After
    fun deleteTheDatabaseAndThePin() {
        compose.runOnUiThread { services.pinFlow.cancel() }
        caller.cancel()
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(keyAlias)
    }

    // One value for every setContent, because saved state is restored by where the content is set from.
    private val app: @Composable () -> Unit = { Shell() }

    // With no on-screen keyboard, which the screen's own tests cover.
    @Composable
    private fun Shell() = WithoutKeyboard {
        PracticingPrayerTheme { AppShell(services) }
    }

    private fun string(id: Int, vararg values: Any) = compose.activity.getString(id, *values)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun entry() = compose.onNode(hasContentDescription(string(R.string.pin)))

    private fun textField(label: Int) = compose.onNode(hasText(string(label)) and hasSetTextAction())

    private fun awaitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    /** Asks the session to unlock, as the lock button does. */
    private fun ask(title: Int): Deferred<Boolean> {
        val answer = caller.async { services.confidential.authenticate(R.string.show_confidential_cards) }
        awaitText(string(title))
        return answer
    }

    private fun answered(answer: Deferred<Boolean>): Boolean {
        compose.waitUntil(TIMEOUT_MILLIS) { answer.isCompleted }
        return runBlocking { answer.await() }
    }

    // Close of the PIN screen, because an editor under it has one too.
    private fun close() = compose.onNode(
        hasContentDescription(string(R.string.close)) and
            hasAnyAncestor(isDialog() and hasAnyDescendant(hasContentDescription(string(R.string.pin)))),
    ).performClick()

    private fun relock() = compose.runOnUiThread { services.confidential.relock() }

    private fun storePin() = services.pinRecord.write(PinHasher.hash(PIN))

    @Test
    fun aPinThatIsSetUnlocksTheCardsAfterwards() {
        val set = ask(R.string.set_pin)
        textField(R.string.pin).performTextInput(PIN)
        textField(R.string.confirm_pin).performTextInput(PIN)
        compose.onNode(hasText(string(R.string.save)) and hasClickAction()).performClick()

        assertTrue(answered(set))
        assertTrue(services.confidential.isUnlocked.value)
        relock()

        val entered = ask(R.string.enter_pin)
        entry().performTextInput(PIN)

        assertTrue(answered(entered))
        assertTrue(services.confidential.isUnlocked.value)
    }

    @Test
    fun theFifthWrongPinLocksTheField() {
        storePin()
        val answer = ask(R.string.enter_pin)

        for (left in 4 downTo 1) {
            entry().performTextInput(WRONG)
            awaitText(string(R.string.incorrect_pin, left))
        }
        entry().performTextInput(WRONG)

        val locked = hasText(
            string(R.string.too_many_attempts_wait, "").removeSuffix(".").trim(),
            substring = true,
        )
        compose.waitUntilAtLeastOneExists(locked, TIMEOUT_MILLIS)
        entry().assertIsNotEnabled()
        close()
        assertFalse(answered(answer))
        assertFalse(services.confidential.isUnlocked.value)
    }

    @Test
    fun theScreenStaysOverAnEditorWithItsTypedTextThroughARebuild() {
        storePin()
        val name = "Tag ${testName.methodName}"
        compose.onNode(destination(R.string.tags)).performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.new_tag)), TIMEOUT_MILLIS)
        compose.onNodeWithContentDescription(string(R.string.new_tag)).performClick()
        compose.waitUntilAtLeastOneExists(isDialog(), TIMEOUT_MILLIS)
        textField(R.string.name).performTextInput(name)

        val answer = ask(R.string.enter_pin)
        entry().performTextInput("12")
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }

        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.pin)), TIMEOUT_MILLIS)
        entry().assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                string(R.string.pin_digits_entered, 2),
            ),
        )
        val view = (entry().fetchSemanticsNode().root as ViewRootForTest).view
        compose.waitUntil(TIMEOUT_MILLIS) { view.hasWindowFocus() }
        close()

        assertFalse(answered(answer))
        textField(R.string.name).assert(hasText(name))
    }
}
