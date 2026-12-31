package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** By Collection: the collections that have a prayer to pray or are locked, of which one can be chosen. */
@Composable
internal fun ChooseCollectionSheet(
    state: ScopeLoad<List<PrayerTimeOption>>,
    selected: Long?,
    onChoose: (Long) -> Unit,
    onRetry: () -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
) {
    ScopeScaffold(
        title = stringResource(R.string.by_collection),
        state = state,
        emptyTitle = stringResource(R.string.no_collections),
        canStart = selected != null,
        onStart = onStart,
        onRetry = onRetry,
        onClose = onClose,
        modifier = modifier,
    ) { options, contentPadding ->
        LazyColumn(Modifier.fillMaxWidth().selectableGroup(), state = list, contentPadding = contentPadding) {
            items(options, key = { it.id }) { option ->
                val chosen = option.id == selected
                ScopeOptionRow(
                    name = option.name,
                    activeCount = option.activeCount,
                    modifier = Modifier.focusRing(RectangleShape).selectable(
                        selected = chosen,
                        role = Role.RadioButton,
                        onClick = { onChoose(option.id) },
                    ),
                    isLocked = option.isLocked,
                ) {
                    RadioButton(selected = chosen, onClick = null)
                }
            }
        }
    }
}

private val previewCollections = listOf(
    "Church",
    "Family",
    "Friends from the small group that meets on the second Tuesday of each month",
    "Work",
).mapIndexed { index, name -> PrayerTimeOption(index + 1L, name, color = null, activeCount = index * 4 + 1) } +
    PrayerTimeOption(5, "Counseling", color = null, activeCount = 0, isLocked = true)

@Composable
private fun ChooseCollectionPreview(state: ScopeLoad<List<PrayerTimeOption>>, selected: Long? = null) {
    PracticingPrayerTheme {
        ChooseCollectionSheet(state, selected, onChoose = {}, onRetry = {}, onStart = {}, onClose = {})
    }
}

@FormFactorPreviews
@Composable
private fun ChosenCollectionPreview() = ChooseCollectionPreview(ScopeLoad.Loaded(previewCollections), 2)

@FormFactorPreviews
@Composable
private fun LoadingCollectionsPreview() = ChooseCollectionPreview(ScopeLoad.Loading)

@FormFactorPreviews
@Composable
private fun NoCollectionsPreview() = ChooseCollectionPreview(ScopeLoad.Loaded(emptyList()))

@FormFactorPreviews
@Composable
private fun FailedCollectionsPreview() =
    ChooseCollectionPreview(ScopeLoad.Failed("The database disk image is malformed"))
