package com.multithreadedllc.prayercards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected as isSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

private val SegmentGap = 2.dp
private val SegmentPadding = 12.dp
private val InnerCorner = CornerSize(8.dp)
private val OuterCorner = CornerSize(50)

/**
 * One choice out of a few, as connected buttons. When the text is large, or a word would not fit its
 * segment, it is one button that opens a menu of the choices.
 */
@Composable
fun <T> SegmentButtons(
    choices: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val labels = choices.map { label(it) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelLarge
        val room = with(LocalDensity.current) {
            ((maxWidth - SegmentGap * (choices.size - 1)) / choices.size - SegmentPadding * 2).toPx()
        }
        // A label may wrap between its words, so each word is measured alone.
        val fits = labels.all { text ->
            text.split(' ').all { measurer.measure(it, style, softWrap = false).size.width <= room }
        }
        if (fits && !isLargeText()) {
            Segments(choices, labels, selected, onSelect, enabled)
        } else {
            ChoiceMenu(choices, labels, selected, onSelect, enabled)
        }
    }
}

@Composable
private fun <T> Segments(
    choices: List<T>,
    labels: List<String>,
    selected: T,
    onSelect: (T) -> Unit,
    enabled: Boolean,
) {
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        // The row takes this as an overlap, so a negative one is a gap.
        space = -SegmentGap,
    ) {
        choices.forEachIndexed { index, choice ->
            val chosen = choice == selected
            val start = if (index == 0) OuterCorner else InnerCorner
            val end = if (index == choices.lastIndex) OuterCorner else InnerCorner
            val shape = if (chosen) CircleShape else RoundedCornerShape(start, end, end, start)
            SegmentedButton(
                selected = chosen,
                onClick = { onSelect(choice) },
                shape = shape,
                modifier = Modifier.focusRing(shape).fillMaxHeight(),
                enabled = enabled,
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primary,
                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                    inactiveContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    inactiveContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
                border = BorderStroke(0.dp, Color.Transparent),
                contentPadding = PaddingValues(horizontal = SegmentPadding, vertical = 8.dp),
                icon = {},
            ) {
                Text(labels[index], textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun <T> ChoiceMenu(
    choices: List<T>,
    labels: List<String>,
    selected: T,
    onSelect: (T) -> Unit,
    enabled: Boolean,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        FilledTonalButton(
            onClick = { open = true },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { role = Role.DropdownList }.keepsFocus("choice").focusRing(RoundedCornerShape(12.dp)),
            enabled = enabled,
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(labels.getOrElse(choices.indexOf(selected)) { "" }, Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(8.dp))
            Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SecureMenuWindow()
            choices.forEachIndexed { index, choice ->
                val current = choice == selected
                DropdownMenuItem(
                    text = { Text(labels[index]) },
                    onClick = {
                        open = false
                        onSelect(choice)
                    },
                    modifier = Modifier.semantics { isSelected = current }.focusRing(RectangleShape),
                    trailingIcon = if (current) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@FormFactorPreviews
@Composable
private fun SegmentButtonsPreview() = PreviewPage {
    SegmentButtons(
        choices = listOf(R.string.active, R.string.answered, R.string.all),
        selected = R.string.active,
        onSelect = {},
        label = { stringResource(it) },
    )
    SegmentButtons(
        choices = listOf(R.string.new_card, R.string.existing_card),
        selected = R.string.existing_card,
        onSelect = {},
        label = { stringResource(it) },
    )
}
