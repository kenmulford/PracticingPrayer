package com.multithreadedllc.prayercards.prayers

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val HOME = "Prayers lock test home"
private const val SHOW = "Show confidential cards"
private const val HIDE = "Hide confidential cards"
private const val TIMEOUT = 10_000L

/** The lock of Prayers, reached from Home, with the stub in place of the system's prompt. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayersLockTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PrayersLockTests-${testName.methodName}")

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

    @Before
    fun openDatabase() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            authenticator = StubDeviceOwnerAuthenticator(DeviceOwnerAuthOutcome.Success),
        )
        runBlocking { withTimeout(TIMEOUT) { services.open().join() } }
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
    }

    @Test
    fun theLockShowsAProtectedPrayerAndHidesItAgain() {
        prayer(named("Open prayer"), card(named("Open card")))
        prayer(named("Locked prayer"), card(named("Locked card"), CardProtectionMode.LockedVisible))
        showPrayers()
        await(hasText(named("Open prayer")))
        compose.onNodeWithText(named("Locked prayer")).assertDoesNotExist()

        compose.onNodeWithContentDescription(SHOW).performClick()

        await(hasText(named("Locked prayer")))
        compose.onNodeWithContentDescription(HIDE).performClick()

        await(hasContentDescription(SHOW))
        compose.waitUntilDoesNotExist(hasText(named("Locked prayer")), TIMEOUT)
        await(hasText(named("Open prayer")))
    }

    private fun named(prefix: String) = "$prefix ${testName.methodName.take(12)}"

    private fun showPrayers() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                    PracticingPrayerTheme {
                        AppShell(
                            phase = AppServices.Phase.Open,
                            databaseGeneration = 0,
                            onTryAgain = {},
                            entries = { current ->
                                entry(AppTab.Home) {
                                    ListScaffold(state = ListContentState.Empty(title = HOME)) {}
                                }
                                prayersEntry(services, current)
                            },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasText("Prayers") and isSelectable()).performClick()
        await(hasContentDescription(SHOW))
    }

    private fun await(node: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(node, TIMEOUT)

    private fun card(title: String, mode: CardProtectionMode = CardProtectionMode.Unprotected): Long =
        CardMutations(database, preferences).create(CardDraft(title = title, protectionMode = mode), now).id

    private fun prayer(title: String, cardId: Long) {
        PrayerStore(database).create(PrayerDraft(cardId, title), now)
    }
}
