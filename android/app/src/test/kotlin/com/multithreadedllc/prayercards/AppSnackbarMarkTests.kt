package com.multithreadedllc.prayercards

import com.multithreadedllc.prayercards.collections.MainDispatcherRule
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

private const val NAMING = "Card moved to Secret"
private const val PLAIN = "Card archived"

internal class AppSnackbarMarkTests {
    @get:Rule
    val main = MainDispatcherRule()

    private val snackbar by lazy { AppSnackbar(CoroutineScope(main.dispatcher)) }

    private val shown: String?
        get() = snackbar.hostState.currentSnackbarData?.visuals?.message

    private fun show(message: String, namesHidden: Boolean = false) {
        snackbar.show(message, namesHidden)
        main.idle()
    }

    private fun lock(locked: Boolean = true) {
        snackbar.sessionLocked(locked)
        main.idle()
    }

    private fun dismiss() {
        snackbar.hostState.currentSnackbarData?.dismiss()
        main.idle()
    }

    @Test
    fun aLockTakesDownAMessageThatNamesAHiddenCollection() {
        show(NAMING, namesHidden = true)
        show(PLAIN)
        assertEquals(NAMING, shown)

        lock()

        assertEquals(PLAIN, shown)
    }

    @Test
    fun aMessageStillWaitingAtTheLockIsNeverShown() {
        show(PLAIN)
        show(NAMING, namesHidden = true)

        lock()
        assertEquals(PLAIN, shown)
        dismiss()

        assertNull(shown)
    }

    @Test
    fun aMessageThatNamesAHiddenCollectionIsNotShownWhileLocked() {
        lock()

        show(NAMING, namesHidden = true)
        assertNull(shown)

        lock(false)
        show(NAMING, namesHidden = true)
        assertEquals(NAMING, shown)
    }

    @Test
    fun aMessageThatNamesNoneStaysAcrossALock() {
        show(PLAIN)

        lock()

        assertEquals(PLAIN, shown)
    }

    @Test
    fun theMessagesKeepTheOrderTheyWereSentIn() {
        show(PLAIN)
        show(NAMING, namesHidden = true)
        show("Card unarchived")

        dismiss()
        assertEquals(NAMING, shown)
        dismiss()
        assertEquals("Card unarchived", shown)
    }
}
