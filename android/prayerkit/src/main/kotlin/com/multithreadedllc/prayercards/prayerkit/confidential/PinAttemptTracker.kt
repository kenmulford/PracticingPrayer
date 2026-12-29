package com.multithreadedllc.prayercards.prayerkit.confidential

import java.time.Instant
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/** Failed-PIN counting with a doubling lockout, ported from the iOS PinAttemptTracker. */
class PinAttemptTracker(
    private val store: PinAttemptStore,
    /**
     * Seconds since boot, sleep included, so that moving the wall clock cannot shorten a lockout. The app
     * passes `SystemClock.elapsedRealtime() / 1000.0`, never `uptimeMillis`, which stops in deep sleep.
     */
    private val monotonic: () -> Double,
    private val now: () -> Instant = Instant::now,
) {
    fun state(): PinAttemptState = store.read()

    /** When the lockout in [state] ends, or null when there is none or it has ended. */
    fun activeLockout(state: PinAttemptState): Instant? {
        val lockedUntil = state.lockedUntil ?: return null
        val current = now()
        val wallEnd = lockedUntil.takeIf { current < it }
        val seconds = state.lockSeconds ?: return wallEnd
        val armed = state.armedMonotonic ?: return wallEnd
        val elapsed = monotonic() - armed
        // A smaller reading means a reboot; the wall clock is then the only record.
        if (elapsed < 0 || elapsed >= seconds) return wallEnd
        val monotonicEnd = current.plusNanos(((seconds - elapsed) * NANOS_PER_SECOND).roundToLong())
        return maxOf(wallEnd ?: monotonicEnd, monotonicEnd)
    }

    fun attemptsLeft(state: PinAttemptState): Int = (lockoutThreshold - state.failures).coerceAtLeast(0)

    fun recordFailure(): PinAttemptState {
        val read = store.read()
        var state = read.copy(failures = read.failures + 1)
        if (state.failures >= lockoutThreshold) {
            val doublings = state.failures - lockoutThreshold
            val seconds = min(BASE_LOCKOUT_SECONDS * 2.0.pow(doublings), MAX_LOCKOUT_SECONDS)
            state = state.copy(
                lockedUntil = now().plusSeconds(seconds.toLong()),
                lockSeconds = seconds,
                armedMonotonic = monotonic(),
            )
        }
        store.write(state)
        return state
    }

    fun reset() = store.write(PinAttemptState.cleared)

    companion object {
        const val lockoutThreshold = 5
        private const val BASE_LOCKOUT_SECONDS = 30.0
        private const val MAX_LOCKOUT_SECONDS = 1800.0
        private const val NANOS_PER_SECOND = 1_000_000_000
    }
}
