package com.multithreadedllc.prayercards

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

private const val TIMEOUT_MILLIS = 10_000L

/** The narrowest window, in dp, that shows two panes. */
internal const val TWO_PANE_DP = 840

/**
 * The app's own activity over a database of one test's own, which holds one card and one prayer named for
 * that test. Onboarding is suppressed, so a new device does not show Welcome.
 */
@OptIn(ExperimentalTestApi::class)
class SeededAppRule : TestRule {
    val compose = createAndroidComposeRule<MainActivity>()

    lateinit var prayer: String
        private set

    /** The running test's own services, which the activity reads. */
    lateinit var services: AppServices
        private set

    val database: PrayerDatabase get() = checkNotNull(services.database)

    /** The open Prayer Time session. */
    internal val session get() = checkNotNull(services.prayerSession.value).state.value

    override fun apply(base: Statement, description: Description): Statement {
        val launched = compose.apply(base, description)
        return object : Statement() {
            override fun evaluate() {
                val context = instrumentation.targetContext
                val application = context.applicationContext as TestPracticingPrayerApplication
                val directory = context.cacheDir
                    .resolve("${description.testClass.simpleName}-${description.methodName}")
                directory.deleteRecursively()
                check(directory.mkdirs())
                val scope = CoroutineScope(SupervisorJob())
                val preferences = AppPreferences(MemoryStore())
                services = AppServices(
                    databasePath = directory.resolve("prayer_app.db").path,
                    scope = scope,
                    preferences = preferences,
                    diagnosticLog = DiagnosticLog(directory),
                    reminderCenter = { NoReminders },
                    isOnboardingSuppressed = true,
                    // Never the system's prompt, which no test can answer.
                    authenticator = StubDeviceOwnerAuthenticator(DeviceOwnerAuthOutcome.Success),
                )
                services.notificationAuthorization = FakeNotificationAuthorization()
                try {
                    runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
                    val card = CardMutations(database, preferences)
                        .create(CardDraft("Card ${description.methodName}"), LocalDateTime.now())
                    prayer = "Prayer ${description.methodName}"
                    PrayerStore(database).create(PrayerDraft(card.id, prayer), LocalDateTime.now())
                    // Before the activity's launch, which reads the application's services.
                    application.replacement = services
                    launched.evaluate()
                } finally {
                    application.replacement = null
                    scope.cancel()
                    services.database?.close()
                    directory.deleteRecursively()
                }
            }
        }
    }

    fun string(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    fun destination(label: Int) = hasText(string(label)) and isSelectable()

    fun awaitHome(): SemanticsNodeInteraction {
        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        return compose.onNode(destination(R.string.home))
    }

    /** Home, in a window wide enough for two panes. */
    internal fun awaitTwoPaneHome(foldable: FoldHelper) {
        awaitHome()
        // A foldable's cover screen is opened. A phone has no fold states, so this skips the test there.
        if (compose.activity.resources.configuration.screenWidthDp < TWO_PANE_DP) foldable.hold(Posture.Flat)
    }

    fun awaitPrayerTime() {
        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.close_prayer_time)), TIMEOUT_MILLIS)
        compose.waitForIdle()
    }

    /** Starts Prayer Time from Home with All Prayers. */
    fun startPrayerTime() {
        awaitHome()
        compose.onNode(hasText(string(R.string.prayer_time)) and hasClickAction()).performClick()
        val allPrayers = hasText(string(R.string.all_prayers)) and hasClickAction()
        compose.waitUntilAtLeastOneExists(allPrayers, TIMEOUT_MILLIS)
        compose.onNode(allPrayers).performScrollTo().performClick()
        awaitPrayerTime()
    }

    /** A card of one test's own with [count] prayers, each with [details]. */
    fun addCard(title: String, count: Int = 1, details: String? = null) {
        val now = LocalDateTime.now()
        val card = CardMutations(database, AppPreferences(MemoryStore())).create(CardDraft(title), now).id
        val store = PrayerStore(database)
        repeat(count) { store.create(PrayerDraft(card, "Pray $it $title", details), now) }
    }
}

/** That the app starts, and shows what it holds, on a tablet and on an unfolded foldable. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LargeScreenSmokeTest {
    @get:Rule
    val app = SeededAppRule()

    @Test
    fun theAppStartsOnHomeAndShowsItsPrayerOnALargeScreen() {
        val compose = app.compose
        assumeTrue(compose.activity.resources.configuration.smallestScreenWidthDp >= 600)

        app.awaitHome().assertIsSelected()
        compose.onNodeWithText(app.string(R.string.welcome)).assertDoesNotExist()
        compose.onNode(app.destination(R.string.prayers)).performClick()

        compose.waitUntilAtLeastOneExists(hasText(app.prayer), TIMEOUT_MILLIS)
        compose.onNodeWithText(app.prayer).assertIsDisplayed()
    }
}
