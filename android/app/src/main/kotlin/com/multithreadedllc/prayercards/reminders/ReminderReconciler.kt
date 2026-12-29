package com.multithreadedllc.prayercards.reminders

import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderScheduler
import java.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs one rebuild at a time, so that none sets alarms from a read older than the one before it.
 * A rebuild blocks its thread.
 */
class ReminderReconciler(private val scheduler: () -> ReminderScheduler) {
    private val lock = Mutex()

    suspend fun reconcile() = lock.withLock { scheduler().reconcile(Instant.now()) }
}
