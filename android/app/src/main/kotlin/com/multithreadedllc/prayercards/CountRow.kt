package com.multithreadedllc.prayercards

import androidx.annotation.PluralsRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/** A count and the plurals resource that names its unit, such as `R.plurals.card_count`. */
data class RowCount(val value: Int, @param:PluralsRes val unit: Int)

/** The mark of a row on the collections and Settings screens, which is rounder than the mark of a row elsewhere. */
internal val CollectionsMarkedRowShape = RoundedCornerShape(28.dp)

/**
 * A list row with a count at its end. At large text the count goes under the other lines with its
 * unit, because the name needs the width. A null [onClick] makes a row that cannot be tapped or held.
 * [isMarked] marks the row whose page the other pane shows.
 */
@Composable
fun CountRow(
    name: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    secondLine: String? = null,
    count: RowCount? = null,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    isMarked: Boolean = false,
    markedShape: Shape = MarkedRowShape,
) = CountRow(
    nameContent = { Text(name) },
    onClick = onClick,
    modifier = modifier,
    secondLine = secondLine,
    count = count,
    onLongClick = onLongClick,
    leading = leading,
    trailing = trailing,
    isMarked = isMarked,
    markedShape = markedShape,
)

/** A [CountRow] whose name is more than a string. [nameContent] takes the name's color and style. */
@Composable
fun CountRow(
    nameContent: @Composable () -> Unit,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    secondLine: String? = null,
    count: RowCount? = null,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    isMarked: Boolean = false,
    markedShape: Shape = MarkedRowShape,
    role: Role? = null,
) {
    val large = isLargeText()
    val countWithUnit = count?.let { pluralStringResource(it.unit, it.value, it.value) }
    val twoLines = secondLine != null || (large && count != null)
    val colors = MaterialTheme.colorScheme
    val nameColor = if (isMarked) colors.onSecondaryContainer else colors.onSurface
    val secondaryColor = if (isMarked) colors.onSecondaryContainer else colors.onSurfaceVariant
    val secondaryStyle = MaterialTheme.typography.bodyMedium
    val outline = chosenOutlineWidth(isMarked)
    val marked = markedRow(isMarked, outline, markedShape)
    val margin = if (isMarked) MarkedRowMargin else 0.dp

    // A row that cannot be tapped is still read as one item.
    val interaction = if (onClick == null) {
        Modifier.semantics(mergeDescendants = true) {}
    } else {
        Modifier
            .secondaryClick(onLongClick)
            // Inside a marked row's outline, so that both show.
            .focusRing(if (isMarked) markedShape else RectangleShape, outline)
            .combinedClickable(role = role, onClick = onClick, onLongClick = onLongClick)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            // Before the interaction, so that the press effect stops at the mark's corners.
            .then(marked)
            .then(interaction)
            .heightIn(min = if (twoLines) 64.dp else 56.dp)
            .padding(start = 16.dp - margin, top = 8.dp, end = 20.dp - margin, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides secondaryColor) { leading?.invoke() }
        Column(Modifier.weight(1f)) {
            CompositionLocalProvider(LocalContentColor provides nameColor) {
                ProvideTextStyle(MaterialTheme.typography.bodyLarge, nameContent)
            }
            if (secondLine != null) {
                Text(secondLine, color = secondaryColor, style = secondaryStyle)
            }
            if (large && countWithUnit != null) {
                Text(countWithUnit, color = secondaryColor, style = secondaryStyle)
            }
        }
        if (!large && count != null && countWithUnit != null) {
            Text(
                text = groupedCount(count.value, LocalConfiguration.current.locales[0]),
                // A screen reader hears the unit that the eye gets from the list.
                modifier = Modifier.semantics { contentDescription = countWithUnit },
                color = secondaryColor,
                style = secondaryStyle,
            )
        }
        CompositionLocalProvider(LocalContentColor provides secondaryColor) { trailing?.invoke() }
    }
}

@FormFactorPreviews
@Composable
private fun CountRowPreview() = PreviewPage {
    val cards = @Composable { Icon(painterResource(R.drawable.ic_cards_stack), contentDescription = null) }
    CountRow("Church", onClick = {}, count = RowCount(5, R.plurals.card_count), leading = cards)
    CountRow("System", onClick = {}, secondLine = "Recently Notified", count = RowCount(1, R.plurals.card_count))
    CountRow(
        "A collection with a name long enough to wrap onto a second line of a phone",
        onClick = {},
        count = RowCount(12, R.plurals.card_count),
        leading = cards,
    )
    CountRow(
        "Archived Cards",
        onClick = {},
        leading = cards,
        trailing = { Icon(painterResource(R.drawable.ic_lock), contentDescription = null) },
    )
}
