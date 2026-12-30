package com.multithreadedllc.prayercards

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min

private val FoldClearance = 20.dp

/** What the system bars, the display cutout and the keyboard take from each edge of a window. */
internal data class WindowEdges(val left: Dp = 0.dp, val top: Dp = 0.dp, val right: Dp = 0.dp, val bottom: Dp = 0.dp)

/**
 * Where a dialog goes, in the window's coordinates. [paint] is what a full-screen one colors, which runs to the
 * window's edges or to a fold, and [content] keeps clear of the edges and of the fold.
 */
internal data class DialogRegion(val paint: DpRect, val content: DpRect) {
    companion object {
        /**
         * A centered dialog keeps to one side of an upright fold however it is held, and a full-screen one only
         * where the fold separates the screen. A level fold moves either only where it separates the screen.
         * [isRightToLeft] puts the end of an upright fold at the window's left.
         */
        fun pick(
            window: DpSize,
            edges: WindowEdges,
            fold: FoldLayout.Fold?,
            isCentered: Boolean,
            isRightToLeft: Boolean = false,
        ): DialogRegion {
            var paintLeft = 0.dp
            var paintRight = window.width
            var paintBottom = window.height
            var left = edges.left
            var right = window.width - edges.right
            var bottom = window.height - edges.bottom
            if (fold != null) {
                val bounds = fold.bounds
                if (!fold.runsTopToBottom) {
                    if (fold.isSeparating) {
                        paintBottom = bounds.top
                        bottom = min(bottom, min(bounds.top, (bounds.top + bounds.bottom) / 2 - FoldClearance))
                    }
                } else if (isCentered || fold.isSeparating) {
                    // A hinge wider than the clearance ends the half at its own edge.
                    val middle = (bounds.left + bounds.right) / 2
                    if (isRightToLeft) {
                        paintRight = bounds.left
                        right = min(right, min(bounds.left, middle - FoldClearance))
                    } else {
                        paintLeft = bounds.right
                        left = max(left, max(bounds.right, middle + FoldClearance))
                    }
                }
            }
            left = left.coerceIn(0.dp, window.width)
            val top = edges.top.coerceIn(0.dp, window.height)
            return DialogRegion(
                paint = DpRect(
                    paintLeft.coerceIn(0.dp, window.width),
                    0.dp,
                    paintRight.coerceIn(0.dp, window.width),
                    paintBottom.coerceIn(0.dp, window.height),
                ),
                content = DpRect(
                    left,
                    top,
                    right.coerceIn(left, window.width),
                    bottom.coerceIn(top, window.height),
                ),
            )
        }
    }
}
