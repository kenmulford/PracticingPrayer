package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.tags.TagDot
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** By Tags: the tags that have a prayer to pray, of which several can be checked. */
@Composable
internal fun ChooseTagsSheet(
    state: ScopeLoad<List<PrayerTimeOption>>,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    onRetry: () -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
) {
    ScopeScaffold(
        title = stringResource(R.string.by_tags),
        state = state,
        emptyTitle = stringResource(R.string.no_tags),
        canStart = selected.isNotEmpty(),
        onStart = onStart,
        onRetry = onRetry,
        onClose = onClose,
        modifier = modifier,
    ) { options, contentPadding ->
        LazyColumn(Modifier.fillMaxWidth(), state = list, contentPadding = contentPadding) {
            items(options, key = { it.id }) { option ->
                val checked = option.id in selected
                ScopeOptionRow(
                    name = option.name,
                    activeCount = option.activeCount,
                    modifier = Modifier.focusRing(RectangleShape).toggleable(
                        value = checked,
                        role = Role.Checkbox,
                        onValueChange = { onToggle(option.id) },
                    ),
                    leading = { TagDot(option.color) },
                ) {
                    Checkbox(checked = checked, onCheckedChange = null)
                }
            }
        }
    }
}

private val previewTags = listOf(
    "Recently Notified",
    "Family",
    "Unreached people groups of the world and the teams that serve among them",
    "Week 2",
).mapIndexed { index, name ->
    PrayerTimeOption(index + 1L, name, UserColorStore.defaultPaletteHexValues[index], activeCount = index * 4 + 1)
}

@Composable
private fun ChooseTagsPreview(state: ScopeLoad<List<PrayerTimeOption>>, selected: Set<Long> = emptySet()) {
    PracticingPrayerTheme {
        ChooseTagsSheet(state, selected, onToggle = {}, onRetry = {}, onStart = {}, onClose = {})
    }
}

@FormFactorPreviews
@Composable
private fun SelectedTagsPreview() = ChooseTagsPreview(ScopeLoad.Loaded(previewTags), setOf(2, 3))

@FormFactorPreviews
@Composable
private fun LoadingTagsPreview() = ChooseTagsPreview(ScopeLoad.Loading)

@FormFactorPreviews
@Composable
private fun NoTagsPreview() = ChooseTagsPreview(ScopeLoad.Loaded(emptyList()))

@FormFactorPreviews
@Composable
private fun FailedTagsPreview() = ChooseTagsPreview(ScopeLoad.Failed("The database disk image is malformed"))
