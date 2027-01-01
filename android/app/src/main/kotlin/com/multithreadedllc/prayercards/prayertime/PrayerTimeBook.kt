package com.multithreadedllc.prayercards.prayertime

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.multithreadedllc.prayercards.cards.IndexCardStack
import com.multithreadedllc.prayercards.halfStartAfter
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlin.math.max

/** The margin of the card, the buttons and the next card from the sides of their half. */
internal val BookMargin = 20.dp

private const val NEXT_DIM_ALPHA = 0.62f

/**
 * The two halves of the book layout, which meet at the middle of the fold. Each width runs to its side of
 * the window, so it holds the system inset there.
 */
internal data class PrayerTimeBook(
    val startWidth: Dp,
    val otherWidth: Dp,
    /** The margin on the fold's side of each half, which stops at the edge of a wide fold. */
    val foldMargin: Dp,
    val startInset: Dp,
    val endInset: Dp,
) {
    /** The width of the current card, which the next card takes where its half has the room. */
    val cardWidth: Dp get() = (startWidth - startInset - BookMargin - foldMargin).coerceAtLeast(0.dp)

    companion object {
        fun of(fold: DpRect, windowWidth: Dp, isRtl: Boolean, startInset: Dp, endInset: Dp): PrayerTimeBook {
            val middle = ((fold.left + fold.right) / 2).coerceIn(0.dp, windowWidth)
            val startWidth = if (isRtl) windowWidth - middle else middle
            return PrayerTimeBook(
                startWidth = startWidth,
                otherWidth = windowWidth - startWidth,
                foldMargin = halfStartAfter(fold.left, fold.right) - (fold.left + fold.right) / 2,
                startInset = startInset,
                endInset = endInset,
            )
        }
    }
}

/** The start half inside its inset. */
internal fun Modifier.startHalf(book: PrayerTimeBook): Modifier =
    width(book.startWidth).padding(start = book.startInset)

/**
 * The face Next brings up, dimmed, over an edge for each face after it, or nothing on the last face. It is
 * only to look at, and TalkBack skips it. While [move] runs, the face that was here fades into this one.
 */
@Composable
internal fun NextCard(state: PrayerSessionState, move: CardMove?, maxWidth: Dp, modifier: Modifier = Modifier) {
    val next = state.nextFace
    // Faded by the card's move and not by a Crossfade, which ends at once where animations are removed.
    val fading = move?.left?.let { left ->
        val index = state.faces.indexOfFirst { it.id == left.id }
        if (index < 0) null else state.faces.getOrNull(index + 1)
    }
    val dim = PracticingPrayerTheme.colors.prayerTimeBackground.copy(alpha = NEXT_DIM_ALPHA)
    Box(
        modifier
            .clearAndSetSemantics { next?.let { testTag = "prayer-time-next-${it.id}" } }
            .drawWithContent {
                drawContent()
                drawRect(dim)
            },
    ) {
        listOfNotNull(fading, next).distinctBy { it.id }.forEach { face ->
            key(face.id) {
                val isLeft = face.id != next?.id
                val fade = if (move == null) {
                    Modifier
                } else {
                    Modifier.graphicsLayer { alpha = if (isLeft) 1f - move.progress.value else move.progress.value }
                }
                IndexCardStack(
                    modifier = Modifier.fillMaxSize().then(fade),
                    sheets = IndexCardEdge.count(state.faces.indexOfFirst { it.id == face.id }, state.faces.size),
                    room = IndexCardEdge.MOST,
                    maxWidth = maxWidth,
                ) {
                    IndexCardFace(
                        title = state.cards[face.cardIndex].title,
                        prayers = face.items,
                        modifier = Modifier.fillMaxSize(),
                        number = face.number,
                        count = face.count,
                        answeredIds = state.answeredIds,
                        isPreview = true,
                    )
                }
            }
        }
    }
}

/**
 * Material takes a place for a menu only where the menu ends inside the width it knows for the window. A
 * clipping popup's width leaves out the bars and cutout at the sides, while the button's place counts them,
 * so a button near the end would lose the place that [EndAlignedDropdownMenu]'s offset is for.
 */
private val UnclippedMenu = PopupProperties(focusable = true, clippingEnabled = false)

/**
 * A menu whose end edge is at its button's, so that it opens toward the start and a button beside the fold
 * keeps it on its own half. The button must be as wide as the smallest touch target.
 */
@Composable
internal fun EndAlignedDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MenuDefaults.containerColor,
    content: @Composable ColumnScope.() -> Unit,
) {
    var width by remember { mutableIntStateOf(0) }
    val button = LocalMinimumInteractiveComponentSize.current
    val density = LocalDensity.current
    val x = button - with(density) { width.toDp() }
    // Nothing keeps an unclipped popup off the system bars, so a menu as tall as the window has to stop
    // short of them, by the larger one at both ends because Material centers it.
    val insets = WindowInsets.safeDrawing
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val maxHeight = with(density) {
        (windowHeight - 2 * max(insets.getTop(this), insets.getBottom(this))).coerceAtLeast(0).toDp()
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.heightIn(max = maxHeight).onSizeChanged { width = it.width },
        offset = DpOffset(x, 0.dp),
        properties = UnclippedMenu,
        containerColor = containerColor,
        content = content,
    )
}

/** An unfolded foldable, which the preview holds half-folded with the fold down the middle. */
private const val BOOK_DEVICE = "spec:width=840dp,height=900dp,dpi=320"

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Preview(name = "Book light", device = BOOK_DEVICE)
@Preview(name = "Book dark", device = BOOK_DEVICE, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Book largest text", device = BOOK_DEVICE, fontScale = 2f)
@Composable
private fun BookPreview() = PracticingPrayerTheme {
    val size = currentWindowDpSize()
    val middle = size.width / 2
    PrayerSessionContent(
        state = sampleSessionState(),
        actions = PrayerSessionActions(),
        layout = PrayerTimeLayout.HalfFoldedWide,
        windowWidth = size.width,
        fold = DpRect(left = middle, top = 0.dp, right = middle, bottom = size.height),
    )
}
