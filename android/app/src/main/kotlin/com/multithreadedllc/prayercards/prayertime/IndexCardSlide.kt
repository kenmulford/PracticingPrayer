package com.multithreadedllc.prayercards.prayertime

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import com.multithreadedllc.prayercards.ui.animationsRemoved
import kotlinx.coroutines.withContext

// At the system's scale of 0 Compose ends an animation on the next frame, so the cross-fade sets its own.
private object FullMotion : MotionDurationScale {
    override val scaleFactor = 1f
}

/**
 * A move from the face [left] to another, which cross-fades with [fades] and else slides. Null is the
 * end screen.
 */
internal class CardMove(val left: PrayerSession.Face?, val isForward: Boolean, val fades: Boolean) {
    val progress = Animatable(0f, visibilityThreshold = 0.001f)
    var isDone by mutableStateOf(false)
        private set

    suspend fun run() {
        if (fades) {
            withContext(FullMotion) { progress.animateTo(1f, tween(durationMillis = 300)) }
        } else {
            progress.animateTo(1f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow))
        }
        isDone = true
    }
}

private class LastShown(var faceIndex: Int, var face: PrayerSession.Face?, var moves: Int)

/**
 * The move under way, or null. One starts only when [moves] changes, so a face that opens, is restored
 * or is split again shows with no animation. A split during a move leaves it running, because going
 * back from the end screen after a change of size splits the cards again at once.
 */
@Composable
internal fun rememberCardMove(faceIndex: Int, face: PrayerSession.Face?, moves: Int): CardMove? {
    val isRemoved = animationsRemoved()
    val last = remember { LastShown(faceIndex, face, moves) }
    val move = remember(moves) {
        if (moves == last.moves || face?.id == last.face?.id) {
            null
        } else {
            CardMove(left = last.face, isForward = faceIndex > last.faceIndex, fades = isRemoved)
        }
    }
    SideEffect {
        last.faceIndex = faceIndex
        last.face = face
        last.moves = moves
    }
    LaunchedEffect(move) { move?.run() }
    return move?.takeIf { !it.isDone && it.left?.id != face?.id }
}

/**
 * Draws a face, or the end screen, as [move] has it. Of the two faces of a slide, only the earlier one
 * moves, by [exit] pixels to be off the window. The face being left is out of reach.
 */
internal fun Modifier.cardMove(move: CardMove?, isLeft: Boolean, exit: Float): Modifier {
    if (move == null) return this
    val layer = graphicsLayer {
        val progress = move.progress.value
        if (move.fades) {
            alpha = if (isLeft) 1f - progress else progress
        } else if (isLeft == move.isForward) {
            translationX = exit * if (isLeft) progress else 1f - progress
        }
    }
    return if (isLeft) layer.outOfReach() else layer
}

private fun Modifier.outOfReach(): Modifier =
    clearAndSetSemantics { testTag = "prayer-time-left" }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
