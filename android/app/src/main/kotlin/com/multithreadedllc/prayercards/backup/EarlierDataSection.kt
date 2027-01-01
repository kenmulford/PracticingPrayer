package com.multithreadedllc.prayercards.backup

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.deviceFormatted
import com.multithreadedllc.prayercards.prayerkit.backup.KeptDatabase
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import java.time.Instant
import java.util.Date

/** The "Earlier data found" group of the Backup & Restore page. */
@Composable
internal fun EarlierDataSection(model: EarlierDataViewModel, modifier: Modifier = Modifier) {
    val rows by model.rows.collectAsStateWithLifecycle()
    EarlierDataGroup(rows, modifier)
}

/** The inside of [EarlierDataSection], apart so that a preview can draw it. With no row it draws nothing. */
@Composable
internal fun EarlierDataGroup(rows: List<EarlierDataRow>, modifier: Modifier = Modifier) {
    if (rows.isEmpty()) return
    Column(modifier) {
        GroupHeading(R.string.earlier_data_found)
        rows.forEach { EarlierDataItem(it) }
        GroupNote(R.string.older_data_kept)
    }
}

@Composable
private fun EarlierDataItem(row: EarlierDataRow) {
    val date = deviceFormatted(row.lastChanged) { context ->
        DateFormat.getMediumDateFormat(context).format(Date.from(row.lastChanged))
    }
    val time = deviceFormatted(row.lastChanged) { context ->
        DateFormat.getTimeFormat(context).format(Date.from(row.lastChanged))
    }
    val counts = row.counts?.let {
        stringResource(
            R.string.card_and_prayer_counts,
            pluralStringResource(R.plurals.card_count, it.cards, it.cards),
            pluralStringResource(R.plurals.prayer_count, it.prayers, it.prayers),
        )
    }
    ListItem(
        headlineContent = { Text(stringResource(R.string.date_at_time, date, time)) },
        // One TalkBack stop, though the row has no action.
        modifier = Modifier.semantics(mergeDescendants = true) {},
        supportingContent = counts?.let { text -> { Text(text) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@FormFactorPreviews
@Composable
private fun EarlierDataPreview() {
    PreviewPage {
        EarlierDataGroup(
            listOf(
                EarlierDataRow(Instant.parse("2026-12-20T13:14:00Z"), KeptDatabase.Counts(cards = 12, prayers = 48)),
                EarlierDataRow(Instant.parse("2026-11-03T00:30:00Z"), counts = null),
            ),
        )
    }
}
