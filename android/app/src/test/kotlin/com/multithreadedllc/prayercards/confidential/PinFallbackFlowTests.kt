package com.multithreadedllc.prayercards.confidential

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.PinFallbackFlow.Message
import com.multithreadedllc.prayercards.confidential.PinFallbackFlow.Sheet
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptStore
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptTracker
import com.multithreadedllc.prayercards.prayerkit.confidential.PinHasher
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord as PrayerKitPinRecord
import com.multithreadedllc.prayercards.prayerkit.confidential.SecItemResult
import com.multithreadedllc.prayercards.prayerkit.confidential.SecItemStore
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class MemorySecItemStore : SecItemStore {
    val items = mutableMapOf<String, ByteArray>()

    /** Every call fails while set. */
    var isFailing = false

    /** Every call for this account fails while set. */
    var unreadable: String? = null

    /** What is stored, to compare before and after. */
    fun contents() = items.mapValues { it.value.decodeToString() }

    private fun failure(account: String) =
        SecItemResult.Failed(IllegalStateException("No storage")).takeIf { isFailing || unreadable == account }

    override fun copyData(service: String, account: String): SecItemResult =
        failure(account) ?: items[account]?.let { SecItemResult.Found(it) } ?: SecItemResult.NotFound

    override fun update(service: String, account: String, data: ByteArray): SecItemResult =
        failure(account) ?: if (account !in items) SecItemResult.NotFound else add(service, account, data)

    override fun add(service: String, account: String, data: ByteArray): SecItemResult =
        failure(account) ?: SecItemResult.Found(null).also { items[account] = data }
}

private class Harness(
    scope: TestScope,
    existingPin: String? = null,
    val store: MemorySecItemStore = MemorySecItemStore(),
) {
    var now: Instant = Instant.ofEpochSecond(1_800_000_000)
    var uptime = 100.0
    var bootCount = 1
    val record = PrayerKitPinRecord(store)
    val tracker = PinAttemptTracker(
        PinAttemptStore(store),
        monotonic = { uptime },
        bootCount = { bootCount },
        now = { now },
    )

    /** What a screen reader was told, in order. */
    val spoken = mutableListOf<String>()

    @OptIn(ExperimentalCoroutinesApi::class)
    val flow = PinFallbackFlow(
        record,
        tracker,
        scope,
        words = { id, values -> words(id, *values.toTypedArray()) },
        ioDispatcher = StandardTestDispatcher(scope.testScheduler),
        announce = { spoken += it },
    )

    init {
        existingPin?.let { record.write(PinHasher.hash(it)) }
    }

    fun failures() = tracker.state().failures
}

private const val RIGHT = "123456"
private const val WRONG = "000000"

private fun words(id: Int, vararg values: Any) = "$id${values.toList()}"

private val COULDNT_VERIFY = words(R.string.couldnt_verify_pin)
private val MISMATCH = words(R.string.pins_dont_match)
private val TOO_MANY = words(R.string.too_many_attempts)

private fun incorrect(attemptsLeft: Int) = words(R.string.incorrect_pin, attemptsLeft)

@OptIn(ExperimentalCoroutinesApi::class)
class PinFallbackFlowTests {
    /** A request whose screen is up. */
    private fun TestScope.start(h: Harness) = async { h.flow.run() }.also { advanceUntilIdle() }

    private fun TestScope.submit(h: Harness, pin: String) {
        h.flow.submit(pin)
        advanceUntilIdle()
    }

    private fun TestScope.save(h: Harness, pin: String) {
        h.flow.save(pin)
        advanceUntilIdle()
    }

    @Test
    fun noRecordPresentsSetPin() = runTest {
        val h = Harness(this)
        val answer = start(h)

        assertEquals(Sheet.SetPin, h.flow.sheet)
        assertNull(h.flow.message)

        h.flow.cancel()
        assertFalse(answer.await())
        assertNull(h.flow.sheet)
    }

    @Test
    fun existingRecordPresentsEnterPin() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)

        assertEquals(Sheet.EnterPin, h.flow.sheet)
        assertNull(h.flow.message)

        h.flow.cancel()
        answer.await()
    }

    @Test
    fun saveWritesVerifiableRecordAndUnlocks() = runTest {
        val h = Harness(this)
        val answer = start(h)

        save(h, "654321")

        assertTrue(answer.await())
        assertTrue(PinHasher.verify("654321", h.record.read()))
        assertFalse("the PIN is stored as a salted hash", "654321" in checkNotNull(h.record.read()))
        assertNull(h.flow.sheet)
        assertFalse(h.flow.isSaving)
    }

    @Test
    fun aRunningSaveIsMarkedAndASecondOneIsIgnored() = runTest {
        val h = Harness(this)
        val answer = start(h)

        h.flow.save("654321")
        assertTrue(h.flow.isSaving)
        h.flow.save("111111")
        advanceUntilIdle()

        assertTrue(answer.await())
        assertTrue(PinHasher.verify("654321", h.record.read()))
    }

    @Test
    fun correctPinUnlocksAndClearsFailures() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)

        submit(h, WRONG)
        assertEquals(1, h.failures())
        submit(h, RIGHT)

        assertTrue(answer.await())
        assertEquals(0, h.failures())
        assertNull(h.flow.sheet)
    }

    @Test
    fun wrongPinShowsFourAttemptsLeft() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)
        h.flow.entry.setTextAndPlaceCursorAtEnd(WRONG)

        submit(h, WRONG)

        assertEquals(Message.Incorrect(attemptsLeft = 4), h.flow.message)
        assertEquals(Sheet.EnterPin, h.flow.sheet)
        assertEquals("", h.flow.entry.text.toString())
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun theNextCheckClearsTheMessage() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)
        submit(h, WRONG)

        h.flow.submit(WRONG)

        assertNull(h.flow.message)
        advanceUntilIdle()
        assertEquals(Message.Incorrect(attemptsLeft = 3), h.flow.message)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun fifthWrongPinLocksAndRefusesSubmit() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)

        repeat(5) { submit(h, WRONG) }

        assertEquals(Duration.ofSeconds(30), h.flow.lockoutTimeLeft)
        assertNull(h.flow.message)
        h.flow.entry.setTextAndPlaceCursorAtEnd(RIGHT)
        submit(h, RIGHT)
        assertEquals(5, h.failures())
        assertEquals(Sheet.EnterPin, h.flow.sheet)
        assertEquals("", h.flow.entry.text.toString())
        h.flow.cancel()
        assertFalse(answer.await())
    }

    @Test
    fun anEndedLockoutIsClearedAndTheNextWrongPinLocksTwiceAsLong() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)
        repeat(5) { submit(h, WRONG) }
        h.now = h.now.plusSeconds(31)
        h.uptime += 31

        h.flow.refreshLockout()

        assertNull(h.flow.lockoutTimeLeft)
        submit(h, WRONG)
        assertEquals(Duration.ofSeconds(60), h.flow.lockoutTimeLeft)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun theTimeLeftStaysOnTheBootClockWhenTheTimeOfDayIsSetBackOrForward() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val first = start(h)
        repeat(5) { submit(h, WRONG) }

        h.now = h.now.minusSeconds(86_400)
        h.uptime += 10
        h.flow.refreshLockout()
        assertEquals(Duration.ofSeconds(20), h.flow.lockoutTimeLeft)

        h.now = h.now.plusSeconds(31_536_000)
        h.uptime += 5
        h.flow.refreshLockout()
        assertEquals(Duration.ofSeconds(15), h.flow.lockoutTimeLeft)

        h.flow.cancel()
        first.await()
        h.now = h.now.minusSeconds(31_536_000)
        val second = start(h)
        assertEquals(Duration.ofSeconds(15), h.flow.lockoutTimeLeft)
        h.flow.cancel()
        second.await()
    }

    @Test
    fun afterARestartAClockSetBackLeavesAtMostOneLockOfTimeLeft() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val first = start(h)
        repeat(5) { submit(h, WRONG) }
        h.flow.cancel()
        first.await()
        h.now = h.now.plusSeconds(10)
        h.uptime = 3.0
        h.bootCount++
        val second = start(h)
        assertEquals(Duration.ofSeconds(20), h.flow.lockoutTimeLeft)

        h.now = h.now.minusSeconds(86_400)
        h.flow.refreshLockout()
        assertEquals(Duration.ofSeconds(30), h.flow.lockoutTimeLeft)

        h.now = h.now.plusSeconds(10)
        h.uptime += 10
        h.flow.refreshLockout()
        assertEquals(Duration.ofSeconds(20), h.flow.lockoutTimeLeft)
        h.flow.cancel()
        second.await()
    }

    @Test
    fun aLockoutThatCouldNotBeReadAgainStillRefusesTheRightPin() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)
        repeat(5) { submit(h, WRONG) }
        h.spoken.clear()
        h.store.isFailing = true

        h.flow.refreshLockout()

        assertNull(h.flow.lockoutTimeLeft)
        assertEquals(Message.VerifyFailed, h.flow.message)
        assertEquals(listOf(COULDNT_VERIFY), h.spoken)
        h.store.isFailing = false
        submit(h, RIGHT)
        assertEquals(Duration.ofSeconds(30), h.flow.lockoutTimeLeft)
        assertTrue(answer.isActive)
        h.flow.cancel()
        assertFalse(answer.await())
    }

    @Test
    fun aNewFlowOverTheSameStoreOpensLockedWithTheTimeThatRemains() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val first = start(h)
        repeat(5) { submit(h, WRONG) }
        h.flow.cancel()
        first.await()

        val restarted = Harness(this, store = h.store)
        restarted.now = h.now.plusSeconds(10)
        restarted.uptime = h.uptime + 10
        val answer = start(restarted)

        assertEquals(Sheet.EnterPin, restarted.flow.sheet)
        assertEquals(Duration.ofSeconds(20), restarted.flow.lockoutTimeLeft)
        assertNull(restarted.flow.message)
        restarted.flow.cancel()
        answer.await()
    }

    @Test
    fun concurrentSubmitsRecordOneAttempt() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)

        h.flow.submit(WRONG)
        h.flow.submit(WRONG)
        advanceUntilIdle()

        assertEquals(1, h.failures())
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun cancelLeavesRecordAndCount() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val before = h.record.read()
        val answer = start(h)
        submit(h, WRONG)

        h.flow.cancel()

        assertFalse(answer.await())
        assertEquals(before, h.record.read())
        assertEquals(1, h.failures())
        assertNull(h.flow.message)
    }

    @Test
    fun aCheckRunningWhenTheScreenClosesStillCountsAndAnswersNoLaterRequest() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val first = start(h)

        h.flow.submit(WRONG)
        h.flow.cancel()
        val second = start(h)

        assertFalse(first.await())
        assertEquals(1, h.failures())
        assertNull(h.flow.message)

        h.flow.submit(RIGHT)
        h.flow.cancel()
        val third = start(h)

        assertFalse(second.await())
        assertTrue(third.isActive)
        assertEquals(Sheet.EnterPin, h.flow.sheet)
        h.flow.cancel()
        third.await()
    }

    @Test
    fun aSaveStillHashingWhenTheScreenClosesStoresNothing() = runTest {
        val h = Harness(this)
        val answer = start(h)

        h.flow.save(RIGHT)
        h.flow.cancel()
        advanceUntilIdle()

        assertFalse(answer.await())
        assertNull(h.record.read())
    }

    @Test
    fun aSecondRequestAnswersNoAndLeavesTheScreen() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)
        h.flow.entry.setTextAndPlaceCursorAtEnd("12")

        assertFalse(h.flow.run())

        assertTrue(answer.isActive)
        assertEquals(Sheet.EnterPin, h.flow.sheet)
        assertEquals("12", h.flow.entry.text.toString())
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun aCancelledWaitLeavesTheFlowFreeForTheNextRequest() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val gone = start(h)

        gone.cancel()
        advanceUntilIdle()

        assertNull(h.flow.sheet)
        val answer = start(h)
        assertEquals(Sheet.EnterPin, h.flow.sheet)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun theTypedTextIsEmptiedWhenARequestEnds() = runTest {
        val h = Harness(this)
        val answer = start(h)
        val fields = listOf(h.flow.pin, h.flow.confirmPin, h.flow.entry)
        fields.forEach { it.setTextAndPlaceCursorAtEnd(RIGHT) }

        h.flow.cancel()

        answer.await()
        assertEquals(listOf("", "", ""), fields.map { it.text.toString() })
    }

    @Test
    fun storageFailureShowsVerifyFailed() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)
        h.store.isFailing = true
        h.flow.entry.setTextAndPlaceCursorAtEnd(RIGHT)

        submit(h, RIGHT)

        assertEquals(Message.VerifyFailed, h.flow.message)
        assertEquals(Sheet.EnterPin, h.flow.sheet)
        assertEquals("", h.flow.entry.text.toString())
        assertTrue(answer.isActive)
        h.store.isFailing = false
        assertEquals(0, h.failures())
        h.flow.cancel()
        assertFalse(answer.await())
    }

    @Test
    fun readFailureOnStartShowsEnterPinWithVerifyFailed() = runTest {
        val h = Harness(this)
        h.store.isFailing = true

        val answer = start(h)

        assertEquals(Sheet.EnterPin, h.flow.sheet)
        assertEquals(Message.VerifyFailed, h.flow.message)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun anUnreadableRecordStoresNothingAnswersNoYesAndLaterUnlocksWithItsPin() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val stored = h.store.contents()
        h.store.unreadable = PrayerKitPinRecord.account
        val first = start(h)

        assertEquals(Sheet.EnterPin, h.flow.sheet)
        assertEquals(Message.VerifyFailed, h.flow.message)
        submit(h, RIGHT)
        submit(h, WRONG)
        save(h, "999999")

        assertEquals(Message.VerifyFailed, h.flow.message)
        assertEquals(stored, h.store.contents())
        assertTrue(first.isActive)
        h.flow.cancel()
        assertFalse(first.await())

        h.store.unreadable = null
        val second = start(h)
        assertNull(h.flow.message)
        submit(h, RIGHT)
        assertTrue(second.await())
    }

    @Test
    fun anUnreadableAttemptStateShowsVerifyFailedOnSetPinWithNoRecord() = runTest {
        val h = Harness(this)
        h.store.unreadable = PinAttemptStore.account

        val answer = start(h)

        assertEquals(Sheet.SetPin, h.flow.sheet)
        assertEquals(Message.VerifyFailed, h.flow.message)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun saveFailureKeepsSheet() = runTest {
        val h = Harness(this)
        val answer = start(h)
        h.store.isFailing = true

        save(h, RIGHT)

        assertEquals(Sheet.SetPin, h.flow.sheet)
        assertEquals(Message.VerifyFailed, h.flow.message)
        assertFalse(h.flow.isSaving)
        assertTrue(answer.isActive)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun eachWrongPinIsSpokenWithTheCountThatIsLeft() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)

        submit(h, WRONG)
        submit(h, WRONG)

        assertEquals(listOf(incorrect(4), incorrect(3)), h.spoken)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun aFailedCheckIsSpokenEachTimeInTheSameWords() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)
        h.store.isFailing = true

        submit(h, RIGHT)
        submit(h, RIGHT)

        assertEquals(listOf(COULDNT_VERIFY, COULDNT_VERIFY), h.spoken)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun aFailedSaveIsSpoken() = runTest {
        val h = Harness(this)
        val answer = start(h)
        h.store.isFailing = true

        save(h, RIGHT)
        save(h, RIGHT)

        assertEquals(listOf(COULDNT_VERIFY, COULDNT_VERIFY), h.spoken)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun theWrongPinThatStartsALockoutSaysTooManyAttemptsOnce() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)

        repeat(5) { submit(h, WRONG) }
        submit(h, RIGHT)

        assertEquals(listOf(incorrect(4), incorrect(3), incorrect(2), incorrect(1), TOO_MANY), h.spoken)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun aScreenThatOpensLockedSpeaksNothing() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val first = start(h)
        repeat(5) { submit(h, WRONG) }
        h.flow.cancel()
        first.await()
        h.spoken.clear()

        val second = start(h)
        h.flow.announceOpening()

        assertEquals(emptyList<String>(), h.spoken)
        h.flow.cancel()
        second.await()
    }

    @Test
    fun theMessageAScreenOpensWithIsSpokenOnceForEachRequest() = runTest {
        val h = Harness(this)
        h.store.isFailing = true
        val first = start(h)

        assertEquals("the screen is not up yet", emptyList<String>(), h.spoken)
        h.flow.announceOpening()
        // As a rebuilt screen does.
        h.flow.announceOpening()

        assertEquals(listOf(COULDNT_VERIFY), h.spoken)
        h.flow.cancel()
        first.await()

        val second = start(h)
        h.flow.announceOpening()

        assertEquals(listOf(COULDNT_VERIFY, COULDNT_VERIFY), h.spoken)
        h.flow.cancel()
        second.await()
    }

    @Test
    fun aCheckBeforeTheScreenIsUpLeavesNoOpeningMessageToSpeak() = runTest {
        val h = Harness(this)
        h.store.isFailing = true
        val answer = start(h)

        submit(h, RIGHT)
        h.flow.announceOpening()

        assertEquals(listOf(COULDNT_VERIFY), h.spoken)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun aLockoutThatCannotBeReadAgainIsSpoken() = runTest {
        val h = Harness(this, existingPin = RIGHT)
        val answer = start(h)
        h.store.isFailing = true

        h.flow.refreshLockout()

        assertEquals(listOf(COULDNT_VERIFY), h.spoken)
        h.flow.cancel()
        answer.await()
    }

    @Test
    fun eachNewMismatchIsSpokenOnce() = runTest {
        val h = Harness(this)
        val first = start(h)

        h.flow.noteMismatch(true)
        // As a rebuilt screen does.
        h.flow.noteMismatch(true)
        assertEquals(listOf(MISMATCH), h.spoken)
        h.flow.noteMismatch(false)
        h.flow.noteMismatch(true)
        assertEquals(listOf(MISMATCH, MISMATCH), h.spoken)

        h.flow.cancel()
        first.await()
        val second = start(h)
        h.flow.noteMismatch(true)

        assertEquals(listOf(MISMATCH, MISMATCH, MISMATCH), h.spoken)
        h.flow.cancel()
        second.await()
    }

    @Test
    fun theFooterReadsTheRuleOrTheMismatch() {
        val rule = R.string.choose_pin_message

        assertEquals(rule, PinFallbackFlow.footer("", "", message = null))
        assertEquals(rule, PinFallbackFlow.footer(RIGHT, "123", message = null))
        assertEquals(R.string.pins_dont_match, PinFallbackFlow.footer(RIGHT, "123457", message = null))
        assertEquals(rule, PinFallbackFlow.footer(RIGHT, RIGHT, message = null))
    }

    @Test
    fun theFooterReadsTheSaveFailureUnlessThePinsMismatch() {
        val failed = R.string.couldnt_verify_pin

        assertEquals(failed, PinFallbackFlow.footer(RIGHT, RIGHT, Message.VerifyFailed))
        assertEquals(R.string.pins_dont_match, PinFallbackFlow.footer(RIGHT, "123457", Message.VerifyFailed))
        assertEquals(failed, PinFallbackFlow.footer(RIGHT, "123", Message.VerifyFailed))
    }

    @Test
    fun validation() {
        assertTrue(PinFallbackFlow.canSave(RIGHT, RIGHT))
        assertFalse(PinFallbackFlow.canSave("12345", "12345"))
        assertFalse(PinFallbackFlow.canSave(RIGHT, "123457"))
        assertTrue(PinFallbackFlow.isMismatch(RIGHT, "123457"))
        assertFalse(PinFallbackFlow.isMismatch(RIGHT, "12345"))
        assertFalse(PinFallbackFlow.isMismatch(RIGHT, RIGHT))
        assertEquals(RIGHT, PinFallbackFlow.sanitized("12a34567"))
        assertEquals("only the digits 0 to 9", "12", PinFallbackFlow.sanitized("\u0661 1-\uFF132"))
    }

    @Test
    fun theCountdownReadsInMinutesAndSeconds() {
        assertEquals("0:30", countdownText(30))
        assertEquals("1:05", countdownText(65))
        assertEquals("30:00", countdownText(1800))
    }
}
