package com.multithreadedllc.prayercards.backup

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.multithreadedllc.prayercards.EditorScaffold
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.HighPriorityAnnouncementHost
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.editorFieldColors
import com.multithreadedllc.prayercards.fieldKeys
import com.multithreadedllc.prayercards.fieldLabelPosition
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.prayerkit.backup.PassphrasePolicy
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

/** What the passphrase dialog asks for, with its words and the entry that it takes. */
internal enum class Use(
    @StringRes val title: Int,
    @StringRes val confirmLabel: Int,
    @StringRes val supportingText: Int,
) {
    ProtectBackup(R.string.protect_backup, R.string.save, R.string.passphrase_requirement),
    EnterPassphrase(R.string.enter_passphrase, R.string.restore, R.string.backup_needs_passphrase);

    fun canConfirm(passphrase: String): Boolean = when (this) {
        ProtectBackup -> PassphrasePolicy.meetsMinimumLength(passphrase)
        EnterPassphrase -> passphrase.isNotEmpty()
    }

    /** Null for Enter Passphrase, whose only refused entry is an empty one, and while an entry is checked. */
    @StringRes
    fun refusalMessage(passphrase: String, isChecking: Boolean = false): Int? =
        R.string.passphrase_length_hint.takeIf { this == ProtectBackup && !isChecking && !canConfirm(passphrase) }
}

internal const val WARNING_ICON_TAG = "passphrase-warning"

private val PassphraseWindowProperties = DialogProperties(
    usePlatformDefaultWidth = false,
    decorFitsSystemWindows = false,
    securePolicy = SecureFlagPolicy.SecureOn,
)

/**
 * The full-screen passphrase dialog. Its window is always secure, whatever the app's window is, because
 * the passphrase can be shown. The caller owns [passphrase], and does not make it with
 * `rememberTextFieldState`, which writes the text with the screen's saved state. While [isChecking], only
 * Close works. [refusals] counts the wrong passphrases, after each of which the field takes the focus back.
 * [onRestoreWithoutProtected] is offered under the field where it is given. [announce] speaks the refusal of
 * a short entry. A wrong passphrase is spoken by whoever checks it.
 */
@Composable
internal fun PassphraseSheet(
    use: Use,
    passphrase: TextFieldState,
    onConfirm: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    isChecking: Boolean = false,
    isWrongPassphrase: Boolean = false,
    refusals: Int = 0,
    onRestoreWithoutProtected: (() -> Unit)? = null,
    announce: (message: String) -> Unit = HighPriorityAnnouncement::post,
) {
    var isShown by rememberSaveable { mutableStateOf(false) }
    var isRefused by rememberSaveable { mutableStateOf(false) }
    val resources = LocalResources.current
    LaunchedEffect(passphrase) {
        snapshotFlow { passphrase.text.toString() }.drop(1).collect { isRefused = false }
    }
    Dialog(onDismissRequest = onClose, properties = PassphraseWindowProperties) {
        PassphraseForm(
            use = use,
            passphrase = passphrase,
            isShown = isShown,
            isRefused = isRefused,
            onToggleShown = { isShown = !isShown },
            onConfirm = {
                val entered = passphrase.text.toString()
                when {
                    isChecking -> Unit
                    use.canConfirm(entered) -> onConfirm(entered)
                    else -> use.refusalMessage(entered)?.let {
                        isRefused = true
                        announce(resources.getString(it))
                    }
                }
            },
            onClose = onClose,
            modifier = modifier,
            isChecking = isChecking,
            isWrongPassphrase = isWrongPassphrase,
            refusals = refusals,
            onRestoreWithoutProtected = onRestoreWithoutProtected,
        )
        DialogAnnouncementHost()
    }
}

/**
 * The dialog is a window of its own, which the announcer needs a host in. It is added after the first frame,
 * so that it is the one composed last also where a new activity composes the dialog together with the app,
 * whose effects run after the dialog's.
 */
@Composable
private fun DialogAnnouncementHost() {
    var isDue by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { isDue = true }
    if (isDue) HighPriorityAnnouncementHost()
}

/** The inside of the dialog, apart so that a preview can draw each of its states. */
@Composable
internal fun PassphraseForm(
    use: Use,
    passphrase: TextFieldState,
    isShown: Boolean,
    isRefused: Boolean,
    onToggleShown: () -> Unit,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    isChecking: Boolean = false,
    isWrongPassphrase: Boolean = false,
    refusals: Int = 0,
    onRestoreWithoutProtected: (() -> Unit)? = null,
) {
    val focus = remember { FocusRequester() }
    val entered = passphrase.text.toString()
    val refusal = when {
        isWrongPassphrase -> stringResource(R.string.wrong_passphrase)
        isRefused -> use.refusalMessage(entered, isChecking)?.let { stringResource(it) }
        else -> null
    }
    EditorScaffold(
        title = stringResource(use.title),
        isChanged = false,
        saveEnabled = use.canConfirm(entered),
        isSaving = false,
        onSave = onConfirm,
        onClose = onClose,
        modifier = modifier,
        saveLabel = stringResource(use.confirmLabel),
        showsProgress = isChecking,
        // Two lines cut "Passphrase" short at large text in a narrow window.
        titleLines = if (isLargeText()) 3 else 2,
    ) {
        // Here, where the field is composed, which the scaffold does later than this function.
        val window = LocalWindowInfo.current
        val keyboard = LocalSoftwareKeyboardController.current
        // Again after a check, because the field loses the focus while it is disabled.
        LaunchedEffect(isChecking, refusals) {
            if (isChecking) return@LaunchedEffect
            // A dialog that just opened has no focus, and a keyboard asked for before it has one never shows.
            snapshotFlow { window.isWindowFocused }.first { it }
            focus.requestFocus()
            keyboard?.show()
        }
        OutlinedSecureTextField(
            state = passphrase,
            enabled = !isChecking,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                // Enter does what Done does, so that a short entry is refused aloud from either.
                .fieldKeys(onEnter = onConfirm)
                // The error text takes the place of the supporting text, so the field carries it too.
                .semantics { refusal?.let { error(it) } },
            labelPosition = fieldLabelPosition(),
            label = { Text(stringResource(R.string.passphrase)) },
            trailingIcon = { ShowButton(isShown, enabled = !isChecking, onToggleShown) },
            supportingText = {
                val words = refusal ?: stringResource(use.supportingText)
                if (isWrongPassphrase) WarningText(words) else Text(words)
            },
            isError = refusal != null,
            textObfuscationMode = if (isShown) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            // Never the default action, which closes the keyboard on a refused entry.
            onKeyboardAction = { onConfirm() },
            colors = editorFieldColors(),
        )
        // The iOS and 1.7 importers skip the payload's `Collections`. Shown whatever the database holds,
        // because a note tied to a Hidden collection would say while locked that one exists.
        if (use == Use.ProtectBackup) {
            Text(
                stringResource(R.string.protect_backup_renames_note),
                // In line with the field's supporting text.
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (onRestoreWithoutProtected != null) {
            RestoreWithoutProtected(enabled = !isChecking, onClick = onRestoreWithoutProtected)
        }
    }
}

/** An error with a sign beside it, so that color is not all that tells it from the words it replaced. */
@Composable
private fun WarningText(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(
            painterResource(R.drawable.ic_warning),
            contentDescription = null,
            modifier = Modifier.size(16.dp).testTag(WARNING_ICON_TAG),
            tint = MaterialTheme.colorScheme.error,
        )
        Text(text)
    }
}

@Composable
private fun RestoreWithoutProtected(enabled: Boolean, onClick: () -> Unit) {
    Column {
        TextButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.heightIn(min = 56.dp).focusRing(CircleShape),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Text(stringResource(R.string.restore_without_protected_cards), style = ButtonTextStyle)
        }
        Text(
            stringResource(R.string.restore_without_passphrase_warning),
            // In line with the button's label.
            modifier = Modifier.padding(horizontal = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ShowButton(isShown: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
        Icon(
            painterResource(if (isShown) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
            contentDescription = stringResource(if (isShown) R.string.hide_passphrase else R.string.show_passphrase),
        )
    }
}

@Composable
private fun PassphraseFormPreview(
    use: Use,
    typed: String = "",
    isShown: Boolean = false,
    isRefused: Boolean = false,
    isChecking: Boolean = false,
    isWrongPassphrase: Boolean = false,
) {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
    ) {
        PracticingPrayerTheme {
            PassphraseForm(
                use = use,
                passphrase = rememberTextFieldState(typed),
                isShown = isShown,
                isRefused = isRefused,
                onToggleShown = {},
                onConfirm = {},
                onClose = {},
                isChecking = isChecking,
                isWrongPassphrase = isWrongPassphrase,
                onRestoreWithoutProtected = if (use == Use.EnterPassphrase) {
                    {}
                } else {
                    null
                },
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun ProtectBackupEmptyPreview() = PassphraseFormPreview(Use.ProtectBackup)

@FormFactorPreviews
@Composable
private fun ProtectBackupHiddenPreview() = PassphraseFormPreview(Use.ProtectBackup, "Morning by the lake")

@FormFactorPreviews
@Composable
private fun ProtectBackupShownPreview() =
    PassphraseFormPreview(Use.ProtectBackup, "Morning by the lake", isShown = true)

@FormFactorPreviews
@Composable
private fun ProtectBackupRefusedPreview() = PassphraseFormPreview(Use.ProtectBackup, "Morning", isRefused = true)

@FormFactorPreviews
@Composable
private fun EnterPassphraseEmptyPreview() = PassphraseFormPreview(Use.EnterPassphrase)

@FormFactorPreviews
@Composable
private fun EnterPassphraseCheckingPreview() =
    PassphraseFormPreview(Use.EnterPassphrase, "Morning by the lake", isChecking = true)

@FormFactorPreviews
@Composable
private fun EnterPassphraseRefusedPreview() =
    PassphraseFormPreview(Use.EnterPassphrase, isWrongPassphrase = true)
