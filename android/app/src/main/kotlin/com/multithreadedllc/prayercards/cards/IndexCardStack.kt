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
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/** [card] on top of two sheets that show below it, which says there are more cards. */
@Composable
fun IndexCardStack(
    modifier: Modifier = Modifier,
    card: @Composable () -> Unit,
) {
    Box(modifier.indexCardWidth()) {
        Sheet(Modifier.matchParentSize().padding(start = 12.dp, top = 12.dp, end = 12.dp))
        Sheet(Modifier.matchParentSize().padding(start = 6.dp, top = 6.dp, end = 6.dp, bottom = 6.dp))
        Box(Modifier.padding(bottom = 12.dp), propagateMinConstraints = true) {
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
