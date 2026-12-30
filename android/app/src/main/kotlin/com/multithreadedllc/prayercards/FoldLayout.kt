package com.multithreadedllc.prayercards

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass

/** The layout a screen takes from the app window's size and fold. The default is for a window not yet read. */
data class FoldLayout(
    val arrangement: Arrangement = Arrangement.OneColumn,
    val fold: Fold? = null,
    val hasRail: Boolean = false,
    /** The app window's width. */
    val width: Dp = 0.dp,
) {
    enum class Arrangement { OneColumn, TwoColumns, SplitAboveAndBelow }

    /**
     * A hinge, with [bounds] in the app window's coordinates. [isSeparating] is true for a half-folded one and
     * for a hinge between two screens even when flat.
     */
    data class Fold(
        val bounds: DpRect,
        val runsTopToBottom: Boolean,
        val isHalfFolded: Boolean,
        val isSeparating: Boolean = isHalfFolded,
    )

    companion object {
        fun pick(size: DpSize, fold: Fold?): FoldLayout {
            val byWidth = if (size.width >= WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND.dp) {
                Arrangement.TwoColumns
            } else {
                Arrangement.OneColumn
            }
            val arrangement = when {
                fold == null -> byWidth
                // Flat too, because a book-style fold puts one side on each half at any width.
                fold.runsTopToBottom -> Arrangement.TwoColumns
                fold.isHalfFolded -> Arrangement.SplitAboveAndBelow
                else -> byWidth
            }
            val hasRail = size.width >= WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp
            return FoldLayout(arrangement, fold, hasRail, size.width)
        }
    }
}

/** Read once by the shell, so that every screen and dialog gets the same answer. */
val LocalFoldLayout = compositionLocalOf { FoldLayout() }
