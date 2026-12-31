package com.multithreadedllc.prayercards.prayertime

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.multithreadedllc.prayercards.isLargeText

/**
 * Measures every card's name, with and without its number, every prayer and the line about checked
 * prayers as the faces draw them in a card [cardStartMargin] and [cardEndMargin] from the sides of this,
 * and draws none. [faceHeight] is the height inside the card's border. It takes no room, and it must be
 * the first child of the space the card and the buttons share, whose height it reports.
 */
@Composable
internal fun IndexCardRuler(
    cards: List<SessionCard>,
    faceHeight: Int,
    cardStartMargin: Dp,
    cardEndMargin: Dp,
    onMeasured: (PrayerSession.FaceMeasurements) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isAccessibilitySize = isLargeText()
    Layout(
        contents = listOf(
            { cards.forEach { FaceName(it.title, number = 1, count = 1) } },
            { cards.forEach { FaceName(it.title, number = it.prayers.size, count = it.prayers.size) } },
            {
                cards.forEach { card ->
                    // With the answered mark, so that marking a prayer moves it to no other face.
                    card.prayers.forEach {
                        FacePrayer(
                            item = it,
                            isChecked = false,
                            isAnswered = true,
                            onCheckedChange = {},
                            onToggleAnswered = {},
                        )
                    }
                }
            },
            { CheckedLine(isShown = true) },
        ),
        modifier = modifier.clearAndSetSemantics {},
    ) { (names, numberedNames, prayers, checkedLine), constraints ->
        val width = (constraints.maxWidth - cardStartMargin.roundToPx() - cardEndMargin.roundToPx()).coerceAtLeast(0)
        val inner = Constraints.fixedWidth(width)
        val items = cards.flatMap { it.prayers }
        onMeasured(
            PrayerSession.FaceMeasurements(
                faceSize = IntSize(width, faceHeight),
                spaceHeight = constraints.maxHeight,
                spacing = PrayerCardBlueRuleThickness.roundToPx(),
                isAccessibilitySize = isAccessibilitySize,
                nameHeights = cards.indices.associate { cards[it].id to names[it].measure(inner).height },
                numberedNameHeights = cards.indices.associate {
                    cards[it].id to numberedNames[it].measure(inner).height
                },
                prayerHeights = items.indices.associate { items[it].record.id to prayers[it].measure(inner).height },
                checkedLineHeight = checkedLine.single().measure(inner).height,
            ),
        )
        layout(0, 0) {}
    }
}
