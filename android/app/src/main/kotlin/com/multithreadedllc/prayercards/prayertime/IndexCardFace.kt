package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.multithreadedllc.prayercards.cards.IndexCardBorderWidth
import com.multithreadedllc.prayercards.cards.IndexCardHeaderTopPadding
import com.multithreadedllc.prayercards.cards.IndexCardShape
import com.multithreadedllc.prayercards.cards.indexCardSidePadding
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/**
 * A card of Prayer Time, which fills the space it is given, so `IndexCard` with its largest width does not
 * serve. [title] stays in place over [prayers], which scroll.
 */
@Composable
internal fun IndexCardFace(title: String, prayers: List<PrayerListItem>, modifier: Modifier = Modifier) {
    val side = indexCardSidePadding()
    OutlinedCard(
        modifier = modifier.testTag("prayer-time-card"),
        shape = IndexCardShape,
        colors = CardDefaults.outlinedCardColors(
            containerColor = PracticingPrayerTheme.colors.paper,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(IndexCardBorderWidth, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxSize().padding(bottom = IndexCardBorderWidth)) {
            Text(
                title,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = side, top = IndexCardHeaderTopPadding, end = side, bottom = 10.dp)
                    .semantics { heading() },
                style = PracticingPrayerTheme.typography.openedCardName,
            )
            HorizontalDivider(thickness = 2.dp, color = PracticingPrayerTheme.colors.redRule)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                prayers.forEachIndexed { index, item ->
                    if (index > 0) {
                        HorizontalDivider(thickness = 1.dp, color = PracticingPrayerTheme.colors.blueRule)
                    }
                    FacePrayer(item, Modifier.fillMaxWidth().padding(horizontal = side, vertical = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun FacePrayer(item: PrayerListItem, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            item.record.title,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 1.3.em,
            ),
        )
        item.record.details?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                modifier = Modifier.padding(top = 2.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun IndexCardFacePreview() = PreviewPage {
    val prayer = samplePrayer(1, "Healing after knee surgery", "Sarah Mitchell")
    IndexCardFace(
        title = "Sarah Mitchell",
        prayers = listOf(
            prayer.copy(record = prayer.record.copy(details = "Surgery is on Tuesday.")),
            samplePrayer(2, "Peace for Eli", "Sarah Mitchell"),
        ),
        modifier = Modifier.size(width = 320.dp, height = 360.dp),
    )
}
