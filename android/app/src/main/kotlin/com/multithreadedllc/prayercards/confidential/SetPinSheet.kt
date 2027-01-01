package com.multithreadedllc.prayercards.confidential

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.multithreadedllc.prayercards.EditorScaffold
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.editorFieldColors
import com.multithreadedllc.prayercards.fieldKeys
import com.multithreadedllc.prayercards.fieldLabelPosition
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

@Composable
internal fun SetPinSheet(flow: PinFallbackFlow, modifier: Modifier = Modifier) {
    AnnounceOpening(flow)
    LaunchedEffect(flow) {
        snapshotFlow { PinFallbackFlow.isMismatch(flow.pin.text.toString(), flow.confirmPin.text.toString()) }
            .collect(flow::noteMismatch)
    }
    SetPinForm(
        pin = flow.pin,
        confirmPin = flow.confirmPin,
        message = flow.message,
        isSaving = flow.isSaving,
        onSave = { flow.save(flow.pin.text.toString()) },
        onClose = flow::cancel,
        modifier = modifier,
    )
}

/** The inside of the screen, apart so that a preview can draw each of its states. */
@Composable
internal fun SetPinForm(
    pin: TextFieldState,
    confirmPin: TextFieldState,
    message: PinFallbackFlow.Message?,
    isSaving: Boolean,
    onSave: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entered = pin.text.toString()
    val confirmed = confirmPin.text.toString()
    val footer = PinFallbackFlow.footer(entered, confirmed, message)
    EditorScaffold(
        title = stringResource(R.string.set_pin),
        isChanged = false,
        saveEnabled = PinFallbackFlow.canSave(entered, confirmed),
        isSaving = isSaving,
        onSave = onSave,
        onClose = onClose,
        modifier = modifier,
        titleLines = if (isLargeText()) 2 else 1,
    ) {
        PinField(pin, R.string.pin, ImeAction.Next, rule = R.string.choose_pin_message)
        PinField(confirmPin, R.string.confirm_pin, ImeAction.Done)
        // The rule stands under the first field already.
        if (footer != R.string.choose_pin_message) {
            Text(
                text = stringResource(footer),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun PinField(
    state: TextFieldState,
    @StringRes label: Int,
    imeAction: ImeAction,
    @StringRes rule: Int? = null,
) {
    OutlinedSecureTextField(
        state = state,
        modifier = Modifier.fillMaxWidth().keepsFocus(stringResource(label)).fieldKeys(),
        labelPosition = fieldLabelPosition(),
        label = { Text(stringResource(label)) },
        // Part of the field, so that TalkBack reads the rule with its name.
        supportingText = rule?.let { { Text(stringResource(it)) } },
        inputTransformation = PinDigits,
        keyboardOptions = pinKeyboardOptions(imeAction),
        colors = editorFieldColors(),
    )
}

@Composable
private fun SetPinFormPreview(pin: String = "", confirmPin: String = "", message: PinFallbackFlow.Message? = null) {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
    ) {
        PracticingPrayerTheme {
            SetPinForm(
                pin = rememberTextFieldState(pin),
                confirmPin = rememberTextFieldState(confirmPin),
                message = message,
                isSaving = false,
                onSave = {},
                onClose = {},
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun SetPinEmptyPreview() = SetPinFormPreview()

@FormFactorPreviews
@Composable
private fun SetPinMismatchedPreview() = SetPinFormPreview("246810", "246811")

@FormFactorPreviews
@Composable
private fun SetPinSaveFailedPreview() =
    SetPinFormPreview("246810", "246810", PinFallbackFlow.Message.VerifyFailed)
