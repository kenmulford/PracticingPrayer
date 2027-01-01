package com.multithreadedllc.prayercards.prayerkit.preferences

import com.multithreadedllc.prayercards.prayerkit.MapStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AppPreferencesTests {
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
        assertEquals(emptyMap<String, Long>(), p.reminderSetTicks)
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

    private val valuesOfAnotherType = mapOf<String, Any>(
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
        "ReminderSetTicks" to 5L,
    )

    @Test
    fun aKeyStoredWithAnotherTypeReadsItsDefaultAndKeepsItsValue() {
        withStore { d, p ->
            d.values.putAll(valuesOfAnotherType)
            assertEveryKeyReadsItsDefault(p)
            assertEquals(valuesOfAnotherType, d.values)
        }
    }

    @Test
    fun writtenValuesRoundTrip() {
        withStore { d, p ->
            p.autoModeIntervalSeconds = 45
            p.overdueDayThreshold = 14
            p.onboardingComplete = true
            p.onboardingStep = "Done"
            p.defaultNotifyHour = 7
            p.defaultNotifyMinute = 15
            p.allowNotifications = false
            p.collectionsBannerDismissed = true
            p.prayerTimeLandscape = false
            p.archivedFolderId = 12
            p.expandedSectionIds = "1,2"
            p.expandedCardIds = "3,7"
            p.shareHandoffPrompted = true
            p.nativeRemindersMigrated = true
            // A key holds the commas and colons of a schedule, and a field with no value is empty.
            val setTicks = mapOf("7:1:,,9,0" to 638712864000000000L, "8:0:,,,,638712864000000000" to 1L)
            p.reminderSetTicks = setTicks

            val reread = AppPreferences(d)

            assertEquals(setTicks, reread.reminderSetTicks)
            assertEquals(String::class, d.values.getValue("ReminderSetTicks")::class)

            assertEquals(45, reread.autoModeIntervalSeconds)
            assertEquals(14, reread.overdueDayThreshold)
            assertEquals(true, reread.onboardingComplete)
            assertEquals("Done", reread.onboardingStep)
            assertEquals(7, reread.defaultNotifyHour)
            assertEquals(15, reread.defaultNotifyMinute)
            assertEquals(false, reread.allowNotifications)
            assertEquals(true, reread.collectionsBannerDismissed)
            assertEquals(false, reread.prayerTimeLandscape)
            assertEquals(12, reread.archivedFolderId)
            assertEquals("1,2", reread.expandedSectionIds)
            assertEquals("3,7", reread.expandedCardIds)
            assertEquals("3,7", d.values["ExpandedCardIds"])
            assertEquals(true, reread.shareHandoffPrompted)
            assertEquals(true, reread.nativeRemindersMigrated)
        }
    }

    @Test
    fun aWriteStoresItsTypeOverAnotherTypeAndLeavesEveryOtherKey() {
        val writes = listOf<Triple<String, Any, (AppPreferences) -> Unit>>(
            Triple("AutoModeIntervalSeconds", 45) { it.autoModeIntervalSeconds = 45 },
            Triple("OverdueDayThreshold", 14) { it.overdueDayThreshold = 14 },
            Triple("OnboardingComplete", true) { it.onboardingComplete = true },
            Triple("OnboardingStep", "Complete") { it.onboardingStep = "Complete" },
            Triple("DefaultNotifyHour", 7) { it.defaultNotifyHour = 7 },
            Triple("DefaultNotifyMinute", 15) { it.defaultNotifyMinute = 15 },
            Triple("AllowNotifications", false) { it.allowNotifications = false },
            Triple("CollectionsBannerDismissed", true) { it.collectionsBannerDismissed = true },
            Triple("PrayerTimeLandscape", false) { it.prayerTimeLandscape = false },
            Triple("ArchivedFolderId", 12) { it.archivedFolderId = 12 },
            Triple("ExpandedSectionIds", "1,2") { it.expandedSectionIds = "1,2" },
            Triple("ExpandedCardIds", "3,7") { it.expandedCardIds = "3,7" },
            Triple("ShareHandoffPrompted", true) { it.shareHandoffPrompted = true },
            Triple("NativeRemindersMigrated", true) { it.nativeRemindersMigrated = true },
            Triple("ReminderSetTicks", "7:1:,,9,0=5") { it.reminderSetTicks = mapOf("7:1:,,9,0" to 5L) },
        )
        val stored = valuesOfAnotherType +
            mapOf("FirstRun" to false, "QuickAddTipDismissed" to true, "UnnamedKey" to 5L)

        writes.forEach { (key, value, write) ->
            val d = MapStore()
            d.values.putAll(stored)
            write(AppPreferences(d))
            assertEquals(key, stored + (key to value), d.values)
        }
    }

    @Test
    fun writtenFalseZeroAndEmptyStringAreStored() {
        withStore { d, p ->
            p.autoModeIntervalSeconds = 0
            p.onboardingComplete = false
            p.onboardingStep = ""
            p.defaultNotifyHour = 0
            p.defaultNotifyMinute = 0
            p.allowNotifications = false
            p.collectionsBannerDismissed = false
            p.prayerTimeLandscape = false
            p.archivedFolderId = 0
            p.expandedSectionIds = ""
            p.expandedCardIds = ""
            p.shareHandoffPrompted = false
            p.nativeRemindersMigrated = false
            p.reminderSetTicks = emptyMap()

            assertEquals(
                mapOf<String, Any>(
                    "AutoModeIntervalSeconds" to 0,
                    "OnboardingComplete" to false,
                    "OnboardingStep" to "",
                    "DefaultNotifyHour" to 0,
                    "DefaultNotifyMinute" to 0,
                    "AllowNotifications" to false,
                    "CollectionsBannerDismissed" to false,
                    "PrayerTimeLandscape" to false,
                    "ArchivedFolderId" to 0,
                    "ExpandedSectionIds" to "",
                    "ExpandedCardIds" to "",
                    "ShareHandoffPrompted" to false,
                    "NativeRemindersMigrated" to false,
                    "ReminderSetTicks" to "",
                ),
                d.values,
            )
            assertEquals(0, p.autoModeIntervalSeconds)
            assertEquals("", p.onboardingStep)
            assertEquals(0, p.defaultNotifyHour)
            assertEquals(false, p.allowNotifications)
            assertEquals(false, p.prayerTimeLandscape)
        }
    }

    @Test
    fun anUnreadableSetTimeIsDroppedAndTheOthersAreRead() {
        withStore { d, p ->
            d.values["ReminderSetTicks"] = "7:1:,,9,0=5;Heal;8:1:,,9,0=later;;9:1:,,9,0=6"
            assertEquals(mapOf("7:1:,,9,0" to 5L, "9:1:,,9,0" to 6L), p.reminderSetTicks)
            assertEquals(emptyList<String>(), d.writtenKeys)
        }
    }

    @Test
    fun overdueDayThresholdClampsToAtLeastOne() {
        withStore { d, p ->
            p.overdueDayThreshold = 0
            assertEquals(1, p.overdueDayThreshold)
            p.overdueDayThreshold = -5
            assertEquals(1, p.overdueDayThreshold)
            assertEquals(1, d.values["OverdueDayThreshold"])
        }
    }

    @Test
    fun notifyHourClamps() {
        withStore { d, p ->
            p.defaultNotifyHour = -1
            assertEquals(0, p.defaultNotifyHour)
            p.defaultNotifyHour = 24
            assertEquals(23, p.defaultNotifyHour)
            assertEquals(23, d.values["DefaultNotifyHour"])
        }
    }

    @Test
    fun notifyMinuteClamps() {
        withStore { d, p ->
            p.defaultNotifyMinute = -1
            assertEquals(0, p.defaultNotifyMinute)
            p.defaultNotifyMinute = 60
            assertEquals(59, p.defaultNotifyMinute)
            assertEquals(59, d.values["DefaultNotifyMinute"])
        }
    }

    @Test
    fun aStoredValueOutsideALimitReadsAsStored() {
        withStore { d, p ->
            d.values["OverdueDayThreshold"] = -5
            d.values["DefaultNotifyHour"] = 24
            d.values["DefaultNotifyMinute"] = 60
            assertEquals(-5, p.overdueDayThreshold)
            assertEquals(24, p.defaultNotifyHour)
            assertEquals(60, p.defaultNotifyMinute)
        }
    }

    @Test
    fun theOtherIntSettingsHaveNoLimit() {
        withStore { _, p ->
            p.autoModeIntervalSeconds = -1
            p.archivedFolderId = -1
            assertEquals(-1, p.autoModeIntervalSeconds)
            assertEquals(-1, p.archivedFolderId)
        }
    }

    @Test
    fun droppedKeysAreNeverWritten() {
        withStore { d, p ->
            p.autoModeIntervalSeconds = 1
            p.overdueDayThreshold = 1
            p.onboardingComplete = true
            p.onboardingStep = "x"
            p.defaultNotifyHour = 1
            p.defaultNotifyMinute = 1
            p.allowNotifications = true
            p.collectionsBannerDismissed = true
            p.prayerTimeLandscape = true
            p.archivedFolderId = 1
            p.expandedSectionIds = "x"
            p.expandedCardIds = "x"
            p.shareHandoffPrompted = true
            p.nativeRemindersMigrated = true
            p.reminderSetTicks = mapOf("x" to 1L)
            assertFalse("FirstRun" in d.writtenKeys)
            assertFalse("QuickAddTipDismissed" in d.writtenKeys)
            assertFalse("FirstRun" in d.values)
            assertFalse("QuickAddTipDismissed" in d.values)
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
            assertEquals(emptyList<String>(), d.writtenKeys)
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
        p.reminderSetTicks
    }
}
