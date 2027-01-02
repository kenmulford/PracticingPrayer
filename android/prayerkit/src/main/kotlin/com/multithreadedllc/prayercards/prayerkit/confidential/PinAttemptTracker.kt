package com.multithreadedllc.prayercards.prayerkit.confidential

import java.time.Duration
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
    /**
     * How many times the device has booted, which tells a later boot from the one that armed a lockout.
     * The app passes `Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT)`.
     */
    private val bootCount: () -> Int,
    private val now: () -> Instant = Instant::now,
) {
    /**
     * The saved record. The first read after a restart cuts an end further off than the lock length down to one lock
     * length from now, and saves it.
     */
    fun state(): PinAttemptState {
        val state = store.read()
        val lockedUntil = state.lockedUntil ?: return state
        val seconds = state.lockSeconds ?: return state
        if (state.armedMonotonic == null || secondsSinceArmed(state) != null) return state
        val latestEnd = now().plus(durationOf(seconds))
        if (lockedUntil <= latestEnd) return state
        // Saved against this boot's reading, or the capped end would slide forward on every read.
        val rearmed = state.copy(lockedUntil = latestEnd, armedMonotonic = monotonic(), armedBootCount = bootCount())
        store.write(rearmed)
        return rearmed
    }

    /** When the lockout in [state] ends by the time of day, or null as [lockoutTimeLeft] is. */
    fun activeLockout(state: PinAttemptState): Instant? {
        val current = now()
        return timeLeft(state, current)?.let { current.plus(it) }
    }

    /**
     * How long the lockout in [state] has left, or null when there is none or it has ended. Seconds since boot decide
     * in the boot that armed it. After a restart the stored end decides, but no further off than the lock length. A
     * record without the lock length or the armed reading goes by its stored end alone.
     */
    fun lockoutTimeLeft(state: PinAttemptState): Duration? = timeLeft(state, now())

    private fun timeLeft(state: PinAttemptState, current: Instant): Duration? {
        val lockedUntil = state.lockedUntil ?: return null
        val wallLeft = if (current < lockedUntil) Duration.between(current, lockedUntil) else null
        val seconds = state.lockSeconds ?: return wallLeft
        if (state.armedMonotonic == null) return wallLeft
        val elapsed = secondsSinceArmed(state)
            ?: return wallLeft?.let { minOf(it, durationOf(seconds)) }
        val left = seconds - elapsed
        return if (left > 0) durationOf(left) else null
    }

    // A later boot's uptime can pass the armed reading, so the reading alone does not show a reboot.
    private fun secondsSinceArmed(state: PinAttemptState): Double? {
        val armed = state.armedMonotonic ?: return null
        if (state.armedBootCount != bootCount()) return null
        return (monotonic() - armed).takeIf { it >= 0 }
    }

    private fun durationOf(seconds: Double): Duration = Duration.ofNanos((seconds * NANOS_PER_SECOND).roundToLong())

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
                armedBootCount = bootCount(),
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
