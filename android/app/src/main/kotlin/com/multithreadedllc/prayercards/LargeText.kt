package com.multithreadedllc.prayercards

import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp

/**
 * Whether text is large enough that a row or a group of buttons reflows. iOS switches at its first
 * accessibility size, whose body text is 28 pt against 17 pt by default.
 */
@Composable
@ReadOnlyComposable
fun isLargeText(): Boolean = LocalDensity.current.fontScale >= 1.65f

/** Where a text field's label stands, which at a large size is above the field. */
@Composable
@ReadOnlyComposable
internal fun fieldLabelPosition(): TextFieldLabelPosition =
    if (isLargeText()) TextFieldLabelPosition.Above() else TextFieldLabelPosition.Attached()

/**
 * Whether each of [labels] fits whole on one line of its button, where there is a button for each,
 * they share [width] pixels equally with [gap] between two, and [padding] is at both sides of a label.
 * A row of buttons needs this below the large size too, because a narrow window runs out first.
 * [style] is the one the buttons draw their labels in.
 */
@Composable
internal fun fitOnOneLine(labels: List<String>, width: Int, gap: Dp, padding: Dp, style: TextStyle): Boolean {
    val measurer = rememberTextMeasurer()
    // Rounded to pixels as the layout rounds, so that a label that passes here does not wrap there.
    val room = with(LocalDensity.current) {
        (width - gap.roundToPx() * (labels.size - 1)) / labels.size - padding.roundToPx() * 2
    }
    return labels.all { measurer.measure(it, style, softWrap = false).size.width <= room }
}
