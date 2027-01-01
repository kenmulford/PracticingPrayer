package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/** A tag as a button. The tag's color is on the dot only, so no text sits on it. */
@Composable
fun TagChip(
    name: String,
    colorHex: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AssistChip(
        onClick = onClick,
        // The padding keeps a wrapped name off the border.
        label = { Text(name, Modifier.padding(vertical = 4.dp)) },
        // A minimum, so that a name that wraps grows the chip.
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).focusRing(RoundedCornerShape(12.dp)),
        leadingIcon = { TagDot(colorHex, diameter = 12.dp) },
        shape = RoundedCornerShape(12.dp),
        colors = AssistChipDefaults.assistChipColors(labelColor = MaterialTheme.colorScheme.onSurface),
        border = AssistChipDefaults.assistChipBorder(
            enabled = true,
            borderColor = MaterialTheme.colorScheme.outline,
            borderWidth = 1.dp,
        ),
    )
}

@FormFactorPreviews
@Composable
private fun TagChipPreview() = PreviewPage {
    TagChip("Family", "#B84040", onClick = {})
    TagChip("Unreached people groups of the world and the teams that serve among them", "#2E5A9A", onClick = {})
}
