package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AnnounceResult
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CollectionsMarkedRowShape
import com.multithreadedllc.prayercards.CountRow
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.DestinationTopBar
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListFocus
import com.multithreadedllc.prayercards.ListRows
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.cardStop
import com.multithreadedllc.prayercards.collectionStop
import com.multithreadedllc.prayercards.talkBackStop
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PageScaffold
import com.multithreadedllc.prayercards.PanePlaceholder
import com.multithreadedllc.prayercards.FoldDropdownMenu
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ReloadOnWrite
import com.multithreadedllc.prayercards.ResultAnnouncement
import com.multithreadedllc.prayercards.RowCount
import com.multithreadedllc.prayercards.ScrollToTopEffect
import com.multithreadedllc.prayercards.SearchBar
import com.multithreadedllc.prayercards.StateAction
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.onboarding.AddCardButton
import com.multithreadedllc.prayercards.onboarding.TourTooltip
import com.multithreadedllc.prayercards.onboarding.addCardTipButton
import com.multithreadedllc.prayercards.onboarding.showsCollectionsTip
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingStage
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingState
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayertime.AfterPrayerTime
import com.multithreadedllc.prayercards.rememberListFocus
import com.multithreadedllc.prayercards.row
import com.multithreadedllc.prayercards.trimmed
import com.multithreadedllc.prayercards.tags.TagFilterMenu
import com.multithreadedllc.prayercards.tags.selectedNames
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** What a person does on [CardsContent]. */
internal data class CardsActions(
    val onSearchTextChange: (String) -> Unit = {},
    val onSelectTags: (Set<Long>) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenCollection: (collectionId: Long) -> Unit = {},
    val onOpenCard: (cardId: Long) -> Unit = {},
    val onNewCard: () -> Unit = {},
    val onNewCollection: () -> Unit = {},
    val onCloseAddCardTip: () -> Unit = {},
    val onCloseCollectionsTip: () -> Unit = {},
    val onToggleConfidential: () -> Unit = {},
    val onOpenLockedCollection: (collectionId: Long) -> Unit = {},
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
            readCards = { filter, isSessionUnlocked ->
                checkNotNull(services.database).cardList(filter, isSessionUnlocked)
            },
            readTags = { isSessionUnlocked ->
                TagStore(checkNotNull(services.database)).tags(isSessionUnlocked).map { it.tag }
            },
            preferences = services.preferences,
            session = services.confidential,
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val onboarding by services.onboarding.state.collectAsStateWithLifecycle()
    // Above the loading branch, so that a restored position waits there for the first read.
    val collections = rememberLazyListState()
    val results = rememberLazyListState()
    val topBar = rememberTopAppBarState()

    // The entry resumes again when an editor over it closes, so a change made there is read.
    LifecycleResumeEffect(viewModel) {
        viewModel.reload()
        onPauseOrDispose {}
    }
    AfterPrayerTime(services, viewModel::reload)
    ScrollToTopEffect(navigator, AppTab.Cards) {
        val isNarrowed = (viewModel.state.value.rows as? CardsState.Loaded)?.isNarrowed == true
        (if (isNarrowed) results else collections).scrollToItem(0)
        topBar.heightOffset = 0f
        topBar.contentOffset = 0f
    }
    ReloadOnWrite(navigator.cardsPanes.revision, viewModel::reload)
    val isInPanes = isInTwoPanes()
    if (isInPanes) FillCollectionPane(viewModel, navigator, state.rows)
    OpenWhenUnlocked(viewModel.protectedOpen, navigator::openCollection)
    CardsContent(
        state = state,
        searchText = viewModel.searchText,
        actions = CardsActions(
            onSearchTextChange = viewModel::search,
            onSelectTags = viewModel::selectTags,
            onRetry = viewModel::reload,
            onOpenCollection = navigator::openCollection,
            onOpenCard = navigator::openFoundCard,
            onNewCard = {
                navigator.cardsTapped()
                services.onboarding.advance(OnboardingStage.AddCard)
                navigator.open(EditorRoute.CardEditor(cardId = null, collectionId = null))
            },
            onNewCollection = { navigator.open(EditorRoute.CollectionEditor(collectionId = null)) },
            onCloseAddCardTip = { services.onboarding.advance(OnboardingStage.AddCard) },
            onCloseCollectionsTip = viewModel::dismissCollectionsTip,
            onToggleConfidential = services.confidential::toggle,
            onOpenLockedCollection = { viewModel.protectedOpen.ask(it, R.string.open_protected_collection) },
        ),
        modifier = modifier,
        collections = collections,
        results = results,
        topBarState = topBar,
        onboarding = onboarding,
        openCollectionId = navigator.openCollectionId.takeIf { isInPanes },
        openCardId = navigator.openCardId.takeIf { isInPanes },
        isInPanes = isInPanes,
    )
}

@Composable
private fun AnnounceCardsResult(
    state: CardsUiState,
    searchText: String,
    loaded: CardsState.Loaded?,
    announce: (message: String) -> Unit,
) {
    val isNarrowed = state.rows != CardsState.Failed &&
        (searchText.trimmed().isNotEmpty() || state.selectedTagIds.isNotEmpty())
    // Not the count of an earlier search or tag choice.
    val listed = loaded?.takeIf { it.query == searchText && it.tagIds == state.selectedTagIds }
    val text = listed?.let {
        val count = it.list.totalMatchCount
        val names = selectedNames(it.tagIds, state.tags).joinToString()
        ResultAnnouncement.text(
            isNarrowed = it.isNarrowed,
            count = count,
            countText = pluralStringResource(R.plurals.card_count, count, count),
            emptyTitle = if (it.isSearch) {
                stringResource(R.string.no_results_for, it.query)
            } else {
                stringResource(R.string.no_matching_cards)
            },
            filteredBy = if (names.isEmpty()) null else stringResource(R.string.filtered_by, names),
        )
    }
    AnnounceResult(isNarrowed, "${state.selectedTagIds.sorted()}$searchText", text, announce)
}

/**
 * Picks the collection of the second pane again after each read of Collections, each write and each change to
 * Cards' stack. It reads for itself, because the rows can predate a delete in the other pane.
 */
@Composable
private fun FillCollectionPane(viewModel: CardsViewModel, navigator: Navigator, rows: CardsState) {
    val revision = navigator.cardsPanes.revision
    val pages = navigator.stack(AppTab.Cards).size
    val held = navigator.heldCollectionId
    LaunchedEffect(rows, revision, pages, held) {
        navigator.fillCollectionPane(if (rows is CardsState.Loaded) viewModel.readEveryCard() else rows)
    }
}

/** The pane of the open collection while none is open, blank until [isShown]. */
@Composable
internal fun CardsPlaceholder(isShown: Boolean) {
    PanePlaceholder(stringResource(R.string.select_a_collection), R.drawable.ic_folder, isShown)
}

/** [CardsPlaceholder] above a level fold, where it takes the collection page's place and the messages of both halves. */
@Composable
internal fun UpperCardsPlaceholder(isShown: Boolean) {
    PageScaffold(
        snackbarHost = { AppSnackbarHost() },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(Modifier.padding(innerPadding).consumeWindowInsets(innerPadding), propagateMinConstraints = true) {
            CardsPlaceholder(isShown)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardsContent(
    state: CardsUiState,
    searchText: String,
    actions: CardsActions,
    modifier: Modifier = Modifier,
    collections: LazyListState = rememberLazyListState(),
    results: LazyListState = rememberLazyListState(),
    topBarState: TopAppBarState = rememberTopAppBarState(),
    onboarding: OnboardingState = OnboardingState(OnboardingStage.Complete, isDeepLinkSession = false),
    /** The collection that the other pane shows, whose row is marked. */
    openCollectionId: Long? = null,
    /** The card that the other pane shows, whose search result is marked. */
    openCardId: Long? = null,
    /** Whether another pane shows beside Collections, which can hold no open collection. */
    isInPanes: Boolean = false,
    announce: (message: String) -> Unit = HighPriorityAnnouncement::post,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
    // Restored tag choices wait for the tag read, so that the line naming them is there with the first
    // row, where a line added later would sit above the top of the list.
    val loaded = (state.rows as? CardsState.Loaded)?.takeIf { it.tagIds.isEmpty() || state.tags.isNotEmpty() }
    AnnounceCardsResult(state, searchText, loaded, announce)

    // The list would otherwise hold on to its first row, with the rows of a wider search or filter
    // above it.
    var listedQuery by rememberSaveable { mutableStateOf("") }
    var listedTags by rememberSaveable { mutableStateOf("") }
    SideEffect {
        if (loaded == null) return@SideEffect
        val tags = loaded.tagIds.sorted().joinToString()
        if (loaded.query != listedQuery || tags != listedTags) {
            results.requestScrollToItem(0)
            listedQuery = loaded.query
            listedTags = tags
        }
    }

    val content = when {
        state.rows == CardsState.Failed ->
            ListContentState.Error(stringResource(R.string.cant_load_prayer_cards), actions.onRetry)
        loaded == null -> ListContentState.Loading
        loaded.list.totalMatchCount > 0 -> ListContentState.Content
        loaded.isSearch -> ListContentState.NoResults(loaded.query)
        loaded.tagIds.isNotEmpty() -> ListContentState.Empty(
            title = stringResource(R.string.no_matching_cards),
            description = stringResource(R.string.no_cards_with_selected_tags),
            action = StateAction(stringResource(R.string.clear_filter)) { actions.onSelectTags(emptySet()) },
        )
        else -> ListContentState.Empty(
            title = stringResource(R.string.no_prayer_cards),
            action = StateAction(stringResource(R.string.add_card), actions.onNewCard),
        )
    }
    val rows = rememberListFocus(loaded?.let(::rowKeys))

    ListScaffold(
        state = content,
        talkBackRows = ListRows(
            if (state.rows == CardsState.Failed) emptyList() else loaded?.let(::talkBackItems),
            if (loaded?.isNarrowed == true) results else collections,
            open = if (loaded?.isNarrowed == true) {
                openCardId?.let(::cardStop)
            } else {
                openCollectionId?.let(::collectionStop)
            },
        ),
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            DestinationTopBar(stringResource(R.string.collections), scrollBehavior) {
                TagFilterMenu(state.tags, state.selectedTagIds, actions.onSelectTags)
                ConfidentialButton(state.isSessionUnlocked, actions.onToggleConfidential)
            }
        },
        header = {
            SearchBar(
                text = searchText,
                onTextChange = actions.onSearchTextChange,
                placeholder = stringResource(R.string.search_cards),
            )
            // With no match, an empty or no results state takes the place of the list that holds the line.
            if (loaded != null && loaded.list.totalMatchCount == 0) {
                val names = selectedNames(loaded.tagIds, state.tags)
                if (names.isNotEmpty()) FilteredByLine(names.joinToString())
            }
        },
        floatingActionButton = {
            Box(Modifier.focusRequester(rows.fallback)) {
                AddMenu(actions.onNewCard, actions.onNewCollection) { button ->
                    TourTooltip(
                        // Composed only while Collections is on screen.
                        isShown = addCardTipButton(onboarding, isCollectionsHidden = false, isSelecting = false) ==
                            AddCardButton.Collections,
                        title = stringResource(R.string.create_first_prayer_card),
                        message = stringResource(R.string.give_it_a_name),
                        onClose = actions.onCloseAddCardTip,
                    ) {
                        TourTooltip(
                            isShown = showsCollectionsTip(
                                isDismissed = state.isCollectionsTipDismissed,
                                onboarding = onboarding,
                                showsRows = content == ListContentState.Content,
                            ),
                            title = stringResource(R.string.collections),
                            message = stringResource(R.string.collections_help),
                            onClose = actions.onCloseCollectionsTip,
                            content = button,
                        )
                    }
                }
            }
        },
    ) { contentPadding ->
        if (loaded != null) {
            if (loaded.isNarrowed) {
                ResultRows(
                    sections = loaded.list.sections,
                    filteredBy = selectedNames(loaded.tagIds, state.tags).joinToString(),
                    listState = results,
                    contentPadding = contentPadding,
                    onOpen = actions.onOpenCard,
                    openCardId = openCardId,
                    rows = rows,
                )
            } else {
                // A marked first row would otherwise touch the search bar.
                val padding = if (isInPanes) {
                    PaddingValues(top = 8.dp, bottom = contentPadding.calculateBottomPadding())
                } else {
                    contentPadding
                }
                CollectionRows(loaded, collections, padding, actions, openCollectionId, rows)
            }
        }
    }
}

@Composable
private fun CollectionRows(
    loaded: CardsState.Loaded,
    listState: LazyListState,
    contentPadding: PaddingValues,
    actions: CardsActions,
    openCollectionId: Long?,
    focus: ListFocus,
) {
    // The session the rows were read for, and not the one the lock button already shows.
    val isSessionUnlocked = loaded.isSessionUnlocked
    val rows = remember(loaded.list, isSessionUnlocked) {
        val groups = CollectionProtection.rootSections(loaded.list.sections, isSessionUnlocked)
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
            item(key = section.boxId, contentType = "row") {
                Box(focus.row(collectionKey(section)), propagateMinConstraints = true) {
                    CollectionRow(section, isSessionUnlocked, actions, isMarked = section.boxId == openCollectionId)
                }
            }
        }
    }
}

private fun collectionKey(section: CardSection): String = "collection ${section.boxId}"

// The rows that take focus, in the order that they are listed.
private fun rowKeys(loaded: CardsState.Loaded): List<Any> = if (loaded.isNarrowed) {
    loaded.list.sections.flatMap { section -> section.cards.map { it.card.id } }
} else {
    val groups = CollectionProtection.rootSections(loaded.list.sections, loaded.isSessionUnlocked)
    (groups.user + groups.system).map(::collectionKey)
}

// One entry for each item of the lazy list on show, in its order, with null for an item that is no row.
private fun talkBackItems(loaded: CardsState.Loaded): List<String?> = buildList {
    if (loaded.isNarrowed) {
        if (loaded.tagIds.isNotEmpty()) add(null)
        loaded.list.sections.filter { it.cards.isNotEmpty() }.forEach { section ->
            add(null)
            section.cards.forEach { add(cardStop(it.card.id)) }
        }
    } else {
        val groups = CollectionProtection.rootSections(loaded.list.sections, loaded.isSessionUnlocked)
        (groups.user + groups.system).forEachIndexed { index, section ->
            if (index > 0 && section.isArchived) add(null)
            add(collectionStop(section.boxId))
        }
    }
}

private val CardSection.isArchived: Boolean get() = box?.systemKey == "archived"

@Composable
private fun CollectionRow(
    section: CardSection,
    isSessionUnlocked: Boolean,
    actions: CardsActions,
    isMarked: Boolean,
) {
    val name = if (section.isArchived) {
        stringResource(R.string.archived_cards)
    } else {
        section.box?.name ?: stringResource(R.string.loose_cards)
    }
    if (CollectionProtection.rootState(section.box, isSessionUnlocked) == CollectionRootState.Locked) {
        val lockedDescription = stringResource(R.string.name_locked, name)
        CountRow(
            // Compose reads the words inside a row after the row's own description, which holds the name.
            nameContent = { Text(name, Modifier.semantics { hideFromAccessibility() }) },
            onClick = { actions.onOpenLockedCollection(section.boxId) },
            modifier = Modifier.talkBackStop(collectionStop(section.boxId))
                .semantics { contentDescription = lockedDescription },
            leading = { Icon(painterResource(R.drawable.ic_lock), contentDescription = null) },
        )
    } else {
        val icon = if (section.isArchived) R.drawable.ic_archive else R.drawable.ic_cards_stack
        CountRow(
            name = name,
            onClick = { actions.onOpenCollection(section.boxId) },
            modifier = Modifier.talkBackStop(collectionStop(section.boxId)),
            count = RowCount(section.cards.size, R.plurals.card_count),
            leading = { Icon(painterResource(icon), contentDescription = null) },
            isMarked = isMarked,
            markedShape = CollectionsMarkedRowShape,
        )
    }
}

@Composable
private fun ResultRows(
    sections: List<CardSection>,
    filteredBy: String,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onOpen: (cardId: Long) -> Unit,
    openCardId: Long?,
    rows: ListFocus,
) {
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
        if (filteredBy.isNotEmpty()) {
            item(key = "filtered by", contentType = "filter") { FilteredByLine(filteredBy) }
        }
        sections.filter { it.cards.isNotEmpty() }.forEach { section ->
            item(key = "collection ${section.boxId}", contentType = "header") {
                val name = section.box?.name ?: stringResource(R.string.loose_cards)
                CollectionHeader(
                    name = stringResource(R.string.name_and_count, name, section.cards.size),
                    isLocked = false,
                )
            }
            items(section.cards, key = { it.card.id }, contentType = { "card" }) { item ->
                Box(rows.row(item.card.id), propagateMinConstraints = true) {
                    CardRow(
                        item,
                        onClick = { onOpen(item.card.id) },
                        modifier = Modifier.talkBackStop(cardStop(item.card.id)),
                        isHidden = ProtectionPolicy.effectiveMode(item.card, section.box) == CardProtectionMode.Hidden,
                        isMarked = item.card.id == openCardId,
                    )
                }
            }
        }
    }
}

/** The line that names the chosen tags. */
@Composable
private fun FilteredByLine(names: String) {
    Text(
        stringResource(R.string.filtered_by, names),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun AddMenu(
    onNewCard: () -> Unit,
    onNewCollection: () -> Unit,
    tips: @Composable (button: @Composable () -> Unit) -> Unit,
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        tips {
            FloatingActionButton(
                modifier = Modifier.keepsFocus("add").focusRing(FloatingActionButtonDefaults.shape),
                onClick = { isOpen = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_a_card_or_a_collection))
            }
        }
        FoldDropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            DropdownMenuItem(
                modifier = Modifier.focusRing(RectangleShape),
                text = { Text(stringResource(R.string.new_card)) },
                onClick = {
                    isOpen = false
                    onNewCard()
                },
            )
            DropdownMenuItem(
                modifier = Modifier.focusRing(RectangleShape),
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

internal val sampleCollections = sampleList(
    sampleSection(0, name = null, cards = 1),
    sampleSection(1, "Church", cards = 5),
    sampleSection(2, "Family", cards = 2),
    sampleSection(3, "A collection with a name long enough to wrap onto a second line of a phone", cards = 0),
    sampleSection(4, "System", cards = 1, systemKey = "system"),
    sampleSection(5, "Archived", cards = 1, systemKey = "archived"),
)

@Composable
private fun CardsPreview(rows: CardsState, searchText: String = "") = CardsPreview(CardsUiState(rows), searchText)

@Composable
private fun CardsPreview(state: CardsUiState, searchText: String = "") {
    PracticingPrayerTheme { CardsContent(state = state, searchText = searchText, actions = CardsActions()) }
}

@FormFactorPreviews
@Composable
private fun CollectionsPreview() = CardsPreview(CardsState.Loaded(sampleCollections))

@FormFactorPreviews
@Composable
private fun MarkedCollectionPreview() = PracticingPrayerTheme {
    CardsContent(
        state = CardsUiState(CardsState.Loaded(sampleCollections)),
        searchText = "",
        actions = CardsActions(),
        openCollectionId = 1,
        isInPanes = true,
    )
}

@FormFactorPreviews
@Composable
private fun UpperCardsPlaceholderPreview() = PracticingPrayerTheme {
    UpperCardsPlaceholder(isShown = true)
}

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
private fun UnlockedCollectionsPreview() = CardsPreview(
    CardsUiState(
        rows = CardsState.Loaded(
            sampleList(
                sampleSection(1, "Church", cards = 5),
                sampleSection(2, "Counseling", cards = 2, isLocked = true),
            ),
            isSessionUnlocked = true,
        ),
        isSessionUnlocked = true,
    ),
)

@FormFactorPreviews
@Composable
private fun HiddenCardResultsPreview() {
    val hidden = sampleResult(1, "Aunt Rosa", active = 2, isFavorite = true)
    CardsPreview(
        CardsUiState(
            rows = CardsState.Loaded(
                sampleList(
                    CardSection(
                        boxId = 0,
                        box = null,
                        cards = listOf(
                            hidden.copy(card = hidden.card.copy(protectionMode = CardProtectionMode.Hidden)),
                        ),
                    ),
                ),
                query = "a",
                isSessionUnlocked = true,
            ),
            isSessionUnlocked = true,
        ),
        searchText = "a",
    )
}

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

@FormFactorPreviews
@Composable
private fun NoMatchingCardsPreview() = CardsPreview(
    CardsUiState(
        rows = CardsState.Loaded(sampleList(), tagIds = setOf(1L)),
        tags = listOf(PrayerTagRecord(1, "Family", "#B84040", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)),
        selectedTagIds = setOf(1L),
    ),
)
