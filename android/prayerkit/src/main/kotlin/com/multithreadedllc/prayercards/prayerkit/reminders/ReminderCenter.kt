package com.multithreadedllc.prayercards.prayerkit.reminders

import java.time.Instant

/** One planned alarm. It carries no text, so a card protected later cannot leak through an old one. */
data class ReminderRequest(val prayerId: Long, val fireAt: Instant)

/** The device's alarms. Every call blocks. */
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
}
