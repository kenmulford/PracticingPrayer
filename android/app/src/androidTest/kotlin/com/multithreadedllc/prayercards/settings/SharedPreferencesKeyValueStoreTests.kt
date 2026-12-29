package com.multithreadedllc.prayercards.settings

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedPreferencesKeyValueStoreTests {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun preferencesFile(name: String) = File(context.dataDir, "shared_prefs/$name.xml")

    @Test
    fun seededValuesReadFromTheDefaultFileAndLeaveItUnchanged() {
        val name = "com.multithreadedllc.prayercards_preferences"
        val file = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val seededKeys = listOf(
            "AutoModeIntervalSeconds", "OverdueDayThreshold", "DefaultNotifyHour",
            "DefaultNotifyMinute", "CollectionsBannerDismissed", "PrayerTimeLandscape",
            "ShareHandoffPrompted", "OnboardingComplete", "OnboardingStep",
        )
        try {
            file.edit()
                .putInt("AutoModeIntervalSeconds", 45)
                .putInt("OverdueDayThreshold", 14)
                .putInt("DefaultNotifyHour", 7)
                .putInt("DefaultNotifyMinute", 30)
                .putBoolean("CollectionsBannerDismissed", true)
                .putBoolean("PrayerTimeLandscape", false)
                .putBoolean("ShareHandoffPrompted", true)
                .putBoolean("OnboardingComplete", true)
                .putString("OnboardingStep", "Complete")
                .commit()
            val before = preferencesFile(name).readBytes()

            val p = AppPreferences(SharedPreferencesKeyValueStore.defaultFile(context))

            assertEquals(45, p.autoModeIntervalSeconds)
            assertEquals(14, p.overdueDayThreshold)
            assertEquals(7, p.defaultNotifyHour)
            assertEquals(30, p.defaultNotifyMinute)
            assertEquals(true, p.collectionsBannerDismissed)
            assertEquals(false, p.prayerTimeLandscape)
            assertEquals(true, p.shareHandoffPrompted)
            assertEquals(true, p.onboardingComplete)
            assertEquals("Complete", p.onboardingStep)
            assertArrayEquals(before, preferencesFile(name).readBytes())
        } finally {
            val editor = file.edit()
            seededKeys.forEach { editor.remove(it) }
            editor.commit()
        }
    }

    @Test
    fun readingWithNoSettingsFileCreatesNone() {
        // A package name of its own gives a default file that no other test can have written.
        val unseeded = object : ContextWrapper(context) {
            override fun getPackageName() = "SharedPreferencesKeyValueStoreTests.noFile"
        }
        val file = preferencesFile("${unseeded.packageName}_preferences")
        assertFalse(file.exists())

        val p = AppPreferences(SharedPreferencesKeyValueStore.defaultFile(unseeded))

        assertEquals(30, p.autoModeIntervalSeconds)
        assertEquals(30, p.overdueDayThreshold)
        assertEquals(false, p.onboardingComplete)
        assertEquals("None", p.onboardingStep)
        assertEquals(9, p.defaultNotifyHour)
        assertEquals(0, p.defaultNotifyMinute)
        assertEquals(true, p.allowNotifications)
        assertEquals(false, p.collectionsBannerDismissed)
        assertEquals(true, p.prayerTimeLandscape)
        assertEquals(0, p.archivedFolderId)
        assertEquals("", p.expandedSectionIds)
        assertEquals("", p.expandedCardIds)
        assertEquals(false, p.shareHandoffPrompted)
        assertEquals(false, p.nativeRemindersMigrated)
        assertFalse(file.exists())
    }

    @Test
    fun nativeRemindersMigratedIsStoredAsABooleanBesideTheOtherKeys() {
        val name = "SharedPreferencesKeyValueStoreTests.flag"
        val file = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            file.edit().putBoolean("FirstRun", false).putBoolean("QuickAddTipDismissed", true).commit()

            AppPreferences(SharedPreferencesKeyValueStore(file)).nativeRemindersMigrated = true

            assertEquals(true, AppPreferences(SharedPreferencesKeyValueStore(file)).nativeRemindersMigrated)
            assertEquals(
                mapOf("FirstRun" to false, "QuickAddTipDismissed" to true, "NativeRemindersMigrated" to true),
                file.all,
            )
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
