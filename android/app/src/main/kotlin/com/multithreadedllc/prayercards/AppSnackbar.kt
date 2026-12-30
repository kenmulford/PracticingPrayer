package com.multithreadedllc.prayercards

import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The one queue of result messages, such as "Archived 2 cards". */
@Stable
class AppSnackbar(
    // It outlives every screen, so a message sent as a screen closes is still shown.
    private val scope: CoroutineScope = MainScope(),
) {
    val hostState = SnackbarHostState()

    private val isLocked = MutableStateFlow(false)

    /**
     * Shows [message] after the ones already waiting, and returns at once. A message with [namesHidden]
     * says a name that the lock withholds, so a lock takes it down, or keeps it from ever showing.
     */
    fun show(message: String, namesHidden: Boolean = false) {
        scope.launch {
            if (!namesHidden) {
                hostState.showSnackbar(message)
            } else if (!isLocked.value) {
                // Undispatched, so that it takes its place in the queue ahead of a message sent after it.
                val showing = launch(start = CoroutineStart.UNDISPATCHED) { hostState.showSnackbar(message) }
                val lock = launch {
                    isLocked.first { it }
                    showing.cancel()
                }
                showing.join()
                lock.cancel()
            }
        }
    }

    fun sessionLocked(locked: Boolean) {
        isLocked.value = locked
    }
}

/** The app's queue, which a caller outside composition sends to. */
internal val defaultAppSnackbar by lazy { AppSnackbar() }

val LocalAppSnackbar = staticCompositionLocalOf { defaultAppSnackbar }

/** False on a screen beside another one, whose host shows the queue's messages. */
internal val LocalShowsSnackbar = compositionLocalOf { true }

/** Where a screen's `Scaffold` draws the messages of [LocalAppSnackbar]. */
@Composable
fun AppSnackbarHost(modifier: Modifier = Modifier) {
    // A host of a queue that stays empty, so that the scaffold still measures one.
    val silent = remember { SnackbarHostState() }
    val shown = if (LocalShowsSnackbar.current) LocalAppSnackbar.current.hostState else silent
    SnackbarHost(hostState = shown, modifier = modifier)
}

@FormFactorPreviews
@Composable
private fun AppSnackbarPreview() = PreviewPage {
    Snackbar { Text(pluralStringResource(R.plurals.archived_cards, 2, 2)) }
    Snackbar { Text("Moved 2 cards to a collection with a name long enough to wrap onto a second line") }
}
