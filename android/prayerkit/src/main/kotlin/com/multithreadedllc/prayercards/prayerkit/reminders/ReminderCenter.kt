package com.multithreadedllc.prayercards.prayerkit.reminders

import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import java.time.Instant

/**
 * A repeating schedule in numbers alone, which gives the next fire with no database. [day] is the
 * weekday from 0 for Sunday when weekly, and the day of the month when monthly or yearly. [month]
 * is for yearly. Each is 0 where the frequency has none.
 */
data class ReminderRepeat(
    val frequency: PrayerFrequency,
    val hour: Int,
    val minute: Int,
    val day: Int = 0,
    val month: Int = 0,
)

/**
 * One planned alarm, whose [repeat] is null when it fires once. It carries no text, so a card
 * protected later cannot leak through an old one.
 */
data class ReminderRequest(val prayerId: Long, val fireAt: Instant, val repeat: ReminderRepeat? = null)

/** A reminder that the device shows, with the text it was posted with. */
data class ShownReminder(val prayerId: Long, val body: String?)

/** The device's alarms and shown reminders. Every call blocks. */
interface ReminderCenter {
    /**
     * Clears what 1.7.2 left pending, and throws when it fails so that a later rebuild tries again.
     * Apart from [removeAllPendingRequests], because the leftovers are cleared only once.
     */
    fun removeLegacyRequests()

    fun removeAllPendingRequests()

    fun add(request: ReminderRequest)

    /** The alarms set and not yet posted, with their fire times. */
    fun recordedRequests(): List<ReminderRequest>

    /** Shows the prayer's notification, and then forgets its alarm. */
    fun post(prayerId: Long, body: String)

    /** The reminders shown and not yet dismissed. */
    fun shownReminders(): List<ShownReminder>

    /** Takes the prayer's shown notification away, and does nothing when it has none. */
    fun removeShown(prayerId: Long)
}
