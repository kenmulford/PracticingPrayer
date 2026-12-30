package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.CountRow
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.RowCount
import com.multithreadedllc.prayercards.ScrollToTopEffect
import com.multithreadedllc.prayercards.SearchBar
import com.multithreadedllc.prayercards.StateAction
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListFilter
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** What a person does on [CardsContent]. */
internal data class CardsActions(
    val onSearchTextChange: (String) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenCollection: (collectionId: Long) -> Unit = {},
    val onOpenCard: (cardId: Long) -> Unit = {},
    val onNewCard: () -> Unit = {},
    val onNewCollection: () -> Unit = {},
)

internal fun EntryProviderScope<NavKey>.cardsEntry(services: AppServices, navigator: Navigator) {
    entry(AppTab.Cards) { CardsView(services, navigator) }
}

/** Collections, the first screen of the Cards destination. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardsView(services: AppServices, navigator: Navigator, modifier: Modifier = Modifier) {
    val viewModel = viewModel {
        CardsViewModel(
            savedState = createSavedStateHandle(),
            readCards = { searchText, isSessionUnlocked ->
                checkNotNull(services.database).cardList(CardListFilter(searchText = searchText), isSessionUnlocked)
            },
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Above the loading branch, so that a restored position waits there for the first read.
    val collections = rememberLazyListState()
    val results = rememberLazyListState()
    val topBar = rememberTopAppBarState()

    // The entry resumes again when an editor over it closes, so a change made there is read.
    LifecycleResumeEffect(viewModel) {
        viewModel.reload()
        onPauseOrDispose {}
    }
    ScrollToTopEffect(navigator, AppTab.Cards) {
        val isSearch = (viewModel.state.value as? CardsState.Loaded)?.isSearch == true
        (if (isSearch) results else collections).scrollToItem(0)
        topBar.heightOffset = 0f
        topBar.contentOffset = 0f
    }
    CardsContent(
        state = state,
        searchText = viewModel.searchText,
        actions = CardsActions(
            onSearchTextChange = viewModel::search,
            onRetry = viewModel::reload,
            onOpenCollection = { navigator.open(CardsRoute.Collection(it)) },
            onOpenCard = { navigator.open(CardsRoute.Card(it)) },
            onNewCard = { navigator.open(EditorRoute.CardEditor(cardId = null, collectionId = null)) },
            onNewCollection = { navigator.open(EditorRoute.CollectionEditor(collectionId = null)) },
        ),
        modifier = modifier,
        collections = collections,
        results = results,
        topBarState = topBar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardsContent(
    state: CardsState,
    searchText: String,
    actions: CardsActions,
    modifier: Modifier = Modifier,
    collections: LazyListState = rememberLazyListState(),
    results: LazyListState = rememberLazyListState(),
    topBarState: TopAppBarState = rememberTopAppBarState(),
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
    val loaded = state as? CardsState.Loaded

    // The list would otherwise hold on to its first row, with the rows of a wider search above it.
    var listedQuery by rememberSaveable { mutableStateOf("") }
    SideEffect {
        val query = loaded?.query
        if (query != null && query != listedQuery) {
            results.requestScrollToItem(0)
            listedQuery = query
        }
    }

    val content = when {
        state == CardsState.Failed ->
            ListContentState.Error(stringResource(R.string.cant_load_prayer_cards), actions.onRetry)
        loaded == null -> ListContentState.Loading
        loaded.list.totalMatchCount > 0 -> ListContentState.Content
        loaded.isSearch -> ListContentState.NoResults(loaded.query)
        else -> ListContentState.Empty(
            title = stringResource(R.string.no_prayer_cards),
            action = StateAction(stringResource(R.string.add_card), actions.onNewCard),
        )
    }
    ListScaffold(
        state = content,
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            val typography = MaterialTheme.typography
            // Material draws this bar's open title in headline small, and the design has headline medium.
            MaterialTheme(typography = typography.copy(headlineSmall = typography.headlineMedium)) {
                MediumTopAppBar(
                    title = { Text(stringResource(R.string.collections)) },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        header = {
            SearchBar(
                text = searchText,
                onTextChange = actions.onSearchTextChange,
                placeholder = stringResource(R.string.search_cards),
            )
        },
        floatingActionButton = { AddMenu(actions.onNewCard, actions.onNewCollection) },
    ) { contentPadding ->
        if (loaded != null) {
            if (loaded.isSearch) {
                ResultRows(loaded.list.sections, results, contentPadding, actions.onOpenCard)
            } else {
                CollectionRows(loaded.list.sections, collections, contentPadding, actions.onOpenCollection)
            }
        }
    }
}

@Composable
private fun CollectionRows(
    sections: List<CardSection>,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onOpen: (collectionId: Long) -> Unit,
) {
    val rows = remember(sections) {
        val groups = CollectionProtection.rootSections(sections, isSessionUnlocked = false)
        groups.user + groups.system
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
        rows.forEachIndexed { index, section ->
            if (index > 0 && section.isArchived) {
                item(key = "divider", contentType = "divider") {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
            item(key = section.boxId, contentType = "row") { CollectionRow(section, onOpen) }
        }
    }
}

private val CardSection.isArchived: Boolean get() = box?.systemKey == "archived"

@Composable
private fun CollectionRow(section: CardSection, onOpen: (collectionId: Long) -> Unit) {
    val name = if (section.isArchived) {
        stringResource(R.string.archived_cards)
    } else {
        section.box?.name ?: stringResource(R.string.loose_cards)
    }
    if (CollectionProtection.rootState(section.box, isSessionUnlocked = false) == CollectionRootState.Locked) {
        val lockedDescription = stringResource(R.string.name_locked, name)
        CountRow(
            name = name,
            onClick = null,
            modifier = Modifier.semantics { contentDescription = lockedDescription },
            leading = { Icon(painterResource(R.drawable.ic_lock), contentDescription = null) },
        )
    } else {
        val icon = if (section.isArchived) R.drawable.ic_archive else R.drawable.ic_cards_stack
        CountRow(
            name = name,
            onClick = { onOpen(section.boxId) },
            count = RowCount(section.cards.size, R.plurals.card_count),
            leading = { Icon(painterResource(icon), contentDescription = null) },
        )
    }
}

@Composable
private fun ResultRows(
    sections: List<CardSection>,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onOpen: (cardId: Long) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
        sections.filter { it.cards.isNotEmpty() }.forEach { section ->
            item(key = "collection ${section.boxId}", contentType = "header") {
                val name = section.box?.name ?: stringResource(R.string.loose_cards)
                CollectionHeader(
                    name = stringResource(R.string.name_and_count, name, section.cards.size),
                    isLocked = false,
                )
            }
            items(section.cards, key = { it.card.id }, contentType = { "card" }) { item ->
                CardRow(item, onClick = { onOpen(item.card.id) })
            }
        }
    }
}

@Composable
private fun AddMenu(onNewCard: () -> Unit, onNewCollection: () -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        FloatingActionButton(
            onClick = { isOpen = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ) {
            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_a_card_or_a_collection))
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.new_card)) },
                onClick = {
                    isOpen = false
                    onNewCard()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.new_collection)) },
                onClick = {
                    isOpen = false
                    onNewCollection()
                },
            )
        }
    }
}

private fun sampleResult(id: Long, title: String, active: Int, isFavorite: Boolean = false) = CardListItem(
    card = PrayerCardRecord(
        id = id,
        title = title,
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        isFavorite = isFavorite,
        isSystem = false,
        isImported = false,
        protectionMode = null,
        boxId = null,
        preArchiveBoxId = null,
        systemKey = null,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    activePrayerCount = active,
    previewTitles = emptyList(),
    hasAnsweredPrayers = false,
    isMasked = false,
)

private fun sampleSection(
    id: Long,
    name: String?,
    cards: Int,
    systemKey: String? = null,
    isLocked: Boolean = false,
) = CardSection(
    boxId = id,
    box = name?.let {
        CardBoxRecord(
            id = id,
            name = it,
            isSystem = systemKey != null,
            systemKey = systemKey,
            sortOrder = 0,
            protectAllCards = isLocked,
            cardProtectionMode = if (isLocked) CardProtectionMode.LockedVisible else CardProtectionMode.Unprotected,
            createdAtTicks = 0,
            updatedAtTicks = 0,
        )
    },
    cards = List(cards) { sampleResult(id * 100 + it, "Card", active = 0) },
)

private fun sampleList(vararg sections: CardSection) = CardList(sections.toList(), sections.sumOf { it.cards.size })

private val sampleCollections = sampleList(
    sampleSection(0, name = null, cards = 1),
    sampleSection(1, "Church", cards = 5),
    sampleSection(2, "Family", cards = 2),
    sampleSection(3, "A collection with a name long enough to wrap onto a second line of a phone", cards = 0),
    sampleSection(4, "System", cards = 1, systemKey = "system"),
    sampleSection(5, "Archived", cards = 1, systemKey = "archived"),
)

@Composable
private fun CardsPreview(state: CardsState, searchText: String = "") {
    PracticingPrayerTheme { CardsContent(state = state, searchText = searchText, actions = CardsActions()) }
}

@FormFactorPreviews
@Composable
private fun CollectionsPreview() = CardsPreview(CardsState.Loaded(sampleCollections))

@FormFactorPreviews
@Composable
private fun LockedCollectionsPreview() = CardsPreview(
    CardsState.Loaded(
        sampleList(
            sampleSection(1, "Church", cards = 5),
            sampleSection(2, "Counseling", cards = 2, isLocked = true),
            sampleSection(5, "Archived", cards = 0, systemKey = "archived"),
        ),
    ),
)

@FormFactorPreviews
@Composable
private fun CardResultsPreview() = CardsPreview(
    CardsState.Loaded(
        sampleList(
            CardSection(
                boxId = 0,
                box = null,
                cards = listOf(sampleResult(1, "Aunt Rosa", active = 0)),
            ),
            sampleSection(1, "Church", cards = 0).copy(
                cards = listOf(
                    sampleResult(2, "Sarah Mitchell", active = 3, isFavorite = true),
                    sampleResult(3, "A card with a name long enough to wrap onto a second line of a phone", active = 1),
                ),
            ),
        ),
        query = "a",
    ),
    searchText = "a",
)

@FormFactorPreviews
@Composable
private fun LoadingCardsPreview() = CardsPreview(CardsState.Loading)

@FormFactorPreviews
@Composable
private fun EmptyCardsPreview() = CardsPreview(CardsState.Loaded(sampleList()))

@FormFactorPreviews
@Composable
private fun NoCardResultsPreview() =
    CardsPreview(CardsState.Loaded(sampleList(), query = "peace"), searchText = "peace")

@FormFactorPreviews
@Composable
private fun FailedCardsPreview() = CardsPreview(CardsState.Failed)
