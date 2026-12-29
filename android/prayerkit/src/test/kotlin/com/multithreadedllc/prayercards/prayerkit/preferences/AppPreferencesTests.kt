package com.multithreadedllc.prayercards.prayerkit.preferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AppPreferencesTests {
    private class MapStore : KeyValueStore {
        val values = mutableMapOf<String, Any>()
        val readKeys = mutableSetOf<String>()
        val writtenKeys = mutableSetOf<String>()

        override fun get(key: String): Any? {
            readKeys += key
            return values[key]
        }

        override fun putBoolean(key: String, value: Boolean) {
            writtenKeys += key
            values[key] = value
        }
    }

    private fun withStore(body: (MapStore, AppPreferences) -> Unit) {
        val store = MapStore()
        body(store, AppPreferences(store))
    }

    private fun assertEveryKeyReadsItsDefault(p: AppPreferences) {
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
    }

    @Test
    fun emptyStoreReturnsMauiDefaults() {
        withStore { _, p -> assertEveryKeyReadsItsDefault(p) }
    }

    @Test
    fun mauiSeededValuesRead() {
        withStore { d, p ->
            d.values["AutoModeIntervalSeconds"] = 60
            d.values["OverdueDayThreshold"] = 5
            d.values["OnboardingComplete"] = true
            d.values["OnboardingStep"] = "Welcome"
            d.values["DefaultNotifyHour"] = 20
            d.values["DefaultNotifyMinute"] = 30
            d.values["AllowNotifications"] = false
            d.values["CollectionsBannerDismissed"] = true
            d.values["PrayerTimeLandscape"] = false
            d.values["ArchivedFolderId"] = 3
            d.values["ExpandedSectionIds"] = "4,5"
            d.values["ExpandedCardIds"] = "3,7"
            d.values["ShareHandoffPrompted"] = true
            d.values["NativeRemindersMigrated"] = true
            assertEquals(60, p.autoModeIntervalSeconds)
            assertEquals(5, p.overdueDayThreshold)
            assertEquals(true, p.onboardingComplete)
            assertEquals("Welcome", p.onboardingStep)
            assertEquals(20, p.defaultNotifyHour)
            assertEquals(30, p.defaultNotifyMinute)
            assertEquals(false, p.allowNotifications)
            assertEquals(true, p.collectionsBannerDismissed)
            assertEquals(false, p.prayerTimeLandscape)
            assertEquals(3, p.archivedFolderId)
            assertEquals("4,5", p.expandedSectionIds)
            assertEquals("3,7", p.expandedCardIds)
            assertEquals(true, p.shareHandoffPrompted)
            assertEquals(true, p.nativeRemindersMigrated)
        }
    }

    @Test
    fun storedFalseAndZeroAreNotReplacedByDefaults() {
        withStore { d, p ->
            d.values["AllowNotifications"] = false
            d.values["PrayerTimeLandscape"] = false
            d.values["AutoModeIntervalSeconds"] = 0
            d.values["DefaultNotifyHour"] = 0
            d.values["OverdueDayThreshold"] = 0
            assertEquals(false, p.allowNotifications)
            assertEquals(false, p.prayerTimeLandscape)
            assertEquals(0, p.autoModeIntervalSeconds)
            assertEquals(0, p.defaultNotifyHour)
            assertEquals(0, p.overdueDayThreshold)
        }
    }

    @Test
    fun storedEmptyStringIsNotReplacedByTheDefault() {
        withStore { d, p ->
            d.values["OnboardingStep"] = ""
            assertEquals("", p.onboardingStep)
        }
    }

    @Test
    fun aKeyStoredWithAnotherTypeReadsItsDefaultAndKeepsItsValue() {
        withStore { d, p ->
            val wrong = mapOf<String, Any>(
                "AutoModeIntervalSeconds" to "45",
                "OverdueDayThreshold" to 14L,
                "OnboardingComplete" to "true",
                "OnboardingStep" to 4,
                "DefaultNotifyHour" to true,
                "DefaultNotifyMinute" to 30L,
                "AllowNotifications" to 0,
                "CollectionsBannerDismissed" to "True",
                "PrayerTimeLandscape" to 0,
                "ArchivedFolderId" to "3",
                "ExpandedSectionIds" to setOf("1"),
                "ExpandedCardIds" to 7,
                "ShareHandoffPrompted" to 1,
                "NativeRemindersMigrated" to "true",
            )
            d.values.putAll(wrong)
            assertEveryKeyReadsItsDefault(p)
            assertEquals(wrong, d.values)
        }
    }

    @Test
    fun settingNativeRemindersMigratedStoresABooleanAndKeepsEveryOtherKey() {
        withStore { d, p ->
            val others = mapOf<String, Any>(
                "AutoModeIntervalSeconds" to 45,
                "OnboardingStep" to "Complete",
                "FirstRun" to false,
                "QuickAddTipDismissed" to true,
            )
            d.values.putAll(others)
            p.nativeRemindersMigrated = true
            assertEquals(others + ("NativeRemindersMigrated" to true), d.values)
            assertEquals(true, AppPreferences(d).nativeRemindersMigrated)
        }
    }

    @Test
    fun aStoreOfOnly160sKeysReadsShareHandoffPromptedAsFalseAndIsNotWritten() {
        withStore { d, p ->
            val stored = mapOf<String, Any>(
                "FirstRun" to false,
                "AutoModeIntervalSeconds" to 45,
                "OverdueDayThreshold" to 14,
                "OnboardingComplete" to true,
                "OnboardingStep" to "Complete",
                "DefaultNotifyHour" to 7,
                "DefaultNotifyMinute" to 30,
                "AllowNotifications" to false,
                "QuickAddTipDismissed" to true,
                "CollectionsBannerDismissed" to true,
                "PrayerTimeLandscape" to false,
                "ArchivedFolderId" to 3,
                "ExpandedSectionIds" to "4,5",
            )
            d.values.putAll(stored)
            assertEquals(false, p.shareHandoffPrompted)
            assertEquals(45, p.autoModeIntervalSeconds)
            assertEquals(14, p.overdueDayThreshold)
            assertEquals(true, p.onboardingComplete)
            assertEquals("Complete", p.onboardingStep)
            assertEquals(7, p.defaultNotifyHour)
            assertEquals(30, p.defaultNotifyMinute)
            assertEquals(false, p.allowNotifications)
            assertEquals(true, p.collectionsBannerDismissed)
            assertEquals(false, p.prayerTimeLandscape)
            assertEquals(3, p.archivedFolderId)
            assertEquals("4,5", p.expandedSectionIds)
            readEveryKey(p)
            assertEquals(emptySet<String>(), d.writtenKeys)
            assertEquals(stored, d.values)
        }
    }

    @Test
    fun droppedKeysAreNeverReadByName() {
        withStore { d, p ->
            p.nativeRemindersMigrated = true
            readEveryKey(p)
            assertFalse("FirstRun" in d.readKeys)
            assertFalse("QuickAddTipDismissed" in d.readKeys)
        }
    }

    private fun readEveryKey(p: AppPreferences) {
        p.autoModeIntervalSeconds
        p.overdueDayThreshold
        p.onboardingComplete
        p.onboardingStep
        p.defaultNotifyHour
        p.defaultNotifyMinute
        p.allowNotifications
        p.collectionsBannerDismissed
        p.prayerTimeLandscape
        p.archivedFolderId
        p.expandedSectionIds
        p.expandedCardIds
        p.shareHandoffPrompted
        p.nativeRemindersMigrated
    }
}
