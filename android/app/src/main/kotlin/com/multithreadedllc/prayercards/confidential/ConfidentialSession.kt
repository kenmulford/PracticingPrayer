package com.multithreadedllc.prayercards.confidential

import androidx.annotation.StringRes
import com.multithreadedllc.prayercards.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Whether protected content shows, which every protected screen reads. It is locked at every launch.
 * Use on the main thread, which [scope] dispatches to.
 */
class ConfidentialSession(
    private val authenticator: DeviceOwnerAuthenticating,
    private val scope: CoroutineScope,
    private val announce: (message: Int) -> Unit,
) {
    private val mutableIsUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = mutableIsUnlocked.asStateFlow()

    private val mutableRelockCount = MutableStateFlow(0)

    /** Counts every lock, one of an already locked session too, which changes nothing else. */
    val relockCount: StateFlow<Int> = mutableRelockCount.asStateFlow()

    /** Handles [DeviceOwnerAuthOutcome.PasscodeNotSet]; the PIN flow installs it. */
    var pinFallback: (suspend () -> Boolean)? = null

    private var inFlight: Deferred<Boolean>? = null
    private var verifyInFlight: Deferred<Boolean>? = null

    private var isAppStopped = false
    private var openPrompts = 0
    private var stoppedWhilePrompting = false

    /**
     * True for what was read unlocked once the session has locked. A lock drops it from the screen, and a
     * read that returns late with it is discarded.
     */
    fun isOutdated(isReadUnlocked: Boolean): Boolean = isReadUnlocked && !isUnlocked.value

    /** A caller whose own window covers the session's announcement passes [announces] false and says it. */
    suspend fun authenticate(@StringRes reason: Int, announces: Boolean = true): Boolean {
        if (mutableIsUnlocked.value) return true
        inFlight?.let { return it.await() }
        // Stored before it starts, because a prompt that answers without suspending would otherwise
        // be cleared before it is stored, and then never cleared.
        val request = scope.async(start = CoroutineStart.LAZY) {
            val passed = try {
                // Never unlocked behind a stopped app, whoever opens it next.
                evaluate(reason) && !isAppStopped
            } finally {
                inFlight = null
            }
            if (passed) unlock(announces)
            passed
        }
        inFlight = request
        return request.await()
    }

    /**
     * Always prompts, even when unlocked: lowering protection or deleting a protected collection needs a
     * fresh owner check. It does not change the lock state, and a check that ends behind a stopped app
     * does not pass.
     */
    suspend fun verifyOwner(@StringRes reason: Int): Boolean {
        verifyInFlight?.let { return it.await() }
        val request = scope.async(start = CoroutineStart.LAZY) {
            try {
                evaluate(reason) && !isAppStopped
            } finally {
                verifyInFlight = null
            }
        }
        verifyInFlight = request
        return request.await()
    }

    /**
     * Runs a card change at once when it lowers no protection, and otherwise only after the owner check
     * passes.
     */
    fun changeCard(lowering: Boolean, change: (ownerVerified: Boolean) -> Unit): Job? {
        if (!lowering) {
            change(false)
            return null
        }
        return scope.launch {
            if (verifyOwner(R.string.change_card_protection)) change(true)
        }
    }

    fun toggle() {
        if (mutableIsUnlocked.value) {
            relock()
            // Not in relock(), which also runs when the app is stopped.
            announce(R.string.confidential_cards_locked)
        } else {
            scope.launch { authenticate(R.string.show_confidential_cards) }
        }
    }

    fun relock() {
        mutableIsUnlocked.value = false
        mutableRelockCount.update { it + 1 }
    }

    /** A stop while the system's prompt is open waits for its end, because the prompt can cause one. */
    fun appStopped() {
        isAppStopped = true
        if (openPrompts == 0) relock() else stoppedWhilePrompting = true
    }

    fun appStarted() {
        isAppStopped = false
    }

    fun screenTurnedOff() = relock()

    private fun unlock(announces: Boolean) {
        if (mutableIsUnlocked.value) return
        mutableIsUnlocked.value = true
        if (announces) announce(R.string.confidential_cards_unlocked)
    }

    private suspend fun evaluate(@StringRes reason: Int): Boolean = when (prompt(reason)) {
        DeviceOwnerAuthOutcome.Success -> true
        DeviceOwnerAuthOutcome.Failed -> false
        DeviceOwnerAuthOutcome.PasscodeNotSet -> pinFallback?.invoke() ?: false
    }

    // Only the system's prompt holds a stop back, so one during `pinFallback` locks at once.
    private suspend fun prompt(@StringRes reason: Int): DeviceOwnerAuthOutcome {
        var outcome: DeviceOwnerAuthOutcome? = null
        openPrompts++
        try {
            return authenticator.authenticate(reason).also { outcome = it }
        } finally {
            openPrompts--
            // `androidx.biometric` holds a result until the activity is started again, so a stop with
            // no success behind it is remembered past the return.
            val wasLeft = stoppedWhilePrompting && outcome != DeviceOwnerAuthOutcome.Success
            if (openPrompts == 0) stoppedWhilePrompting = false
            if (isAppStopped || wasLeft) relock()
        }
    }
}
