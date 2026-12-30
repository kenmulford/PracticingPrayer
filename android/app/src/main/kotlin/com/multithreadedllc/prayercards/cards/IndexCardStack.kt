package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/** How far each sheet is inset from the one above it, and shows below it. */
private val SheetStep = 6.dp

/**
 * [card] on top of [sheets] that show below it, which says there are more cards. Room for [room] sheets
 * is kept under the card, so that a change of [sheets] does not resize it. [maxWidth] is the card's
 * largest width.
 */
@Composable
fun IndexCardStack(
    modifier: Modifier = Modifier,
    sheets: Int = 2,
    room: Int = 2,
    maxWidth: Dp = IndexCardMaxWidth,
    card: @Composable () -> Unit,
) {
    Box(modifier.indexCardWidth(maxWidth)) {
        // The farthest first, so that each nearer sheet lies on it.
        for (depth in sheets downTo 1) {
            val inset = SheetStep * depth
            Sheet(
                Modifier
                    .matchParentSize()
                    .padding(start = inset, top = inset, end = inset, bottom = SheetStep * (room - depth)),
            )
        }
        Box(Modifier.padding(bottom = SheetStep * room), propagateMinConstraints = true) {
            card()
        }
    }
}

@Composable
private fun Sheet(modifier: Modifier) {
    Spacer(
        modifier
            .background(PracticingPrayerTheme.colors.cardsUnderneath, IndexCardShape)
            .border(IndexCardBorderWidth, MaterialTheme.colorScheme.outlineVariant, IndexCardShape),
    )
}

@FormFactorPreviews
@Composable
private fun IndexCardStackPreview() = PreviewPage {
    IndexCardStack {
        IndexCard(
            header = {
                Text("Today", style = PracticingPrayerTheme.typography.cardName)
            },
        ) {
            line { Text("It's Been a While") }
            line { Text("Unanswered") }
        }
    }
}
