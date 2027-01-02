package com.multithreadedllc.prayercards.prayerkit.confidential

import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

private class MemoryStore : SecItemStore {
    var item: ByteArray? = null
    var failure: Throwable? = null
    var writeFailure: Throwable? = null
    var itemWithoutBytes = false
    var copies = 0
    var writes = 0
    val names = mutableSetOf<Pair<String, String>>()

    override fun copyData(service: String, account: String): SecItemResult {
        names += service to account
        copies++
        failure?.let { return SecItemResult.Failed(it) }
        if (itemWithoutBytes) return SecItemResult.Found(null)
        return item?.let { SecItemResult.Found(it) } ?: SecItemResult.NotFound
    }

    override fun update(service: String, account: String, data: ByteArray): SecItemResult {
        names += service to account
        (failure ?: writeFailure)?.let { return SecItemResult.Failed(it) }
        if (item == null && !itemWithoutBytes) return SecItemResult.NotFound
        save(data)
        return SecItemResult.Found(null)
    }

    override fun add(service: String, account: String, data: ByteArray): SecItemResult {
        names += service to account
        (failure ?: writeFailure)?.let { return SecItemResult.Failed(it) }
        save(data)
        return SecItemResult.Found(null)
    }

    private fun save(data: ByteArray) {
        item = data
        writes++
    }

    fun json() = Json.parseToJsonElement(item!!.decodeToString()).jsonObject
}

private class Clock {
    // 2027-01-15T08:00:00Z
    var current: Instant = Instant.ofEpochSecond(1_800_000_000)
    var uptime = 5_000.0
    var bootCount = 7

    fun advance(seconds: Long) {
        current = current.plusSeconds(seconds)
        uptime += seconds
    }
}

class PinAttemptTrackerTests {
    private fun make(store: MemoryStore = MemoryStore(), clock: Clock = Clock()) =
        PinAttemptTracker(
            PinAttemptStore(store),
            monotonic = { clock.uptime },
            bootCount = { clock.bootCount },
            now = { clock.current },
        )

    private fun PinAttemptTracker.fail(times: Int): PinAttemptState {
        var state = PinAttemptState.cleared
        repeat(times) { state = recordFailure() }
        return state
    }

    private fun locked(clock: Clock): Pair<PinAttemptTracker, PinAttemptState> {
        val tracker = make(MemoryStore(), clock)
        return tracker to tracker.fail(5)
    }

    @Test
    fun missingItemReadsCleared() {
        val store = MemoryStore()

        assertEquals(PinAttemptState.cleared, make(store).state())
        assertEquals(PinAttemptState(failures = 0, lockedUntil = null), PinAttemptState.cleared)
        assertEquals(0, store.writes)
    }

    @Test
    fun firstFailureLeavesFourAttempts() {
        val tracker = make()

        val state = tracker.recordFailure()

        assertEquals(1, state.failures)
        assertEquals(4, tracker.attemptsLeft(state))
        assertNull(tracker.activeLockout(state))
    }

    @Test
    fun firstFourFailuresArmNoLockoutAndAreSaved() {
        val store = MemoryStore()
        val tracker = make(store)

        for ((failures, left) in listOf(1 to 4, 2 to 3, 3 to 2, 4 to 1)) {
            val state = tracker.recordFailure()
            assertEquals(failures, state.failures)
            assertEquals(left, tracker.attemptsLeft(state))
            assertNull(state.lockedUntil)
            assertEquals(state, tracker.state())
        }
        assertEquals(0, tracker.attemptsLeft(tracker.fail(2)))
    }

    @Test
    fun fifthFailureArmsThirtySeconds() {
        val clock = Clock()
        val tracker = make(clock = clock)

        val state = tracker.fail(5)

        assertEquals(clock.current.plusSeconds(30), state.lockedUntil)
        assertEquals(state.lockedUntil, tracker.activeLockout(state))
        assertEquals(0, tracker.attemptsLeft(state))
    }

    @Test
    fun furtherFailuresDoubleToCap() {
        val clock = Clock()
        val tracker = make(clock = clock)
        tracker.fail(4)

        for (seconds in listOf(30L, 60L, 120L, 240L, 480L, 960L, 1800L, 1800L)) {
            clock.advance(2000)
            assertEquals(clock.current.plusSeconds(seconds), tracker.recordFailure().lockedUntil)
        }
    }

    @Test
    fun stateSurvivesNewTracker() {
        val store = MemoryStore()
        val clock = Clock()
        repeat(5) { make(store, clock).recordFailure() }

        val state = make(store, clock).state()

        assertEquals(5, state.failures)
        assertEquals(clock.current.plusSeconds(30), state.lockedUntil)
    }

    @Test
    fun resetWritesZeroAndNull() {
        val store = MemoryStore()
        val tracker = make(store)
        tracker.fail(5)
        val copies = store.copies

        tracker.reset()

        val record = store.json()
        assertEquals(setOf("failures", "lockedUntil"), record.keys)
        assertEquals(0, record.getValue("failures").jsonPrimitive.int)
        assertEquals(JsonNull, record.getValue("lockedUntil"))
        assertEquals(copies, store.copies)
    }

    @Test
    fun resetReplacesARecordThatCannotBeRead() {
        val store = MemoryStore()
        store.item = "not json".encodeToByteArray()

        make(store).reset()

        assertEquals(PinAttemptState.cleared, make(store).state())
    }

    @Test
    fun keychainErrorThrows() {
        val store = MemoryStore()
        val cause = IOException("locked")
        store.failure = cause

        listOf<PinAttemptTracker.() -> Unit>({ state() }, { recordFailure() }, { reset() }).forEach { call ->
            val error = assertThrows(PinAttemptStoreError.Keychain::class.java) { make(store).call() }
            assertSame(cause, error.cause)
        }
        assertEquals(0, store.writes)
    }

    @Test
    fun failedWriteInRecordFailureThrows() {
        val store = MemoryStore()
        val tracker = make(store)
        tracker.recordFailure()
        val saved = store.item
        val cause = IOException("full")
        store.writeFailure = cause

        val error = assertThrows(PinAttemptStoreError.Keychain::class.java) { tracker.recordFailure() }

        assertSame(cause, error.cause)
        assertSame(saved, store.item)
    }

    @Test
    fun unreadableRecordsThrowMalformedAndAreNotOverwritten() {
        val records = listOf(
            "",
            "not json",
            "[]",
            "5",
            "{}",
            """{"lockedUntil":null}""",
            """{"failures":null}""",
            """{"failures":"5"}""",
            """{"failures":5.5}""",
            """{"failures":true}""",
            """{"failures":{}}""",
            """{"failures":5,"lockedUntil":1800000030}""",
            """{"failures":5,"lockedUntil":"soon"}""",
            """{"failures":5,"lockedUntil":null,"lockSeconds":"30"}""",
            """{"failures":5,"lockedUntil":null,"lockSeconds":NaN}""",
            """{"failures":5,"lockedUntil":null,"armedMonotonic":"5000"}""",
            """{"failures":5,"lockedUntil":null,"armedMonotonic":[]}""",
            """{"failures":5,"lockedUntil":null,"armedBootCount":"7"}""",
            """{"failures":5,"lockedUntil":null,"armedBootCount":7.5}""",
        ).map { it.encodeToByteArray() } + byteArrayOf(0x7B, 0xC3.toByte(), 0x28, 0x7D)

        for (bytes in records) {
            val store = MemoryStore()
            store.item = bytes
            val tracker = make(store)

            assertThrows(bytes.decodeToString(), PinAttemptStoreError.Malformed::class.java) { tracker.state() }
            assertThrows(PinAttemptStoreError.Malformed::class.java) { tracker.recordFailure() }
            assertEquals(0, store.writes)
        }
    }

    @Test
    fun itemWithoutBytesThrowsMalformed() {
        val store = MemoryStore()
        store.itemWithoutBytes = true
        val tracker = make(store)

        assertThrows(PinAttemptStoreError.Malformed::class.java) { tracker.state() }
        assertThrows(PinAttemptStoreError.Malformed::class.java) { tracker.recordFailure() }
        assertEquals(0, store.writes)
    }

    @Test
    fun malformedErrorDoesNotQuoteTheRecord() {
        for (record in listOf("secret text", """{"failures":5,"lockedUntil":"secret text"}""")) {
            val store = MemoryStore()
            store.item = record.encodeToByteArray()

            val error = assertThrows(PinAttemptStoreError.Malformed::class.java) { make(store).state() }

            assertNull(error.cause)
            assertEquals(false, error.toString().contains("secret"))
        }
    }

    @Test
    fun unknownKeysAndNullOptionalValuesAreAccepted() {
        val store = MemoryStore()
        store.item =
            """{"failures":2,"lockedUntil":null,"lockSeconds":null,"armedMonotonic":null,"armedBootCount":null,"other":"x"}"""
                .encodeToByteArray()

        assertEquals(PinAttemptState(failures = 2, lockedUntil = null), make(store).state())
    }

    @Test
    fun recordIsSavedUnderItsNamesWithTheIosKeys() {
        val store = MemoryStore()
        val clock = Clock()
        clock.current = clock.current.plusMillis(750)
        val tracker = make(store, clock)

        tracker.recordFailure()

        assertEquals(
            setOf("com.multithreadedllc.prayercards.microsoft.maui.essentials.preferences" to "confidential_pin_attempts"),
            store.names,
        )
        assertEquals(setOf("failures", "lockedUntil"), store.json().keys)
        assertEquals(1, store.json().getValue("failures").jsonPrimitive.int)
        assertEquals(JsonNull, store.json().getValue("lockedUntil"))

        tracker.fail(4)

        val record = store.json()
        assertEquals(
            setOf("failures", "lockedUntil", "lockSeconds", "armedMonotonic", "armedBootCount"),
            record.keys,
        )
        assertEquals(true, record.getValue("lockedUntil").jsonPrimitive.isString)
        assertEquals("2027-01-15T08:00:30Z", record.getValue("lockedUntil").jsonPrimitive.content)
        assertEquals(false, record.getValue("lockSeconds").jsonPrimitive.isString)
        assertEquals(30.0, record.getValue("lockSeconds").jsonPrimitive.double, 0.0)
        assertEquals(false, record.getValue("armedMonotonic").jsonPrimitive.isString)
        assertEquals(5_000.0, record.getValue("armedMonotonic").jsonPrimitive.double, 0.0)
        assertEquals(false, record.getValue("armedBootCount").jsonPrimitive.isString)
        assertEquals(7, record.getValue("armedBootCount").jsonPrimitive.int)
    }

    @Test
    fun lockoutEndsWhenClockPasses() {
        val clock = Clock()
        val (tracker, state) = locked(clock)

        clock.advance(31)

        assertNull(tracker.activeLockout(state))
    }

    @Test
    fun clockMovedBackwardsKeepsLockoutForMonotonicDuration() {
        val clock = Clock()
        val (tracker, state) = locked(clock)

        clock.current = clock.current.minusSeconds(3600)
        clock.uptime += 10

        assertEquals(clock.current.plusSeconds(20), tracker.activeLockout(state))
        clock.advance(21)
        assertNull(tracker.activeLockout(state))
    }

    @Test
    fun clockJumpedForwardPastLockoutKeepsItUntilUptimePasses() {
        val clock = Clock()
        val (tracker, state) = locked(clock)

        clock.current = clock.current.plusSeconds(3600)
        clock.uptime += 10

        assertEquals(clock.current.plusSeconds(20), tracker.activeLockout(state))
        clock.advance(21)
        assertNull(tracker.activeLockout(state))
    }

    @Test
    fun theTimeLeftStaysOnTheBootClockWhenTheTimeOfDayIsSetBackOrForward() {
        val clock = Clock()
        val (tracker, state) = locked(clock)
        val armed = clock.current

        clock.uptime += 10
        for (timeOfDay in listOf(armed.minusSeconds(86_400), armed.plusSeconds(31_536_000))) {
            clock.current = timeOfDay
            assertEquals(Duration.ofSeconds(20), tracker.lockoutTimeLeft(state))
        }

        clock.uptime += 21
        assertNull(tracker.lockoutTimeLeft(state))
    }

    @Test
    fun afterARestartAClockSetBackLeavesAtMostOneLockOfTimeLeft() {
        val clock = Clock()
        val (tracker, _) = locked(clock)
        clock.current = clock.current.plusSeconds(10)
        clock.uptime = 3.0
        clock.bootCount++
        assertEquals(Duration.ofSeconds(20), tracker.lockoutTimeLeft(tracker.state()))

        clock.current = clock.current.minusSeconds(86_400)
        assertEquals(Duration.ofSeconds(30), tracker.lockoutTimeLeft(tracker.state()))

        clock.advance(10)
        assertEquals(Duration.ofSeconds(20), tracker.lockoutTimeLeft(tracker.state()))
    }

    @Test
    fun rebootFallsBackToWallClock() {
        val clock = Clock()
        val (tracker, state) = locked(clock)

        clock.current = clock.current.plusSeconds(3600)
        clock.uptime = 3.0
        clock.bootCount++

        assertNull(tracker.activeLockout(state))
        clock.current = clock.current.minusSeconds(3590)
        assertEquals(state.lockedUntil, tracker.activeLockout(state))
    }

    @Test
    fun rebootThatPassesTheArmedUptimeDoesNotRestoreAnEndedLockout() {
        val clock = Clock()
        clock.uptime = 100.0
        val tracker = make(clock = clock)
        val state = tracker.fail(11)

        clock.current = clock.current.plusSeconds(86_400)
        clock.uptime = 200.0
        clock.bootCount++

        assertNull(tracker.activeLockout(state))
    }

    @Test
    fun rebootAfterTheClockRanAheadCapsTheEndAtTheLockLength() {
        val clock = Clock()
        val trueTime = clock.current
        clock.current = trueTime.plusSeconds(31_536_000)
        val (tracker, state) = locked(clock)

        clock.current = trueTime.plusSeconds(60)
        // Past the armed reading, so the boot count alone shows the restart.
        clock.uptime = 6_000.0
        clock.bootCount++

        assertEquals(clock.current.plusSeconds(30), tracker.activeLockout(state))
    }

    @Test
    fun `A clock corrected after arming ahead leaves uptime to end the lockout`() {
        val store = MemoryStore()
        val clock = Clock()
        val correct = clock.current
        clock.current = correct.plusSeconds(31_536_000)
        val tracker = make(store, clock)
        tracker.fail(5)

        clock.current = correct
        clock.advance(31)

        assertNull(tracker.activeLockout(tracker.state()))
        assertEquals(5, store.writes)
    }

    @Test
    fun `A restart re-arms a far end once`() {
        val store = MemoryStore()
        val clock = Clock()
        val correct = clock.current
        clock.current = correct.plusSeconds(31_536_000)
        repeat(5) { make(store, clock).recordFailure() }
        clock.current = correct
        clock.uptime = 3.0
        clock.bootCount++
        val rearmed = PinAttemptState(
            failures = 5,
            lockedUntil = correct.plusSeconds(30),
            lockSeconds = 30.0,
            armedMonotonic = 3.0,
            armedBootCount = 8,
        )

        assertEquals(rearmed, make(store, clock).state())
        assertEquals(rearmed, PinAttemptStore(store).read())

        store.writeFailure = IOException("full")
        val tracker = make(store, clock)
        clock.advance(10)
        assertEquals(clock.current.plusSeconds(20), tracker.activeLockout(tracker.state()))
        clock.advance(21)
        assertNull(tracker.activeLockout(tracker.state()))
    }

    @Test
    fun `The state is saved only to re-arm and throws when that fails`() {
        val store = MemoryStore()
        val clock = Clock()
        clock.uptime = 3.0
        val tracker = make(store, clock)
        val cause = IOException("full")
        store.writeFailure = cause
        assertEquals(PinAttemptState.cleared, tracker.state())

        val far = clock.current.plusSeconds(3600)
        val kept = listOf(
            PinAttemptState(failures = 1, lockedUntil = null),
            PinAttemptState(failures = 5, lockedUntil = far, armedMonotonic = 100.0, armedBootCount = 7),
            PinAttemptState(failures = 5, lockedUntil = far, lockSeconds = 30.0, armedBootCount = 7),
            PinAttemptState(
                failures = 5,
                lockedUntil = clock.current.plusSeconds(30),
                lockSeconds = 30.0,
                armedMonotonic = 100.0,
                armedBootCount = 7,
            ),
        )
        for (state in kept) {
            store.writeFailure = null
            PinAttemptStore(store).write(state)
            store.writeFailure = cause
            assertEquals(state, tracker.state())
        }

        clock.current = clock.current.minusSeconds(1)
        val saved = store.item
        val error = assertThrows(PinAttemptStoreError.Keychain::class.java) { tracker.state() }
        assertSame(cause, error.cause)
        assertSame(saved, store.item)
    }

    @Test
    fun aRecordWithoutABootCountCountsAsArmedBeforeARestart() {
        val store = MemoryStore()
        store.item =
            """{"failures":5,"lockedUntil":"2027-01-15T09:00:00Z","lockSeconds":30,"armedMonotonic":100}"""
                .encodeToByteArray()
        val clock = Clock()

        val state = make(store, clock).state()

        assertEquals(clock.current.plusSeconds(30), state.lockedUntil)
        assertEquals(7, state.armedBootCount)
    }

    @Test
    fun monotonicFieldsSurviveStoreRoundTrip() {
        val store = MemoryStore()
        val clock = Clock()
        repeat(5) { make(store, clock).recordFailure() }

        clock.current = clock.current.plusSeconds(3600)
        clock.uptime += 5
        val tracker = make(store, clock)

        assertEquals(clock.current.plusSeconds(25), tracker.activeLockout(tracker.state()))
    }

    @Test
    fun recordWithoutMonotonicFieldsUsesWallClockOnly() {
        val clock = Clock()
        val tracker = make(clock = clock)
        val until = clock.current.plusSeconds(30)
        val states = listOf(
            PinAttemptState(failures = 5, lockedUntil = until),
            // A lock length shorter than the time left, which a cap would cut.
            PinAttemptState(failures = 5, lockedUntil = until, lockSeconds = 10.0),
            PinAttemptState(failures = 5, lockedUntil = until, armedMonotonic = clock.uptime),
            PinAttemptState(failures = 5, lockedUntil = until, lockSeconds = 3600.0, armedMonotonic = clock.uptime),
        )

        states.forEach { assertEquals(until, tracker.activeLockout(it)) }
        clock.advance(31)
        states.forEach { assertNull(tracker.activeLockout(it)) }
    }
}
