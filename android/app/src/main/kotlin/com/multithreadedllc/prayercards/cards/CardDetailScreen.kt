package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.ListFocus
import com.multithreadedllc.prayercards.ListRows
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.LocalColumnWidth
import com.multithreadedllc.prayercards.LocalTalkBackPage
import com.multithreadedllc.prayercards.STATE_WORDS
import com.multithreadedllc.prayercards.prayerStop
import com.multithreadedllc.prayercards.talkBackStop
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PageScaffold
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.NamesPane
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ReloadOnWrite
import com.multithreadedllc.prayercards.SearchBar
import com.multithreadedllc.prayercards.StateMessage
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.detailPaneMetadata
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.formattedDay
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.onboarding.TourTooltip
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingStage
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.DeletePrayerDialog
import com.multithreadedllc.prayercards.prayers.PrayerRow
import com.multithreadedllc.prayercards.prayers.PrayerRowForm
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.prayertime.AfterPrayerTime
import com.multithreadedllc.prayercards.prayertime.PrayBar
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import com.multithreadedllc.prayercards.prayertime.PrayerTimeStartDialog
import com.multithreadedllc.prayercards.prayertime.prayerTimeStartModel
import com.multithreadedllc.prayercards.rememberListFocus
import com.multithreadedllc.prayercards.row
import com.multithreadedllc.prayercards.sharing.ShareButton
import com.multithreadedllc.prayercards.sharing.ShareFailureDialog
import com.multithreadedllc.prayercards.sharing.ShareIconButton
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import com.multithreadedllc.prayercards.sharing.ShareSheetEffect
import com.multithreadedllc.prayercards.topBarHeight
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first

private val PageTopPadding = 4.dp

private const val ANSWERED_LINE = "answered"

/** What a person does on [CardDetailContent]. */
internal data class CardDetailActions(
    val onNavigateUp: () -> Unit = {},
    val onNewPrayer: () -> Unit = {},
    val onCloseNewPrayerTip: () -> Unit = {},
    val onEditCard: () -> Unit = {},
    val onToggleFavorite: () -> Unit = {},
    val onOpenMoveTo: () -> Unit = {},
    val onMove: (boxId: Long) -> Unit = {},
    val onDismissMoveTo: () -> Unit = {},
    val onArchive: () -> Unit = {},
    val onUnarchive: () -> Unit = {},
    val onRequestDelete: () -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onDismissDelete: () -> Unit = {},
    val onOpenSearch: () -> Unit = {},
    val onSearchTextChange: (String) -> Unit = {},
    val onCloseSearch: () -> Unit = {},
    val onToggleAnswered: () -> Unit = {},
    val onOpenPrayer: (Long) -> Unit = {},
    val onEditPrayer: (Long) -> Unit = {},
    val onSetAnswered: (prayerId: Long, answered: Boolean) -> Unit = { _, _ -> },
    val onRequestDeletePrayer: (Long) -> Unit = {},
    val onConfirmDeletePrayer: () -> Unit = {},
    val onDismissDeletePrayer: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onResultShown: () -> Unit = {},
    val onFailureShown: () -> Unit = {},
    val onPray: () -> Unit = {},
    val onPrayPrayer: (Long) -> Unit = {},
    val onShare: () -> Unit = {},
    val onSharePrayer: (Long) -> Unit = {},
    val onShareFailureShown: () -> Unit = {},
    /** The page has nothing more to show. */
    val onClose: () -> Unit = {},
)

/** The card page of each destination that opens one, whose rows open a prayer within that destination. */
internal fun EntryProviderScope<NavKey>.cardDetailEntries(services: AppServices, navigator: Navigator) {
    entry<HomeRoute.Card> { CardDetailScreen(services, navigator, it, it.id, HomeRoute::Prayer) }
    entry<CardsRoute.Card> { CardDetailScreen(services, navigator, it, it.id, CardsRoute::Prayer) }
    entry<PrayersRoute.Card>(metadata = detailPaneMetadata(AppTab.Prayers)) {
        CardDetailScreen(services, navigator, it, it.id, PrayersRoute::Prayer)
    }
    entry<TagsRoute.Card>(metadata = detailPaneMetadata(AppTab.Tags)) {
        CardDetailScreen(services, navigator, it, it.id, TagsRoute::Prayer)
    }
}

/** One opened card. [route] is the page's own key, which it takes off the back stack when it closes. */
@Composable
private fun CardDetailScreen(
    services: AppServices,
    navigator: Navigator,
    route: NavKey,
    cardId: Long,
    prayerRoute: (Long) -> NavKey,
) {
    val cacheDirectory = LocalContext.current.cacheDir
    val model = viewModel {
        // Asked for on each call, so that a database that replaced the open one is the one used.
        val calls = StoreCardDetailCalls({ checkNotNull(services.database) }, services.preferences)
        val handle = createSavedStateHandle()
        CardDetailModel(
            cardId = cardId,
            savedState = handle,
            calls = calls,
            reconcileReminders = { services.reconcileReminders() },
            session = services.confidential,
            hidesCard = { ProtectedContent(services).hidesCard(it) },
            shareLauncher = ShareLauncher({ checkNotNull(services.database) }, cacheDirectory),
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    val prayerTime = prayerTimeStartModel(services)
    val onboarding by services.onboarding.state.collectAsStateWithLifecycle()

    // Also after an editor closes, which leaves this page on the back stack below full resume.
    LifecycleResumeEffect(model) {
        model.reload()
        onPauseOrDispose {}
    }
    AfterPrayerTime(services, model::reload)
    val panes = navigator.panesOf(route)
    ReloadOnWrite(panes?.revision ?: 0, model::reload)
    // The open card beside its collection or under it: the way up is on the collection's side.
    val showsNavigateUp = !(isInTwoPanes() && navigator.isOpenCardPage(route))
    ShareSheetEffect(state.share.pending, model::shareOpened)
    CardDetailContent(
        state = state,
        searchText = model.searchText,
        actions = CardDetailActions(
            onNavigateUp = { navigator.goBack(route) },
            onNewPrayer = {
                services.onboarding.advance(OnboardingStage.AddPrayer)
                navigator.open(EditorRoute.PrayerEditor(prayerId = null, cardId = cardId))
            },
            onCloseNewPrayerTip = { services.onboarding.advance(OnboardingStage.AddPrayer) },
            onEditCard = {
                model.editingCard()
                navigator.open(EditorRoute.CardEditor(cardId = cardId, collectionId = null))
            },
            onToggleFavorite = model::toggleFavorite,
            onOpenMoveTo = model::openMoveTo,
            onMove = model::move,
            onDismissMoveTo = model::dismissMoveTo,
            onArchive = model::archive,
            onUnarchive = model::unarchive,
            onRequestDelete = model::requestDelete,
            onConfirmDelete = model::confirmDelete,
            onDismissDelete = model::dismissDelete,
            onOpenSearch = model::openSearch,
            onSearchTextChange = model::search,
            onCloseSearch = model::closeSearch,
            onToggleAnswered = model::toggleAnswered,
            onOpenPrayer = { navigator.open(prayerRoute(it)) },
            onEditPrayer = { navigator.open(EditorRoute.PrayerEditor(prayerId = it, cardId = null)) },
            onSetAnswered = model::setAnswered,
            onRequestDeletePrayer = model::requestDeletePrayer,
            onConfirmDeletePrayer = model::confirmDeletePrayer,
            onDismissDeletePrayer = model::dismissDeletePrayer,
            onRetry = model::retry,
            onResultShown = {
                panes?.wrote()
                model.resultShown()
            },
            onFailureShown = model::failureShown,
            // Not for a page that is leaving.
            onPray = { if (!state.isClosed) prayerTime.start(PrayerTimeScope.Cards(setOf(cardId))) },
            onPrayPrayer = { if (!state.isClosed) prayerTime.start(PrayerTimeScope.Prayers(listOf(it))) },
            onClose = { navigator.close(route) },
            onShare = model::share,
            onSharePrayer = model::sharePrayer,
            onShareFailureShown = model::shareFailureShown,
        ),
        showsNewPrayerTip = onboarding.activeTip == OnboardingStage.AddPrayer,
        showsNavigateUp = showsNavigateUp,
    )
    PrayerTimeStartDialog(prayerTime)
}

/** True once a header that ends [headerBottom] pixels down the content has left the top of the page. */
private fun hasScrolledAway(headerBottom: Int, offset: Int): Boolean = headerBottom > 0 && offset >= headerBottom

@Composable
internal fun CardDetailContent(
    state: CardDetailState,
    searchText: String,
    actions: CardDetailActions,
    modifier: Modifier = Modifier,
    showsNewPrayerTip: Boolean = false,
    showsNavigateUp: Boolean = true,
) {
    val content = state.content
    val detail = (content as? CardContent.Loaded)?.detail
    NamesPane(detail?.card?.title)
    // Above the loading branch, so that a restored position waits there for the first read.
    val scroll = rememberScrollState()
    var headerBottom by remember { mutableIntStateOf(0) }
    val isTitleShown by remember(scroll) { derivedStateOf { hasScrolledAway(headerBottom, scroll.value) } }
    // Only the choice in the menu takes the keyboard, so that a return to an open search does not.
    var takesFocus by remember { mutableStateOf(false) }
    val search = remember { FocusRequester() }

    val snackbar = LocalAppSnackbar.current
    val message = state.result?.let { resultMessage(it) }
    LaunchedEffect(state.result) {
        if (message != null) {
            snackbar.show(message, namesHidden = (state.result as? CardResult.Moved)?.namesHidden == true)
            actions.onResultShown()
        }
    }
    // After the effect above, so that the message is queued before the page leaves.
    LaunchedEffect(state.isClosed) {
        if (state.isClosed) actions.onClose()
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = state.isSearchOpen && detail != null,
        onBackCompleted = actions.onCloseSearch,
    )

    PageScaffold(
        modifier = modifier,
        topBar = {
            CardTopBar(
                detail = detail,
                isTitleShown = isTitleShown,
                isChanging = state.isChanging,
                showsNewPrayerTip = showsNewPrayerTip,
                showsNavigateUp = showsNavigateUp,
                actions = actions.copy(
                    onOpenSearch = {
                        takesFocus = true
                        actions.onOpenSearch()
                    },
                ),
            )
        },
        bottomBar = { if (detail != null) PrayBar(enabled = detail.canPray, onPray = actions.onPray) },
        snackbarHost = { AppSnackbarHost() },
        contentWindowInsets = WindowInsets.safeDrawing,
        talkBackRows = when (content) {
            CardContent.Loading -> ListRows(null)
            is CardContent.Failed -> ListRows(emptyList())
            is CardContent.Loaded -> talkBackRows(content.detail, searchText, state.isAnsweredExpanded)
        },
    ) { innerPadding ->
        val direction = LocalLayoutDirection.current
        val bottom = innerPadding.calculateBottomPadding()
        Column(
            Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(direction),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(direction),
                )
                .consumeWindowInsets(innerPadding),
        ) {
            if (detail != null && state.isSearchOpen) {
                SearchBar(
                    text = searchText,
                    onTextChange = actions.onSearchTextChange,
                    placeholder = stringResource(R.string.search_prayers),
                    // The field has its own 16 dp margins, so this keeps it as wide as the card.
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentWidth()
                        .widthIn(max = 632.dp)
                        .focusRequester(search),
                )
                if (takesFocus) {
                    val window = LocalWindowInfo.current
                    LaunchedEffect(Unit) {
                        // The menu holds the window's focus until it has closed.
                        snapshotFlow { window.isWindowFocused }.first { it }
                        search.requestFocus()
                        takesFocus = false
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (content) {
                    CardContent.Loading -> AppProgressIndicator(
                        Modifier.align(Alignment.Center).padding(bottom = bottom),
                    )
                    is CardContent.Failed -> StateMessage(
                        title = stringResource(R.string.couldnt_update_card),
                        modifier = Modifier
                            .fillMaxSize()
                            .indexCardWidth(LocalColumnWidth.current)
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = bottom),
                        description = content.message,
                    ) {
                        Button(onClick = actions.onRetry, modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) { Text(stringResource(R.string.retry)) }
                    }
                    is CardContent.Loaded -> CardBody(
                        detail = content.detail,
                        searchText = searchText,
                        isAnsweredExpanded = state.isAnsweredExpanded,
                        actions = actions,
                        scroll = scroll,
                        onHeaderBottom = { headerBottom = it },
                        bottomPadding = bottom,
                    )
                }
            }
        }
    }

    if (detail != null && state.isDeletingCard) {
        val count = detail.prayers.size
        ConfirmDialog(
            title = stringResource(R.string.delete_named, detail.card.title),
            confirm = DialogAction(stringResource(R.string.delete_card), actions.onConfirmDelete, destructive = true),
            onDismiss = actions.onDismissDelete,
            message = if (count > 0) pluralStringResource(R.plurals.also_deletes_prayers, count, count) else null,
        )
    }
    detail?.prayers?.firstOrNull { it.record.id == state.deletingPrayerId }?.let {
        DeletePrayerDialog(it.record.title, actions.onConfirmDeletePrayer, actions.onDismissDeletePrayer)
    }
    val choices = state.moveChoices
    if (detail != null && choices != null) {
        MoveToCollectionSheet(
            choices = choices,
            currentCollectionId = detail.card.boxId ?: 0,
            onSelect = actions.onMove,
            onDismiss = actions.onDismissMoveTo,
        )
    }
    state.failure?.let {
        CollectionErrorDialog(stringResource(R.string.couldnt_update_card), it.message, actions.onFailureShown)
    }
    ShareFailureDialog(state.share.failure, actions.onShareFailureShown)
}

@Composable
private fun resultMessage(result: CardResult): String = when (result) {
    CardResult.Favorited -> stringResource(R.string.card_favorited)
    CardResult.Unfavorited -> stringResource(R.string.card_unfavorited)
    is CardResult.Moved -> pluralStringResource(
        R.plurals.moved_cards_to,
        1,
        1,
        result.collectionName ?: stringResource(R.string.loose_cards),
    )
    CardResult.Archived -> pluralStringResource(R.plurals.archived_cards, 1, 1)
    CardResult.Unarchived -> pluralStringResource(R.plurals.unarchived_cards, 1, 1)
    CardResult.Deleted -> pluralStringResource(R.plurals.deleted_cards, 1, 1)
    CardResult.PrayerAnswered -> stringResource(R.string.prayer_marked_answered)
    CardResult.PrayerActive -> stringResource(R.string.prayer_marked_active)
    CardResult.PrayerDeleted -> stringResource(R.string.prayer_deleted)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CardTopBar(
    detail: CardDetail?,
    isTitleShown: Boolean,
    isChanging: Boolean,
    showsNewPrayerTip: Boolean,
    showsNavigateUp: Boolean,
    actions: CardDetailActions,
) {
    val density = LocalDensity.current
    val large = density.fontScale >= 2f
    val height = topBarHeight(large, padding = 8.dp)
    val talkBack = LocalTalkBackPage.current
    // Search takes the focus itself, so TalkBack is not brought back to the menu that offered it.
    val withSearch = actions.copy(
        onOpenSearch = {
            talkBack?.forget()
            actions.onOpenSearch()
        },
    )
    TopAppBar(
        title = {
            if (detail != null && isTitleShown) {
                Text(
                    detail.card.title,
                    modifier = Modifier.testTag("card-bar-title"),
                    maxLines = if (large) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        navigationIcon = {
            if (showsNavigateUp) BarButton(R.drawable.ic_arrow_back, R.string.navigate_up, actions.onNavigateUp)
        },
        actions = {
            if (detail != null) {
                TourTooltip(
                    isShown = showsNewPrayerTip,
                    title = stringResource(R.string.add_a_prayer),
                    message = stringResource(R.string.add_first_prayer),
                    onClose = actions.onCloseNewPrayerTip,
                ) {
                    BarButton(R.drawable.ic_add, R.string.new_prayer, actions.onNewPrayer)
                }
                if (CardRowAction.Edit in detail.actions) {
                    BarButton(R.drawable.ic_edit, R.string.edit_card, actions.onEditCard, enabled = !isChanging)
                }
                if (detail.shareButton.isShown) {
                    ShareIconButton(actions.onShare, enabled = detail.shareButton.isEnabled && !isChanging)
                }
                MoreOptions(detail.actions, isChanging, withSearch)
            }
        },
        expandedHeight = height,
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

@Composable
private fun BarButton(icon: Int, description: Int, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.keepsFocus("bar-$description").focusRing(CircleShape, TouchTargetMargin),
    ) {
        Icon(painterResource(icon), contentDescription = stringResource(description))
    }
}

@Composable
private fun MoreOptions(offered: List<CardRowAction>, isChanging: Boolean, actions: CardDetailActions) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        BarButton(R.drawable.ic_more_vert, R.string.more_options, { open = true }, enabled = !isChanging)
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            SecureMenuWindow()

            @Composable
            fun item(label: Int, onClick: () -> Unit) {
                DropdownMenuItem(
                    modifier = Modifier.focusRing(RectangleShape),
                    text = { Text(stringResource(label)) },
                    onClick = {
                        open = false
                        onClick()
                    },
                )
            }
            offered.forEach { action ->
                when (action) {
                    // A button of the bar.
                    CardRowAction.Edit -> Unit
                    CardRowAction.Favorite -> item(R.string.favorite, actions.onToggleFavorite)
                    CardRowAction.Unfavorite -> item(R.string.unfavorite, actions.onToggleFavorite)
                    CardRowAction.MoveTo -> item(R.string.move_to_ellipsis, actions.onOpenMoveTo)
                    CardRowAction.Archive -> item(R.string.archive, actions.onArchive)
                    CardRowAction.Unarchive -> item(R.string.unarchive, actions.onUnarchive)
                    CardRowAction.Delete -> item(R.string.delete_ellipsis, actions.onRequestDelete)
                }
            }
            item(R.string.search_prayers, actions.onOpenSearch)
        }
    }
}

// The prayer rows as TalkBack's focus follows them, with the answered ones while they show.
private fun talkBackRows(detail: CardDetail, searchText: String, isAnsweredExpanded: Boolean): ListRows {
    val (answered, active) = matchingPrayers(detail.prayers, searchText).partition { it.record.isAnswered }
    return ListRows(
        (if (isAnsweredExpanded) active + answered else active).map { prayerStop(it.record.id) },
        none = if (answered.isEmpty()) STATE_WORDS else ANSWERED_LINE,
    )
}

/** The card on its sheet of paper and what the page says under it, scrolling as one. */
@Composable
private fun CardBody(
    detail: CardDetail,
    searchText: String,
    isAnsweredExpanded: Boolean,
    actions: CardDetailActions,
    scroll: ScrollState,
    onHeaderBottom: (Int) -> Unit,
    bottomPadding: Dp,
) {
    val matching = matchingPrayers(detail.prayers, searchText)
    val (answered, active) = matching.partition { it.record.isAnswered }
    val above = with(LocalDensity.current) { (PageTopPadding + IndexCardHeaderTopPadding).roundToPx() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("card-page")
            .verticalScroll(scroll)
            .padding(bottom = bottomPadding)
            .padding(start = 16.dp, top = PageTopPadding, end = 16.dp, bottom = 16.dp),
    ) {
        CardSheet(
            detail = detail,
            active = active,
            answered = answered,
            rows = rememberListFocus(
                (if (isAnsweredExpanded) active + answered else active).map { it.record.id },
            ),
            isAnsweredExpanded = isAnsweredExpanded,
            actions = actions,
            headerModifier = Modifier.onSizeChanged { onHeaderBottom(above + it.height) },
        )
        if (detail.card.isSystem == true) {
            Text(
                stringResource(R.string.quick_add_card_note),
                modifier = Modifier.indexCardWidth().padding(top = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (matching.isEmpty() && searchText.any { !it.isUnicodeWhitespace() }) {
            StateMessage(
                title = stringResource(R.string.no_results_for, searchText),
                modifier = Modifier.indexCardWidth(),
                description = stringResource(R.string.check_spelling),
            )
        } else if (detail.prayers.isEmpty()) {
            StateMessage(
                title = stringResource(R.string.no_prayers),
                modifier = Modifier.indexCardWidth(),
                description = stringResource(R.string.add_a_prayer_to_this_card),
            ) {
                FilledTonalButton(onClick = actions.onNewPrayer, modifier = Modifier.keepsFocus("new-prayer").focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
                    Text(stringResource(R.string.new_prayer), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun CardSheet(
    detail: CardDetail,
    active: List<PrayerListItem>,
    answered: List<PrayerListItem>,
    rows: ListFocus,
    isAnsweredExpanded: Boolean,
    actions: CardDetailActions,
    headerModifier: Modifier,
) {
    val answeredWords = stringResource(R.string.answered_count, answered.size)
    val expandedWords = stringResource(if (isAnsweredExpanded) R.string.expanded else R.string.collapsed)
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    IndexCard(header = { CardHeader(detail, headerModifier) }) {
        fun prayerRows(items: List<PrayerListItem>) = items.forEach { item ->
            val id = item.record.id
            fullLine(key = id) {
                PrayerRow(
                    item = item,
                    onOpen = { actions.onOpenPrayer(id) },
                    onSetAnswered = { actions.onSetAnswered(id, it) },
                    onDelete = { actions.onRequestDeletePrayer(id) },
                    onEdit = { actions.onEditPrayer(id) },
                    onPray = { actions.onPrayPrayer(id) },
                    onShare = { actions.onSharePrayer(id) }.takeUnless { detail.isProtected },
                    form = PrayerRowForm.OnCard,
                    modifier = rows.row(id),
                )
            }
        }
        prayerRows(active)
        if (answered.isNotEmpty()) {
            line(
                Modifier
                    .focusRing(RectangleShape)
                    .talkBackStop(ANSWERED_LINE)
                    .clickable(role = Role.Button, onClick = actions.onToggleAnswered)
                    .semantics { stateDescription = expandedWords },
                key = ANSWERED_LINE,
            ) {
                Text(
                    answeredWords,
                    modifier = Modifier.weight(1f),
                    color = secondary,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Icon(
                    painterResource(
                        if (isAnsweredExpanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more,
                    ),
                    contentDescription = null,
                    tint = secondary,
                )
            }
            if (isAnsweredExpanded) prayerRows(answered)
        }
    }
}

/** The card's name, star, collection and last praying, which a screen reader reads as one heading. */
@Composable
private fun CardHeader(detail: CardDetail, modifier: Modifier = Modifier) {
    val card = detail.card
    val collection = detail.collectionName ?: stringResource(R.string.loose_cards)
    val prayed = lastPrayedText(detail.lastPrayed)
    val hidden = stringResource(R.string.hidden).takeIf { detail.isHidden }
    val favorite = stringResource(R.string.favorite).takeIf { card.isFavorite }
    val description =
        listOfNotNull(card.title, hidden, favorite, collection.ifEmpty { null }, prayed).joinToString(", ")
    val unread = Modifier.semantics { hideFromAccessibility() }
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val secondaryStyle = MaterialTheme.typography.bodyMedium
    Column(
        modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                heading()
                contentDescription = description
            },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                card.title,
                modifier = Modifier.weight(1f, fill = false).then(unread),
                style = PracticingPrayerTheme.typography.openedCardName,
            )
            if (detail.isHidden) {
                Icon(
                    painterResource(R.drawable.ic_visibility_off),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp).testTag("hidden-mark"),
                    tint = secondary,
                )
            }
            if (card.isFavorite) {
                Icon(
                    painterResource(R.drawable.ic_star),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp).testTag("favorite-star"),
                    tint = PracticingPrayerTheme.colors.favoriteStar,
                )
            }
        }
        if (collection.isNotEmpty()) Text(collection, unread, color = secondary, style = secondaryStyle)
        Text(prayed, unread, color = secondary, style = secondaryStyle)
    }
}

@Composable
private fun lastPrayedText(prayed: LocalDateTime?): String {
    if (prayed == null) return stringResource(R.string.not_prayed_yet)
    val day = prayed.toLocalDate()
    // With the year only when it is not this one.
    val words = formattedDay(day, if (day.year == LocalDate.now().year) "MMMMd" else "yMMMMd")
    return stringResource(R.string.last_prayed_date, words)
}

private fun sampleDetail(
    title: String = "Sarah Mitchell",
    isSystem: Boolean = false,
    prayers: List<PrayerListItem> = listOf(
        samplePrayer(1, "Healing after knee surgery", "Sarah Mitchell"),
        samplePrayer(2, "Peace for Eli", "Sarah Mitchell"),
        samplePrayer(3, "Wisdom about the job offer", "Sarah Mitchell", LocalDate.of(2026, 11, 28)),
    ),
) = CardDetail(
    card = PrayerCardRecord(
        id = 1,
        title = title,
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        isFavorite = !isSystem,
        isSystem = isSystem,
        isImported = false,
        protectionMode = CardProtectionMode.Unprotected,
        boxId = 0,
        preArchiveBoxId = null,
        systemKey = null,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    collectionName = null,
    isArchived = false,
    lastPrayed = LocalDateTime.of(2025, 12, 3, 9, 30),
    prayers = prayers,
    shareButton = ShareButton(isShown = !isSystem, isEnabled = prayers.any { !it.record.isAnswered }),
)

@Composable
private fun CardDetailPreview(state: CardDetailState, searchText: String = "") {
    PracticingPrayerTheme {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
        ) {
            CardDetailContent(state, searchText, CardDetailActions())
        }
    }
}

@FormFactorPreviews
@Composable
private fun FilledCardPreview() = CardDetailPreview(CardDetailState(CardContent.Loaded(sampleDetail())))

@FormFactorPreviews
@Composable
private fun HiddenCardPreview() =
    CardDetailPreview(CardDetailState(CardContent.Loaded(sampleDetail().copy(isHidden = true))))

@FormFactorPreviews
@Composable
private fun EmptyCardPreview() =
    CardDetailPreview(CardDetailState(CardContent.Loaded(sampleDetail(prayers = emptyList()))))

@FormFactorPreviews
@Composable
private fun LoadingCardPreview() = CardDetailPreview(CardDetailState())

@FormFactorPreviews
@Composable
private fun FailedCardPreview() = CardDetailPreview(CardDetailState(CardContent.Failed("The disk is full")))

@FormFactorPreviews
@Composable
private fun SearchedCardPreview() = CardDetailPreview(
    CardDetailState(CardContent.Loaded(sampleDetail()), isSearchOpen = true),
    searchText = "zz",
)

@FormFactorPreviews
@Composable
private fun QuickAddCardPreview() = CardDetailPreview(
    CardDetailState(CardContent.Loaded(sampleDetail(title = "Quick Add", isSystem = true))),
)

@FormFactorPreviews
@Composable
private fun CardErrorPreview() = CardDetailPreview(
    CardDetailState(
        CardContent.Loaded(sampleDetail()),
        failure = ChangeFailure("The owner must be verified first"),
    ),
)
