package com.multithreadedllc.prayercards.onboarding

import androidx.annotation.StringRes
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.PopupPositionProvider
import com.multithreadedllc.prayercards.AnchorPlace
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.anchorPlace
import com.multithreadedllc.prayercards.prayertime.PrayerTimeButton
import com.multithreadedllc.prayercards.ringWhile
import com.multithreadedllc.prayercards.sideOfFold
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** A window lower than this holds a tip's lines at a large text size only when the tip is wider. */
private val ShortWindowHeight = 480.dp
private val ShortWindowTipWidth = 480.dp

/** The part of the window's height that a message takes before it scrolls, which leaves room for the rest. */
private const val MessageHeightShare = 0.4f

/**
 * A tip at the control in [content], open for as long as [isShown]. Only its Close button calls [onClose]:
 * a tap outside it or a long press on the control leaves it open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TourTooltip(
    isShown: Boolean,
    title: String,
    message: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var isScrolledAway by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    val shows = isShown && !isScrolledAway
    var isStopFocused by remember { mutableStateOf(false) }
    val control = remember { FocusRequester() }
    val showsStopRing = isStopFocused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    // Each tip has its own lock, because under the shared one a tip that opens closes every other.
    val lock = remember { MutatorMutex() }
    val state = rememberTooltipState(
        // A preview draws before the effect has opened the tip.
        initialIsVisible = shows && LocalInspectionMode.current,
        isPersistent = true,
        mutatorMutex = lock,
    )
    LaunchedEffect(state, shows) { if (shows) state.show() else state.dismiss() }
    var placed by remember { mutableStateOf<AnchorPlace?>(null) }
    // A side of a separating fold stands for the window.
    val side = sideOfFold(placed)
    // Read here, because inside the tip the window is the tip's own.
    val windowHeight = with(LocalDensity.current) {
        (side?.height ?: LocalWindowInfo.current.containerSize.height).toDp()
    }
    val widest = if (windowHeight < ShortWindowHeight) ShortWindowTipWidth else TooltipDefaults.richTooltipMaxWidth
    val tipWidth = if (side == null) widest else with(LocalDensity.current) { min(widest, side.width.toDp()) }

    // A popup stays on screen after its anchor scrolls away. The caller's modifier goes here too, because
    // TooltipBox hands its own to an inner box.
    val track = Modifier.onGloballyPositioned {
        anchor = it
        placed = it.anchorPlace()
        isScrolledAway = it.boundsInWindow().isEmpty
    }
    Box(modifier.then(track)) {
        TooltipBox(
            positionProvider = rememberInWindowPositionProvider(side),
            tooltip = {
                // A pane that is off screen keeps the control and its tip's window, and Material draws the caret
                // from the control's bounds, which crashes on a control that is not attached.
                Box(
                    Modifier.layout { measurable, constraints ->
                        if (anchor?.isAttached == false) return@layout layout(0, 0) {}
                        val tip = measurable.measure(constraints)
                        layout(tip.width, tip.height) { tip.place(0, 0) }
                    },
                ) {
                    RichTooltip(
                        // So that TalkBack reads the title and the message as one, and "Close" after them.
                        modifier = Modifier.semantics(mergeDescendants = true) {},
                        title = { Text(title) },
                        action = {
                            TextButton(
                                onClick = onClose,
                                modifier = Modifier.ringWhile(showsStopRing, CircleShape, TouchTargetMargin),
                                colors = accentTextButtonColors(),
                            ) {
                                Text(stringResource(R.string.close))
                            }
                        },
                        // Material draws its caret for the place it picks itself, which a side of a fold can move.
                        caretShape = if (side == null) TooltipDefaults.caretShape() else null,
                        maxWidth = tipWidth,
                    ) {
                        // Material neither limits a tip's height nor scrolls it, so "Close" would leave the window.
                        Text(
                            message,
                            Modifier
                                .heightIn(max = windowHeight * MessageHeightShare)
                                .verticalScroll(rememberScrollState()),
                        )
                    }
                }
            },
            state = state,
            // Stands in for the dismissal a tap outside would otherwise make.
            onDismissRequest = {},
            focusable = false,
            enableUserInput = false,
            hasAction = true,
        ) {
            Box(Modifier.focusRequester(control), propagateMinConstraints = true) { content() }
        }
        // The tip's window takes no keys, or the control under it could not be used, so this stands for "Close"
        // next to that control in the focus order. A bare focus target says nothing to TalkBack.
        if (shows) {
            Box(
                Modifier
                    .size(0.dp)
                    .onFocusChanged { isStopFocused = it.isFocused }
                    .onKeyEvent { event ->
                        val isPress = event.key == Key.Enter || event.key == Key.NumPadEnter ||
                            event.key == Key.Spacebar || event.key == Key.DirectionCenter
                        if (isPress && event.type == KeyEventType.KeyUp) {
                            control.requestFocus()
                            onClose()
                        }
                        isPress
                    }
                    .focusTarget(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberInWindowPositionProvider(side: IntRect?): PopupPositionProvider {
    val above = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above)
    val density = LocalDensity.current
    val spacing = with(density) { 4.dp.roundToPx() }
    // Read outside the tip, as the window's height is.
    val statusBarHeight = WindowInsets.statusBars.getTop(density)
    return remember(above, spacing, statusBarHeight, side) {
        InWindowPositionProvider(above, spacing, statusBarHeight, side)
    }
}

// Material counts the room above an anchor from the window's top, which the status bar covers, and the system
// then moves the tip down over the anchor. So only x is Material's. A tip with no room above goes below, and
// one with none below either, as at a large text size on a short window, goes beside the anchor, so that the
// control still takes a tap. A [side] of a separating fold stands for the window.
internal class InWindowPositionProvider(
    private val preferred: PopupPositionProvider,
    private val spacing: Int,
    private val statusBarHeight: Int,
    private val side: IntRect? = null,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = if (side == null) {
        position(anchorBounds, windowSize, layoutDirection, popupContentSize, statusBarHeight)
    } else {
        // A side already ends below the status bar.
        val inSide = anchorBounds.translate(-side.left, -side.top)
        position(inSide, side.size, layoutDirection, popupContentSize, 0) + side.topLeft
    }

    private fun position(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
        statusBarHeight: Int,
    ): IntOffset {
        val position = preferred.calculatePosition(anchorBounds, windowSize, layoutDirection, popupContentSize)
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        val above = anchorBounds.top - spacing - popupContentSize.height
        val y = if (above >= statusBarHeight) above else anchorBounds.bottom + spacing
        var x = position.x
        if (y > maxY) {
            val before = anchorBounds.left - spacing - popupContentSize.width
            val after = anchorBounds.right + spacing
            if (before >= 0) x = before else if (after <= maxX) x = after
        }
        // Not `coerceIn`, which throws where a tall tip's lowest y is under the status bar.
        return IntOffset(x.coerceIn(0, maxX), y.coerceAtMost(maxY).coerceAtLeast(statusBarHeight))
    }
}

@Composable
private fun TipPreview(
    alignment: Alignment,
    @StringRes title: Int,
    @StringRes message: Int,
    anchor: @Composable () -> Unit,
) {
    PracticingPrayerTheme {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.padding(16.dp), contentAlignment = alignment) {
                TourTooltip(
                    isShown = true,
                    title = stringResource(title),
                    message = stringResource(message),
                    onClose = {},
                    content = anchor,
                )
            }
        }
    }
}

@Composable
private fun PreviewAddButton() {
    FloatingActionButton(
        onClick = {},
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_a_card_or_a_collection))
    }
}

@FormFactorPreviews
@Composable
private fun AddCardTipPreview() =
    TipPreview(Alignment.BottomEnd, R.string.create_first_prayer_card, R.string.give_it_a_name) {
        PreviewAddButton()
    }

@FormFactorPreviews
@Composable
private fun CollectionsTipPreview() =
    TipPreview(Alignment.BottomEnd, R.string.collections, R.string.collections_help) { PreviewAddButton() }

@FormFactorPreviews
@Composable
private fun NewPrayerTipPreview() = TipPreview(Alignment.TopEnd, R.string.add_a_prayer, R.string.add_first_prayer) {
    IconButton(onClick = {}) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.new_prayer)) }
}

@FormFactorPreviews
@Composable
private fun PrayerTimeTipPreview() = TipPreview(Alignment.Center, R.string.prayer_time, R.string.pray_one_by_one) {
    PrayerTimeButton(onClick = {})
}
