package com.multithreadedllc.prayercards.sharing

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.sharing.ClipboardHandoffCoordinator.Prompt
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** The question about a shared prayer on the clipboard, or the message that the clipboard held none. */
@Composable
internal fun ClipboardHandoffDialogs(
    prompt: Prompt?,
    onImport: () -> Unit,
    onCancel: () -> Unit,
    onCloseNothingFound: () -> Unit,
) {
    when (prompt) {
        Prompt.Import -> ConfirmDialog(
            title = stringResource(R.string.shared_prayer_question),
            confirm = DialogAction(stringResource(R.string.import_action), onImport),
            onDismiss = onCancel,
            message = stringResource(R.string.import_from_clipboard),
        )
        Prompt.NothingFound -> CollectionErrorDialog(
            title = stringResource(R.string.no_shared_prayer_found),
            message = stringResource(R.string.tap_received_link),
            onDismiss = onCloseNothingFound,
        )
        null -> Unit
    }
}

/** The page is drawn too, because a preview of a dialog alone has no size to render. */
@Composable
private fun DialogPreview(prompt: Prompt) {
    PracticingPrayerTheme {
        Surface(Modifier.fillMaxSize()) {
            ClipboardHandoffDialogs(prompt, onImport = {}, onCancel = {}, onCloseNothingFound = {})
        }
    }
}

@FormFactorPreviews
@Composable
private fun ImportPromptPreview() = DialogPreview(Prompt.Import)

@FormFactorPreviews
@Composable
private fun NothingFoundPreview() = DialogPreview(Prompt.NothingFound)
