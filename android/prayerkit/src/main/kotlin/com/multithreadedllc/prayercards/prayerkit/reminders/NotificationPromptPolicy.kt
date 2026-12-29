package com.multithreadedllc.prayercards.prayerkit.reminders

import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore

/** Android has no "not determined" status of its own, so the app maps to these. */
enum class NotificationPermissionStatus { NotDetermined, Authorized, Denied }

/**
 * Decides whether the app asks for notification permission by itself. An upgrade from 1.7.2 can
 * leave reminders in the database and the permission not yet asked for; `isPresentationClear` keeps
 * the system dialog from landing on top of another one.
 */
object NotificationPromptPolicy {
    /** [hasReminder] reads the database, so it runs only after the other checks pass. */
    fun shouldRequest(
        status: NotificationPermissionStatus,
        allowNotifications: Boolean,
        hasReminder: () -> Boolean,
        isPresentationClear: Boolean,
    ): Boolean = status == NotificationPermissionStatus.NotDetermined &&
        allowNotifications &&
        isPresentationClear &&
        hasReminder()

    /** True when a rebuild would have a prayer to set a reminder for. It blocks. */
    fun hasReminder(database: PrayerDatabase): Boolean = try {
        PrayerStore(database)
            .prayers(segment = PrayerSegment.Active, isSessionUnlocked = true, includesArchived = false)
            .any { it.record.canNotify }
    } catch (_: Exception) {
        false
    }
}
