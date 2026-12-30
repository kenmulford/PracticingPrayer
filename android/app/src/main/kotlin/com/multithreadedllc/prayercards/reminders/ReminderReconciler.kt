package com.multithreadedllc.prayercards.reminders

import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderScheduler
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The rebuild for a caller that waits for it and is told that it failed. Cancelling the caller
 * leaves the rebuild running.
 */
fun interface ReminderReconciling {
    suspend fun reconcile()
}

/**
 * Runs one rebuild at a time, so that none sets alarms from a read older than the one before it.
 * A rebuild blocks its thread. [scheduler] is null while there is nothing to rebuild from.
 */
class ReminderReconciler(private val scheduler: () -> ReminderScheduler?) {
    private val lock = Mutex()

    // The time is read inside the lock: one read before the wait could plan an alarm that has since come
    // due and been posted, which would fire at once and post it again.
    suspend fun reconcile() {
        lock.withLock { scheduler()?.reconcile(Instant.now()) }
    }

    /**
     * As [reconcile], for a fired alarm. [withoutDatabase] gets the time when [hasDatabase] is false,
     * or once the rebuild has failed, and holds the lock as the rebuild does.
     */
    suspend fun deliver(hasDatabase: () -> Boolean, withoutDatabase: (Instant) -> Unit) {
        lock.withLock {
            val now = Instant.now()
            if (!hasDatabase()) return@withLock withoutDatabase(now)
            try {
                scheduler()?.reconcile(now)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withoutDatabase(now)
                throw error
            }
        }
    }

    /** Runs [block] once a running rebuild has ended, and starts none until [block] ends. */
    suspend fun <T> withoutRebuild(block: () -> T): T = lock.withLock { block() }
}
