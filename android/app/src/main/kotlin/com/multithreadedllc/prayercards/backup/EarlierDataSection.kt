package com.multithreadedllc.prayercards.backup

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.prayerkit.backup.KeptDatabase
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import java.io.File
import java.time.Instant

/** The "Earlier data found" group of the Backup & Restore page. */
@Composable
internal fun EarlierDataSection(
    model: EarlierDataViewModel,
    modifier: Modifier = Modifier,
    isBusy: Boolean = false,
    onGetBack: (EarlierDataRow) -> Unit = {},
) {
    val rows by model.rows.collectAsStateWithLifecycle()
    EarlierDataGroup(rows, modifier, isBusy, onGetBack)
}

/** The inside of [EarlierDataSection], apart so that a preview can draw it. With no row it draws nothing. */
@Composable
internal fun EarlierDataGroup(
    rows: List<EarlierDataRow>,
    modifier: Modifier = Modifier,
    isBusy: Boolean = false,
    onGetBack: (EarlierDataRow) -> Unit = {},
) {
    if (rows.isEmpty()) return
    Column(modifier) {
        GroupHeading(R.string.earlier_data_found)
        rows.forEach { row -> key(row.file) { EarlierDataItem(row, isBusy, onGetBack = { onGetBack(row) }) } }
        GroupNote(R.string.older_data_kept)
    }
}

@Composable
private fun EarlierDataItem(row: EarlierDataRow, isBusy: Boolean, onGetBack: () -> Unit) {
    val dateAndTime = keptDateAndTime(row.lastChanged)
    val counts = row.counts?.let {
        stringResource(
            R.string.card_and_prayer_counts,
            pluralStringResource(R.plurals.card_count, it.cards, it.cards),
            pluralStringResource(R.plurals.prayer_count, it.prayers, it.prayers),
        )
    }
    Column {
        ListItem(
            headlineContent = { Text(dateAndTime) },
            // One TalkBack stop, apart from the button's.
            modifier = Modifier.semantics(mergeDescendants = true) {},
            supportingContent = counts?.let { text -> { Text(text) } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
        // Every row's button reads "Get Back", so a screen reader is told which data each gets back.
        val label = stringResource(R.string.get_back_date, dateAndTime)
        TextButton(
            onClick = onGetBack,
            enabled = !isBusy,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .semantics { contentDescription = label }
                .keepsFocus("get-back-${row.file.name}")
                .focusRing(CircleShape, 0.dp, TouchTargetMargin),
            colors = ButtonDefaults.textButtonColors(contentColor = PracticingPrayerTheme.colors.accentText),
        ) {
            Text(stringResource(R.string.get_back))
        }
    }
}

@FormFactorPreviews
@Composable
private fun EarlierDataPreview() {
    PreviewPage {
        EarlierDataGroup(
            listOf(
                EarlierDataRow(
                    File("prayer_app_kept_a.db"),
                    Instant.parse("2026-12-20T13:14:00Z"),
                    KeptDatabase.Counts(cards = 12, prayers = 48),
                ),
                EarlierDataRow(File("prayer_app_kept_b.db"), Instant.parse("2026-11-03T00:30:00Z"), counts = null),
            ),
        )
    }
}
