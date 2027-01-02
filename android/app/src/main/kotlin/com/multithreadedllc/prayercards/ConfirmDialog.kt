package com.multithreadedllc.prayercards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** A button of a [ConfirmDialog] that does something. [destructive] is for one that deletes. */
data class DialogAction(val label: String, val onClick: () -> Unit, val destructive: Boolean = false)

/**
 * Asks before an action. The caller decides whether it shows: [onDismiss] runs for Cancel, system
 * back and a tap outside, and an action's button runs that action alone.
 */
@Composable
fun ConfirmDialog(
    title: String,
    confirm: DialogAction,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    message: String? = null,
    secondAction: DialogAction? = null,
) {
    val cancel = DialogAction(stringResource(R.string.cancel), onDismiss)
    // Three choices at large text stand in a column of the app's own, because Material's button row puts
    // 12 dp between its lines and places each by the height of another, so a wrapped label runs into the next.
    val column = secondAction?.takeIf { isLargeText() }
    val dismissButton: @Composable () -> Unit = { ActionButton(cancel) }
    AlertDialog(
        onDismissRequest = onDismiss,
        // Two buttons in one slot lay out as Cancel, the second, then the first, and stack with the
        // first on top.
        confirmButton = {
            BoundOverlayWindow()
            if (column != null) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    ActionButton(confirm)
                    ActionButton(column)
                    ActionButton(cancel)
                }
            } else {
                secondAction?.let { ActionButton(it) }
                ActionButton(confirm)
            }
        },
        modifier = modifier,
        dismissButton = dismissButton.takeIf { column == null },
        text = { DialogWords(title, message) },
    )
}

/**
 * The title and message of an alert dialog, for its text slot. The title goes there with the message, because
 * that slot takes the height the buttons leave, while the title's own slot does not scroll and a long one at
 * large text would push the buttons off the screen.
 */
@Composable
internal fun DialogWords(title: String, message: String?, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        Text(title, color = AlertDialogDefaults.titleContentColor, style = MaterialTheme.typography.headlineSmall)
        message?.let { Text(it, Modifier.padding(top = 16.dp)) }
    }
}

@Composable
private fun ActionButton(action: DialogAction) {
    TextButton(
        modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin),
        onClick = action.onClick,
        colors = ButtonDefaults.textButtonColors(
            contentColor = if (action.destructive) {
                MaterialTheme.colorScheme.error
            } else {
                PracticingPrayerTheme.colors.accentText
            },
        ),
    ) {
        Text(action.label)
    }
}

/** The page is drawn too, because a preview of a dialog alone has no size to render. */
@Composable
private fun DialogPreviewPage(dialog: @Composable () -> Unit) {
    PracticingPrayerTheme {
        Surface(Modifier.fillMaxSize()) { dialog() }
    }
}

@FormFactorPreviews
@Composable
private fun DeleteDialogPreview() = DialogPreviewPage {
    ConfirmDialog(
        title = "Delete Sarah Mitchell?",
        confirm = DialogAction(stringResource(R.string.delete_card), {}, destructive = true),
        onDismiss = {},
        message = "Its prayers are deleted too. This can't be undone.",
    )
}

@FormFactorPreviews
@Composable
private fun TwoChoiceDialogPreview() = DialogPreviewPage {
    ConfirmDialog(
        title = "Delete Church?",
        confirm = DialogAction("Delete Cards Too", {}, destructive = true),
        onDismiss = {},
        message = "Choose what happens to its cards.",
        secondAction = DialogAction("Keep Cards", {}),
    )
}
