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

/** How near the middle of a separating fold content comes. */
internal val FoldClearance = 20.dp

/**
 * Where the half before a fold from [near] to [far] ends: [clearance] short of its middle, or at [near] for a
 * hinge wider than that.
 */
internal fun halfEndBefore(near: Dp, far: Dp, clearance: Dp = FoldClearance): Dp =
    minOf(near, (near + far) / 2 - clearance)

/** Where the half after that fold starts: [FoldClearance] past its middle, or at [far]. */
internal fun halfStartAfter(near: Dp, far: Dp): Dp = maxOf(far, (near + far) / 2 + FoldClearance)

/** Read once by the shell, so that every screen and dialog gets the same answer. */
val LocalFoldLayout = compositionLocalOf { FoldLayout() }
