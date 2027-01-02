package com.multithreadedllc.prayercards.reminders

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.sqlite.execSQL
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.PracticingPrayerApplication
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.notifications.dropReminderTap
import com.multithreadedllc.prayercards.notifications.isReminderTap
import com.multithreadedllc.prayercards.notifications.postReminderNotification
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import java.time.Instant
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

// Android holds a new alarm for a few seconds before it fires one that is due so soon.
private const val DELIVERY_MILLIS = 60_000L

/** A reminder from its alarm to its notification, through the app's own receiver, database and record. */
@RunWith(AndroidJUnit4::class)
class ReminderDeliveryTests {
    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val application = context.applicationContext as PracticingPrayerApplication
    private val services = application.services
    private val notifications = context.getSystemService(NotificationManager::class.java)

    // Under the app's own record name, which the receiver's rebuild reads.
    private val center = SystemReminderCenter(context, prayerIds = { emptyList() })

    private val prayers = mutableListOf<Long>()
    private val cards = mutableListOf<Long>()
    private val authorization = services.notificationAuthorization

    private fun Job.await() = runBlocking { withTimeout(10_000) { join() } }

    /** A prayer of the test's own on a card of its own, with a daily reminder. */
    private fun seed(protection: CardProtectionMode = CardProtectionMode.Unprotected): Long {
        val database = checkNotNull(services.database)
        val now = LocalDateTime.now()
        val card = CardMutations(database, services.preferences)
            .create(CardDraft("Card ${testName.methodName}", protectionMode = protection), now)
            .id
        cards += card
        val draft = PrayerDraft(
            prayerCardId = card,
            title = "Heal ${testName.methodName}",
            details = "Details ${testName.methodName}",
            reminder = PrayerReminder(canNotify = true, frequency = PrayerFrequency.Daily, hour = 9, minute = 0),
        )
        return PrayerStore(database).create(draft, now).also { prayers += it }
    }

    private fun dueInSeconds(prayerId: Long): Instant {
        val fireAt = Instant.now().plusSeconds(2).truncatedTo(ChronoUnit.MILLIS)
        center.add(ReminderRequest(prayerId, fireAt))
        return fireAt
    }

    private fun <T : Any> awaitDelivery(what: String, read: () -> T?): T {
        val deadline = SystemClock.elapsedRealtime() + DELIVERY_MILLIS
        while (SystemClock.elapsedRealtime() < deadline) {
            read()?.let { return it }
            Thread.sleep(500)
        }
        throw AssertionError("$what did not come")
    }

    private fun awaitPosted(prayerId: Long): StatusBarNotification = awaitDelivery("the notification") {
        notifications.activeNotifications.firstOrNull { it.id == prayerId.toInt() }
    }

    private fun Notification.text(key: String) = extras.getCharSequence(key)?.toString()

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

    @Before
    fun allowRemindersAndLetTheLaunchRebuildFinish() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        allowExactAlarms()
        // Before any alarm of a test is set, because a rebuild removes every alarm.
        services.openIfNeeded().await()
        services.notificationAuthorization = FakeNotificationAuthorization()
    }

    @After
    fun removeWhatTheTestMade() {
        // A tap that a test sent would otherwise be asked about on a later test's screen.
        dropReminderTap(services)
        val database = checkNotNull(services.database)
        // Every one, because a reminder that the app cancels leaves its group's summary.
        notifications.cancelAll()
        for (prayerId in prayers) PrayerStore(database).delete(prayerId)
        database.write { connection -> cards.forEach { connection.execSQL("DELETE FROM PrayerCard WHERE Id = $it") } }
        // Removes the alarms that were set for the prayers.
        services.reconcileReminders().await()
        services.notificationAuthorization = authorization
    }

    @Test
    fun aFiredAlarmPostsTheReminderUnderThePrayersIdAndSetsTheNextOne() {
        val prayerId = seed()

        val due = dueInSeconds(prayerId)

        val posted = awaitPosted(prayerId)
        assertNull(posted.tag)
        val notification = posted.notification
        assertEquals("Practicing Prayer", notification.text(Notification.EXTRA_TITLE))
        assertEquals("Heal ${testName.methodName}", notification.text(Notification.EXTRA_TEXT))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertEquals("prayer_reminders", notification.channelId)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            assertEquals(R.drawable.ic_notification, notification.smallIcon.resId)
        }
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        val next = awaitDelivery("the next alarm") {
            center.recordedRequests().firstOrNull { it.prayerId == prayerId && it.fireAt != due }
        }
        assertTrue("$next", next.fireAt > Instant.now())
    }

    @Test
    fun aDueTimeDeliveredTwicePostsNothingTheSecondTime() {
        val prayerId = seed()
        dueInSeconds(prayerId)
        awaitPosted(prayerId)
        fun shown() = notifications.activeNotifications.any { it.id == prayerId.toInt() }
        notifications.cancel(prayerId.toInt())
        awaitDelivery("the notification's removal") { Unit.takeUnless { shown() } }

        // As the backup alarm delivers a time that the exact alarm already did.
        val finished = CountDownLatch(1)
        ReminderAlarmReceiver().handle(services, prayerId, finished::countDown)

        assertTrue("the delivery did not finish", finished.await(DELIVERY_MILLIS, TimeUnit.MILLISECONDS))
        // Android lists a notification a moment after it is posted.
        Thread.sleep(2_000)
        assertFalse(shown())
    }

    @Test
    fun aProtectedCardsReminderSaysTimeToPrayAndNamesNothing() {
        val prayerId = seed(CardProtectionMode.LockedVisible)

        dueInSeconds(prayerId)

        val notification = awaitPosted(prayerId).notification
        assertEquals("Practicing Prayer", notification.text(Notification.EXTRA_TITLE))
        assertEquals("Time to pray", notification.text(Notification.EXTRA_TEXT))
        // The title, the details and the card's name each hold the test's name.
        @Suppress("DEPRECATION")
        val shown = notification.extras.keySet().joinToString { "${notification.extras.get(it)}" }
        assertFalse(shown, testName.methodName in shown)
    }

    @Test
    fun twoRemindersShareTheAppsGroupUnderOneSilentSummaryThatNamesNoPrayer() {
        val ids = listOf(900_001L, 900_002L)
        ids.forEach { postReminderNotification(context, it, "${testName.methodName} $it") }

        val reminders = ids.map { awaitPosted(it).notification }
        val summary = awaitDelivery("the summary") {
            notifications.activeNotifications.singleOrNull {
                it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
            }
        }.notification

        assertNotNull(summary.group)
        reminders.forEach { assertEquals(summary.group, it.group) }
        assertEquals("Practicing Prayer", summary.text(Notification.EXTRA_TITLE))
        assertNull(summary.text(Notification.EXTRA_TEXT))
        @Suppress("DEPRECATION")
        val shown = summary.extras.keySet().joinToString { "${summary.extras.get(it)}" }
        assertFalse(shown, testName.methodName in shown)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertEquals("prayer_reminders", summary.channelId)
            assertEquals(Notification.GROUP_ALERT_CHILDREN, summary.groupAlertBehavior)
        }
        @Suppress("DEPRECATION")
        assertNull(summary.sound)
        @Suppress("DEPRECATION")
        assertNull(summary.vibrate)
    }

    @Test
    fun theTapIntentOpensTheAppAndThenGoesToTheRunningActivity() {
        val prayerId = seed()
        dueInSeconds(prayerId)
        val tap = checkNotNull(awaitPosted(prayerId).notification.contentIntent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            assertTrue(tap.isActivity)
            assertTrue(tap.isImmutable)
        }
        val created = LinkedBlockingQueue<Activity>()
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                created.add(activity)
            }

            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        application.registerActivityLifecycleCallbacks(callbacks)
        var opened: MainActivity? = null
        try {
            send(tap)

            val activity = created.poll(10, TimeUnit.SECONDS) as? MainActivity
            assertNotNull("the tap opened nothing", activity)
            opened = activity
            assertTrue(activity!!.intent.isReminderTap)
            val delivered = LinkedBlockingQueue<Intent>()
            instrumentation.runOnMainSync { activity.addOnNewIntentListener(Consumer { delivered.add(it) }) }
            instrumentation.waitForIdleSync()

            send(tap)

            assertEquals(true, delivered.poll(10, TimeUnit.SECONDS)?.isReminderTap)
            assertNull("the tap opened a second activity", created.poll())
        } finally {
            application.unregisterActivityLifecycleCallbacks(callbacks)
            opened?.let { instrumentation.runOnMainSync { it.finish() } }
        }
    }

    @Test
    fun aReminderInTheOpenAppShowsABannerIsListedAndPlaysItsSound() {
        val prayerId = seed()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            dueInSeconds(prayerId)

            val notification = awaitPosted(prayerId).notification

            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = notifications.getNotificationChannel(notification.channelId)
                // High importance is what shows the banner.
                assertTrue(channel.importance >= NotificationManager.IMPORTANCE_HIGH)
                assertNotNull(channel.sound)
            }
            assertEquals(0, notification.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        }
    }
}
