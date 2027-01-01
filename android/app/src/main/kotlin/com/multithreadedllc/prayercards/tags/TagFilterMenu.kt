package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.BoundOverlayWindow
import com.multithreadedllc.prayercards.HighPriorityAnnouncementHost
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.ui.AppModalBottomSheet
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/** The ids of [selection] that [tags] still holds. */
internal fun pruned(selection: Set<Long>, tags: List<PrayerTagRecord>): Set<Long> =
    selection intersect tags.mapTo(mutableSetOf()) { it.id }

/** The names of the chosen tags, in the order of [tags]. */
internal fun selectedNames(selection: Set<Long>, tags: List<PrayerTagRecord>): List<String> =
    tags.filter { it.id in selection }.map { it.name }

/**
 * The Filter button of a list's top bar, and the sheet of [tags] that it opens. The button is off
 * while there is no tag. Each change to [selection] is reported at once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagFilterMenu(
    tags: List<PrayerTagRecord>,
    selection: Set<Long>,
    onSelectionChange: (Set<Long>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }

    TagFilterButton(tags, selection, onClick = { isOpen = true }, modifier = modifier)
    // Only with rows, so that a sheet restored before the first tag read does not open empty.
    if (isOpen && tags.isNotEmpty()) {
        AppModalBottomSheet(
            onDismissRequest = { isOpen = false },
            // With a half-open step, one back or one swipe would stop there and not close the sheet.
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            BoundOverlayWindow()
            // A box, so that the host takes no height from the sheet.
            Box {
                TagFilterContent(tags, selection, onSelectionChange)
                HighPriorityAnnouncementHost()
            }
        }
    }
}

@Composable
private fun TagFilterButton(
    tags: List<PrayerTagRecord>,
    selection: Set<Long>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val names = selectedNames(selection, tags).joinToString()
    val stated = modifier.semantics { if (names.isNotEmpty()) stateDescription = names }
    val icon: @Composable () -> Unit = {
        Icon(painterResource(R.drawable.ic_filter_list), contentDescription = stringResource(R.string.filter))
    }
    if (selection.isEmpty()) {
        IconButton(onClick = onClick, modifier = stated.keepsFocus("tag-filter").focusRing(CircleShape, TouchTargetMargin), enabled = tags.isNotEmpty(), content = icon)
    } else {
        FilledTonalIconButton(onClick = onClick, modifier = stated.keepsFocus("tag-filter").focusRing(CircleShape, TouchTargetMargin), enabled = tags.isNotEmpty(), content = icon)
    }
}

/** The inside of the sheet, apart so that a preview can draw it, which has no window for a sheet. */
@Composable
private fun TagFilterContent(
    tags: List<PrayerTagRecord>,
    selection: Set<Long>,
    onSelectionChange: (Set<Long>) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        // As high with the button as without, so that the first choice does not move the rows.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.filter),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            if (selection.isNotEmpty()) {
                TextButton(
                    modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin),
                    onClick = { onSelectionChange(emptySet()) },
                    colors = accentTextButtonColors(),
                ) {
                    Text(stringResource(R.string.clear_filter))
                }
            }
        }
        LazyColumn {
            items(tags, key = { it.id }) { tag ->
                val checked = tag.id in selection
                TagCheckRow(
                    tag = tag,
                    checked = checked,
                    onToggle = { onSelectionChange(if (checked) selection - tag.id else selection + tag.id) },
                    // The sheet's own color shows through.
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
}

private val previewTags = listOf(
    "Recently Notified" to "#505050",
    "Family" to "#B84040",
    "Unreached people groups of the world and the teams that serve among them" to "#2E5A9A",
    "Work" to "#1E7870",
).mapIndexed { index, (name, color) ->
    PrayerTagRecord(index + 1L, name, color, isSystem = index == 0, createdAtTicks = 0, updatedAtTicks = 0)
}

@Composable
private fun TagFilterSheetPreview(selection: Set<Long>) = PreviewPage {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        TagFilterContent(previewTags, selection, onSelectionChange = {})
    }
}

@FormFactorPreviews
@Composable
private fun NoChoiceTagFilterSheetPreview() = TagFilterSheetPreview(emptySet())

@FormFactorPreviews
@Composable
private fun TwoChoicesTagFilterSheetPreview() = TagFilterSheetPreview(setOf(2L, 3L))

@FormFactorPreviews
@Composable
private fun TagFilterButtonPreview() = PreviewPage {
    TagFilterButton(previewTags, selection = emptySet(), onClick = {})
    TagFilterButton(previewTags, selection = setOf(2L), onClick = {})
    TagFilterButton(tags = emptyList(), selection = emptySet(), onClick = {})
}
