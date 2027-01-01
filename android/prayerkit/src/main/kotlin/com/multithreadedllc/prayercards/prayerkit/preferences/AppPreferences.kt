package com.multithreadedllc.prayercards.prayerkit.preferences

/** Typed reads and writes of the MAUI app's preference keys, so a 1.x to 2.0 upgrade keeps the user's settings. */
class AppPreferences(private val store: KeyValueStore) {
    // The key strings are the MAUI property names; they are the on-disk keys and must not change.
    var autoModeIntervalSeconds: Int
        get() = int("AutoModeIntervalSeconds", 30)
        set(value) = store.putInt("AutoModeIntervalSeconds", value)

    var overdueDayThreshold: Int
        get() = int("OverdueDayThreshold", 30)
        set(value) = store.putInt("OverdueDayThreshold", maxOf(1, value))

    var onboardingComplete: Boolean
        get() = bool("OnboardingComplete", false)
        set(value) = store.putBoolean("OnboardingComplete", value)

    var onboardingStep: String
        get() = string("OnboardingStep", "None")
        set(value) = store.putString("OnboardingStep", value)

    var defaultNotifyHour: Int
        get() = int("DefaultNotifyHour", 9)
        set(value) = store.putInt("DefaultNotifyHour", value.coerceIn(0, 23))

    var defaultNotifyMinute: Int
        get() = int("DefaultNotifyMinute", 0)
        set(value) = store.putInt("DefaultNotifyMinute", value.coerceIn(0, 59))

    var allowNotifications: Boolean
        get() = bool("AllowNotifications", true)
        set(value) = store.putBoolean("AllowNotifications", value)

    var collectionsBannerDismissed: Boolean
        get() = bool("CollectionsBannerDismissed", false)
        set(value) = store.putBoolean("CollectionsBannerDismissed", value)

    var prayerTimeLandscape: Boolean
        get() = bool("PrayerTimeLandscape", true)
        set(value) = store.putBoolean("PrayerTimeLandscape", value)

    var archivedFolderId: Int
        get() = int("ArchivedFolderId", 0)
        set(value) = store.putInt("ArchivedFolderId", value)

    var expandedSectionIds: String
        get() = string("ExpandedSectionIds", "")
        set(value) = store.putString("ExpandedSectionIds", value)

    var expandedCardIds: String
        get() = string("ExpandedCardIds", "")
        set(value) = store.putString("ExpandedCardIds", value)

    var shareHandoffPrompted: Boolean
        get() = bool("ShareHandoffPrompted", false)
        set(value) = store.putBoolean("ShareHandoffPrompted", value)

    /** Set once the first native launch has cleared the MAUI-era pending notifications. */
    var nativeRemindersMigrated: Boolean
        get() = bool("NativeRemindersMigrated", false)
        set(value) = store.putBoolean("NativeRemindersMigrated", value)

    /**
     * When each reminder schedule was set, in ticks, by its schedule key. One string, as
     * `key=ticks` entries joined by `;`, and an entry that cannot be read is dropped.
     */
    var reminderSetTicks: Map<String, Long>
        get() = string("ReminderSetTicks", "").split(';').mapNotNull { entry ->
            entry.substringAfter('=', "").toLongOrNull()?.let { entry.substringBefore('=') to it }
        }.toMap()
        set(value) = store.putString(
            "ReminderSetTicks",
            value.entries.joinToString(";") { "${it.key}=${it.value}" },
        )

    // A value stored with another type reads as the default rather than throwing.
    private fun int(key: String, fallback: Int): Int = store.get(key) as? Int ?: fallback

    private fun bool(key: String, fallback: Boolean): Boolean = store.get(key) as? Boolean ?: fallback

    private fun string(key: String, fallback: String): String = store.get(key) as? String ?: fallback
}
