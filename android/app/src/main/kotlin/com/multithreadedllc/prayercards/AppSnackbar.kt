package com.multithreadedllc.prayercards

import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** The one queue of result messages, such as "Archived 2 cards". */
@Stable
class AppSnackbar(
    // It outlives every screen, so a message sent as a screen closes is still shown.
    private val scope: CoroutineScope = MainScope(),
) {
    val hostState = SnackbarHostState()

    /** Shows [message] after the ones already waiting, and returns at once. */
    fun show(message: String) {
        scope.launch { hostState.showSnackbar(message) }
    }
}

/** The app's queue, which a caller outside composition sends to. */
internal val defaultAppSnackbar by lazy { AppSnackbar() }

val LocalAppSnackbar = staticCompositionLocalOf { defaultAppSnackbar }

/** Where a screen's `Scaffold` draws the messages of [LocalAppSnackbar]. */
@Composable
fun AppSnackbarHost(modifier: Modifier = Modifier) {
    SnackbarHost(hostState = LocalAppSnackbar.current.hostState, modifier = modifier)
}

@FormFactorPreviews
@Composable
private fun AppSnackbarPreview() = PreviewPage {
    Snackbar { Text(pluralStringResource(R.plurals.archived_cards, 2, 2)) }
    Snackbar { Text("Moved 2 cards to a collection with a name long enough to wrap onto a second line") }
}
