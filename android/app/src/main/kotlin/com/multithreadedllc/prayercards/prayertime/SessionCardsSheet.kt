package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.BoundOverlayWindow
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.ui.AppModalBottomSheet
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/** Lists the session's cards under their collections. [onSelect] gets the card's place among them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionCardsSheet(
    state: PrayerSessionState,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        // With a half-open step, one back or one swipe would stop there and not close the sheet.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        BoundOverlayWindow()
        SessionCardsContent(state, onSelect)
    }
}

/** The inside of the sheet, apart so that a preview can draw it, which has no window for a sheet. */
@Composable
private fun SessionCardsContent(state: PrayerSessionState, onSelect: (Int) -> Unit) {
    val prayed = stringResource(R.string.prayed)
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.cards),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .semantics { heading() },
        )
        val currentIndex = state.face?.cardIndex
        LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex ?: 0)) {
            itemsIndexed(state.cards, key = { _, card -> card.id }) { index, card ->
                Column {
                    // In the item of the run's first card, so that the list opens at a card by its place.
                    if (index == 0 || state.cards[index - 1].collection?.id != card.collection?.id) {
                        Text(
                            card.collection?.name ?: stringResource(R.string.loose_cards),
                            style = MaterialTheme.typography.titleSmall,
                            color = PracticingPrayerTheme.colors.accentText,
                            modifier = Modifier
                                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp)
                                .semantics { heading() },
                        )
                    }
                    val isCurrent = index == currentIndex
                    ListItem(
                        headlineContent = { Text(card.title) },
                        modifier = Modifier.focusRing(RectangleShape).selectable(selected = isCurrent, onClick = { onSelect(index) }),
                        supportingContent = if (state.isPrayed(card)) {
                            { Text(prayed) }
                        } else {
                            null
                        },
                        trailingContent = if (isCurrent) {
                            {
                                Icon(
                                    painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else {
                            null
                        },
                        // The sheet's own color shows through.
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }
}

@FormFactorPreviews
@Composable
private fun SessionCardsPreview() = PreviewPage {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        SessionCardsContent(sampleSessionState(faceIndex = 1), onSelect = {})
    }
}
