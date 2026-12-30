package com.multithreadedllc.prayercards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.multithreadedllc.prayercards.cards.IndexCardMaxWidth
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** The content of a one-pane screen and its two 16 dp margins. */
internal val OnePaneWidth = IndexCardMaxWidth + 32.dp

/** The width limit of a screen of one pane, and none in a pane of two or outside such a screen. */
internal val LocalColumnWidth = compositionLocalOf { Dp.Unspecified }

// Screens have 16 dp of their own at their edges, which this makes 20 dp from the middle of a fold.
private val FoldClearance = 4.dp

/** Where a screen of one pane goes. */
internal sealed interface OnePanePlacement {
    data object WholeWindow : OnePanePlacement

    /** The half at the start of an upright fold, which leaves [beyond] of the window's width free. */
    data class StartHalf(val beyond: Dp) : OnePanePlacement

    /** The half above a level fold, [height] from the window's top. */
    data class HalfAbove(val height: Dp) : OnePanePlacement

    companion object {
        // The app declares no right-to-left support, so the start of the window is its left.
        fun pick(window: DpSize, fold: FoldLayout.Fold?): OnePanePlacement {
            if (fold == null || !fold.isSeparating) return WholeWindow
            val bounds = fold.bounds
            return if (fold.runsTopToBottom) {
                StartHalf(beyond = window.width - halfEnd(bounds.left, bounds.right))
            } else {
                HalfAbove(height = halfEnd(bounds.top, bounds.bottom))
            }
        }

        // A hinge wider than the clearance ends the half at its own edge.
        private fun halfEnd(near: Dp, far: Dp): Dp = minOf(near, (near + far) / 2 - FoldClearance)
    }
}

/**
 * [content] as a screen of one pane, with [LocalColumnWidth] set for the parts that keep to the column. It
 * takes the whole of its space, or the half of it that a separating fold leaves.
 *
 * Its space has to start at the window's top and end at the window's end, as the screens beside the rail or
 * over the bar do.
 *
 * A screen that is [isPane], one of two panes, takes the whole of its space and has no column limit.
 */
@Composable
internal fun OnePaneColumn(modifier: Modifier = Modifier, isPane: Boolean = false, content: @Composable () -> Unit) {
    val pixels = LocalWindowInfo.current.containerSize
    val window = with(LocalDensity.current) { DpSize(pixels.width.toDp(), pixels.height.toDp()) }
    val fold = LocalFoldLayout.current.fold.takeUnless { isPane }
    val placement = OnePanePlacement.pick(window, fold)
    // The insets of the edge the half does not touch, so that nothing in it pads for a bar over there.
    val beyond = when (placement) {
        OnePanePlacement.WholeWindow -> WindowInsets(0, 0, 0, 0)
        is OnePanePlacement.StartHalf -> WindowInsets.safeDrawing.only(WindowInsetsSides.End)
        is OnePanePlacement.HalfAbove -> WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
    }
    // One tree in every posture, so that a fold keeps each screen's scroll position and typed text.
    Box(
        modifier
            .layout { measurable, constraints ->
                var cutWidth = 0
                var cutHeight = 0
                when (placement) {
                    OnePanePlacement.WholeWindow -> Unit
                    is OnePanePlacement.StartHalf ->
                        cutWidth = placement.beyond.roundToPx().coerceIn(0, constraints.maxWidth)
                    is OnePanePlacement.HalfAbove ->
                        cutHeight = (constraints.maxHeight - placement.height.roundToPx())
                            .coerceIn(0, constraints.maxHeight)
                }
                val placeable = measurable.measure(constraints.offset(-cutWidth, -cutHeight))
                layout(placeable.width + cutWidth, placeable.height + cutHeight) { placeable.placeRelative(0, 0) }
            }
            .consumeWindowInsets(beyond),
        propagateMinConstraints = true,
    ) {
        val columnWidth = if (isPane) Dp.Unspecified else OnePaneWidth
        CompositionLocalProvider(LocalColumnWidth provides columnWidth, content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@FormFactorPreviews
@Composable
private fun OnePaneColumnPreview() {
    PracticingPrayerTheme {
        Surface {
            OnePaneColumn {
                ListScaffold(
                    state = ListContentState.Content,
                    topBar = { TopAppBar(title = { Text("Unanswered") }) },
                ) { contentPadding ->
                    LazyColumn(contentPadding = contentPadding) {
                        items(12) {
                            CountRow(name = "Healing after knee surgery", onClick = {}, secondLine = "Sarah Mitchell")
                        }
                    }
                }
            }
        }
    }
}
