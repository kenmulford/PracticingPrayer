package com.multithreadedllc.prayercards.prayers

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AnnounceResult
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.DestinationTopBar
import com.multithreadedllc.prayercards.DetailPaneContent
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListDetailPreview
import com.multithreadedllc.prayercards.ListPaneContent
import com.multithreadedllc.prayercards.ListRows
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.PanePlaceholder
import com.multithreadedllc.prayercards.ReloadOnWrite
import com.multithreadedllc.prayercards.ResultAnnouncement
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.detailPaneMetadata
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.listPaneMetadata
import com.multithreadedllc.prayercards.prayerStop
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ScrollToTopEffect
import com.multithreadedllc.prayercards.SearchBar
import com.multithreadedllc.prayercards.SegmentButtons
import com.multithreadedllc.prayercards.StateAction
import com.multithreadedllc.prayercards.cards.ConfidentialButton
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayertime.AfterPrayerTime
import com.multithreadedllc.prayercards.prayertime.PrayIconButton
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import com.multithreadedllc.prayercards.prayertime.PrayerTimeStartDialog
import com.multithreadedllc.prayercards.prayertime.prayerTimeStartModel
import com.multithreadedllc.prayercards.rememberListFocus
import com.multithreadedllc.prayercards.row
import com.multithreadedllc.prayercards.sharing.ShareFailureDialog
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import com.multithreadedllc.prayercards.sharing.ShareSheetEffect
import com.multithreadedllc.prayercards.tags.TagFilterMenu
import com.multithreadedllc.prayercards.tags.selectedNames
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File

/** What a person does on [PrayersContent]. */
data class PrayersActions(
    val onSearchTextChange: (String) -> Unit = {},
    val onSelectSegment: (PrayerSegment) -> Unit = {},
    val onSelectTags: (Set<Long>) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onNewPrayer: () -> Unit = {},
    val onOpen: (Long) -> Unit = {},
    val onEdit: (Long) -> Unit = {},
    val onSetAnswered: (id: Long, answered: Boolean) -> Unit = { _, _ -> },
    val onRequestDelete: (Long) -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onDismissDelete: () -> Unit = {},
    val onResultShown: () -> Unit = {},
    val onFailureShown: () -> Unit = {},
    val onPrayerTime: () -> Unit = {},
    val onPray: (Long) -> Unit = {},
    val onToggleConfidential: () -> Unit = {},
    val onShare: (Long) -> Unit = {},
    val onShareFailureShown: () -> Unit = {},
)

internal fun EntryProviderScope<NavKey>.prayersEntry(services: AppServices, navigator: Navigator) {
    val metadata = listPaneMetadata(AppTab.Prayers) {
        PanePlaceholder(
            title = stringResource(R.string.select_a_prayer),
            icon = R.drawable.ic_format_list_bulleted,
            isShown = navigator.prayersPanes.listHasRows,
        )
    }
    entry(AppTab.Prayers, metadata = metadata) { PrayersScreen(services, navigator) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrayersScreen(services: AppServices, navigator: Navigator, modifier: Modifier = Modifier) {
    val cacheDirectory = LocalContext.current.cacheDir
    val viewModel = viewModel { prayersViewModel(createSavedStateHandle(), services, cacheDirectory) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val prayerTime = prayerTimeStartModel(services)
    val list = rememberLazyListState()
    val topBar = rememberTopAppBarState()

    // Also after an editor closes, which leaves this screen on the back stack below full resume.
    LifecycleResumeEffect(viewModel) {
        viewModel.reload()
        onPauseOrDispose {}
    }
    AfterPrayerTime(services, viewModel::reload)
    val panes = navigator.prayersPanes
    ReloadOnWrite(panes.revision, viewModel::reload)
    // Null with one pane, which marks no row and has no other pane to empty.
    val openPrayerId = navigator.openPrayerId.takeIf { isInTwoPanes() }
    SideEffect {
        panes.listHasRows = (state.rows as? PrayerRows.Loaded)?.items?.isNotEmpty() == true
        viewModel.openPrayerId = openPrayerId
    }
    LaunchedEffect(state.goneId) { state.goneId?.let(navigator::closeDeletedPrayer) }
    ScrollToTopEffect(navigator, AppTab.Prayers) {
        list.scrollToItem(0)
        topBar.heightOffset = 0f
        topBar.contentOffset = 0f
    }
    ShareSheetEffect(state.share.pending, viewModel::shareOpened)
    PrayersContent(
        state = state,
        searchText = viewModel.searchText,
        actions = PrayersActions(
            onSearchTextChange = viewModel::search,
            onSelectSegment = viewModel::select,
            onSelectTags = viewModel::selectTags,
            onRetry = viewModel::reload,
            onNewPrayer = { navigator.open(EditorRoute.PrayerEditor(prayerId = null, cardId = null)) },
            onOpen = { navigator.openFromList(PrayersRoute.Prayer(it)) },
            onEdit = { navigator.open(EditorRoute.PrayerEditor(prayerId = it, cardId = null)) },
            onSetAnswered = viewModel::setAnswered,
            onRequestDelete = viewModel::requestDelete,
            onConfirmDelete = viewModel::confirmDelete,
            onDismissDelete = viewModel::dismissDelete,
            onResultShown = {
                panes.wrote()
                viewModel.resultShown()
            },
            onFailureShown = viewModel::failureShown,
            onPrayerTime = { state.prayScope?.let(prayerTime::start) },
            onPray = { prayerTime.start(PrayerTimeScope.Prayers(listOf(it))) },
            onToggleConfidential = services.confidential::toggle,
            onShare = viewModel::share,
            onShareFailureShown = viewModel::shareFailureShown,
        ),
        modifier = modifier,
        list = list,
        topBarState = topBar,
        openPrayerId = openPrayerId,
    )
    PrayerTimeStartDialog(prayerTime)
}

private fun prayersViewModel(
    savedState: SavedStateHandle,
    services: AppServices,
    cacheDirectory: File,
): PrayersViewModel {
    // Made for each call, so that a database that replaced the open one is the one used.
    fun store() = PrayerStore(checkNotNull(services.database))
    return PrayersViewModel(
        savedState = savedState,
        session = services.confidential,
        hidesPrayer = { ProtectedContent(services).hidesPrayer(it) },
        readPrayers = { segment, search, tagIds, isSessionUnlocked, includesArchived ->
            store().prayers(
                segment = segment,
                search = search,
                tagIds = tagIds,
                isSessionUnlocked = isSessionUnlocked,
                includesArchived = includesArchived,
            )
        },
        readTags = { isSessionUnlocked ->
            TagStore(checkNotNull(services.database)).tags(isSessionUnlocked).map { it.tag }
        },
        markAnswered = { id, now -> store().markAnswered(id, now = now) },
        markActive = { id, now -> store().markActive(id, now) },
        delete = { id -> store().delete(id) },
        reconcileReminders = { services.reconcileReminders() },
        shareLauncher = ShareLauncher({ checkNotNull(services.database) }, cacheDirectory),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrayersContent(
    state: PrayersUiState,
    searchText: String,
    actions: PrayersActions,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
    topBarState: TopAppBarState = rememberTopAppBarState(),
    /** The prayer whose page the other pane shows, which its row is marked for. */
    openPrayerId: Long? = null,
    announce: (message: String) -> Unit = HighPriorityAnnouncement::post,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
    val snackbar = LocalAppSnackbar.current
    val result = state.result?.let { stringResource(it) }
    LaunchedEffect(result) {
        if (result != null) {
            snackbar.show(result)
            actions.onResultShown()
        }
    }

    // The list would otherwise hold on to its first row, with the rows a change of tags adds above it.
    var listedTags by rememberSaveable { mutableStateOf("") }
    SideEffect {
        val tags = (state.rows as? PrayerRows.Loaded)?.tagIds?.sorted()?.joinToString()
        if (tags != null && tags != listedTags) {
            list.requestScrollToItem(0)
            listedTags = tags
        }
    }

    val rows = rememberListFocus((state.rows as? PrayerRows.Loaded)?.items?.map { it.record.id })

    AnnouncePrayersResult(state, searchText, announce)

    ListScaffold(
        state = contentState(state.rows, actions),
        talkBackRows = ListRows(
            when (val shown = state.rows) {
                PrayerRows.Loading -> null
                PrayerRows.Failed -> emptyList()
                is PrayerRows.Loaded -> shown.items.map { prayerStop(it.record.id) }
            },
            list,
            open = openPrayerId?.let(::prayerStop),
        ),
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            DestinationTopBar(stringResource(R.string.prayers), scrollBehavior) {
                PrayIconButton(
                    R.string.prayer_time,
                    onClick = actions.onPrayerTime,
                    enabled = state.prayScope != null,
                )
                TagFilterMenu(state.tags, state.selectedTagIds, actions.onSelectTags)
                ConfidentialButton(state.isSessionUnlocked, actions.onToggleConfidential)
            }
        },
        header = {
            SearchBar(
                text = searchText,
                onTextChange = actions.onSearchTextChange,
                placeholder = stringResource(R.string.search_prayers),
            )
            SegmentButtons(
                choices = PrayerSegment.entries,
                selected = state.segment,
                onSelect = actions.onSelectSegment,
                label = { stringResource(it.label) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                modifier = Modifier.focusRequester(rows.fallback).keepsFocus("new-prayer").focusRing(FloatingActionButtonDefaults.shape),
                onClick = actions.onNewPrayer,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.new_prayer))
            }
        },
    ) { contentPadding ->
        val items = (state.rows as? PrayerRows.Loaded)?.items.orEmpty()
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = contentPadding) {
            items(items, key = { it.record.id }) { item ->
                val id = item.record.id
                PrayerRow(
                    item = item,
                    onOpen = { actions.onOpen(id) },
                    onSetAnswered = { actions.onSetAnswered(id, it) },
                    onDelete = { actions.onRequestDelete(id) },
                    onEdit = { actions.onEdit(id) },
                    onPray = { actions.onPray(id) },
                    onShare = { actions.onShare(id) }.takeIf { item.record.prayerCardId in state.shareableCardIds },
                    isMarked = id == openPrayerId,
                    modifier = rows.row(id),
                )
            }
        }
    }

    state.deleting?.let {
        DeletePrayerDialog(
            title = it.record.title,
            onDelete = actions.onConfirmDelete,
            onDismiss = actions.onDismissDelete,
        )
    }
    state.failure?.let {
        CollectionErrorDialog(stringResource(R.string.couldnt_update_prayer), it.message, actions.onFailureShown)
    }
    ShareFailureDialog(state.share.failure, actions.onShareFailureShown)
}

@get:StringRes
internal val PrayerSegment.label: Int
    get() = when (this) {
        PrayerSegment.Active -> R.string.active
        PrayerSegment.Answered -> R.string.answered
        PrayerSegment.All -> R.string.all
    }

@Composable
private fun AnnouncePrayersResult(state: PrayersUiState, searchText: String, announce: (message: String) -> Unit) {
    val isNarrowed = state.rows != PrayerRows.Failed && (searchText.isNotBlank() || state.selectedTagIds.isNotEmpty())
    // Not the count of an earlier search, tag choice or segment, and not before the tags have names.
    val listed = (state.rows as? PrayerRows.Loaded)?.takeIf {
        it.searchText == searchText && it.tagIds == state.selectedTagIds && it.segment == state.segment &&
            (it.tagIds.isEmpty() || state.tags.isNotEmpty())
    }
    val text = listed?.let {
        val count = it.items.size
        val names = selectedNames(it.tagIds, state.tags).joinToString()
        ResultAnnouncement.text(
            isNarrowed = it.searchText.isNotBlank() || it.tagIds.isNotEmpty(),
            count = count,
            countText = pluralStringResource(R.plurals.prayer_count, count, count),
            emptyTitle = if (it.searchText.isNotBlank()) {
                stringResource(R.string.no_results_for, it.searchText)
            } else {
                stringResource(R.string.no_matching_prayers)
            },
            filteredBy = if (names.isEmpty()) null else stringResource(R.string.filtered_by, names),
        )
    }
    AnnounceResult(isNarrowed, "${state.segment} ${state.selectedTagIds.sorted()}$searchText", text, announce)
}

@Composable
private fun contentState(rows: PrayerRows, actions: PrayersActions): ListContentState = when (rows) {
    PrayerRows.Loading -> ListContentState.Loading
    PrayerRows.Failed -> ListContentState.Error(stringResource(R.string.cant_load_prayers), actions.onRetry)
    is PrayerRows.Loaded -> when {
        rows.items.isNotEmpty() -> ListContentState.Content
        rows.searchText.isNotBlank() -> ListContentState.NoResults(rows.searchText)
        rows.tagIds.isNotEmpty() -> ListContentState.Empty(
            title = stringResource(R.string.no_matching_prayers),
            description = stringResource(R.string.no_prayers_with_selected_tags),
        )
        else -> when (rows.segment) {
            PrayerSegment.Active -> ListContentState.Empty(
                title = stringResource(R.string.no_active_prayers),
                action = StateAction(stringResource(R.string.add_prayer), actions.onNewPrayer),
            )
            PrayerSegment.Answered ->
                ListContentState.Empty(stringResource(R.string.no_answered_prayers))
            PrayerSegment.All -> ListContentState.Empty(stringResource(R.string.no_prayers))
        }
    }
}

private val SAMPLE_PRAYERS = listOf(
    samplePrayer(1, "Healing after knee surgery", "Sarah Mitchell"),
    samplePrayer(2, "Peace for Eli", "Sarah Mitchell", isImported = true),
    samplePrayer(3, "Wisdom about the job offer", "Sarah Mitchell"),
    samplePrayer(4, "Rest and encouragement this month", "Pastor David"),
    samplePrayer(5, "Safe travel for the retreat", "Small Group"),
    samplePrayer(6, "New members to feel welcome, and time to get to know each other", "Small Group"),
    samplePrayer(7, "Daniel’s dad in hospice", "Small Group"),
    samplePrayer(8, "A host home for spring", "Small Group"),
)

@Composable
private fun PrayersPreview(state: PrayersUiState) {
    PracticingPrayerTheme { PrayersContent(state, searchText = "", actions = PrayersActions()) }
}

@FormFactorPreviews
@Composable
private fun PrayersListPreview() = PrayersPreview(PrayersUiState(rows = PrayerRows.Loaded(SAMPLE_PRAYERS)))

@FormFactorPreviews
@Composable
private fun PrayersEmptyPreview() = PrayersPreview(PrayersUiState(rows = PrayerRows.Loaded(emptyList())))

/** Prayers beside the open prayer, where the window has the room. */
@FormFactorPreviews
@Composable
private fun PrayersPanesPreview() {
    val list = NavEntry<NavKey>(AppTab.Prayers, metadata = listPaneMetadata(AppTab.Prayers)) {
        ListPaneContent {
            PrayersContent(
                state = PrayersUiState(rows = PrayerRows.Loaded(SAMPLE_PRAYERS)),
                searchText = "",
                actions = PrayersActions(),
                openPrayerId = 1,
            )
        }
    }
    val detail = NavEntry<NavKey>(PrayersRoute.Prayer(1), metadata = detailPaneMetadata(AppTab.Prayers)) {
        DetailPaneContent {
            PrayerDetailContent(
                state = PrayerDetailState(previewPage),
                isAskingDelete = false,
                onAskingDeleteChange = {},
                onNavigateUp = {},
                onEdit = {},
                onOpenCard = {},
                onOpenTag = {},
                onMarkAnswered = {},
                onMarkActive = {},
                onDelete = {},
                onErrorShown = {},
                // With one pane the prayer keeps its way up.
                showsNavigateUp = !isInTwoPanes(),
            )
        }
    }
    ListDetailPreview(AppTab.Prayers, listOf(list, detail))
}

@FormFactorPreviews
@Composable
private fun PrayersNoMatchPreview() = PrayersPreview(
    PrayersUiState(
        rows = PrayerRows.Loaded(emptyList(), tagIds = setOf(1L)),
        tags = listOf(PrayerTagRecord(1, "Family", "#B84040", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)),
        selectedTagIds = setOf(1L),
    ),
)
