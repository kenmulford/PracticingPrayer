package com.multithreadedllc.prayercards.backup

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** The Restore group of the Backup & Restore page. [isDisabled] is for what else replaces the data. */
@Composable
internal fun RestoreSection(flow: RestoreFlow, modifier: Modifier = Modifier, isDisabled: Boolean = false) {
    val step by flow.step.collectAsStateWithLifecycle()
    RestoreGroup(
        isBusy = step != RestoreStep.Idle || isDisabled,
        isChecking = step == RestoreStep.Checking,
        onRestore = flow::start,
        modifier = modifier,
    )
}

/** The inside of [RestoreSection], apart so that a preview can draw each of its states. */
@Composable
internal fun RestoreGroup(isBusy: Boolean, isChecking: Boolean, onRestore: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        GroupHeading(R.string.restore)
        TextButton(
            onClick = onRestore,
            enabled = !isBusy,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .heightIn(min = 56.dp)
                // On the button and not the indicator, so that a screen reader finds one node.
                .semantics {
                    if (isChecking) progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                }.keepsFocus("restore").focusRing(CircleShape, 0.dp, TouchTargetMargin),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            if (isChecking) {
                AppProgressIndicator(
                    Modifier.size(ButtonDefaults.IconSize).clearAndSetSemantics {},
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            }
            Text(stringResource(R.string.restore_from_backup_ellipsis), style = ButtonTextStyle)
        }
        GroupNote(R.string.replace_data_description)
    }
}

/**
 * The warning, the file picker and the passphrase dialog of [flow]. It stands apart from the page, so that
 * the picker's launcher is registered again in every new activity, which the picked file then reaches.
 */
@Composable
internal fun RestorePresentation(flow: RestoreFlow) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), flow::onPickerResult)
    val step by flow.step.collectAsStateWithLifecycle()

    if (step == RestoreStep.Confirming) {
        RestoreWarning(
            onRestore = {
                if (flow.confirm()) {
                    try {
                        // Every file, because Android knows no type for .pcrd and a filter would gray backups out.
                        picker.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        flow.pickerFailed()
                    }
                }
            },
            onCancel = flow::cancel,
        )
    }
    if (step == RestoreStep.PromptingPassphrase) {
        val check by flow.passphraseCheck.collectAsStateWithLifecycle()
        PassphraseSheet(
            Use.EnterPassphrase,
            flow.passphrase,
            onConfirm = flow::checkPassphrase,
            onClose = flow::cancel,
            isChecking = check.isRunning,
            isWrongPassphrase = check.isWrong,
            refusals = check.refusals,
            onRestoreWithoutProtected = flow::restoreWithoutProtected,
        )
    }
}

@Composable
private fun RestoreWarning(onRestore: () -> Unit, onCancel: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.restore_backup_title),
        confirm = DialogAction(stringResource(R.string.restore), onRestore, destructive = true),
        onDismiss = onCancel,
        message = stringResource(R.string.restore_replaces_data_warning),
    )
}

/** The page is drawn too, because a preview of a dialog alone has no size to render. */
@FormFactorPreviews
@Composable
private fun RestoreWarningPreview() {
    PracticingPrayerTheme {
        Surface(Modifier.fillMaxSize()) { RestoreWarning(onRestore = {}, onCancel = {}) }
    }
}
