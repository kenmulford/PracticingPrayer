package com.multithreadedllc.prayercards.prayertime

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.stepFocus

private val Spacing = 16.dp
private val MinHeight = 96.dp
private val ButtonShape = RoundedCornerShape(28.dp)
private val Padding = 8.dp
private val IconSize = 24.dp
private val IconGap = 8.dp

/**
 * The buttons under the fold of a level half-folded window, large and of one width in each row. A label goes
 * under its icon where it does not fit beside it. Pause takes a row of its own only where the three labels do
 * not fit in one even so, and where Previous and Next do not either, each takes one, so that no word breaks.
 */
@Composable
internal fun PrayerTimeLargeControls(
    state: PrayerSessionState,
    actions: PrayerSessionActions,
    heldFocus: () -> PrayerCardFocus?,
    modifier: Modifier = Modifier,
) {
    val words = mapOf(
        PrayerSession.BarControl.Previous to stringResource(R.string.previous),
        PrayerSession.BarControl.PauseResume to
            stringResource(if (state.isPaused) R.string.resume else R.string.pause),
        PrayerSession.BarControl.Next to stringResource(R.string.next),
    )
    val style = MaterialTheme.typography.labelLarge.copy(
        fontSize = 20.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 1.2.em,
    )
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val spacing = with(density) { Spacing.roundToPx() }
        val padding = with(density) { 2 * Padding.roundToPx() }
        val icon = with(density) { (IconSize + IconGap).roundToPx() }

        // The width inside each of the buttons that share a row.
        fun room(buttons: Int) = (constraints.maxWidth - spacing * (buttons - 1)) / buttons - padding
        val widths = words.mapValues { (_, word) ->
            measurer.measure(word, style, softWrap = false, maxLines = 1).size.width
        }

        fun fits(row: List<PrayerSession.BarControl>) = row.all { widths.getValue(it) <= room(row.size) }

        val controls = state.barControls(state.isAuto)
        val moves = controls - PrayerSession.BarControl.PauseResume
        val rows = if (fits(controls)) {
            listOf(controls)
        } else {
            val above = (controls - moves).map { listOf(it) }
            above + if (fits(moves)) listOf(moves) else moves.map { listOf(it) }
        }

        val (previousFocus, nextFocus) = stepFocus(state.isFirst)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing)) {
            rows.forEach { row ->
                // All as tall as the tallest.
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(Spacing),
                ) {
                    val size = Modifier.weight(1f).fillMaxHeight().heightIn(min = MinHeight)
                    row.forEach { control ->
                        val word = words.getValue(control)
                        val isBeside = icon + widths.getValue(control) <= room(row.size)
                        when (control) {
                            PrayerSession.BarControl.Previous -> FilledTonalButton(
                                onClick = { actions.onPrevious(heldFocus()) },
                                modifier = size.then(previousFocus).focusRing(ButtonShape)
                                    .testTag(PrayerCardFocus.Previous.tag),
                                enabled = !state.isFirst,
                                shape = ButtonShape,
                                contentPadding = PaddingValues(Padding),
                            ) {
                                LargeLabel(R.drawable.ic_chevron_left, word, style, isBeside)
                            }
                            PrayerSession.BarControl.PauseResume -> PauseResumeButton(
                                isPaused = state.isPaused,
                                actions = actions,
                                contentPadding = PaddingValues(Padding),
                                modifier = size,
                                shape = ButtonShape,
                            ) {
                                val symbol = if (state.isPaused) R.drawable.ic_play_arrow else R.drawable.ic_pause
                                LargeLabel(symbol, word, style, isBeside)
                            }
                            PrayerSession.BarControl.Next -> Button(
                                onClick = { actions.onNext(heldFocus()) },
                                modifier = size.then(nextFocus).focusRing(ButtonShape)
                                    .testTag(PrayerCardFocus.Next.tag),
                                shape = ButtonShape,
                                contentPadding = PaddingValues(Padding),
                            ) {
                                LargeLabel(R.drawable.ic_chevron_right, word, style, isBeside, isSymbolLast = true)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A large button's symbol and word, beside each other or with the symbol on top. */
@Composable
private fun LargeLabel(
    @DrawableRes symbol: Int,
    word: String,
    style: TextStyle,
    isBeside: Boolean,
    isSymbolLast: Boolean = false,
) {
    val icon: @Composable () -> Unit = {
        Icon(
            painterResource(symbol),
            contentDescription = null,
            modifier = Modifier.size(IconSize).testTag("large-button-icon"),
        )
    }
    val label: @Composable () -> Unit = { Text(word, style = style, textAlign = TextAlign.Center) }
    if (isBeside) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(IconGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!isSymbolLast) icon()
            label()
            if (isSymbolLast) icon()
        }
    } else {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            icon()
            label()
        }
    }
}
