package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/**
 * A tag's color as a circle [diameter] wide. The gap and ring around it, 2 dp more on each side,
 * keep a dark color visible on dark paper and a light one on light paper.
 */
@Composable
fun TagDot(
    colorHex: String?,
    modifier: Modifier = Modifier,
    diameter: Dp = 16.dp,
) {
    val color = tagColor(colorHex)
    val gap = MaterialTheme.colorScheme.surface
    val ring = MaterialTheme.colorScheme.outline
    Spacer(
        modifier
            .size(diameter + 4.dp)
            .drawBehind {
                val radius = diameter.toPx() / 2
                drawCircle(ring, radius = radius + 2.dp.toPx())
                drawCircle(gap, radius = radius + 1.dp.toPx())
                drawCircle(color, radius = radius)
            },
    )
}

@FormFactorPreviews
@Composable
private fun TagDotPreview() = PreviewPage {
    UserColorStore.defaultPaletteHexValues.forEach { TagDot(it) }
    TagDot(null, diameter = 14.dp)
}
