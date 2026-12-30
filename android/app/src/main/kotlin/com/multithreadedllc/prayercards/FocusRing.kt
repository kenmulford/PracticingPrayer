package com.multithreadedllc.prayercards

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val StrokeWidth = 2.dp

/** What a Material button or icon button leaves around the part that it paints, inside its touch target. */
internal val TouchTargetMargin = 4.dp

/**
 * Draws the keyboard focus ring inside [shape] while the control that follows this modifier has focus. The
 * insets pull the ring in to what a Material control paints, where its touch target is larger.
 */
internal fun Modifier.focusRing(shape: Shape, insetX: Dp = 0.dp, insetY: Dp = insetX): Modifier =
    // Composed, so that a lazy list's and an index card's builders can ask for it outside composition.
    composed {
        val colors = MaterialTheme.colorScheme
        FocusRingElement(shape, colors.onSurface, colors.surface, insetX, insetY)
    }

/** The same ring, for a control that shows the focus of something else. */
@Composable
internal fun Modifier.ringWhile(isShown: Boolean, shape: Shape, insetY: Dp = 0.dp): Modifier {
    val colors = MaterialTheme.colorScheme
    return drawWithContent {
        drawContent()
        if (isShown) drawRing(shape, colors.onSurface, colors.surface, 0.dp, insetY)
    }
}

private data class FocusRingElement(
    val shape: Shape,
    val outer: Color,
    val inner: Color,
    val insetX: Dp,
    val insetY: Dp,
) : ModifierNodeElement<FocusRingNode>() {
    override fun create() = FocusRingNode(shape, outer, inner, insetX, insetY)

    override fun update(node: FocusRingNode) {
        node.shape = shape
        node.outer = outer
        node.inner = inner
        node.insetX = insetX
        node.insetY = insetY
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "focusRing"
    }
}

private class FocusRingNode(
    var shape: Shape,
    var outer: Color,
    var inner: Color,
    var insetX: Dp,
    var insetY: Dp,
) : Modifier.Node(), FocusEventModifierNode, DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var isFocused = false

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.isFocused != isFocused) {
            isFocused = focusState.isFocused
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        // Focus stays on a control when a touch follows the keyboard, and touch shows no ring.
        if (isFocused && currentValueOf(LocalInputModeManager).inputMode == InputMode.Keyboard) {
            drawRing(shape, outer, inner, insetX, insetY)
        }
    }
}

// Two strokes, so that the ring shows on every fill and differs from a selected card's one outline.
private fun DrawScope.drawRing(shape: Shape, outer: Color, inner: Color, insetX: Dp, insetY: Dp) {
    val painted = size.copy(
        width = size.width - insetX.toPx() * 2,
        height = size.height - insetY.toPx() * 2,
    )
    val outline = shape.createOutline(painted, layoutDirection, this)
    val bounds = Path().apply { addOutline(outline) }
    translate(insetX.toPx(), insetY.toPx()) {
        // Half of each stroke falls outside the shape and is clipped away, which keeps the ring inside it.
        clipPath(bounds) {
            drawOutline(outline, inner, style = Stroke((StrokeWidth * 4).toPx()))
            drawOutline(outline, outer, style = Stroke((StrokeWidth * 2).toPx()))
        }
    }
}
