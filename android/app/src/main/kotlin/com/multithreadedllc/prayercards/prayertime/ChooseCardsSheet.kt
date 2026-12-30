package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.multithreadedllc.prayercards.EditorWindow
import com.multithreadedllc.prayercards.EditorWindowProperties
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SearchBar
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.topBarHeight
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** What one read of "Choose Cards" found. The field can be ahead of [searchText], which it was read with. */
internal data class ChooseCards(val sections: List<PrayerTimeSection>, val searchText: String = "")

/**
 * "Choose Cards", in a full-screen dialog over its caller. "Start" calls [onStart] with every checked ID,
 * also those the search hides. [eligibleCards] blocks, so it runs on [ioDispatcher]. The caller holds
 * whether the screen shows, in saveable state.
 */
@Composable
internal fun ChooseCardsSheet(
    eligibleCards: (search: String) -> List<PrayerTimeSection>,
    onStart: (Set<Long>) -> Unit,
    onDismiss: () -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    var searchText by rememberSaveable { mutableStateOf("") }
    var checked by rememberSaveable { mutableStateOf(LongArray(0)) }
    // Above the loading branch, so that a restored position waits there for the first read.
    val listState = rememberLazyListState()
    val loader = remember { ScopeLoader<ChooseCards>() }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(searchText, attempt) {
        val query = searchText
        val shown = (loader.state as? ScopeLoad.Loaded)?.value
        loader.load(ioDispatcher) { ChooseCards(eligibleCards(query), query) }
        // The list would otherwise hold on to its first row, with the rows of a wider search above it.
        if (shown != null && shown.searchText != query) listState.requestScrollToItem(0)
    }

    Dialog(onDismissRequest = onDismiss, properties = EditorWindowProperties) {
        EditorWindow {
            val checkedIds = checked.toSet()
            ChooseCardsContent(
                load = loader.state,
                searchText = searchText,
                checkedIds = checkedIds,
                onSearchTextChange = { searchText = it },
                onCheckedChange = { id, isChecked ->
                    // From the saved array, because two rows can be tapped before the next frame.
                    val ids = checked.toSet()
                    checked = (if (isChecked) ids + id else ids - id).toLongArray()
                },
                onStart = { onStart(checked.toSet()) },
                onRetry = { attempt++ },
                onClose = onDismiss,
                listState = listState,
            )
        }
    }
}

/** What [ChooseCardsSheet] shows in its window. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChooseCardsContent(
    load: ScopeLoad<ChooseCards>,
    searchText: String,
    checkedIds: Set<Long>,
    onSearchTextChange: (String) -> Unit,
    onCheckedChange: (cardId: Long, isChecked: Boolean) -> Unit,
    onStart: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val content = when (load) {
        ScopeLoad.Loading -> ListContentState.Loading
        is ScopeLoad.Failed ->
            ListContentState.Error(stringResource(R.string.unable_to_load), load.message, onRetry)
        is ScopeLoad.Loaded -> when {
            load.value.sections.isNotEmpty() -> ListContentState.Content
            load.value.searchText.isEmpty() -> ListContentState.Empty(stringResource(R.string.no_cards))
            else -> ListContentState.NoResults(load.value.searchText)
        }
    }
    ListScaffold(
        state = content,
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.choose_cards), maxLines = 2, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                    }
                },
                actions = {
                    TextButton(
                        onClick = onStart,
                        enabled = checkedIds.isNotEmpty(),
                        colors = accentTextButtonColors(),
                    ) {
                        Text(stringResource(R.string.start))
                    }
                },
                expandedHeight = topBarHeight(isLargeText()),
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
        },
        header = {
            SearchBar(
                text = searchText,
                onTextChange = onSearchTextChange,
                placeholder = stringResource(R.string.search_cards),
            )
        },
    ) { contentPadding ->
        val sections = (load as? ScopeLoad.Loaded)?.value?.sections.orEmpty()
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
            sections.forEach { section ->
                // A string, so that a collection's key never meets a card's.
                item(key = "collection-${section.boxId}", contentType = "header") {
                    SectionHeader(section.box?.name ?: stringResource(R.string.loose_cards))
                }
                items(section.cards, key = { it.card.id }, contentType = { "card" }) { item ->
                    ChooseCardRow(
                        item = item,
                        isChecked = item.card.id in checkedIds,
                        onCheckedChange = { onCheckedChange(item.card.id, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(name: String) {
    Text(
        text = name,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { heading() }
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
        color = PracticingPrayerTheme.colors.accentText,
        style = MaterialTheme.typography.titleSmall,
    )
}

/** One control: the whole row checks the card, and TalkBack reads it as one item. */
@Composable
private fun ChooseCardRow(item: CardListItem, isChecked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val large = isLargeText()
    val count = item.activePrayerCount ?: 0
    val countWithUnit = pluralStringResource(R.plurals.prayer_count, count, count)
    ListItem(
        headlineContent = { Text(item.card.title) },
        modifier = Modifier.toggleable(value = isChecked, role = Role.Checkbox, onValueChange = onCheckedChange),
        supportingContent = if (large) {
            { Text(countWithUnit) }
        } else {
            null
        },
        trailingContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!large) {
                    Text(
                        text = "%d".format(count),
                        // A screen reader hears the unit, which the eye does without.
                        modifier = Modifier.semantics { contentDescription = countWithUnit },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Checkbox(checked = isChecked, onCheckedChange = null)
            }
        },
    )
}

private fun sampleCard(id: Long, title: String, activePrayers: Int) = CardListItem(
    card = PrayerCardRecord(
        id = id,
        title = title,
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        isFavorite = false,
        isSystem = false,
        isImported = false,
        protectionMode = null,
        boxId = null,
        preArchiveBoxId = null,
        systemKey = null,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    activePrayerCount = activePrayers,
    previewTitles = emptyList(),
    hasAnsweredPrayers = false,
    isMasked = false,
)

private fun sampleSection(id: Long, name: String?, vararg cards: CardListItem) = PrayerTimeSection(
    boxId = id,
    box = name?.let {
        CardBoxRecord(
            id = id,
            name = it,
            isSystem = false,
            systemKey = null,
            sortOrder = 0,
            protectAllCards = false,
            cardProtectionMode = CardProtectionMode.Unprotected,
            createdAtTicks = 0,
            updatedAtTicks = 0,
        )
    },
    cards = cards.toList(),
)

private val sampleSections = listOf(
    sampleSection(0, name = null, sampleCard(1, "Neighbors", 1)),
    sampleSection(
        1,
        "Church",
        sampleCard(2, "Sarah Mitchell", 3),
        sampleCard(3, "Pastor David", 1),
        sampleCard(4, "Small Group", 15),
    ),
    sampleSection(
        2,
        "Family",
        sampleCard(5, "Mom and Dad", 2),
        sampleCard(6, "Healing for a neighbor who is waiting on the results of a long test", 2),
    ),
)

@Composable
private fun ChooseCardsPreview(
    load: ScopeLoad<ChooseCards>,
    searchText: String = "",
    checkedIds: Set<Long> = emptySet(),
) {
    PracticingPrayerTheme {
        ChooseCardsContent(
            load = load,
            searchText = searchText,
            checkedIds = checkedIds,
            onSearchTextChange = {},
            onCheckedChange = { _, _ -> },
            onStart = {},
            onRetry = {},
            onClose = {},
        )
    }
}

@FormFactorPreviews
@Composable
private fun CheckedChooseCardsPreview() =
    ChooseCardsPreview(ScopeLoad.Loaded(ChooseCards(sampleSections)), checkedIds = setOf(2, 3, 6))

@FormFactorPreviews
@Composable
private fun LoadingChooseCardsPreview() = ChooseCardsPreview(ScopeLoad.Loading)

@FormFactorPreviews
@Composable
private fun NoCardsPreview() = ChooseCardsPreview(ScopeLoad.Loaded(ChooseCards(emptyList())))

@FormFactorPreviews
@Composable
private fun NoCardsFoundPreview() =
    ChooseCardsPreview(ScopeLoad.Loaded(ChooseCards(emptyList(), "peace")), searchText = "peace")

@FormFactorPreviews
@Composable
private fun FailedChooseCardsPreview() = ChooseCardsPreview(ScopeLoad.Failed("The disk is full"))
