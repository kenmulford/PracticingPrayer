package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.LayoutScopeMarker
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

internal val IndexCardShape = RoundedCornerShape(8.dp)
internal val IndexCardBorderWidth = 1.dp
internal val IndexCardHeaderTopPadding = 14.dp

/** Longer lines are harder to read. */
internal val IndexCardMaxWidth = 600.dp

/** Fills the space up to [max] and centers in a wider one. An unspecified [max] is none. */
internal fun Modifier.indexCardWidth(max: Dp = IndexCardMaxWidth): Modifier =
    fillMaxWidth().wrapContentWidth().widthIn(max = max).fillMaxWidth()

/** The space at each side of a card's header and lines, less with large text. */
@Composable
internal fun indexCardSidePadding(): Dp = if (isLargeText()) 10.dp else 18.dp

/** Collects the lines of an [IndexCard], so that the card draws the rules between them. */
@LayoutScopeMarker
class IndexCardScope internal constructor(private val side: Dp) {
    internal class Line(val key: Any?, val content: @Composable () -> Unit)

    internal val lines = mutableListOf<Line>()

    /**
     * [modifier] wraps the line's padding, so a `clickable` in it covers the whole line. A line with a [key]
     * stays the same node when the lines above change, and so keeps its focus.
     */
    fun line(modifier: Modifier = Modifier, key: Any? = null, content: @Composable RowScope.() -> Unit) {
        lines += Line(key) {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = side, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }

    /**
     * A line that [content] fills from edge to edge and pads itself, as a row with swipes has to. [key]
     * keeps the line's state with it when the lines above change.
     */
    fun fullLine(key: Any, content: @Composable () -> Unit) {
        lines += Line(key, content)
    }
}

/** A card of paper: [header] over a red rule, then each line of [lines] with a blue rule between two. */
@Composable
fun IndexCard(
    header: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = PracticingPrayerTheme.colors.paper,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    lines: IndexCardScope.() -> Unit = {},
) {
    val side = indexCardSidePadding()
    OutlinedCard(
        modifier = modifier.indexCardWidth(),
        shape = IndexCardShape,
        colors = CardDefaults.outlinedCardColors(containerColor = containerColor, contentColor = contentColor),
        border = BorderStroke(IndexCardBorderWidth, borderColor),
    ) {
        // The border is drawn over the content, so without this it would cover the red rule of a
        // card with no lines.
        Column(Modifier.padding(bottom = IndexCardBorderWidth)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = side, top = IndexCardHeaderTopPadding, end = side, bottom = 10.dp),
                content = header,
            )
            HorizontalDivider(thickness = 2.dp, color = PracticingPrayerTheme.colors.redRule)
            IndexCardScope(side).apply(lines).lines.forEachIndexed { index, line ->
                key(line.key ?: index) {
                    if (index > 0) {
                        HorizontalDivider(thickness = 1.dp, color = PracticingPrayerTheme.colors.blueRule)
                    }
                    line.content()
                }
            }
        }
    }
}

@FormFactorPreviews
@Composable
private fun IndexCardPreview() = PreviewPage {
    IndexCard(
        header = {
            Text("Sarah Mitchell", style = PracticingPrayerTheme.typography.cardName)
        },
    ) {
        line(Modifier.clickable {}) { Text("Healing after knee surgery") }
        line { Text("Wisdom for the decision about her mother's care and where she will live next year") }
    }
    IndexCard(
        header = {
            Text(
                "A card with a name long enough to wrap onto a second line",
                style = PracticingPrayerTheme.typography.openedCardName,
            )
        },
    )
}
