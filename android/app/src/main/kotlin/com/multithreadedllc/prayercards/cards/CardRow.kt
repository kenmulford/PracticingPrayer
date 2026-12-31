package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.CollectionsMarkedRowShape
import com.multithreadedllc.prayercards.CountRow
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.RowCount
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/**
 * A search result: the card's name, the hidden mark on a Hidden card, a star on a favorite and the
 * number of its active prayers. [isMarked] marks the row of the card that the other pane shows.
 */
@Composable
internal fun CardRow(
    item: CardListItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isHidden: Boolean = false,
    isMarked: Boolean = false,
) {
    CountRow(
        name = item.card.title,
        onClick = onClick,
        modifier = modifier,
        isMarked = isMarked,
        markedShape = CollectionsMarkedRowShape,
        count = item.activePrayerCount?.takeIf { it > 0 }?.let { RowCount(it, R.plurals.prayer_count) },
        trailing = if (isHidden || item.card.isFavorite) {
            {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isHidden) {
                        Icon(
                            painterResource(R.drawable.ic_visibility_off),
                            contentDescription = stringResource(R.string.hidden),
                        )
                    }
                    if (item.card.isFavorite) {
                        Icon(
                            painterResource(R.drawable.ic_star),
                            contentDescription = stringResource(R.string.favorite),
                            tint = PracticingPrayerTheme.colors.favoriteStar,
                        )
                    }
                }
            }
        } else {
            null
        },
    )
}
