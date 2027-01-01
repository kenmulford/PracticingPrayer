package com.multithreadedllc.prayercards.confidential

import androidx.biometric.BiometricPrompt
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome.Failed
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome.PasscodeNotSet
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome.Success
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val OPEN = R.string.show_confidential_cards
private val CHANGE = R.string.change_card_protection
private val UNLOCKED = R.string.confidential_cards_unlocked
private val LOCKED = R.string.confidential_cards_locked

private class CountingAuthenticator(
    private val outcome: DeviceOwnerAuthOutcome,
    private val delayMillis: Long = 0,
) : DeviceOwnerAuthenticating {
    val reasons = mutableListOf<Int>()
    val calls get() = reasons.size

    override suspend fun authenticate(reason: Int): DeviceOwnerAuthOutcome {
        reasons += reason
        delay(delayMillis)
        return outcome
    }
}

/** A prompt that stays open until the test answers it. */
private class OpenPrompt : DeviceOwnerAuthenticating {
    private var waiting = CompletableDeferred<DeviceOwnerAuthOutcome>()
    var calls = 0

    override suspend fun authenticate(reason: Int): DeviceOwnerAuthOutcome {
        calls++
        return waiting.await()
    }

    fun answer(outcome: DeviceOwnerAuthOutcome) {
        waiting.complete(outcome)
        waiting = CompletableDeferred()
    }
}

private class FakeHost(
    override val taskId: Int = 1,
    override var canShow: Boolean = true,
) : PromptHost {
    val shown = mutableListOf<String>()
    var hasScreenLock = true

    override fun showBiometricPrompt(reason: Int) {
        shown += "biometric prompt"
    }

    override fun showScreenLock(reason: Int): Boolean {
        if (hasScreenLock) shown += "screen lock"
        return hasScreenLock
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ConfidentialSessionTests {
    private val announcements = mutableListOf<Int>()

    private fun TestScope.session(authenticator: DeviceOwnerAuthenticating) =
        ConfidentialSession(authenticator, this) { announcements += it }

    @Test
    fun anUnlockWhoseCallerSpeaksItItselfAnnouncesNothing() = runTest {
        val session = session(CountingAuthenticator(Success))

        assertTrue(session.authenticate(OPEN, announces = false))

        assertTrue(session.isUnlocked.value)
        assertEquals(emptyList<Int>(), announcements)
    }

    @Test
    fun concurrentCallsShareOneAuthentication() = runTest {
        val authenticator = CountingAuthenticator(Success, delayMillis = 50)
        val session = session(authenticator)

        val first = async { session.authenticate(OPEN) }
        val second = async { session.authenticate(OPEN) }

        assertEquals(listOf(true, true), listOf(first.await(), second.await()))
        assertEquals(1, authenticator.calls)
        assertTrue(session.isUnlocked.value)
    }

    @Test
    fun aPromptThatAnswersAtOnceLeavesTheNextCallItsOwnPrompt() = runTest {
        val authenticator = CountingAuthenticator(Failed)
        val session = session(authenticator)

        assertFalse(session.authenticate(OPEN))
        assertFalse(session.authenticate(OPEN))
        assertFalse(session.verifyOwner(CHANGE))
        assertFalse(session.verifyOwner(CHANGE))

        assertEquals(4, authenticator.calls)
    }

    @Test
    fun aCallerThatGoesAwayCancelsOnlyItsOwnWait() = runTest {
        val prompt = OpenPrompt()
        val session = session(prompt)
        val gone = launch { session.authenticate(OPEN) }
        val waiting = async { session.authenticate(OPEN) }
        runCurrent()

        gone.cancelAndJoin()
        prompt.answer(Success)

        assertTrue(waiting.await())
        assertEquals(1, prompt.calls)
        assertTrue(session.isUnlocked.value)
    }

    @Test
    fun failedAuthenticationStaysLocked() = runTest {
        val session = session(CountingAuthenticator(Failed))

        assertFalse(session.authenticate(OPEN))
        assertFalse(session.isUnlocked.value)
        assertEquals(0, session.relockCount.value)
    }

    @Test
    fun passcodeNotSetWithoutFallbackStaysLocked() = runTest {
        val session = session(CountingAuthenticator(PasscodeNotSet))

        assertFalse(session.authenticate(OPEN))
        assertFalse(session.verifyOwner(CHANGE))
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun passcodeNotSetUsesPinFallback() = runTest {
        val session = session(CountingAuthenticator(PasscodeNotSet))
        session.pinFallback = { true }

        assertTrue(session.authenticate(OPEN))
        assertTrue(session.isUnlocked.value)
    }

    @Test
    fun verifyOwnerPromptsEvenWhenUnlocked() = runTest {
        val authenticator = CountingAuthenticator(Success)
        val session = session(authenticator)

        assertTrue(session.authenticate(OPEN))
        assertTrue(session.verifyOwner(CHANGE))

        assertEquals(listOf(OPEN, CHANGE), authenticator.reasons)
    }

    @Test
    fun concurrentOwnerChecksShareOnePrompt() = runTest {
        val authenticator = CountingAuthenticator(Success, delayMillis = 50)
        val session = session(authenticator)

        val first = async { session.verifyOwner(CHANGE) }
        val second = async { session.verifyOwner(CHANGE) }

        assertEquals(listOf(true, true), listOf(first.await(), second.await()))
        assertEquals(1, authenticator.calls)
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun verifyOwnerUsesPinFallbackWithoutPasscode() = runTest {
        val session = session(CountingAuthenticator(PasscodeNotSet))
        var asked = 0
        session.pinFallback = {
            asked++
            true
        }

        assertTrue(session.verifyOwner(CHANGE))

        assertEquals(1, asked)
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun aLoweringCardChangeRunsOnlyAfterTheCheckPasses() = runTest {
        listOf(Success to listOf(true), Failed to emptyList()).forEach { (outcome, expected) ->
            val authenticator = CountingAuthenticator(outcome)
            val changes = mutableListOf<Boolean>()

            session(authenticator).changeCard(lowering = true) { changes += it }?.join()

            assertEquals(expected, changes)
            assertEquals(listOf(CHANGE), authenticator.reasons)
        }
    }

    @Test
    fun aCardChangeThatLowersNothingRunsAtOnceAndAsksNothing() = runTest {
        val authenticator = CountingAuthenticator(Failed)
        val changes = mutableListOf<Boolean>()

        val job = session(authenticator).changeCard(lowering = false) { changes += it }

        assertEquals(null, job)
        assertEquals(listOf(false), changes)
        assertEquals(0, authenticator.calls)
    }

    @Test
    fun relockClearsUnlock() = runTest {
        val session = session(CountingAuthenticator(Success))

        assertTrue(session.authenticate(OPEN))
        session.relock()

        assertFalse(session.isUnlocked.value)
        assertEquals(listOf(UNLOCKED), announcements)
    }

    @Test
    fun everyLockIsCountedOneOfALockedSessionToo() = runTest {
        val session = session(CountingAuthenticator(Success))

        session.relock()
        assertTrue(session.authenticate(OPEN))
        session.relock()

        assertEquals(2, session.relockCount.value)
    }

    @Test
    fun unlockingWhileAlreadyUnlockedPromptsAndAnnouncesNothingAgain() = runTest {
        val authenticator = CountingAuthenticator(Success)
        val session = session(authenticator)

        assertTrue(session.authenticate(OPEN))
        assertTrue(session.authenticate(OPEN))
        assertEquals(1, authenticator.calls)
        assertTrue(session.verifyOwner(CHANGE))

        assertEquals(listOf(UNLOCKED), announcements)
    }

    @Test
    fun toggleAsksToUnlockAndThenLocksAndSaysSo() = runTest {
        val authenticator = CountingAuthenticator(Success)
        val session = session(authenticator)

        session.toggle()
        runCurrent()
        assertTrue(session.isUnlocked.value)
        assertEquals(listOf(OPEN), authenticator.reasons)

        session.toggle()

        assertFalse(session.isUnlocked.value)
        assertEquals(listOf(UNLOCKED, LOCKED), announcements)
    }

    @Test
    fun aRefusedOwnerCheckAnnouncesNothing() = runTest {
        // The passcodeNotSet case is a PIN screen closed without a PIN.
        listOf(Failed, PasscodeNotSet).forEach { outcome ->
            val session = session(CountingAuthenticator(outcome))
            session.pinFallback = { false }

            assertFalse(session.authenticate(OPEN))
            assertFalse(session.verifyOwner(CHANGE))
        }

        assertEquals(emptyList<Int>(), announcements)
    }

    @Test
    fun successAndFailedNeverCallPinFallback() = runTest {
        listOf(Success, Failed).forEach { outcome ->
            val session = session(CountingAuthenticator(outcome))
            var asked = 0
            session.pinFallback = {
                asked++
                true
            }

            session.authenticate(OPEN)

            assertEquals(0, asked)
        }
    }

    @Test
    fun aStopLocksAtOnceAndAnnouncesNothing() = runTest {
        val session = session(CountingAuthenticator(Success))
        assertTrue(session.authenticate(OPEN))

        session.appStopped()

        assertFalse(session.isUnlocked.value)
        assertEquals(1, session.relockCount.value)
        assertEquals(listOf(UNLOCKED), announcements)
    }

    @Test
    fun aStopDuringAPromptWaitsAndAReturnBeforeItsEndUnlocks() = runTest {
        val prompt = OpenPrompt()
        val session = session(prompt)
        val answer = async { session.authenticate(OPEN) }
        runCurrent()

        session.appStopped()
        assertEquals(0, session.relockCount.value)
        session.appStarted()
        prompt.answer(Success)

        assertTrue(answer.await())
        assertTrue(session.isUnlocked.value)
        assertEquals(0, session.relockCount.value)
    }

    @Test
    fun aPromptThatEndsWithTheAppStoppedAnswersFalseAndLocks() = runTest {
        val prompt = OpenPrompt()
        val session = session(prompt)
        val answer = async { session.authenticate(OPEN) }
        runCurrent()

        session.appStopped()
        prompt.answer(Success)

        assertFalse(answer.await())
        assertFalse(session.isUnlocked.value)
        assertEquals(1, session.relockCount.value)
        assertEquals(emptyList<Int>(), announcements)
    }

    @Test
    fun anOwnerCheckThatEndsWithTheAppStoppedAnswersFalseAndTheSessionLocks() = runTest {
        val prompt = OpenPrompt()
        val session = session(prompt)
        val unlock = async { session.authenticate(OPEN) }
        runCurrent()
        prompt.answer(Success)
        assertTrue(unlock.await())
        val answer = async { session.verifyOwner(CHANGE) }
        runCurrent()

        session.appStopped()
        assertTrue(session.isUnlocked.value)
        prompt.answer(Success)

        assertFalse(answer.await())
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun aFailureAfterAStopLocks() = runTest {
        val prompt = OpenPrompt()
        val session = session(prompt)
        val unlock = async { session.authenticate(OPEN) }
        runCurrent()
        prompt.answer(Success)
        assertTrue(unlock.await())
        val answer = async { session.verifyOwner(CHANGE) }
        runCurrent()

        // The order a result held for the activity's return arrives in.
        session.appStopped()
        session.appStarted()
        prompt.answer(Failed)

        assertFalse(answer.await())
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun aStopDuringThePinLocksAtOnceAndThePinThenAnswersFalse() = runTest {
        val session = session(CountingAuthenticator(PasscodeNotSet))
        val pin = CompletableDeferred<Boolean>()
        session.pinFallback = { pin.await() }
        val answer = async { session.authenticate(OPEN) }
        runCurrent()

        session.appStopped()
        assertEquals(1, session.relockCount.value)
        pin.complete(true)

        assertFalse(answer.await())
        assertFalse(session.isUnlocked.value)
    }

    @Test
    fun aScreenThatTurnsOffLocksAlsoWhileAPromptIsOpen() = runTest {
        val prompt = OpenPrompt()
        val session = session(prompt)
        val unlock = async { session.authenticate(OPEN) }
        runCurrent()
        prompt.answer(Success)
        assertTrue(unlock.await())
        val answer = async { session.verifyOwner(CHANGE) }
        runCurrent()

        session.screenTurnedOff()

        assertFalse(session.isUnlocked.value)
        assertEquals(1, session.relockCount.value)
        prompt.answer(Failed)
        assertFalse(answer.await())
    }

    @Test
    fun fromApi28ThePromptIsTheBiometricPrompt() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { true }, apiLevel = 28)
        val host = FakeHost()
        authenticator.attach(host)

        val answer = async { authenticator.authenticate(OPEN) }
        runCurrent()
        authenticator.onPromptSucceeded()

        assertEquals(Success, answer.await())
        assertEquals(listOf("biometric prompt"), host.shown)
    }

    @Test
    fun belowApi28ThePromptIsTheScreenLockScreen() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { true }, apiLevel = 27)
        val host = FakeHost()
        authenticator.attach(host)

        listOf(true to Success, false to Failed).forEach { (passed, expected) ->
            val answer = async { authenticator.authenticate(OPEN) }
            runCurrent()
            authenticator.onScreenLockResult(passed)

            assertEquals(expected, answer.await())
        }

        assertEquals(listOf("screen lock", "screen lock"), host.shown)
        assertFalse(authenticator.usesBiometricPrompt)
    }

    @Test
    fun aDeviceWithNoScreenLockHasNoPasscodeAndShowsNothing() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { false }, apiLevel = 36)
        val host = FakeHost()
        authenticator.attach(host)

        assertEquals(PasscodeNotSet, authenticator.authenticate(OPEN))
        assertEquals(emptyList<String>(), host.shown)
    }

    @Test
    fun aScreenLockScreenThatCannotBeMadeHasNoPasscode() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { true }, apiLevel = 27)
        authenticator.attach(FakeHost().apply { hasScreenLock = false })

        assertEquals(PasscodeNotSet, authenticator.authenticate(OPEN))
    }

    @Test
    fun onlyAMissingCredentialAmongThePromptsErrorsMeansNoPasscode() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { true }, apiLevel = 36)
        authenticator.attach(FakeHost())
        val errors = listOf(
            BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL to PasscodeNotSet,
            BiometricPrompt.ERROR_USER_CANCELED to Failed,
            BiometricPrompt.ERROR_LOCKOUT to Failed,
            BiometricPrompt.ERROR_LOCKOUT_PERMANENT to Failed,
            BiometricPrompt.ERROR_CANCELED to Failed,
        )

        errors.forEach { (code, expected) ->
            val answer = async { authenticator.authenticate(OPEN) }
            runCurrent()
            authenticator.onPromptError(code)

            assertEquals(expected, answer.await())
        }
    }

    @Test
    fun withNoActivityThatCanShowAPromptTheAnswerIsFailedAndALaterCallPrompts() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { true }, apiLevel = 36)
        assertEquals(Failed, authenticator.authenticate(OPEN))

        val host = FakeHost(canShow = false)
        authenticator.attach(host)
        assertEquals(Failed, authenticator.authenticate(OPEN))
        assertEquals(emptyList<String>(), host.shown)

        host.canShow = true
        val answer = async { authenticator.authenticate(OPEN) }
        runCurrent()
        authenticator.onPromptSucceeded()
        assertEquals(Success, answer.await())
    }

    @Test
    fun aFinishedActivityEndsItsPromptAndALaterCallPromptsAgain() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { true }, apiLevel = 36)
        val host = FakeHost()
        authenticator.attach(host)
        val answer = async { authenticator.authenticate(OPEN) }
        runCurrent()

        authenticator.detach(host, isFinishing = true, isChangingConfigurations = false)

        assertEquals(Failed, answer.await())
        val next = FakeHost(taskId = 2)
        authenticator.attach(next)
        val again = async { authenticator.authenticate(OPEN) }
        runCurrent()
        authenticator.onPromptSucceeded()
        assertEquals(Success, again.await())
        assertEquals(listOf("biometric prompt"), next.shown)
    }

    @Test
    fun aPromptOpenAcrossARecreationStillAnswersItsCaller() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { true }, apiLevel = 36)
        val before = FakeHost()
        authenticator.attach(before)
        val answer = async { authenticator.authenticate(OPEN) }
        runCurrent()

        authenticator.detach(before, isFinishing = false, isChangingConfigurations = true)
        authenticator.attach(FakeHost())
        authenticator.onPromptSucceeded()

        assertEquals(Success, answer.await())
    }

    @Test
    fun aDestroyedActivityThatIsNotRebuiltAtOnceEndsItsBiometricPrompt() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { true }, apiLevel = 36)
        val host = FakeHost()
        authenticator.attach(host)
        val answer = async { authenticator.authenticate(OPEN) }
        runCurrent()

        authenticator.detach(host, isFinishing = false, isChangingConfigurations = false)
        runCurrent()

        assertTrue(answer.isCompleted)
        assertEquals(Failed, answer.await())
    }

    @Test
    fun aDestroyedActivityKeepsTheScreenLockRequestWhoseResultIsDeliveredAgain() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { true }, apiLevel = 27)
        val host = FakeHost()
        authenticator.attach(host)
        val answer = async { authenticator.authenticate(OPEN) }
        runCurrent()

        authenticator.detach(host, isFinishing = false, isChangingConfigurations = false)
        authenticator.attach(FakeHost())
        authenticator.onScreenLockResult(true)

        assertEquals(Success, answer.await())
    }

    @Test
    fun onePromptShowsAtATime() = runTest {
        val authenticator = SystemDeviceOwnerAuthenticator(isDeviceSecure = { true }, apiLevel = 36)
        val host = FakeHost()
        authenticator.attach(host)

        val first = async { authenticator.authenticate(OPEN) }
        val second = async { authenticator.authenticate(CHANGE) }
        runCurrent()
        assertEquals(1, host.shown.size)

        authenticator.onPromptSucceeded()
        runCurrent()
        assertEquals(2, host.shown.size)
        authenticator.onPromptError(BiometricPrompt.ERROR_USER_CANCELED)

        assertEquals(Success, first.await())
        assertEquals(Failed, second.await())
    }
}
