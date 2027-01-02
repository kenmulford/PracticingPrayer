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
import com.multithreadedllc.prayercards.notifications.postReminderNotification
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderScheduler
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 30_000L

// Far above the app's own prayers, because Android keys a notification to the prayer's ID.
private const val FIRST_ID = 930_001L
private const val SECOND_ID = 930_002L

/** The shown reminders that a rebuild or a save removes, over each test's own database file. */
@RunWith(AndroidJUnit4::class)
class ShownReminderTests {
    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(SupervisorJob())

    // Already migrated, so that no rebuild clears what 1.7.2 left for the app's own database.
    private val preferences = AppPreferences(MemoryStore("NativeRemindersMigrated" to true))

    private val directory: File
        get() = context.cacheDir.resolve("ShownReminderTests-${testName.methodName}")

    private val file: File
        get() = directory.resolve("prayer_app.db")

    private val recordName: String
        get() = "ShownReminderTests.${testName.methodName}"

    private val firstTitle get() = "Heal ${testName.methodName}"
    private val secondTitle get() = "Comfort ${testName.methodName}"

    private fun center(prayerIds: () -> List<Long> = { emptyList() }) =
        SystemReminderCenter(context, prayerIds, recordName)

    private fun services(reminderCenter: (() -> List<Long>) -> ReminderCenter = { center(it) }) = AppServices(
        databasePath = file.path,
        scope = scope,
        preferences = preferences,
        diagnosticLog = DiagnosticLog(directory),
        reminderCenter = reminderCenter,
    )

    private fun Job.await() = runBlocking { withTimeout(TIMEOUT_MILLIS) { join() } }

    private fun AppServices.rebuild() = runBlocking { withTimeout(TIMEOUT_MILLIS) { reminders.reconcile() } }

    private fun AppServices.removeShown(prayerId: Long) =
        runBlocking { withTimeout(TIMEOUT_MILLIS) { removeShownReminder(prayerId) } }

    private fun reminder(isOn: Boolean) =
        PrayerReminder(canNotify = isOn, frequency = PrayerFrequency.Daily, hour = 9, minute = 0)

    /** A prayer with a daily reminder, under [prayerId], on an unprotected card of its own, whose ID is returned. */
    private fun PrayerDatabase.seed(prayerId: Long, title: String): Long {
        val now = LocalDateTime.now()
        val card = CardMutations(this, preferences).create(CardDraft("Card $title"), now).id
        val id = PrayerStore(this).create(PrayerDraft(prayerCardId = card, title = title, reminder = reminder(true)), now)
        write { it.execSQL("UPDATE PrayerRequest SET Id = $prayerId WHERE Id = $id") }
        return card
    }

    /** The two seeded prayers, and the card of the first. */
    private fun seedBoth(): Long = PrayerDatabase.openOrCreate(file.path).use {
        SchemaUpkeep.runAtLaunch(it)
        val card = it.seed(FIRST_ID, firstTitle)
        it.seed(SECOND_ID, secondTitle)
        card
    }

    private fun shown(prayerId: Long): Notification? = notifications.activeNotifications
        .firstOrNull { it.tag == null && it.id == prayerId.toInt() }
        ?.notification

    private fun text(prayerId: Long): String? =
        shown(prayerId)?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    // Android lists a notification, and drops one, a moment after it is asked.
    private fun await(what: String, isDone: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MILLIS
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isDone()) return
            Thread.sleep(100)
        }
        throw AssertionError("$what did not come")
    }

    private fun post(prayerId: Long, body: String) {
        postReminderNotification(context, prayerId, body)
        await("the notification of $prayerId") { text(prayerId) == body }
    }

    private fun postBoth() {
        post(FIRST_ID, firstTitle)
        post(SECOND_ID, secondTitle)
    }

    private fun awaitOnlyTheFirstGone() {
        await("the first notification's removal") { shown(FIRST_ID) == null }
        assertEquals(secondTitle, text(SECOND_ID))
    }

    /** Opens the app's services over both prayers, shows their reminders, makes [change] and rebuilds. */
    private fun assertOnlyTheFirstGoes(change: PrayerDatabase.(firstCard: Long) -> Unit): AppServices {
        val card = seedBoth()
        val services = services()
        services.open().await()
        postBoth()
        checkNotNull(services.database).change(card)

        services.rebuild()

        awaitOnlyTheFirstGone()
        return services
    }

    @Before
    fun allowNotificationsAndEmptyTheDirectory() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        notifications.cancelAll()
        await("an empty shade") { notifications.activeNotifications.isEmpty() }
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        context.deleteSharedPreferences(recordName)
    }

    @After
    fun removeWhatTheTestMade() {
        scope.cancel()
        // Removes the alarms that a rebuild set for the test's prayers.
        center().removeAllPendingRequests()
        notifications.cancelAll()
        context.deleteSharedPreferences(recordName)
        directory.deleteRecursively()
    }

    @Test
    fun aLockedCardsTitleGoesAndItsTimeToPrayStays() {
        val services = assertOnlyTheFirstGoes { card ->
            CardMutations(this, preferences).update(
                card,
                CardDraft("Card $firstTitle", protectionMode = CardProtectionMode.LockedVisible),
                LocalDateTime.now(),
                ownerVerified = true,
            )
        }
        post(FIRST_ID, ReminderScheduler.protectedBody)

        services.rebuild()

        // Long enough for a removal that should not have been asked for.
        Thread.sleep(2_000)
        assertEquals(ReminderScheduler.protectedBody, text(FIRST_ID))
        assertEquals(secondTitle, text(SECOND_ID))
    }

    @Test
    fun aDeletedPrayersNotificationGoes() {
        assertOnlyTheFirstGoes { PrayerStore(this).delete(FIRST_ID) }
    }

    @Test
    fun anAnsweredPrayersNotificationGoes() {
        assertOnlyTheFirstGoes { PrayerStore(this).markAnswered(FIRST_ID, now = LocalDateTime.now()) }
    }

    @Test
    fun theNotificationOfAReminderTurnedOffGoes() {
        assertOnlyTheFirstGoes { card ->
            val draft = PrayerDraft(prayerCardId = card, title = firstTitle, reminder = reminder(false))
            PrayerStore(this).update(FIRST_ID, draft, LocalDateTime.now())
        }
    }

    @Test
    fun noSummaryStaysBehindTheLastReminderRemoved() {
        seedBoth()
        val services = services()
        services.open().await()
        post(FIRST_ID, firstTitle)
        await("the summary") { notifications.activeNotifications.size == 2 }
        PrayerStore(checkNotNull(services.database)).delete(FIRST_ID)

        services.rebuild()

        await("an empty shade") { notifications.activeNotifications.isEmpty() }
    }

    @Test
    fun noSummaryStaysBehindSeveralRemindersRemovedTogether() {
        // Several, because Android drops a cancelled one from its list a moment later, and not always in time.
        val ids = FIRST_ID until FIRST_ID + 8
        PrayerDatabase.openOrCreate(file.path).use { database ->
            SchemaUpkeep.runAtLaunch(database)
            ids.forEach { database.seed(it, "$firstTitle $it") }
        }
        val services = services()
        services.open().await()
        ids.forEach { post(it, "$firstTitle $it") }
        await("the summary") { notifications.activeNotifications.size == ids.count() + 1 }
        val store = PrayerStore(checkNotNull(services.database))
        ids.forEach { store.delete(it) }

        services.rebuild()

        await("an empty shade") { notifications.activeNotifications.isEmpty() }
    }

    @Test
    fun noSummaryStaysBehindRemindersRemovedWhileAndroidStillListsThem() {
        postBoth()
        await("the summary") { notifications.activeNotifications.size == 3 }
        // Android drops a cancelled one from its list a moment later, and this list never does.
        val before = notifications.activeNotifications
        val center = SystemReminderCenter(context, { emptyList() }, recordName, activeNotifications = { before })

        center.removeShown(FIRST_ID)
        center.removeShown(SECOND_ID)

        await("an empty shade") { notifications.activeNotifications.isEmpty() }
    }

    @Test
    fun aReminderPostedAgainAfterItsRemovalOutlastsTheNextRemoval() {
        postBoth()
        await("the summary") { notifications.activeNotifications.size == 3 }
        center().removeShown(FIRST_ID)
        await("the first notification's removal") { shown(FIRST_ID) == null }
        post(FIRST_ID, firstTitle)

        center().removeShown(SECOND_ID)

        await("the second notification's removal") { shown(SECOND_ID) == null }
        // Long enough for a removal that should not have been asked for.
        Thread.sleep(2_000)
        assertEquals(firstTitle, text(FIRST_ID))
        assertEquals(2, notifications.activeNotifications.size)
    }

    @Test
    fun theShownRemindersAreListedWithoutTheirSummary() {
        postBoth()
        await("the summary") { notifications.activeNotifications.size == 3 }

        assertEquals(
            setOf(ShownReminder(FIRST_ID, firstTitle), ShownReminder(SECOND_ID, secondTitle)),
            center().shownReminders().toSet(),
        )
    }

    @Test
    fun aSavedPrayersNotificationGoesAndTheOtherStays() {
        val services = services()
        postBoth()

        services.removeShown(FIRST_ID)

        awaitOnlyTheFirstGone()
    }

    @Test
    fun aRemovalThatFailsDoesNotFailTheSave() {
        val services = services { prayerIds ->
            object : ReminderCenter by center(prayerIds) {
                override fun removeShown(prayerId: Long): Unit = throw SecurityException(firstTitle)
            }
        }
        post(FIRST_ID, firstTitle)

        services.removeShown(FIRST_ID)

        assertEquals(firstTitle, text(FIRST_ID))
    }
}
