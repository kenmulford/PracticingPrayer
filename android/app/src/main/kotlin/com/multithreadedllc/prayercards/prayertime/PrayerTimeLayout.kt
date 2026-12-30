package com.multithreadedllc.prayercards.prayertime

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import com.multithreadedllc.prayercards.FoldLayout

/** The layout Prayer Time takes from the window's fold. */
internal enum class PrayerTimeLayout {
    /** No fold, or a flat one. */
    Flat,

    /** Half-folded with the fold upright. */
    HalfFoldedWide,

    /** Half-folded with the fold level. */
    HalfFoldedTall,
    ;

    /** The space at each side of the card, in a window [windowWidth] wide. */
    fun cardMargin(windowWidth: Dp): Dp =
        if (this == Flat && windowWidth >= WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp) 24.dp else 16.dp

    /** The widest the buttons under the card are together, or unspecified for no limit. */
    fun maxButtonsWidth(windowWidth: Dp): Dp = when {
        this != Flat -> Dp.Unspecified
        windowWidth >= WindowSizeClass.WIDTH_DP_LARGE_LOWER_BOUND.dp -> 928.dp
        else -> 688.dp
    }

    companion object {
        fun pick(fold: FoldLayout.Fold?): PrayerTimeLayout = when {
            fold == null || !fold.isHalfFolded -> Flat
            fold.runsTopToBottom -> HalfFoldedWide
            else -> HalfFoldedTall
        }
    }
}

/** The height of the card's place between the bars, in pixels, and the layout it was measured in. */
internal data class PrayerCardSlot(val layout: PrayerTimeLayout = PrayerTimeLayout.Flat, val height: Int = 0) {
    /** The end screen has no buttons, so its height is not a card's, unless the layout changed under it. */
    fun taking(new: PrayerCardSlot, isComplete: Boolean): PrayerCardSlot =
        if (isComplete && new.layout == layout) this else new
}
