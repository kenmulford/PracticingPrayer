package com.multithreadedllc.prayercards.notifications

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.ActivityOptions
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.util.Consumer
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.PracticingPrayerApplication
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayertime.PrayerTimeLauncher
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import com.multithreadedllc.prayercards.shell
import java.time.LocalDateTime
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 15_000L
private const val HEADS_UP = "heads_up_notifications_enabled"

/** Leaves no tap and no question in the app's own services, which later tests share. */
internal fun dropReminderTap(services: AppServices) {
    runBlocking {
        withTimeout(TIMEOUT_MILLIS) {
            services.reminderTap.first {
                it != AppServices.ReminderTap.Reading && it != AppServices.ReminderTap.Starting
            }
        }
    }
    InstrumentationRegistry.getInstrumentation().runOnMainSync {
        services.tapHandler.takeTap(isImportOnScreen = true)
        // An offer that was never asked about becomes a question, which closes.
        services.advanceReminderTap(isScreenClear = true)
        services.closeReminderTap()
    }
}

/** A reminder's notification, tapped in the shade, against the app's own activity and database. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ReminderTapTests {
    @get:Rule
    val testName = TestName()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val services = (context.applicationContext as PracticingPrayerApplication).services
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val authorization = services.notificationAuthorization

    private var prayerId = 0L
    private var cardId = 0L
    private var otherPrayerId: Long? = null

    /** The device's heads-up setting, which a test that turns it off leaves here to be put back. */
    private var headsUpBefore: String? = null

    // The titles of the seeded prayers, because a rebuild removes a notification with any other text.
    private val body get() = "Heal ${testName.methodName}"
    private val otherBody get() = "Comfort ${testName.methodName}"

    private fun string(id: Int) = context.getString(id)

    private fun Job.await() = runBlocking { withTimeout(TIMEOUT_MILLIS) { join() } }

    private fun <T : Any> await(what: String, read: () -> T?): T {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MILLIS
        while (SystemClock.elapsedRealtime() < deadline) {
            read()?.let { return it }
            Thread.sleep(100)
        }
        throw AssertionError("$what did not come")
    }

    private fun activities(vararg stages: Stage): List<MainActivity> {
        var found = emptyList<Activity>()
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            found = stages.flatMap { monitor.getActivitiesInStage(it) }
        }
        return found.filterIsInstance<MainActivity>()
    }

    private fun alive() = activities(
        Stage.PRE_ON_CREATE,
        Stage.CREATED,
        Stage.STARTED,
        Stage.RESUMED,
        Stage.PAUSED,
        Stage.STOPPED,
        Stage.RESTARTED,
    )

    private fun resumed(): MainActivity = await("the app") { activities(Stage.RESUMED).singleOrNull() }

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private val question get() = hasText(string(R.string.pray_notified_prayers))

    private val closePrayerTime get() = hasContentDescription(string(R.string.close_prayer_time))

    private fun inDialog(label: Int) = hasText(string(label)) and hasAnyAncestor(isDialog())

    private fun awaitQuestion() = compose.waitUntilAtLeastOneExists(question, TIMEOUT_MILLIS)

    private fun choose(button: Int) {
        compose.onNode(inDialog(button) and hasClickAction()).performClick()
        compose.waitUntilDoesNotExist(question, TIMEOUT_MILLIS)
    }

    /** As the launcher starts it, so that the task is the one that a person's tap finds. */
    private fun launch(): MainActivity {
        val start = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(start)
        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        return resumed()
    }

    private fun postAndTap() {
        postReminderNotification(context, prayerId, body)
        await("the notification") { notifications.activeNotifications.firstOrNull { it.id == prayerId.toInt() } }
        tapInShade()
    }

    /** Taps the nearest row that shows [body] and each of [others], which is the group's row when any are given. */
    private fun tapInShade(vararg others: String) {
        val automation = instrumentation.uiAutomation
        assertTrue(automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS))
        await("the notification in the shade") {
            // Walked, because findAccessibilityNodeInfosByText finds nothing in the shade of API 36.
            // Not the app's own window, which shows the body where a test typed it.
            val named = automation.rootInActiveWindow?.takeIf { it.packageName != context.packageName }?.withText(body)
            generateSequence(named) { it.parent }
                .firstOrNull { row -> row.isClickable && others.all { row.withText(it) != null } }
                ?.takeIf { it.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
        }
    }

    private fun AccessibilityNodeInfo.withText(wanted: String): AccessibilityNodeInfo? =
        if (text?.toString() == wanted) {
            this
        } else {
            (0 until childCount).firstNotNullOfOrNull { getChild(it)?.withText(wanted) }
        }

    /** The tap has reached the app, which has not taken it. */
    private fun awaitWaitingTap() {
        await("the tap") { services.tapHandler.state.value.hasPendingTap.takeIf { it } }
        compose.waitForIdle()
        compose.onNode(question).assertDoesNotExist()
    }

    @Before
    fun seedADuePrayer() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        services.openIfNeeded().await()
        services.notificationAuthorization = FakeNotificationAuthorization()
        notifications.cancelAll()
        dropReminderTap(services)
        cardId = CardMutations(checkNotNull(services.database), services.preferences)
            .create(CardDraft("Card ${testName.methodName}"), LocalDateTime.now())
            .id
        prayerId = seedPrayer(body)
    }

    private fun seedPrayer(title: String): Long {
        // Daily, and older than a day, so that it came due in the last 24 hours at any time of day.
        val reminder = PrayerReminder(canNotify = true, frequency = PrayerFrequency.Daily, hour = 9, minute = 0)
        return PrayerStore(checkNotNull(services.database)).create(
            PrayerDraft(prayerCardId = cardId, title = title, reminder = reminder),
            LocalDateTime.now().minusMonths(2),
        )
    }

    @After
    fun removeWhatTheTestMade() {
        // A test that failed leaves the shade down, over every window of the tests after it.
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        headsUpBefore?.let {
            shell(if (it == "null") "settings delete global $HEADS_UP" else "settings put global $HEADS_UP $it")
        }
        val open = alive()
        instrumentation.runOnMainSync { open.forEach { it.finishAndRemoveTask() } }
        await("the app's end") { alive().isEmpty().takeIf { it } }
        dropReminderTap(services)
        services.closePrayerTime()
        val database = checkNotNull(services.database)
        // Every one, because a reminder that the app cancels leaves its group's summary.
        notifications.cancelAll()
        PrayerStore(database).delete(prayerId)
        otherPrayerId?.let { PrayerStore(database).delete(it) }
        database.write { it.execSQL("DELETE FROM PrayerCard WHERE Id = $cardId") }
        services.reconcileReminders().await()
        services.notificationAuthorization = authorization
    }

    /** With the start mode that API 34 asks of whoever sends another's intent. */
    private fun send(intent: PendingIntent) {
        val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else {
            null
        }
        intent.send(context, 0, null, null, null, null, options)
    }

    @Test
    fun twoRemindersShownAtOnceEachSendTheirOwnPrayersId() {
        val app = launch()
        val delivered = LinkedBlockingQueue<Intent>()
        instrumentation.runOnMainSync { app.addOnNewIntentListener(Consumer { delivered.add(it) }) }
        val other = seedPrayer(otherBody).also { otherPrayerId = it }
        assertNotEquals(reminderTapIntent(context, prayerId), reminderTapIntent(context, other))
        postReminderNotification(context, prayerId, body)
        postReminderNotification(context, other, otherBody)
        try {
            listOf(prayerId, other).forEach { id ->
                val shown = await("the notification of $id") {
                    notifications.activeNotifications.firstOrNull { it.id == id.toInt() }
                }

                send(checkNotNull(shown.notification.contentIntent))

                val intent = checkNotNull(delivered.poll(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
                assertTrue(intent.isReminderTap)
                assertEquals(id, intent.tappedPrayerId)
                // The mark and the ID, and no word of the prayer.
                assertEquals(2, intent.extras?.size())
            }
        } finally {
            notifications.cancel(other.toInt())
        }
    }

    @Test
    fun aNotificationPostedWithNoPrayersIdStillAsksTheUsualQuestion() {
        // By the stored name, which is what a notification of an earlier version holds.
        val earlier = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("com.multithreadedllc.prayercards.extra.REMINDER_TAP", true)
        assertNull(earlier.tappedPrayerId)

        context.startActivity(earlier)

        awaitQuestion()
    }

    @Test
    fun aTapWithTheAppClosedAsksAndPrayNowStartsPrayerTime() {
        assertEquals(emptyList<MainActivity>(), alive())

        postAndTap()

        awaitQuestion()
        compose.onNode(inDialog(R.string.prayer_time)).assertIsDisplayed()
        compose.onNode(inDialog(R.string.cancel) and hasClickAction()).assertIsDisplayed()
        // No summary stays behind the last reminder either.
        await("the notification's removal") { notifications.activeNotifications.isEmpty().takeIf { it } }
        choose(R.string.pray_now)
        compose.waitUntilAtLeastOneExists(closePrayerTime, TIMEOUT_MILLIS)
        val session = checkNotNull(services.prayerSession.value)
        assertTrue(session.items.any { it.record.id == prayerId })
    }

    @Test
    fun aTapOnTheGroupOfTwoRemindersAsksAndPrayNowPraysForBoth() {
        val other = seedPrayer(otherBody).also { otherPrayerId = it }
        // A reminder shown as a heads-up stands outside its group, and an open shade that shows it expanded
        // keeps it there, so this test's two go straight to the shade.
        headsUpBefore = shell("settings get global $HEADS_UP").trim()
        shell("settings put global $HEADS_UP 0")
        postReminderNotification(context, prayerId, body)
        postReminderNotification(context, other, otherBody)
        await("both notifications") {
            val shown = notifications.activeNotifications.map { it.id }
            shown.containsAll(listOf(prayerId.toInt(), other.toInt())).takeIf { it }
        }

        tapInShade(otherBody)

        awaitQuestion()
        compose.onNode(inDialog(R.string.cancel) and hasClickAction()).assertIsDisplayed()
        await("the group's removal") { notifications.activeNotifications.isEmpty().takeIf { it } }
        choose(R.string.pray_now)
        compose.waitUntilAtLeastOneExists(closePrayerTime, TIMEOUT_MILLIS)
        val session = checkNotNull(services.prayerSession.value)
        assertTrue(session.items.map { it.record.id }.containsAll(listOf(prayerId, other)))
    }

    @Test
    fun aTapWithTheAppInTheBackgroundAsksAndCancelStartsNothing() {
        val app = launch()
        compose.onNode(question).assertDoesNotExist()
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        await("the background") { activities(Stage.STOPPED).firstOrNull { it === app } }

        postAndTap()

        awaitQuestion()
        assertSame(app, resumed())
        assertEquals(listOf(app), alive())
        choose(R.string.cancel)
        assertNull(services.prayerSession.value)
        compose.onNode(destination(R.string.home)).assertIsSelected()
    }

    @Test
    fun aTapWithTheAppOpenAsksOnceAndTheQuestionSurvivesRecreation() {
        val app = launch()

        postAndTap()

        awaitQuestion()
        assertEquals(listOf(app), alive())
        instrumentation.runOnMainSync { app.recreate() }
        await("the second activity") { activities(Stage.RESUMED).singleOrNull()?.takeIf { it !== app } }
        awaitQuestion()
        choose(R.string.cancel)

        val second = resumed()
        instrumentation.runOnMainSync { second.recreate() }
        await("the third activity") { activities(Stage.RESUMED).singleOrNull()?.takeIf { it !== second } }
        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        compose.onNode(question).assertDoesNotExist()
    }

    @Test
    fun aTapClosesASystemPageOpenedOverTheApp() {
        val app = launch()
        instrumentation.runOnMainSync { openNotificationSettings(app) }
        await("Settings over the app") { activities(Stage.STOPPED).firstOrNull { it === app } }

        postAndTap()

        awaitQuestion()
        assertSame(app, resumed())
        assertEquals(listOf(app), alive())
    }

    @Test
    fun aTapDuringPrayerTimeAsksAfterItCloses() {
        launch()
        services.showPrayerTime(
            PrayerTimeLauncher(checkNotNull(services.database)).items(PrayerTimeScope.Cards(setOf(cardId))),
        )
        compose.waitUntilAtLeastOneExists(closePrayerTime, TIMEOUT_MILLIS)
        val session = services.prayerSession.value

        postAndTap()

        awaitWaitingTap()
        assertSame(session, services.prayerSession.value)
        compose.onNode(closePrayerTime).performClick()
        awaitQuestion()
    }

    @Test
    fun aTapOverAnEditorKeepsTheTypedTextAndAsksAfterItCloses() {
        launch()
        compose.onNode(destination(R.string.tags)).performClick()
        val newTag = hasContentDescription(string(R.string.new_tag))
        compose.waitUntilAtLeastOneExists(newTag, TIMEOUT_MILLIS)
        compose.onNode(newTag).performClick()
        val field = hasSetTextAction() and hasAnyAncestor(isDialog())
        compose.waitUntilAtLeastOneExists(field, TIMEOUT_MILLIS)
        compose.onNode(field).performTextInput(body)

        postAndTap()

        awaitWaitingTap()
        compose.onNode(field).assert(hasText(body))
        compose.onNode(hasContentDescription(string(R.string.close)) and hasAnyAncestor(isDialog())).performClick()
        compose.onNode(hasText(string(R.string.discard_changes))).performClick()
        awaitQuestion()
    }
}
