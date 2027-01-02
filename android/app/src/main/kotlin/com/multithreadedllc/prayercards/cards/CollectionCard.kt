package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.chosenOutline
import com.multithreadedllc.prayercards.chosenOutlineWidth
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.groupedCount
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.secondaryClick
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

private val SymbolSize = 20.dp
private val SelectedOutlineWidth = 3.dp

/** Where a card's words come from, so that a JVM test can read them with no resources. */
internal class CardWords(
    val string: (id: Int) -> String,
    val plural: (id: Int, count: Int) -> String,
)

/** What a card in a collection shows and says. A masked card takes nothing from its record. */
internal data class CollectionCardContent(
    val isLocked: Boolean,
    val name: String,
    val isFavorite: Boolean,
    val isHidden: Boolean = false,
    /** Active prayers, null when locked. */
    val count: Int?,
    val lines: List<Line>,
    val voiceOverLabel: String,
) {
    /** [isSecondary] is for a line that is not a prayer: the count of the rest, or why none show. */
    data class Line(val text: String, val isSecondary: Boolean = false)

    companion object {
        fun of(item: CardListItem, words: CardWords, isHidden: Boolean = false): CollectionCardContent {
            if (item.isMasked) {
                return CollectionCardContent(
                    isLocked = true,
                    name = words.string(R.string.protected_label),
                    isFavorite = false,
                    count = null,
                    lines = listOf(Line(words.string(R.string.unlock_to_see_prayers), isSecondary = true)),
                    voiceOverLabel = words.string(R.string.protected_locked),
                )
            }

            val name = item.card.title
            val isFavorite = item.card.isFavorite
            val count = item.activePrayerCount ?: 0
            val previews = item.previewTitles.map { Line(it) }
            val lines = if (count == 0) {
                val note = if (item.hasAnsweredPrayers == true) {
                    R.string.collection_card_no_active_prayers
                } else {
                    R.string.no_prayers_yet
                }
                listOf(Line(words.string(note), isSecondary = true))
            } else {
                val rest = count - previews.size
                if (rest > 0) {
                    previews + Line(words.plural(R.plurals.more_prayers, rest), isSecondary = true)
                } else {
                    previews
                }
            }
            val spoken = buildList {
                add(name)
                if (isHidden) add(words.string(R.string.hidden))
                if (isFavorite) add(words.string(R.string.favorite))
                if (count > 0) {
                    add(words.plural(R.plurals.active_prayer_count, count))
                    addAll(lines.filterNot { it.isSecondary }.map { it.text })
                } else {
                    addAll(lines.map { it.text })
                }
            }
            return CollectionCardContent(
                isLocked = false,
                name = name,
                isFavorite = isFavorite,
                isHidden = isHidden,
                count = count,
                lines = lines,
                voiceOverLabel = spoken.joinToString(", "),
            )
        }
    }
}

/**
 * One card of a collection's page, which a screen reader takes as one item. A null [onClick] is for a
 * card that takes no tap or long press and shows no press effect. [isSelected] is null outside selection
 * and for a card that cannot be selected. [isMarked] marks the card that the other pane shows.
 */
@Composable
internal fun CollectionCard(
    content: CollectionCardContent,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    isSelected: Boolean? = null,
    isMarked: Boolean = false,
) {
    val selectedOutline = MaterialTheme.colorScheme.primary
    val markedOutline = chosenOutlineWidth(isMarked)
    Box(
        modifier
            // Before the clip, so that the press effect stops at the card's own corners.
            .indexCardWidth()
            .clip(IndexCardShape)
            .then(
                if (onClick != null) {
                    Modifier
                        .secondaryClick(onLongClick)
                        // Inside a selected or marked card's outline, so that both show.
                        .focusRing(IndexCardShape, if (isSelected == true) SelectedOutlineWidth else markedOutline)
                        .combinedClickable(
                            onClick = onClick,
                            onLongClick = onLongClick,
                            onLongClickLabel = onLongClickLabel,
                        )
                } else {
                    Modifier
                },
            )
            // After the width, so that the outline stays at the card's edges in a wide window.
            .then(
                if (isSelected == true) {
                    Modifier.border(SelectedOutlineWidth, selectedOutline, IndexCardShape)
                } else {
                    Modifier
                },
            )
            .chosenOutline(markedOutline, IndexCardShape)
            .semantics(mergeDescendants = true) {
                contentDescription = content.voiceOverLabel
                // While cards are being selected, "selected" speaks of the selection.
                if (isSelected != null) selected = isSelected else if (isMarked && !content.isLocked) selected = true
            },
    ) {
        // Cleared, or a screen reader would read every line again after the label.
        CollectionCardFace(content, Modifier.clearAndSetSemantics {}, isMarked)
    }
}

/** The drawing of a [CollectionCard]. */
@Composable
internal fun CollectionCardFace(
    content: CollectionCardContent,
    modifier: Modifier = Modifier,
    isMarked: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    IndexCard(
        header = { CardHeader(content) },
        modifier = modifier,
        containerColor = if (isMarked) colors.secondaryContainer else PracticingPrayerTheme.colors.paper,
        contentColor = if (isMarked) colors.onSecondaryContainer else colors.onSurface,
        borderColor = colors.outlineVariant,
    ) {
        content.lines.forEach { words -> line { CardLine(words) } }
    }
}

@Composable
private fun ColumnScope.CardHeader(content: CollectionCardContent) {
    val large = isLargeText()
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (content.isLocked) {
            Icon(painterResource(R.drawable.ic_lock), null, Modifier.size(SymbolSize), tint = secondary)
        }
        Row(
            modifier = Modifier.weight(1f).alignByBaseline(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = content.name,
                style = PracticingPrayerTheme.typography.cardName,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (content.isHidden) {
                Icon(
                    painterResource(R.drawable.ic_visibility_off),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 6.dp).size(SymbolSize),
                    tint = secondary,
                )
            }
            if (content.isFavorite) {
                Icon(
                    painterResource(R.drawable.ic_star),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 6.dp).size(SymbolSize),
                    tint = PracticingPrayerTheme.colors.favoriteStar,
                )
            }
        }
        if (!large && content.count != null) {
            Text(
                text = groupedCount(content.count, LocalConfiguration.current.locales[0]),
                color = secondary,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
    if (large && content.count != null) {
        Text(
            text = pluralStringResource(R.plurals.prayer_count, content.count, content.count),
            color = secondary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun CardLine(line: CollectionCardContent.Line) {
    if (line.isSecondary) {
        Text(
            text = line.text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    } else {
        Text(line.text, style = MaterialTheme.typography.bodyLarge)
    }
}
