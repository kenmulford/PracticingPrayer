package com.multithreadedllc.prayercards

import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.confidential.PinHasher
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.rowCounts
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderScheduler
import com.multithreadedllc.prayercards.reminders.SystemReminderCenter
import com.multithreadedllc.prayercards.settings.SharedPreferencesKeyValueStore
import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What only the app's own process can check after `android/scripts/upgrade-gate.sh` installed the
 * native app over a seeded 1.7.2. The script passes what it recorded before the install.
 */
@RunWith(AndroidJUnit4::class)
class UpgradeGateTests {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val arguments = InstrumentationRegistry.getArguments()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val failures = mutableListOf<String>()

    @Test
    fun theUpgradedInstallKeepsWhatWasRecorded() {
        // Only the gate's install holds the seed and the PIN, which the shared suite must not have.
        assumeTrue(arguments.getString("upgradeGate") == "true")

        val preferences = AppPreferences(SharedPreferencesKeyValueStore.defaultFile(context))
        PrayerDatabase(context.filesDir.resolve("prayer_app.db").path).use { database ->
            val counts = database.rowCounts()
            expect("cards", counts.cards)
            expect("prayers", counts.prayers)
            expect("tags", counts.tags)
            expect("collections", counts.collections)
            checkPlannedAlarms(database, preferences)
        }
        checkSettings(preferences)
        checkPin()
        checkScreen()

        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun expect(argument: String, actual: Any) {
        val expected = arguments.getString(argument)
        if (expected != actual.toString()) failures += "$argument: expected $expected, actual $actual"
    }

    private fun checkPlannedAlarms(database: PrayerDatabase, preferences: AppPreferences) {
        val dumpTime = arguments.getString("dumpTime")?.toLongOrNull()
        if (dumpTime == null) {
            failures += "dumpTime: expected the device time of the alarm dump, actual none"
            return
        }
        val pending = arguments.getString("alarmTimes").orEmpty()
            .split(',')
            .mapNotNull(String::toLongOrNull)
            .sorted()
        val planned = ReminderScheduler(database, preferences, SystemReminderCenter(context, { emptyList() }))
            .pendingRequests(Instant.ofEpochMilli(dumpTime))
            .map { it.fireAt.toEpochMilli() }
            .sorted()
        // Sorted lists and not sets, so that reminders sharing a time each need their own alarm.
        if (planned.size != REMINDERS || planned != pending) {
            failures += "alarm times: expected $REMINDERS as planned ${instants(planned)}, " +
                "actual ${instants(pending)}"
        }
    }

    private fun instants(millis: List<Long>) = millis.map(Instant::ofEpochMilli)

    private fun checkSettings(preferences: AppPreferences) {
        expect("AutoModeIntervalSeconds", preferences.autoModeIntervalSeconds)
        expect("OverdueDayThreshold", preferences.overdueDayThreshold)
        expect("DefaultNotifyHour", preferences.defaultNotifyHour)
        expect("DefaultNotifyMinute", preferences.defaultNotifyMinute)
        expect("CollectionsBannerDismissed", preferences.collectionsBannerDismissed)
        expect("PrayerTimeLandscape", preferences.prayerTimeLandscape)
        expect("ShareHandoffPrompted", preferences.shareHandoffPrompted)
        expect("OnboardingComplete", preferences.onboardingComplete)
        expect("OnboardingStep", preferences.onboardingStep)
    }

    private fun checkPin() {
        // Outside a release run no screen has read the PIN, so this read is the one that moves it from the 1.7.2 file.
        val record = (context.applicationContext as PracticingPrayerApplication).services.pinRecord.read()
        if (record == null) failures += "PIN record: expected one, actual none"
        if (!PinHasher.verify("135790", record)) failures += "PIN 135790: expected to pass, actual refused"
        if (PinHasher.verify("135791", record)) failures += "PIN 135791: expected refused, actual passed"
        val moved = context.noBackupFilesDir.resolve("${PinRecord.service}.${PinRecord.account}")
        if (!moved.exists()) failures += "the app's own PIN record: expected one, actual none"
        val old = context.dataDir.resolve("shared_prefs/${PinRecord.service}.xml")
        if (!old.exists()) failures += "1.7.2 PIN file: expected it in place, actual none"
    }

    /** The destinations show only once the database opened. */
    private fun checkScreen() {
        val home = hasText(context.getString(R.string.home)) and isSelectable()
        // The seeded reminders would otherwise bring up the system's dialog.
        val services = (context.applicationContext as PracticingPrayerApplication).services
        services.notificationAuthorization = FakeNotificationAuthorization()
        ActivityScenario.launch(MainActivity::class.java).use {
            try {
                compose.waitUntil(SCREEN_TIMEOUT_MILLIS) {
                    compose.onAllNodes(home).fetchSemanticsNodes().isNotEmpty()
                }
            } catch (_: ComposeTimeoutException) {
                failures += "Home destination: expected it on screen, actual none"
            }
        }
    }

    private companion object {
        const val REMINDERS = 5
        const val SCREEN_TIMEOUT_MILLIS = 10_000L
    }
}
