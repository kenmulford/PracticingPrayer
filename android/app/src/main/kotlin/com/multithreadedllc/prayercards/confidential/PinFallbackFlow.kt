package com.multithreadedllc.prayercards.confidential

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.empty
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptTracker
import com.multithreadedllc.prayercards.prayerkit.confidential.PinHasher
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord as PrayerKitPinRecord
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val PIN_LENGTH = 6

/**
 * The PIN screens' state machine, which runs when the device has no screen lock to ask for, ported from the
 * iOS PinFallbackFlow. Use on the main thread, which [scope] dispatches to.
 */
internal class PinFallbackFlow(
    private val record: PrayerKitPinRecord,
    private val tracker: PinAttemptTracker,
    /** Outlives every screen, so that a rotation cancels no check before it records a wrong PIN. */
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    enum class Sheet { SetPin, EnterPin }

    sealed interface Message {
        data class Incorrect(val attemptsLeft: Int) : Message
        data object VerifyFailed : Message
    }

    private class Opening(val sheet: Sheet, val message: Message?, val lockedUntil: Instant?)

    private sealed interface Check {
        data object Right : Check
        data class Wrong(val attemptsLeft: Int) : Check
        data class Locked(val until: Instant) : Check
        data object Failed : Check
    }

    /** The screen to show, and null while no request is open. */
    var sheet by mutableStateOf<Sheet?>(null)
        private set
    var message by mutableStateOf<Message?>(null)
        private set
    var lockedUntil by mutableStateOf<Instant?>(null)
        private set
    var isSaving by mutableStateOf(false)
        private set

    // Held here and not by `rememberTextFieldState`, which writes the text with the screen's saved state.
    val pin = TextFieldState()
    val confirmPin = TextFieldState()
    val entry = TextFieldState()

    private var request: CompletableDeferred<Boolean>? = null

    /** The request whose PIN is being checked. */
    private var checking: CompletableDeferred<Boolean>? = null

    // One use of the storage at a time, so that no check or screen reads ahead of a running check's count.
    private val storage = Mutex()

    /** Shows a PIN screen and waits for its answer. It is false at once while another request is open. */
    suspend fun run(): Boolean {
        if (request != null) return false
        val answer = CompletableDeferred<Boolean>()
        request = answer
        try {
            val opening = stored(::open)
            if (request === answer) {
                message = opening.message
                lockedUntil = opening.lockedUntil
                sheet = opening.sheet
            }
            return answer.await()
        } finally {
            if (request === answer) clear()
        }
    }

    fun save(pin: String) {
        val open = request ?: return
        if (sheet != Sheet.SetPin || isSaving) return
        isSaving = true
        message = null
        scope.launch {
            try {
                val hashed = withContext(ioDispatcher) { PinHasher.hash(pin) }
                // Closed while hashing, which leaves the record as it was.
                if (request !== open) return@launch
                stored { record.write(hashed) }
                resolve(open, true)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (request === open) message = Message.VerifyFailed
            } finally {
                if (request === open) isSaving = false
            }
        }
    }

    fun submit(pin: String) {
        val open = request ?: return
        // A second check would pass the lockout check before the first records its wrong PIN.
        if (sheet != Sheet.EnterPin || checking === open) return
        checking = open
        message = null
        scope.launch {
            try {
                val check = stored { verify(pin) }
                if (check == Check.Right) resolve(open, true)
                if (request !== open) return@launch
                entry.empty()
                when (check) {
                    is Check.Wrong -> message = Message.Incorrect(check.attemptsLeft)
                    is Check.Locked -> lockedUntil = check.until
                    Check.Failed -> message = Message.VerifyFailed
                    Check.Right -> Unit
                }
            } finally {
                if (checking === open) checking = null
            }
        }
    }

    fun cancel() {
        resolve(request ?: return, false)
    }

    /** Reads the lockout again, once the one that shows has run out. */
    fun refreshLockout() {
        val open = request ?: return
        scope.launch {
            val read = stored { readLockout() }
            if (request !== open) return@launch
            lockedUntil = read.getOrNull()
            if (read.isFailure) message = Message.VerifyFailed
        }
    }

    private suspend fun <T> stored(use: () -> T): T = storage.withLock { withContext(ioDispatcher) { use() } }

    private fun open(): Opening {
        var message: Message? = null
        // A record that cannot be read is never taken for no PIN, which would let a new one be set over it.
        val sheet = try {
            if (record.read() == null) Sheet.SetPin else Sheet.EnterPin
        } catch (_: Exception) {
            message = Message.VerifyFailed
            Sheet.EnterPin
        }
        val lockout = readLockout()
        if (lockout.isFailure) message = Message.VerifyFailed
        return Opening(sheet, message, lockout.getOrNull())
    }

    private fun readLockout(): Result<Instant?> = runCatching { tracker.activeLockout(tracker.state()) }

    private fun verify(pin: String): Check = try {
        val locked = tracker.activeLockout(tracker.state())
        when {
            locked != null -> Check.Locked(locked)
            PinHasher.verify(pin, record.read()) -> {
                tracker.reset()
                Check.Right
            }
            else -> {
                val failed = tracker.recordFailure()
                tracker.activeLockout(failed)?.let { Check.Locked(it) } ?: Check.Wrong(tracker.attemptsLeft(failed))
            }
        }
    } catch (_: Exception) {
        Check.Failed
    }

    private fun resolve(open: CompletableDeferred<Boolean>, passed: Boolean) {
        if (request !== open) return
        clear()
        open.complete(passed)
    }

    private fun clear() {
        request = null
        sheet = null
        message = null
        lockedUntil = null
        isSaving = false
        pin.empty()
        confirmPin.empty()
        entry.empty()
    }

    companion object {
        /** The digits 0 to 9 of [text], six at most. */
        fun sanitized(text: String): String = text.filter { it in '0'..'9' }.take(PIN_LENGTH)

        fun canSave(pin: String, confirm: String): Boolean = isWhole(pin) && pin == confirm

        fun isMismatch(pin: String, confirm: String): Boolean = isWhole(confirm) && pin != confirm

        /** The text under Set PIN's two fields. */
        @StringRes
        fun footer(pin: String, confirm: String, message: Message?): Int = when {
            isMismatch(pin, confirm) -> R.string.pins_dont_match
            message == Message.VerifyFailed -> R.string.couldnt_verify_pin
            else -> R.string.choose_pin_message
        }

        /** Whether [text] is a PIN's six digits. */
        fun isWhole(text: String): Boolean = text.length == PIN_LENGTH && text == sanitized(text)
    }
}
