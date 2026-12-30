package com.multithreadedllc.prayercards.reminders

import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderScheduler
import java.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The rebuild for a caller that waits for it and is told that it failed. Cancelling the caller
 * leaves the rebuild running.
 */
fun interface ReminderReconciling {
    suspend fun reconcile(now: Instant)
}

/**
 * Runs one rebuild at a time, so that none sets alarms from a read older than the one before it.
 * A rebuild blocks its thread.
 */
class ReminderReconciler(private val scheduler: () -> ReminderScheduler) {
    private val lock = Mutex()

    /** With no [now], the time is read once the rebuilds ahead of this one are done. */
    suspend fun reconcile(now: Instant? = null) =
        lock.withLock { scheduler().reconcile(now ?: Instant.now()) }
}
