package com.multithreadedllc.prayercards

import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.round
import androidx.compose.ui.window.PopupProperties
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.ui.menuContainerColor

/**
 * Material takes a place for a menu only where the menu ends inside the width it knows for the window. A
 * clipping popup's width leaves out the bars and cutout at the sides, while its control's place counts them,
 * so a control near the end would lose the place that the menu's offset is for.
 */
internal val UnclippedMenu = PopupProperties(focusable = true, clippingEnabled = false)

/** Material takes no place for a menu nearer than this to the top or bottom of the window. */
private val MenuWindowMargin = 48.dp

/** The part of [safe] on the side of [fold] that holds the middle of [anchor], all in one window's coordinates. */
internal fun foldSide(safe: DpRect, fold: FoldLayout.Fold, anchor: DpRect): DpRect = with(fold.bounds) {
    if (fold.runsTopToBottom) {
        if (anchor.left + anchor.right < left + right) {
            DpRect(safe.left, safe.top, min(safe.right, halfEndBefore(left, right)), safe.bottom)
        } else {
            DpRect(max(safe.left, halfStartAfter(left, right)), safe.top, safe.right, safe.bottom)
        }
    } else if (anchor.top + anchor.bottom < top + bottom) {
        DpRect(safe.left, safe.top, safe.right, min(safe.bottom, halfEndBefore(top, bottom)))
    } else {
        DpRect(safe.left, max(safe.top, halfStartAfter(top, bottom)), safe.right, safe.bottom)
    }
}

/**
 * Where a menu of [menu] goes when [side] stands for its window, in the order Material tries: at the start or
 * the end of [anchor] and then at the side's edge, and below [anchor], above it, over it and then at the side's
 * edge. [alignsEnd] tries the end first.
 */
internal fun menuPositionInSide(
    side: IntRect,
    anchor: IntRect,
    menu: IntSize,
    layoutDirection: LayoutDirection,
    alignsEnd: Boolean,
): IntOffset {
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val atStart = if (isRtl) anchor.right - menu.width else anchor.left
    val atEnd = if (isRtl) anchor.left else anchor.right - menu.width
    val maxX = (side.right - menu.width).coerceAtLeast(side.left)
    val maxY = (side.bottom - menu.height).coerceAtLeast(side.top)
    val aligned = if (alignsEnd) listOf(atEnd, atStart) else listOf(atStart, atEnd)
    val x = aligned.firstOrNull { it in side.left..side.right - menu.width }
        ?: if (anchor.center.x < side.center.x) side.left else maxX
    val y = listOf(anchor.bottom, anchor.top - menu.height, anchor.top - menu.height / 2)
        .firstOrNull { it in side.top..side.bottom - menu.height }
        ?: if (anchor.center.y < side.center.y) side.top else maxY
    return IntOffset(x.coerceIn(side.left, maxX), y.coerceIn(side.top, maxY))
}

/** The `offset` with which a `DropdownMenu` of [menu] at [anchor] lands on [position]. */
internal fun menuOffset(
    position: IntOffset,
    anchor: IntRect,
    menu: IntSize,
    layoutDirection: LayoutDirection,
): IntOffset = IntOffset(
    // Material counts x toward the end of the layout direction.
    if (layoutDirection == LayoutDirection.Rtl) anchor.right - menu.width - position.x else position.x - anchor.left,
    position.y - anchor.bottom,
)

/** A control's [bounds] in its window, and where that window is on the screen. */
internal data class AnchorPlace(val bounds: IntRect, val windowOnScreen: IntOffset)

internal fun LayoutCoordinates.anchorPlace(): AnchorPlace {
    val inWindow = positionInWindow()
    return AnchorPlace(IntRect(inWindow.round(), size), (positionOnScreen() - inWindow).round())
}

/**
 * The side of a separating fold that holds [anchor], less the system bars, the display cutout and the keyboard,
 * in the coordinates of [anchor]'s window. Null where no fold separates the screen.
 */
@Composable
internal fun sideOfFold(anchor: AnchorPlace?): IntRect? {
    val fold = LocalFoldLayout.current.fold?.takeIf { it.isSeparating } ?: return null
    val app = LocalActivity.current?.window?.decorView ?: return null
    if (anchor == null) return null
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime.getBottom(density)
    val window: View = LocalView.current.rootView
    // The fold and the system bars are the app window's, and a dialog's window is not where that one is.
    val appOnScreen = IntArray(2).also(app::getLocationOnScreen)
    val shift = IntOffset(appOnScreen[0], appOnScreen[1]) - anchor.windowOnScreen
    val edges = ViewCompat.getRootWindowInsets(app)
        ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
    val inApp = anchor.bounds.translate(-shift.x, -shift.y)
    val side = with(density) {
        val safe = DpRect(
            (edges?.left ?: 0).toDp(),
            (edges?.top ?: 0).toDp(),
            (app.width - (edges?.right ?: 0)).toDp(),
            (app.height - (edges?.bottom ?: 0)).toDp(),
        )
        val control = DpRect(inApp.left.toDp(), inApp.top.toDp(), inApp.right.toDp(), inApp.bottom.toDp())
        val inSide = foldSide(safe, fold, control)
        IntRect(inSide.left.roundToPx(), inSide.top.roundToPx(), inSide.right.roundToPx(), inSide.bottom.roundToPx())
    }.translate(shift)
    return if (keyboard > 0) {
        IntRect(side.left, side.top, side.right, minOf(side.bottom, window.height - keyboard))
    } else {
        side
    }
}

private class Placed(val offset: DpOffset, val maxWidth: Int, val maxHeight: Int)

/**
 * A `DropdownMenu` that takes the side of a separating fold that holds its control as its window, and is
 * Material's own menu elsewhere. Its window is as secure as the main one. It goes in the node that holds the
 * control, because that node is where Material places a menu. [alignsEnd] is for a menu whose end is at its
 * control's, and [matchesAnchorWidth] for one as wide as its control.
 */
@Composable
internal fun FoldDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    properties: PopupProperties = PopupProperties(focusable = true),
    alignsEnd: Boolean = false,
    matchesAnchorWidth: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var anchor by remember { mutableStateOf<AnchorPlace?>(null) }
    // Opening a menu hides the keyboard, which can scroll the control across the fold, so the side is the one
    // that held the control when the menu opened.
    var openedAt by remember(expanded, LocalFoldLayout.current.fold) { mutableStateOf<AnchorPlace?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    if (expanded) {
        Spacer(
            Modifier.onGloballyPositioned {
                anchor = it.parentLayoutCoordinates?.anchorPlace()
                if (openedAt == null) openedAt = anchor
            },
        )
    }
    val side = sideOfFold(openedAt ?: anchor)
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val windowHeight = LocalActivity.current?.window?.decorView?.height ?: 0
    val windowWidth = LocalActivity.current?.window?.decorView?.width ?: 0
    val at = anchor
    val placed = if (side == null || at == null) {
        null
    } else {
        val margin = with(density) { MenuWindowMargin.roundToPx() }
        val room = IntRect(
            maxOf(side.left, 0),
            maxOf(side.top, margin),
            minOf(side.right, windowWidth),
            minOf(side.bottom, windowHeight - margin),
        )
        val position = menuPositionInSide(room, at.bounds, size, layoutDirection, alignsEnd)
        val by = menuOffset(position, at.bounds, size, layoutDirection)
        val offsetDp = with(density) { DpOffset(by.x.toDp(), by.y.toDp()) }
        Placed(offsetDp, room.width.coerceAtLeast(0), room.height.coerceAtLeast(0))
    }
    val limits = if (placed == null) {
        Modifier
    } else {
        with(density) {
            val widths = if (matchesAnchorWidth && at != null) {
                Modifier.width(minOf(at.bounds.width, placed.maxWidth).toDp())
            } else {
                Modifier.widthIn(max = placed.maxWidth.toDp())
            }
            widths.heightIn(max = placed.maxHeight.toDp())
        }
    }
    val isSeparating = LocalFoldLayout.current.fold?.isSeparating == true
    // A popup that goes from unclipped back to clipping does not land where a new one does, so a change of posture
    // builds a new one.
    key(isSeparating) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            modifier = modifier.then(limits).onSizeChanged { size = it },
            offset = placed?.offset ?: offset,
            properties = if (isSeparating) UnclippedMenu else properties,
            containerColor = menuContainerColor,
        ) {
            SecureMenuWindow()
            content()
        }
    }
}

/**
 * A field's menu, which is Material's exposed menu unless a fold separates the screen. Material places that one
 * by the whole window, so there it is a [FoldDropdownMenu] as wide as the field.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExposedDropdownMenuBoxScope.FoldExposedDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalFoldLayout.current.fold?.isSeparating == true) {
        FoldDropdownMenu(expanded, onDismissRequest, matchesAnchorWidth = true, content = content)
    } else {
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            containerColor = menuContainerColor,
        ) {
            SecureMenuWindow()
            content()
        }
    }
}
