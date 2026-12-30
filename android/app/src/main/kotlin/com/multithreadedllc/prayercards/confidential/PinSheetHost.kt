package com.multithreadedllc.prayercards.confidential

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.Dialog
import com.multithreadedllc.prayercards.EditorWindow
import com.multithreadedllc.prayercards.EditorWindowProperties
import kotlinx.coroutines.flow.first

private const val FRAMES_BEHIND = 3

/** Shows the PIN screen that [flow] asks for, in a window of its own over whatever asked. */
@Composable
internal fun PinSheetHost(flow: PinFallbackFlow) {
    val sheet = flow.sheet ?: return
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // The window that opens last is on top. A rebuilt activity opens its other dialogs while it lays
        // out, and a dialog inside one of those a frame later.
        repeat(FRAMES_BEHIND) { withFrameNanos {} }
        isShown = true
    }
    if (!isShown) return
    Dialog(onDismissRequest = flow::cancel, properties = EditorWindowProperties) {
        EditorWindow {
            when (sheet) {
                PinFallbackFlow.Sheet.SetPin -> SetPinSheet(flow)
                PinFallbackFlow.Sheet.EnterPin -> EnterPinSheet(flow)
            }
        }
    }
}

/** Keeps what a PIN field takes to six digits. */
internal val PinDigits = InputTransformation {
    val typed = asCharSequence().toString()
    val digits = PinFallbackFlow.sanitized(typed)
    if (digits != typed) replace(0, length, digits)
}

internal fun pinKeyboardOptions(imeAction: ImeAction) = KeyboardOptions(
    autoCorrectEnabled = false,
    keyboardType = KeyboardType.NumberPassword,
    imeAction = imeAction,
)

/** Whether this window has had the focus. TalkBack does not speak a message that arrives with its window. */
@Composable
internal fun rememberHadWindowFocus(): Boolean {
    val window = LocalWindowInfo.current
    var hadFocus by remember { mutableStateOf(false) }
    LaunchedEffect(window) {
        snapshotFlow { window.isWindowFocused }.first { it }
        hadFocus = true
    }
    return hadFocus
}
