package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/** What a drag across the card does. */
internal enum class IndexCardSwipe {
    Next,
    Previous,
    ;

    companion object {
        fun isAcross(toEnd: Float, down: Float): Boolean = abs(toEnd) > abs(down)

        /**
         * [toEnd] and [down] are a whole drag in dp. A short drag, or one no further across than up or
         * down, moves no card, so the card can scroll.
         */
        fun pick(toEnd: Float, down: Float): IndexCardSwipe? = when {
            !isAcross(toEnd, down) || abs(toEnd) <= 50f -> null
            toEnd < 0 -> Next
            else -> Previous
        }
    }
}

/**
 * Calls [onSwipe] for a drag over this, beside a scroll under it. It reads each event before the
 * content does, so that it can cancel the press of a control the drag began on.
 */
internal fun Modifier.indexCardSwipe(isRtl: Boolean, onSwipe: (IndexCardSwipe) -> Unit): Modifier =
    pointerInput(isRtl, onSwipe) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var isAcross = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                // A canceled gesture arrives as a release that is already consumed.
                if (change.isConsumed) break
                val drag = change.position - down.position
                val toEnd = if (isRtl) -drag.x else drag.x
                isAcross = isAcross ||
                    (abs(toEnd) > viewConfiguration.touchSlop && IndexCardSwipe.isAcross(toEnd, drag.y))
                if (isAcross) change.consume()
                if (!change.pressed) {
                    IndexCardSwipe.pick(toEnd.toDp().value, drag.y.toDp().value)?.let(onSwipe)
                    break
                }
            }
        }
    }
