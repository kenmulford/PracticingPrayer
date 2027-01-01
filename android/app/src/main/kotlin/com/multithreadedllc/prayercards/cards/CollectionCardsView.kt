package com.multithreadedllc.prayercards.cards

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState
import androidx.window.core.layout.WindowSizeClass
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.EditorWindowProperties
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListFocus
import com.multithreadedllc.prayercards.ListPaneWidth
import com.multithreadedllc.prayercards.ListRows
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalTalkBackPage
import com.multithreadedllc.prayercards.cardStop
import com.multithreadedllc.prayercards.talkBackStop
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.NamesPane
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ReloadOnWrite
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.collections.CollectionDeleteFlow
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.onboarding.AddCardButton
import com.multithreadedllc.prayercards.onboarding.TourTooltip
import com.multithreadedllc.prayercards.onboarding.addCardTipButton
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingStage
import com.multithreadedllc.prayercards.prayertime.AfterPrayerTime
import com.multithreadedllc.prayercards.prayertime.PrayIconButton
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import com.multithreadedllc.prayercards.prayertime.PrayerTimeStartDialog
import com.multithreadedllc.prayercards.prayertime.prayerTimeStartModel
import com.multithreadedllc.prayercards.rememberListFocus
import com.multithreadedllc.prayercards.row
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

private val FloatingButtonSize = 56.dp

/** What a person does with the selection on [CollectionCardsContent]. */
internal data class CardSelectionActions(
    /** A null [cardId] starts with no card selected. */
    val onStart: (cardId: Long?) -> Unit = {},
    val onToggle: (cardId: Long) -> Unit = {},
    val onEnd: () -> Unit = {},
    val onOpenMoveTo: () -> Unit = {},
    val onMove: (boxId: Long) -> Unit = {},
    val onDismissMoveTo: () -> Unit = {},
    val onArchive: () -> Unit = {},
    val onRequestDelete: () -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onDismissDelete: () -> Unit = {},
    val onFailureShown: () -> Unit = {},
    val onOpenMerge: () -> Unit = {},
    val onMerge: () -> Unit = {},
    val onDismissMerge: () -> Unit = {},
    val onMergeFailureShown: () -> Unit = {},
)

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
            session = services.confidential,
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    val prayerTime = prayerTimeStartModel(services)
    val announce = rememberCardBulkAnnouncer()
    val context = LocalContext.current.applicationContext
    val selectionModel = viewModel {
        CardSelectionModel(
            savedState = createSavedStateHandle(),
            actions = storeCardBulkActions({ checkNotNull(services.database) }, services.preferences) {
                services.reconcileReminders()
            },
            readCollections = { CollectionStore(checkNotNull(services.database)).collections() },
            announce = announce,
            reload = model::reload,
            session = services.confidential,
            hidesCard = { ProtectedContent(services).hidesCard(it) },
            words = selectionWords(context.resources),
        )
    }
    val selection by selectionModel.state.collectAsStateWithLifecycle()
    // Above the loading branch, so that a restored position waits there for the first read.
    val listState = rememberLazyListState()
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val route = CardsRoute.Collection(collectionId)
    // With every page over it, which can be a card that Move To took to another collection.
    val close = { navigator.closeCollection(collectionId) }
    val panes = navigator.cardsPanes
    val isInPanes = isInTwoPanes()
    val openCardId = navigator.openCardId.takeIf { isInPanes }
    val onboarding by services.onboarding.state.collectAsStateWithLifecycle()

    // The entry resumes again when an editor over it closes, so a change made there is read.
    LifecycleResumeEffect(model) {
        model.reload()
        onPauseOrDispose {}
    }
    AfterPrayerTime(services, model::reload)
    ReloadOnWrite(panes.revision, model::reload)
    // Before the other pane is told to read again, because the page of a merged card closes as it reads.
    LaunchedEffect(selection.merged) {
        selection.merged?.let {
            navigator.replaceMergedCard(it.replaced, it.cardId)
            selectionModel.mergedShown()
        }
    }
    // An archived card does not stay open, as a moved one does.
    LaunchedEffect(selection.archived) {
        if (selection.archived.isNotEmpty()) {
            navigator.replaceMergedCard(selection.archived, mergedId = null)
            selectionModel.archivedShown()
        }
    }
    ReloadOnWrite(selection.writes, panes::wrote)
    LaunchedEffect(state.isGone) { if (state.isGone) close() }
    LaunchedEffect(state.cards, state.hasFailed, state.isDroppedByLock) {
        // A lock leaves nothing to act on either, until the locked read returns.
        when {
            state.hasFailed -> selectionModel.readFailed()
            state.isDroppedByLock -> selectionModel.droppedByLock()
            else -> state.cards?.let(selectionModel::cardsRead)
        }
    }
    LaunchedEffect(selectionModel) {
        snapshotFlow { selectionModel.mergeName.text.toString() }.collect { selectionModel.mergeNameChanged() }
    }

    OpenWhenUnlocked(model.protectedOpen, navigator::openCollectionCard)

    CollectionCardsContent(
        state = state,
        // Beside its card or above it, the way up closes the card and leaves the collection.
        onNavigateUp = { if (isInPanes) navigator.closeCardPages() else navigator.goBack(route) },
        onCardClick = navigator::openCollectionCard,
        onNewCard = {
            navigator.cardsTapped()
            services.onboarding.advance(OnboardingStage.AddCard)
            navigator.open(EditorRoute.CardEditor(cardId = null, collectionId = collectionId))
        },
        onEditCollection = {
            navigator.cardsTapped()
            navigator.open(EditorRoute.CollectionEditor(collectionId))
        },
        onDeleteCollection = {
            navigator.cardsTapped()
            deletingId = collectionId
        },
        onRetry = model::reload,
        listState = listState,
        selection = selection,
        selectionActions = CardSelectionActions(
            onStart = {
                navigator.cardsTapped()
                selectionModel.start(it)
            },
            onToggle = selectionModel::toggle,
            onEnd = selectionModel::end,
            onOpenMoveTo = selectionModel::openMoveTo,
            onMove = selectionModel::move,
            onDismissMoveTo = selectionModel::dismissMoveTo,
            onArchive = selectionModel::archive,
            onRequestDelete = selectionModel::requestDelete,
            onConfirmDelete = selectionModel::confirmDelete,
            onDismissDelete = selectionModel::dismissDelete,
            onFailureShown = selectionModel::failureShown,
            onOpenMerge = selectionModel::openMerge,
            onMerge = selectionModel::confirmMerge,
            onDismissMerge = selectionModel::dismissMerge,
            onMergeFailureShown = selectionModel::mergeFailureShown,
        ),
        mergeName = selectionModel.mergeName,
        onPray = {
            navigator.cardsTapped()
            state.prayScope?.let(prayerTime::start)
        },
        onMaskedCardClick = {
            navigator.cardsTapped()
            model.protectedOpen.ask(it, R.string.open_protected_card)
        },
        showsNavigateUp = !isInPanes || openCardId != null,
        openCardId = openCardId,
        showsAddCardTip = addCardTipButton(
            onboarding,
            isCollectionsHidden = openCardId != null,
            isSelecting = selection.isSelecting,
        ) == AddCardButton.NewCard,
        onCloseAddCardTip = { services.onboarding.advance(OnboardingStage.AddCard) },
    )
    PrayerTimeStartDialog(prayerTime)

    CollectionDeleteFlow(
        services = services,
        collectionId = deletingId,
        onDismiss = { deletingId = null },
        onDeleted = {
            deletingId = null
            panes.wrote()
            close()
        },
    )
}

/** Posts a result to the shared snackbar. The model keeps it past the screen, so it holds no activity. */
@Composable
private fun rememberCardBulkAnnouncer(): (CardBulkAnnouncement) -> Unit {
    val context = LocalContext.current.applicationContext
    val snackbar = LocalAppSnackbar.current
    return remember(context, snackbar) {
        { done ->
            snackbar.show(announcementText(context.resources, done), done.namesHidden)
        }
    }
}

private fun announcementText(resources: Resources, done: CardBulkAnnouncement): String = when (done) {
    is CardBulkAnnouncement.Moved -> resources.getQuantityString(
        R.plurals.moved_cards_to,
        done.count,
        done.count,
        done.collectionName ?: resources.getString(R.string.loose_cards),
    )
    is CardBulkAnnouncement.Archived ->
        resources.getQuantityString(R.plurals.archived_cards, done.count, done.count)
    is CardBulkAnnouncement.Deleted ->
        resources.getQuantityString(R.plurals.deleted_cards, done.count, done.count)
    is CardBulkAnnouncement.Merged ->
        resources.getQuantityString(R.plurals.merged_cards_into, done.count, done.count, done.name)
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
    selection: CardSelectionState = CardSelectionState(),
    selectionActions: CardSelectionActions = CardSelectionActions(),
    mergeName: TextFieldState = rememberTextFieldState(),
    onPray: () -> Unit = {},
    onMaskedCardClick: (cardId: Long) -> Unit = {},
    showsNavigateUp: Boolean = true,
    /** The card that the other pane shows, which is marked. */
    openCardId: Long? = null,
    /** Whether the tour's add-card tip points at New Card, as it does while Collections is hidden. */
    showsAddCardTip: Boolean = false,
    onCloseAddCardTip: () -> Unit = {},
) {
    val content = when {
        state.hasFailed -> ListContentState.Error(stringResource(R.string.cant_load_prayer_cards), onRetry)
        state.cards == null -> ListContentState.Loading
        state.cards.isEmpty() -> ListContentState.Empty(stringResource(R.string.no_cards))
        else -> ListContentState.Content
    }
    val selectionEnd = remember { SelectionEnd() }
    val endSelection = {
        selectionEnd.isClosed = true
        selectionActions.onEnd()
    }
    val name = if (state.isLooseCards) stringResource(R.string.loose_cards) else state.name
    NamesPane(name.takeIf { state.cards != null && !state.hasFailed })
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = selection.isSelecting,
        onBackCompleted = endSelection,
    )
    val rows = rememberListFocus(state.cards?.map { it.card.id })

    ListScaffold(
        state = content,
        talkBackRows = ListRows(
            if (state.hasFailed) emptyList() else state.cards?.map { cardStop(it.card.id) },
            listState,
            open = openCardId?.let(::cardStop),
        ),
        modifier = modifier,
        topBar = {
            // Here, because the top bar stays composed in every state of the list.
            ReturnFromSelection(selectionEnd, selection, state.cards.orEmpty())
            if (selection.isSelecting) {
                CardSelectionBar(
                    selection = selection,
                    onClose = endSelection,
                    onMoveTo = selectionActions.onOpenMoveTo,
                    onArchive = selectionActions.onArchive,
                    onDelete = selectionActions.onRequestDelete,
                    onMerge = selectionActions.onOpenMerge,
                )
            } else {
                CollectionTopBar(
                    title = if (state.isLooseCards) stringResource(R.string.loose_cards) else state.name,
                    onNavigateUp = onNavigateUp.takeIf { showsNavigateUp },
                ) {
                    PrayIconButton(R.string.pray, onClick = onPray, enabled = state.prayScope != null)
                    CollectionMenu(
                        isUserCollection = state.isUserCollection,
                        canSelect = state.canSelect,
                        onSelectCards = { selectionActions.onStart(null) },
                        onEditCollection = onEditCollection,
                        onDeleteCollection = onDeleteCollection,
                    )
                }
            }
        },
        floatingActionButton = {
            if (selection.isSelecting) {
                // Holds the button's room at the end of the list, so that a list scrolled there stays put.
                Spacer(Modifier.size(FloatingButtonSize))
            } else {
                TourTooltip(
                    isShown = showsAddCardTip,
                    title = stringResource(R.string.create_first_prayer_card),
                    message = stringResource(R.string.give_it_a_name),
                    onClose = onCloseAddCardTip,
                ) {
                    FloatingActionButton(
                        modifier = Modifier
                            .focusRequester(rows.fallback)
                            .keepsFocus("new-card")
                            .focusRing(FloatingActionButtonDefaults.shape),
                        onClick = onNewCard,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ) {
                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.new_card))
                    }
                }
            }
        },
    ) { contentPadding ->
        CardRows(
            cards = state.cards.orEmpty(),
            rows = rows,
            hiddenIds = state.hiddenIds,
            listState = listState,
            scaffoldPadding = contentPadding,
            onCardClick = onCardClick,
            onMaskedCardClick = onMaskedCardClick,
            selection = selection,
            selectionActions = selectionActions,
            openCardId = openCardId,
        )
    }

    if (selection.isAskingToDelete && selection.changeable.isNotEmpty()) {
        DeleteCardsDialog(
            cardCount = selection.changeable.size,
            prayerCount = selection.prayerCount,
            onConfirm = selectionActions.onConfirmDelete,
            onDismiss = selectionActions.onDismissDelete,
        )
    }
    selection.moveChoices?.takeIf { selection.movableIds.isNotEmpty() }?.let {
        MoveToCollectionSheet(
            choices = it,
            currentCollectionId = null,
            onSelect = selectionActions.onMove,
            onDismiss = selectionActions.onDismissMoveTo,
        )
    }
    // Not before the cards are read, which is when the field gets its name.
    val mergePage = selection.mergePage
    val startingName = mergePage?.startingName
    if (mergePage != null && startingName != null) {
        Dialog(onDismissRequest = selectionActions.onDismissMerge, properties = EditorWindowProperties) {
            MergeCardsContent(
                name = mergeName,
                startingName = startingName,
                cardCount = mergePage.ids.size,
                cardNames = selection.mergingNames,
                addedProtection = mergePage.addedProtection,
                isMerging = selection.isWorking,
                onMerge = selectionActions.onMerge,
                onClose = selectionActions.onDismissMerge,
            )
        }
    }
    selection.failure?.let {
        CollectionErrorDialog(
            title = stringResource(R.string.couldnt_update_cards),
            message = it.message,
            onDismiss = selectionActions.onFailureShown,
        )
    }
    // After the merge page, so that its window is over the page's.
    selection.mergeFailure?.let {
        CollectionErrorDialog(
            title = stringResource(R.string.couldnt_merge_cards),
            message = it.message,
            onDismiss = selectionActions.onMergeFailureShown,
        )
    }
}

/** What the page keeps of a selection for where TalkBack goes as it ends. */
private class SelectionEnd {
    var isClosed = false
    var started: String? = null
    var selected = emptySet<Long>()

    // The cards as they stood during the selection, which an action's own read may already have replaced.
    var cards = emptyList<CardListItem>()
}

/**
 * Puts TalkBack back as a selection ends: where it started after Close or back, and after an action on the row
 * of the first card that was selected, which the replacement rule leaves if that card leaves the list.
 */
@Composable
private fun ReturnFromSelection(end: SelectionEnd, selection: CardSelectionState, cards: List<CardListItem>) {
    val page = LocalTalkBackPage.current ?: return
    LaunchedEffect(selection.isSelecting, selection.selectedIds, cards) {
        if (selection.isSelecting) {
            if (end.started == null) {
                end.started = selection.selectedIds.firstOrNull()?.let(::cardStop) ?: "collection-menu"
                end.isClosed = false
            }
            end.selected = selection.selectedIds
            end.cards = cards
            return@LaunchedEffect
        }
        val started = end.started ?: return@LaunchedEffect
        end.started = null
        val first = end.cards.firstOrNull { it.card.id in end.selected }
        page.returnTo(
            if (end.isClosed || first == null) started else cardStop(first.card.id),
            before = end.cards.map { cardStop(it.card.id) },
        )
    }
}

@Composable
private fun DeleteCardsDialog(cardCount: Int, prayerCount: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = pluralStringResource(R.plurals.delete_cards_title, cardCount, cardCount),
        confirm = DialogAction(stringResource(R.string.delete_cards), onConfirm, destructive = true),
        onDismiss = onDismiss,
        message = if (prayerCount > 0) {
            pluralStringResource(R.plurals.also_deletes_active_prayers, prayerCount, prayerCount)
        } else {
            null
        },
    )
}

@Composable
private fun CardRows(
    cards: List<CardListItem>,
    hiddenIds: Set<Long>,
    listState: LazyListState,
    scaffoldPadding: PaddingValues,
    onCardClick: (cardId: Long) -> Unit,
    onMaskedCardClick: (cardId: Long) -> Unit,
    selection: CardSelectionState,
    selectionActions: CardSelectionActions,
    openCardId: Long?,
    rows: ListFocus,
) {
    val resources = LocalResources.current
    val words = remember(resources) {
        CardWords(
            string = { resources.getString(it) },
            plural = { id, count -> resources.getQuantityString(id, count, count) },
        )
    }
    val selectLabel = stringResource(R.string.select_cards)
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
            val id = item.card.id
            val isSelecting = selection.isSelecting
            val toggle = { selectionActions.onToggle(id) }
            CollectionCard(
                content = CollectionCardContent.of(item, words, isHidden = id in hiddenIds),
                onClick = when {
                    item.isMasked -> if (isSelecting) null else ({ onMaskedCardClick(id) })
                    isSelecting -> toggle
                    else -> ({ onCardClick(id) })
                },
                onLongClick = when {
                    item.isMasked -> null
                    isSelecting -> toggle
                    else -> ({ selectionActions.onStart(id) })
                },
                onLongClickLabel = if (isSelecting || item.isMasked) null else selectLabel,
                isSelected = if (isSelecting && !item.isMasked) id in selection.selectedIds else null,
                // While cards are being selected, only the selection is marked.
                isMarked = !isSelecting && id == openCardId,
                modifier = rows.row(id).talkBackStop(cardStop(id)),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollectionTopBar(title: String, onNavigateUp: (() -> Unit)?, menu: @Composable () -> Unit) {
    val navigationIcon: (@Composable () -> Unit)? = if (onNavigateUp != null) {
        {
            IconButton(onClick = onNavigateUp, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_up))
            }
        }
    } else {
        null
    }
    WrappingTopBar(
        title = title,
        actionCount = 2,
        titleModifier = Modifier.semantics { heading() },
        navigationIcon = navigationIcon,
    ) {
        menu()
    }
}

/** A collection the person made can be edited and deleted too. */
@Composable
private fun CollectionMenu(
    isUserCollection: Boolean,
    canSelect: Boolean,
    onSelectCards: () -> Unit,
    onEditCollection: () -> Unit,
    onDeleteCollection: () -> Unit,
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { isOpen = true }, modifier = Modifier.keepsFocus("collection-menu").focusRing(CircleShape, TouchTargetMargin)) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            SecureMenuWindow()
            DropdownMenuItem(
                modifier = Modifier.focusRing(RectangleShape),
                text = { Text(stringResource(R.string.select_cards)) },
                onClick = {
                    isOpen = false
                    onSelectCards()
                },
                enabled = canSelect,
            )
            if (isUserCollection) {
                DropdownMenuItem(
                    modifier = Modifier.focusRing(RectangleShape),
                    text = { Text(stringResource(R.string.edit_collection)) },
                    onClick = {
                        isOpen = false
                        onEditCollection()
                    },
                )
                DropdownMenuItem(
                    modifier = Modifier.focusRing(RectangleShape),
                    text = { Text(stringResource(R.string.delete_collection_ellipsis)) },
                    onClick = {
                        isOpen = false
                        onDeleteCollection()
                    },
                )
            }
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
private fun CollectionCardsPreview(
    state: CollectionCardsState,
    selection: CardSelectionState = CardSelectionState(),
    openCardId: Long? = null,
    showsNavigateUp: Boolean = true,
) {
    PracticingPrayerTheme {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
        ) {
            CollectionCardsContent(
                state = state,
                onNavigateUp = {},
                onCardClick = {},
                onNewCard = {},
                onEditCollection = {},
                onDeleteCollection = {},
                onRetry = {},
                selection = selection,
                openCardId = openCardId,
                showsNavigateUp = showsNavigateUp,
            )
        }
    }
}

/** Collections beside [pane] where the preview's window holds two panes, and alone where it holds one. */
@Composable
private fun CardsPanesPreview(collections: CardsUiState, openCollectionId: Long? = null, pane: @Composable () -> Unit) {
    PracticingPrayerTheme {
        BoxWithConstraints {
            val hasTwoPanes = maxWidth >= WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND.dp
            Row {
                CardsContent(
                    state = collections,
                    searchText = "",
                    actions = CardsActions(),
                    modifier = if (hasTwoPanes) Modifier.width(ListPaneWidth) else Modifier,
                    openCollectionId = openCollectionId.takeIf { hasTwoPanes },
                    isInPanes = hasTwoPanes,
                )
                if (hasTwoPanes) pane()
            }
        }
    }
}

@Composable
private fun PaneCollectionPreview() = CollectionCardsPreview(
    CollectionCardsState(name = "Church", isUserCollection = true, cards = sampleCards),
    showsNavigateUp = false,
)

@FormFactorPreviews
@Composable
private fun FilledInCollectionPanesPreview() =
    CardsPanesPreview(CardsUiState(CardsState.Loaded(sampleCollections)), openCollectionId = 1) {
        PaneCollectionPreview()
    }

@FormFactorPreviews
@Composable
private fun SelectACollectionPanesPreview() =
    CardsPanesPreview(CardsUiState(CardsState.Loaded(CardList(emptyList(), totalMatchCount = 0)))) {
        CardsPlaceholder(isShown = true)
    }

@FormFactorPreviews
@Composable
private fun FilterMessagePanesPreview() = CardsPanesPreview(
    CardsUiState(
        rows = CardsState.Loaded(CardList(emptyList(), totalMatchCount = 0), tagIds = setOf(1L)),
        tags = listOf(PrayerTagRecord(1, "Family", "#B84040", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)),
        selectedTagIds = setOf(1L),
    ),
    openCollectionId = 1,
) {
    PaneCollectionPreview()
}

private val sampleSelection =
    CardSelectionState(isSelecting = true, selectedIds = setOf(1, 4), cards = sampleCards)

@FormFactorPreviews
@Composable
private fun SelectingCollectionPreview() = CollectionCardsPreview(
    CollectionCardsState(name = "Church", isUserCollection = true, cards = sampleCards),
    sampleSelection,
)

@FormFactorPreviews
@Composable
private fun DeleteCardsDialogPreview() = CollectionCardsPreview(
    CollectionCardsState(name = "Church", isUserCollection = true, cards = sampleCards),
    sampleSelection.copy(isAskingToDelete = true),
)

@FormFactorPreviews
@Composable
private fun FilledCollectionPreview() = CollectionCardsPreview(
    CollectionCardsState(
        name = "Church",
        isUserCollection = true,
        cards = sampleCards,
        prayScope = PrayerTimeScope.Collection(1),
    ),
)

@FormFactorPreviews
@Composable
private fun MarkedCardPreview() = CollectionCardsPreview(
    CollectionCardsState(name = "Church", isUserCollection = true, cards = sampleCards),
    openCardId = 1,
)

@FormFactorPreviews
@Composable
private fun HiddenCollectionPreview() = CollectionCardsPreview(
    CollectionCardsState(
        name = "Counseling",
        isUserCollection = true,
        cards = sampleCards.filterNot { it.isMasked },
        hiddenIds = setOf(1, 3),
        isSessionUnlocked = true,
    ),
)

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
