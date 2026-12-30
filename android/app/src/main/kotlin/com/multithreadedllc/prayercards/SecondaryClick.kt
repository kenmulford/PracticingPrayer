package com.multithreadedllc.prayercards

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Runs [onLongClick] when the secondary mouse button goes down, and takes the press from the element's own
 * click, also where [onLongClick] is null. It goes before the click modifier in the chain.
 */
@Composable
internal fun Modifier.secondaryClick(onLongClick: (() -> Unit)?): Modifier {
    val latest by rememberUpdatedState(onLongClick)
    return pointerInput(Unit) {
        awaitEachGesture {
            var event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type != PointerEventType.Press || !event.buttons.isSecondaryPressed) return@awaitEachGesture
            event.changes.forEach { it.consume() }
            latest?.invoke()
            while (event.changes.any { it.pressed }) {
                event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            }
        }
    }
}
