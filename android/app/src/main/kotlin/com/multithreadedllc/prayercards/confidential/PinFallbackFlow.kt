package com.multithreadedllc.prayercards.confidential

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.empty
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptTracker
import com.multithreadedllc.prayercards.prayerkit.confidential.PinHasher
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord as PrayerKitPinRecord
import java.time.Duration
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
    /** The app's words for a string resource, filled with [values]. */
    private val words: (id: Int, values: List<Any>) -> String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Every failure is spoken from here and by no live text, so that a rebuilt screen says none again. */
    private val announce: (String) -> Unit = HighPriorityAnnouncement::post,
) {
    enum class Sheet { SetPin, EnterPin }

    sealed interface Message {
        data class Incorrect(val attemptsLeft: Int) : Message
        data object VerifyFailed : Message
    }

    private class Opening(val sheet: Sheet, val message: Message?, val lockoutTimeLeft: Duration?)

    private sealed interface Check {
        data object Right : Check
        data class Wrong(val attemptsLeft: Int) : Check
        data class Locked(val timeLeft: Duration, val isNew: Boolean) : Check
        data object Failed : Check
    }

    /** The screen to show, and null while no request is open. */
    var sheet by mutableStateOf<Sheet?>(null)
        private set
    var message by mutableStateOf<Message?>(null)
        private set

    /** As last read, and null with no lockout. */
    var lockoutTimeLeft by mutableStateOf<Duration?>(null)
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

    /** The message that the screen opens with, until it has been spoken. */
    private var unspoken: Message? = null

    private var isMismatched = false

    /** Shows a PIN screen and waits for its answer. It is false at once while another request is open. */
    suspend fun run(): Boolean {
        if (request != null) return false
        val answer = CompletableDeferred<Boolean>()
        request = answer
        try {
            val opening = stored(::open)
            if (request === answer) {
                message = opening.message
                unspoken = opening.message
                lockoutTimeLeft = opening.lockoutTimeLeft
                sheet = opening.sheet
            }
            return answer.await()
        } finally {
            if (request === answer) clear()
        }
    }

    /**
     * Speaks what the screen opened with, once for a request. The screen calls it once it can be heard, which
     * the flow cannot know.
     */
    fun announceOpening() {
        speak(unspoken ?: return)
        unspoken = null
    }

    /** Speaks each time that the two PINs of Set PIN begin to differ. */
    fun noteMismatch(isMismatch: Boolean) {
        if (isMismatch && !isMismatched) announce(words(R.string.pins_dont_match, emptyList()))
        isMismatched = isMismatch
    }

    fun save(pin: String) {
        val open = request ?: return
        if (sheet != Sheet.SetPin || isSaving) return
        isSaving = true
        message = null
        unspoken = null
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
                if (request === open) show(Message.VerifyFailed)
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
        unspoken = null
        scope.launch {
            try {
                val check = stored { verify(pin) }
                if (check == Check.Right) resolve(open, true)
                if (request !== open) return@launch
                entry.empty()
                when (check) {
                    is Check.Wrong -> show(Message.Incorrect(check.attemptsLeft))
                    is Check.Locked -> {
                        lockoutTimeLeft = check.timeLeft
                        if (check.isNew) announce(words(R.string.too_many_attempts, emptyList()))
                    }
                    Check.Failed -> show(Message.VerifyFailed)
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

    /** Reads the lockout again, which only the tracker can count down, as it knows the boot clock. */
    suspend fun refreshLockout() {
        val open = request ?: return
        val read = stored { readLockout() }
        if (request !== open) return
        lockoutTimeLeft = read.getOrNull()
        if (read.isFailure) show(Message.VerifyFailed)
    }

    private fun show(failure: Message) {
        message = failure
        speak(failure)
    }

    private fun speak(failure: Message) = announce(
        when (failure) {
            is Message.Incorrect -> words(R.string.incorrect_pin, listOf(failure.attemptsLeft))
            Message.VerifyFailed -> words(R.string.couldnt_verify_pin, emptyList())
        },
    )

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

    private fun readLockout(): Result<Duration?> = runCatching { tracker.lockoutTimeLeft(tracker.state()) }

    private fun verify(pin: String): Check = try {
        val locked = tracker.lockoutTimeLeft(tracker.state())
        when {
            locked != null -> Check.Locked(locked, isNew = false)
            PinHasher.verify(pin, record.read()) -> {
                tracker.reset()
                Check.Right
            }
            else -> {
                val failed = tracker.recordFailure()
                tracker.lockoutTimeLeft(failed)?.let { Check.Locked(it, isNew = true) }
                    ?: Check.Wrong(tracker.attemptsLeft(failed))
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
        unspoken = null
        isMismatched = false
        lockoutTimeLeft = null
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
