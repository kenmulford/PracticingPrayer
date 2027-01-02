package com.multithreadedllc.prayercards.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 30_000L

// Far above the app's own prayers, because Android keys an alarm and a notification to the prayer's ID.
private const val PRAYER_ID = 920_001L
private const val OTHER_PRAYER_ID = 920_002L

/** What the alarm receiver posts, over each test's own database file and alarm record. */
@RunWith(AndroidJUnit4::class)
class ProtectedReminderTests {
    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(SupervisorJob())

    // Already migrated, so that no rebuild clears what 1.7.2 left for the app's own database.
    private val preferences = AppPreferences(MemoryStore("NativeRemindersMigrated" to true))

    private val directory: File
        get() = context.cacheDir.resolve("ProtectedReminderTests-${testName.methodName}")

    private val file: File
        get() = directory.resolve("prayer_app.db")

    private val recordName: String
        get() = "ProtectedReminderTests.${testName.methodName}"

    private val record
        get() = context.getSharedPreferences(recordName, Context.MODE_PRIVATE)

    private val title get() = "Heal ${testName.methodName}"

    private fun services() = AppServices(
        databasePath = file.path,
        scope = scope,
        preferences = preferences,
        diagnosticLog = DiagnosticLog(directory),
        reminderCenter = { prayerIds -> SystemReminderCenter(context, prayerIds, recordName) },
    )

    private fun Job.await() = runBlocking { withTimeout(TIMEOUT_MILLIS) { join() } }

    private fun <T> withDatabase(block: PrayerDatabase.() -> T): T =
        PrayerDatabase.openOrCreate(file.path).use {
            SchemaUpkeep.runAtLaunch(it)
            it.block()
        }

    /** A prayer with a daily reminder, under [PRAYER_ID], on a card of its own, whose ID is returned. */
    private fun PrayerDatabase.seed(
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
        boxId: Long = 0,
    ): Long {
        val now = LocalDateTime.now()
        val card = CardMutations(this, preferences)
            .create(CardDraft("Card ${testName.methodName}", boxId = boxId, protectionMode = protection), now)
            .id
        val draft = PrayerDraft(
            prayerCardId = card,
            title = title,
            details = "Details ${testName.methodName}",
            reminder = PrayerReminder(canNotify = true, frequency = PrayerFrequency.Daily, hour = 9, minute = 0),
        )
        val id = PrayerStore(this).create(draft, now)
        write { it.execSQL("UPDATE PrayerRequest SET Id = $PRAYER_ID WHERE Id = $id") }
        return card
    }

    private fun PrayerDatabase.protectedCollection(mode: CardProtectionMode): Long {
        val store = CollectionStore(this)
        val now = LocalDateTime.now()
        val id = store.create("Box ${testName.methodName}", now).id
        store.setProtection(id, protectAllCards = true, mode = mode, now = now, ownerVerified = true)
        return id
    }

    private fun aMinuteAgo(): Instant = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MILLIS)

    /**
     * Writes the record as an alarm set for [fireAt] leaves it. No alarm is set, because a due one
     * would fire at the app's own receiver.
     */
    private fun recordAlarm(prayerId: Long = PRAYER_ID, fireAt: Instant = aMinuteAgo()) {
        assertTrue(record.edit().putLong(prayerId.toString(), fireAt.toEpochMilli()).commit())
    }

    /** The recorded fire time, which leads the text of a repeating alarm's entry. */
    private fun recorded(prayerId: Long): Long? = when (val stored = record.all[prayerId.toString()]) {
        is String -> stored.substringBefore(',').toLong()
        else -> stored as Long?
    }

    private fun fire(services: AppServices = services()) {
        val finished = CountDownLatch(1)
        ReminderAlarmReceiver().handle(services, PRAYER_ID, finished::countDown)
        assertTrue("the alarm did not finish", finished.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
    }

    private fun posted(prayerId: Long): Notification? =
        notifications.activeNotifications.firstOrNull { it.id == prayerId.toInt() }?.notification

    private fun awaitPosted(text: String): Notification {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MILLIS
        var shown: String? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            val notification = posted(PRAYER_ID)
            shown = notification?.text(Notification.EXTRA_TEXT)
            if (notification != null && shown == text) {
                assertEquals("Practicing Prayer", notification.text(Notification.EXTRA_TITLE))
                return notification
            }
            Thread.sleep(100)
        }
        throw AssertionError("no notification with the text $text, and the one shown has $shown")
    }

    private fun Notification.text(key: String) = extras.getCharSequence(key)?.toString()

    // The title, the details, the card's name and the collection's each hold the test's name.
    private fun assertNamesNothing(notification: Notification) {
        @Suppress("DEPRECATION")
        val shown = notification.extras.keySet().joinToString { "${notification.extras.get(it)}" }
        assertFalse(shown, testName.methodName in shown)
    }

    private fun assertTimeToPray() = assertNamesNothing(awaitPosted("Time to pray"))

    @Before
    fun allowNotificationsAndEmptyTheDirectory() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        notifications.cancel(PRAYER_ID.toInt())
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        context.deleteSharedPreferences(recordName)
    }

    @After
    fun removeWhatTheTestMade() {
        scope.cancel()
        // Removes the alarms that a rebuild set for the test's prayer.
        SystemReminderCenter(context, { emptyList() }, recordName).removeAllPendingRequests()
        notifications.cancel(PRAYER_ID.toInt())
        notifications.cancel(OTHER_PRAYER_ID.toInt())
        context.deleteSharedPreferences(recordName)
        directory.deleteRecursively()
    }

    @Test
    fun anUnprotectedCardsReminderPostsThePrayersTitle() {
        withDatabase {
            seed()
            CardMutations(this, preferences).create(
                CardDraft("Locked ${testName.methodName}", protectionMode = CardProtectionMode.LockedVisible),
                LocalDateTime.now(),
            )
        }
        recordAlarm()

        fire()

        awaitPosted(title)
    }

    @Test
    fun aLockedCardsReminderSaysTimeToPray() {
        withDatabase { seed(CardProtectionMode.LockedVisible) }
        recordAlarm()

        fire()

        assertTimeToPray()
    }

    @Test
    fun aHiddenCardsReminderSaysTimeToPray() {
        withDatabase { seed(CardProtectionMode.Hidden) }
        recordAlarm()

        fire()

        assertTimeToPray()
    }

    @Test
    fun aLockedCollectionsReminderSaysTimeToPray() {
        withDatabase { seed(boxId = protectedCollection(CardProtectionMode.LockedVisible)) }
        recordAlarm()

        fire()

        assertTimeToPray()
    }

    @Test
    fun aHiddenCollectionsReminderSaysTimeToPray() {
        withDatabase { seed(boxId = protectedCollection(CardProtectionMode.Hidden)) }
        recordAlarm()

        fire()

        assertTimeToPray()
    }

    @Test
    fun aCardProtectedAfterItsAlarmWasSetSaysTimeToPray() {
        val card = withDatabase { seed() }
        val services = services()
        services.open().await()
        assertTrue("no alarm was set", checkNotNull(recorded(PRAYER_ID)) > System.currentTimeMillis())
        CardMutations(checkNotNull(services.database), preferences).update(
            card,
            CardDraft("Card ${testName.methodName}", protectionMode = CardProtectionMode.LockedVisible),
            LocalDateTime.now(),
            ownerVerified = true,
        )
        // As once the alarm's time has come.
        recordAlarm()

        fire(services)

        assertTimeToPray()
    }

    @Test
    fun anUnreadableDatabaseSaysTimeToPrayForTheAlarmsPrayerAlone() {
        file.writeBytes(ByteArray(4096) { 0x41 })
        val bytes = file.readBytes()
        val due = aMinuteAgo()
        recordAlarm(fireAt = due)
        recordAlarm(OTHER_PRAYER_ID, due)

        fire()

        assertTimeToPray()
        assertNull(recorded(PRAYER_ID))
        assertEquals(due.toEpochMilli(), recorded(OTHER_PRAYER_ID))
        assertNull(posted(OTHER_PRAYER_ID))
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test
    fun anUnreadableDatabaseStillSetsARepeatingRemindersNextAlarm() {
        file.writeBytes(ByteArray(4096) { 0x41 })
        val due = aMinuteAgo()
        // A daily reminder at 09:00, as a rebuild records it.
        assertTrue(record.edit().putString(PRAYER_ID.toString(), "${due.toEpochMilli()},1,9,0").commit())

        fire()

        assertTimeToPray()
        assertTrue("no next alarm was set", checkNotNull(recorded(PRAYER_ID)) > System.currentTimeMillis())
    }

    @Test
    fun aRebuildThatCannotReadTheDatabaseSaysTimeToPray() {
        withDatabase { seed() }
        val services = services()
        services.open().await()
        checkNotNull(services.database).write { it.execSQL("ALTER TABLE PrayerRequest RENAME TO Renamed") }
        recordAlarm()

        fire(services)

        assertTimeToPray()
        assertNull(recorded(PRAYER_ID))
    }
}
