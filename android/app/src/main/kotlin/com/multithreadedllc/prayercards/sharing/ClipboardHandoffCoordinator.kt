package com.multithreadedllc.prayercards.sharing

import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.sharing.ClipboardShareLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Offers, once on first launch, to import a share link left on the clipboard by the install flow. Call it
 * on the main thread.
 */
class ClipboardHandoffCoordinator(
    private val preferences: AppPreferences,
    private val pasteboard: PasteboardReading,
    private val inboundShare: InboundShareHandler,
) {
    enum class Prompt { Import, NothingFound }

    private val mutablePrompt = MutableStateFlow<Prompt?>(null)
    val prompt: StateFlow<Prompt?> = mutablePrompt.asStateFlow()

    private val mutableIsFinished = MutableStateFlow(false)

    /** True once the check has nothing left to ask. */
    val isFinished: StateFlow<Boolean> = mutableIsFinished.asStateFlow()

    private var hasRun = false

    /** Acts on its first call only. The clipboard is looked at only where [isEligible]. */
    fun run(isEligible: Boolean) {
        if (hasRun) return
        hasRun = true
        if (!isEligible || preferences.shareHandoffPrompted || !hasPlainText()) {
            finish()
            return
        }
        // As the prompt shows, so that a process that ends with it up does not ask again.
        preferences.shareHandoffPrompted = true
        mutablePrompt.value = Prompt.Import
    }

    fun importClipboard() {
        // A second tap can land before the prompt has left the screen.
        if (mutablePrompt.value != Prompt.Import) return
        val link = ClipboardShareLink.importableURL(pasteboard.string())
        if (link != null) {
            inboundShare.handle(link)
            finish()
        } else {
            mutablePrompt.value = Prompt.NothingFound
        }
    }

    fun cancel() = finish()

    fun acknowledgeNothingFound() = finish()

    private fun hasPlainText() = try {
        pasteboard.hasPlainText()
    } catch (_: Exception) {
        false
    }

    private fun finish() {
        mutablePrompt.value = null
        mutableIsFinished.value = true
    }
}
