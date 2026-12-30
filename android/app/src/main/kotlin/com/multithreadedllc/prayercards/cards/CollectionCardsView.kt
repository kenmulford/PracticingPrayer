package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.CollectionDeleteFlow
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** Registers the page of one collection apart from the other screens, so that a UI test can show it alone. */
internal fun EntryProviderScope<NavKey>.collectionCardsEntry(services: AppServices, navigator: Navigator) {
    entry<CardsRoute.Collection> { key -> CollectionCardsView(services, navigator, key.id) }
}

/** The page of the collection [collectionId], where [LOOSE_CARDS_ID] is Loose Cards. */
@Composable
internal fun CollectionCardsView(services: AppServices, navigator: Navigator, collectionId: Long) {
    val model = viewModel {
        CollectionCardsViewModel(
            collectionId = collectionId,
            readCards = { isSessionUnlocked ->
                checkNotNull(services.database).cardList(isSessionUnlocked = isSessionUnlocked)
            },
            readCollections = { CollectionStore(checkNotNull(services.database)).collections() },
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    // Above the loading branch, so that a restored position waits there for the first read.
    val listState = rememberLazyListState()
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val close = { navigator.remove(AppTab.Cards, CardsRoute.Collection(collectionId)) }

    // The entry resumes again when an editor over it closes, so a change made there is read.
    LifecycleResumeEffect(model) {
        model.reload()
        onPauseOrDispose {}
    }
    LaunchedEffect(state.isGone) { if (state.isGone) close() }

    CollectionCardsContent(
        state = state,
        onNavigateUp = navigator::goBack,
        onCardClick = { cardId -> navigator.open(CardsRoute.Card(cardId)) },
        onNewCard = { navigator.open(EditorRoute.CardEditor(cardId = null, collectionId = collectionId)) },
        onEditCollection = { navigator.open(EditorRoute.CollectionEditor(collectionId)) },
        onDeleteCollection = { deletingId = collectionId },
        onRetry = model::reload,
        listState = listState,
    )

    CollectionDeleteFlow(
        services = services,
        collectionId = deletingId,
        onDismiss = { deletingId = null },
        onDeleted = {
            deletingId = null
            close()
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollectionCardsContent(
    state: CollectionCardsState,
    onNavigateUp: () -> Unit,
    onCardClick: (cardId: Long) -> Unit,
    onNewCard: () -> Unit,
    onEditCollection: () -> Unit,
    onDeleteCollection: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val content = when {
        state.hasFailed -> ListContentState.Error(stringResource(R.string.cant_load_prayer_cards), onRetry)
        state.cards == null -> ListContentState.Loading
        state.cards.isEmpty() -> ListContentState.Empty(stringResource(R.string.no_cards))
        else -> ListContentState.Content
    }
    ListScaffold(
        state = content,
        modifier = modifier,
        topBar = {
            CollectionTopBar(
                title = if (state.isLooseCards) stringResource(R.string.loose_cards) else state.name,
                hasMenu = state.isUserCollection,
                onNavigateUp = onNavigateUp,
                onEditCollection = onEditCollection,
                onDeleteCollection = onDeleteCollection,
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNewCard,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.new_card))
            }
        },
    ) { contentPadding ->
        CardRows(state.cards.orEmpty(), listState, contentPadding, onCardClick)
    }
}

@Composable
private fun CardRows(
    cards: List<CardListItem>,
    listState: LazyListState,
    scaffoldPadding: PaddingValues,
    onCardClick: (cardId: Long) -> Unit,
) {
    val resources = LocalResources.current
    val words = remember(resources) {
        CardWords(
            string = { resources.getString(it) },
            plural = { id, count -> resources.getQuantityString(id, count, count) },
        )
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 4.dp,
            end = 16.dp,
            bottom = scaffoldPadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(cards, key = { it.card.id }) { item ->
            CollectionCard(
                content = CollectionCardContent.of(item, words),
                onClick = if (item.isMasked) null else ({ onCardClick(item.card.id) }),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollectionTopBar(
    title: String,
    hasMenu: Boolean,
    onNavigateUp: () -> Unit,
    onEditCollection: () -> Unit,
    onDeleteCollection: () -> Unit,
) {
    val large = isLargeText()
    val lineHeight = MaterialTheme.typography.titleLarge.lineHeight
    // The bar keeps its height whatever its title needs, so two large lines ask for their own.
    val height = if (large) {
        max(TopAppBarDefaults.TopAppBarExpandedHeight, with(LocalDensity.current) { lineHeight.toDp() } * 2)
    } else {
        TopAppBarDefaults.TopAppBarExpandedHeight
    }
    TopAppBar(
        title = { Text(title, maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onNavigateUp) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_up))
            }
        },
        actions = { if (hasMenu) CollectionMenu(onEditCollection, onDeleteCollection) },
        expandedHeight = height,
    )
}

@Composable
private fun CollectionMenu(onEditCollection: () -> Unit, onDeleteCollection: () -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { isOpen = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.edit_collection)) },
                onClick = {
                    isOpen = false
                    onEditCollection()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete_collection_ellipsis)) },
                onClick = {
                    isOpen = false
                    onDeleteCollection()
                },
            )
        }
    }
}

private fun sampleCard(
    id: Long,
    title: String,
    active: Int,
    vararg previews: String,
    isFavorite: Boolean = false,
    isMasked: Boolean = false,
) = CardListItem(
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
    activePrayerCount = active.takeUnless { isMasked },
    previewTitles = previews.toList(),
    hasAnsweredPrayers = false.takeUnless { isMasked },
    isMasked = isMasked,
)

private val sampleCards = listOf(
    sampleCard(1, "Sarah Mitchell", 3, "Healing after knee surgery", "Wisdom about the job offer", isFavorite = true),
    sampleCard(2, "Protected", 0, isMasked = true),
    sampleCard(3, "Aunt Rosa", 0),
    sampleCard(
        4,
        "A card with a name long enough to wrap onto a second line of a phone",
        15,
        "Safe travel for the retreat",
        "New members to feel welcome, and time to get to know each other",
    ),
)

@Composable
private fun CollectionCardsPreview(state: CollectionCardsState) {
    PracticingPrayerTheme {
        CollectionCardsContent(
            state = state,
            onNavigateUp = {},
            onCardClick = {},
            onNewCard = {},
            onEditCollection = {},
            onDeleteCollection = {},
            onRetry = {},
        )
    }
}

@FormFactorPreviews
@Composable
private fun FilledCollectionPreview() =
    CollectionCardsPreview(CollectionCardsState(name = "Church", isUserCollection = true, cards = sampleCards))

@FormFactorPreviews
@Composable
private fun LoadingCollectionPreview() = CollectionCardsPreview(CollectionCardsState(name = "Church"))

@FormFactorPreviews
@Composable
private fun EmptyCollectionPreview() =
    CollectionCardsPreview(CollectionCardsState(isLooseCards = true, cards = emptyList()))

@FormFactorPreviews
@Composable
private fun FailedCollectionPreview() = CollectionCardsPreview(
    CollectionCardsState(
        name = "A collection with a name long enough to take two lines of the bar",
        hasFailed = true,
    ),
)
