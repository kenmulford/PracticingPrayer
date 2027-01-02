package com.multithreadedllc.prayercards.reminders

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** Longer than the wait for the next whole minute and the rebuild held over it. */
private const val HOLD_MILLIS = 120_000L

/** A center that can keep one rebuild, and with it the lock, from ending. */
private class HeldCenter : ReminderCenter {
    val added = CopyOnWriteArrayList<ReminderRequest>()

    /** One permit for each rebuild that reached the removal. */
    val removals = Semaphore(0)

    @Volatile
    var hold: CountDownLatch? = null

    override fun shownReminders(): List<ShownReminder> = emptyList()

    override fun removeShown(prayerId: Long) = Unit

    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() {
        removals.release()
        hold?.await(HOLD_MILLIS, TimeUnit.MILLISECONDS)
    }

    override fun add(request: ReminderRequest) {
        added += request
    }

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

/** The time a rebuild plans from, when a screen asks for it while another rebuild runs. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ReminderRebuildTimeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val center = HeldCenter()
    private val directory = instrumentation.targetContext.cacheDir.resolve("ReminderRebuildTimeTest")

    private fun string(id: Int) = instrumentation.targetContext.getString(id)

    @After
    fun tearDown() {
        center.hold?.countDown()
        scope.cancel()
        directory.deleteRecursively()
    }

    @Test
    fun aSaveThatWaitsForAnotherRebuildPlansFromTheTimeItsTurnComes() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(
                instrumentation.targetContext.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        val services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { center },
            isOnboardingSuppressed = true,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        val database = checkNotNull(services.database)
        val created = LocalDateTime.now().minusDays(2)
        val card = CardMutations(database, preferences).create(CardDraft("Card"), created).id
        // Far enough off to open the page and press its button before the reminder comes due.
        val due = LocalDateTime.now().plusSeconds(20).truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
        val dueAt = due.atZone(ZoneId.systemDefault()).toInstant()
        val reminder = PrayerReminder(
            canNotify = true,
            frequency = PrayerFrequency.Daily,
            hour = due.hour.toLong(),
            minute = due.minute.toLong(),
        )
        val prayers = PrayerStore(database)
        val reminded = prayers.create(PrayerDraft(card, "Reminded prayer", reminder = reminder), created)
        val answered = prayers.create(PrayerDraft(card, "Answered prayer"), created)

        compose.setContent {
            val snackbar = remember { AppSnackbar() }
            PracticingPrayerTheme {
                CompositionLocalProvider(LocalAppSnackbar provides snackbar) { AppShell(services) }
            }
        }
        compose.onNode(hasText(string(R.string.prayers)) and isSelectable()).performClick()
        val row = hasText("Answered prayer") and hasClickAction()
        compose.waitUntilAtLeastOneExists(row, TIMEOUT_MILLIS)
        compose.onNode(row).performClick()
        val markAnswered = hasText(string(R.string.mark_answered)) and hasClickAction()
        compose.waitUntilAtLeastOneExists(markAnswered, TIMEOUT_MILLIS)

        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.reconcileReminders().join() } }
        center.removals.drainPermits()
        center.added.clear()
        val release = CountDownLatch(1)
        center.hold = release
        services.reconcileReminders()
        assertTrue(center.removals.tryAcquire(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))

        compose.onNode(markAnswered).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) {
            prayers.prayers(PrayerSegment.Answered, isSessionUnlocked = false, includesArchived = false)
                .any { it.record.id == answered }
        }
        compose.waitForIdle()
        SystemClock.sleep(500)
        assertTrue("the page was slower than the reminder", Instant.now() < dueAt)

        SystemClock.sleep(dueAt.toEpochMilli() - System.currentTimeMillis() + 1_000)
        val releasedAt = Instant.now()
        release.countDown()

        // One from the rebuild that was held, then one from the page's own.
        compose.waitUntil(TIMEOUT_MILLIS) { center.added.count { it.prayerId == reminded } >= 2 }
        val fireAt = center.added.last { it.prayerId == reminded }.fireAt
        assertTrue("an alarm at $fireAt, which had passed at $releasedAt", fireAt > releasedAt)
    }
}
