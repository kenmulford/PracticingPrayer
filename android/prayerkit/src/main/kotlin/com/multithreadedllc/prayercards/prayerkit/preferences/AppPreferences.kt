package com.multithreadedllc.prayercards.prayerkit.preferences

/** Typed reads of the MAUI app's preference keys, so a 1.x to 2.0 upgrade keeps the user's settings. */
class AppPreferences(private val store: KeyValueStore) {
    // The key strings are the MAUI property names; they are the on-disk keys and must not change.
    val autoModeIntervalSeconds: Int get() = int("AutoModeIntervalSeconds", 30)
    val overdueDayThreshold: Int get() = int("OverdueDayThreshold", 30)
    val onboardingComplete: Boolean get() = bool("OnboardingComplete", false)
    val onboardingStep: String get() = string("OnboardingStep", "None")
    val defaultNotifyHour: Int get() = int("DefaultNotifyHour", 9)
    val defaultNotifyMinute: Int get() = int("DefaultNotifyMinute", 0)
    val allowNotifications: Boolean get() = bool("AllowNotifications", true)
    val collectionsBannerDismissed: Boolean get() = bool("CollectionsBannerDismissed", false)
    val prayerTimeLandscape: Boolean get() = bool("PrayerTimeLandscape", true)
    val archivedFolderId: Int get() = int("ArchivedFolderId", 0)
    val expandedSectionIds: String get() = string("ExpandedSectionIds", "")
    val expandedCardIds: String get() = string("ExpandedCardIds", "")
    val shareHandoffPrompted: Boolean get() = bool("ShareHandoffPrompted", false)

    /** Set once the first native launch has cleared the MAUI-era pending notifications. */
    var nativeRemindersMigrated: Boolean
        get() = bool("NativeRemindersMigrated", false)
        set(value) = store.putBoolean("NativeRemindersMigrated", value)

    // A value stored with another type reads as the default rather than throwing.
    private fun int(key: String, fallback: Int): Int = store.get(key) as? Int ?: fallback

    private fun bool(key: String, fallback: Boolean): Boolean = store.get(key) as? Boolean ?: fallback

    private fun string(key: String, fallback: String): String = store.get(key) as? String ?: fallback
}
