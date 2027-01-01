package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListRows
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.prayerStop
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.NamesPane
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ReloadOnWrite
import com.multithreadedllc.prayercards.SearchBar
import com.multithreadedllc.prayercards.SegmentButtons
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.detailPaneMetadata
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayers.DeletePrayerDialog
import com.multithreadedllc.prayercards.prayers.label
import com.multithreadedllc.prayercards.prayers.PrayerRow
import com.multithreadedllc.prayercards.prayers.PrayerRows
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.prayertime.AfterPrayerTime
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import com.multithreadedllc.prayercards.prayertime.PrayerTimeStartDialog
import com.multithreadedllc.prayercards.prayertime.prayerTimeStartModel
import com.multithreadedllc.prayercards.rememberListFocus
import com.multithreadedllc.prayercards.row
import com.multithreadedllc.prayercards.sharing.ShareFailureDialog
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import com.multithreadedllc.prayercards.sharing.ShareSheetEffect
import com.multithreadedllc.prayercards.topBarHeight
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File

/** What a person does on [TagPrayersContent]. */
data class TagPrayersActions(
    val onNavigateUp: () -> Unit = {},
    val onEditTag: () -> Unit = {},
    val onRequestTagDelete: () -> Unit = {},
    val onConfirmTagDelete: () -> Unit = {},
    val onDismissTagDelete: () -> Unit = {},
    val onSearchTextChange: (String) -> Unit = {},
    val onSelectSegment: (PrayerSegment) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpen: (Long) -> Unit = {},
    val onEdit: (Long) -> Unit = {},
    val onSetAnswered: (id: Long, answered: Boolean) -> Unit = { _, _ -> },
    val onRequestDelete: (Long) -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onDismissDelete: () -> Unit = {},
    val onResultShown: () -> Unit = {},
    val onFailureShown: () -> Unit = {},
    val onPray: (Long) -> Unit = {},
    val onShare: (Long) -> Unit = {},
    val onShareFailureShown: () -> Unit = {},
)

/** Registers the tag's page under each destination's own key, so that its links stay in that destination. */
internal fun EntryProviderScope<NavKey>.tagPrayersEntries(services: AppServices, navigator: Navigator) {
    entry<HomeRoute.TagPrayers> {
        TagPrayersScreen(services, navigator, it.id, it, HomeRoute::Prayer)
    }
    entry<CardsRoute.TagPrayers> {
        TagPrayersScreen(services, navigator, it.id, it, CardsRoute::Prayer)
    }
    entry<PrayersRoute.TagPrayers>(metadata = detailPaneMetadata(AppTab.Prayers)) {
        TagPrayersScreen(services, navigator, it.id, it, PrayersRoute::Prayer)
    }
    entry<TagsRoute.TagPrayers>(metadata = detailPaneMetadata(AppTab.Tags)) {
        TagPrayersScreen(services, navigator, it.id, it, TagsRoute::Prayer)
    }
    entry<TagsRoute.OpenedTag>(metadata = detailPaneMetadata(AppTab.Tags)) {
        TagPrayersScreen(services, navigator, it.id, it, TagsRoute::Prayer)
    }
}

/** The page of the tag [tagId], which sits under [key]. */
@Composable
internal fun TagPrayersScreen(
    services: AppServices,
    navigator: Navigator,
    tagId: Long,
    key: NavKey,
    prayerKey: (Long) -> NavKey,
    modifier: Modifier = Modifier,
) {
    val cacheDirectory = LocalContext.current.cacheDir
    val viewModel = viewModel { tagPrayersViewModel(tagId, createSavedStateHandle(), services, cacheDirectory) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val prayerTime = prayerTimeStartModel(services)
    // Above the loading branch, so that a restored position waits there for the first read.
    val list = rememberLazyListState()

    // Also after an editor closes, which leaves this screen on the back stack below full resume.
    LifecycleResumeEffect(viewModel) {
        viewModel.reload()
        onPauseOrDispose {}
    }
    AfterPrayerTime(services, viewModel::reload)
    val panes = navigator.panesOf(key)
    ReloadOnWrite(panes?.revision ?: 0, viewModel::reload)
    val isOnPaneList = isInTwoPanes() && navigator.isOverTagsList(key)
    ShareSheetEffect(state.share.pending, viewModel::shareOpened)
    TagPrayersContent(
        state = state,
        searchText = viewModel.searchText,
        actions = TagPrayersActions(
            onNavigateUp = { navigator.goBack(key) },
            onEditTag = { navigator.open(EditorRoute.TagEditor(tagId)) },
            onRequestTagDelete = viewModel::requestTagDelete,
            onConfirmTagDelete = viewModel::confirmTagDelete,
            onDismissTagDelete = viewModel::dismissTagDelete,
            onSearchTextChange = viewModel::search,
            onSelectSegment = viewModel::select,
            onRetry = viewModel::reload,
            onOpen = { navigator.open(prayerKey(it)) },
            onEdit = { navigator.open(EditorRoute.PrayerEditor(prayerId = it, cardId = null)) },
            onSetAnswered = viewModel::setAnswered,
            onRequestDelete = viewModel::requestDelete,
            onConfirmDelete = viewModel::confirmDelete,
            onDismissDelete = viewModel::dismissDelete,
            onResultShown = {
                panes?.wrote()
                viewModel.resultShown()
            },
            onFailureShown = viewModel::failureShown,
            onPray = { prayerTime.start(PrayerTimeScope.Prayers(listOf(it))) },
            onShare = viewModel::share,
            onShareFailureShown = viewModel::shareFailureShown,
        ),
        modifier = modifier,
        list = list,
        showsNavigateUp = !isOnPaneList,
    )
    PrayerTimeStartDialog(prayerTime)
    // After the content, so that the result is queued before the page goes.
    LaunchedEffect(state.isClosed) {
        if (state.isClosed) navigator.close(key)
    }
}

private fun tagPrayersViewModel(
    tagId: Long,
    savedState: SavedStateHandle,
    services: AppServices,
    cacheDirectory: File,
): TagPrayersViewModel {
    // Made for each call, so that a database that replaced the open one is the one used.
    fun prayers() = PrayerStore(checkNotNull(services.database))
    fun tags() = TagStore(checkNotNull(services.database))
    return TagPrayersViewModel(
        tagId = tagId,
        savedState = savedState,
        session = services.confidential,
        hidesPrayer = { ProtectedContent(services).hidesPrayer(it) },
        readTags = { isSessionUnlocked -> tags().tags(isSessionUnlocked) },
        readPrayers = { segment, search, tagIds, isSessionUnlocked, includesArchived ->
            prayers().prayers(segment, search, tagIds, isSessionUnlocked, includesArchived)
        },
        markAnswered = { id, now -> prayers().markAnswered(id, now = now) },
        markActive = { id, now -> prayers().markActive(id, now) },
        delete = { id -> prayers().delete(id) },
        deleteTag = { id -> tags().deleteTag(id) },
        reconcileReminders = { services.reconcileReminders() },
        shareLauncher = ShareLauncher({ checkNotNull(services.database) }, cacheDirectory),
    )
}

@Composable
internal fun TagPrayersContent(
    state: TagPrayersUiState,
    searchText: String,
    actions: TagPrayersActions,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
    showsNavigateUp: Boolean = true,
) {
    val snackbar = LocalAppSnackbar.current
    val result = state.result?.let { stringResource(it) }
    LaunchedEffect(result) {
        if (result != null) {
            snackbar.show(result)
            actions.onResultShown()
        }
    }

    val rows = rememberListFocus((state.rows as? PrayerRows.Loaded)?.items?.map { it.record.id })

    NamesPane(state.tag?.name.takeIf { state.rows is PrayerRows.Loaded })
    ListScaffold(
        state = contentState(state.rows, actions.onRetry),
        talkBackRows = ListRows(
            when (val shown = state.rows) {
                PrayerRows.Loading -> null
                PrayerRows.Failed -> emptyList()
                is PrayerRows.Loaded -> shown.items.map { prayerStop(it.record.id) }
            },
            list,
        ),
        modifier = modifier,
        topBar = { TagTopBar(state.tag, state.canDelete, actions, showsNavigateUp) },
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
    ) { contentPadding ->
        val items = (state.rows as? PrayerRows.Loaded)?.items.orEmpty()
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = contentPadding) {
            items(items, key = { it.record.id }) { item ->
                val id = item.record.id
                PrayerRow(
                    modifier = rows.row(id),
                    item = item,
                    onOpen = { actions.onOpen(id) },
                    onSetAnswered = { actions.onSetAnswered(id, it) },
                    onDelete = { actions.onRequestDelete(id) },
                    onEdit = { actions.onEdit(id) },
                    onPray = { actions.onPray(id) },
                    onShare = { actions.onShare(id) }.takeIf { item.record.prayerCardId in state.shareableCardIds },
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
    val tag = state.tag
    if (state.isAskingTagDelete && state.canDelete && tag != null) {
        DeleteTagDialog(tag.name, actions.onConfirmTagDelete, actions.onDismissTagDelete)
    }
    state.failure?.let {
        CollectionErrorDialog(stringResource(it.title), it.change.message, actions.onFailureShown)
    }
    ShareFailureDialog(state.share.failure, actions.onShareFailureShown)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagTopBar(
    tag: PrayerTagRecord?,
    canDelete: Boolean,
    actions: TagPrayersActions,
    showsNavigateUp: Boolean,
) {
    val large = isLargeText()
    val height = topBarHeight(large)
    TopAppBar(
        title = {
            if (tag != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TagDot(tag.color, diameter = 14.dp)
                    Text(tag.name, maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        navigationIcon = {
            if (showsNavigateUp) {
                IconButton(onClick = actions.onNavigateUp, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_up))
                }
            }
        },
        actions = {
            IconButton(onClick = actions.onEditTag, modifier = Modifier.keepsFocus("edit-tag").focusRing(CircleShape, TouchTargetMargin)) {
                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.edit_tag))
            }
            if (canDelete) TagMenu(actions.onRequestTagDelete)
        },
        expandedHeight = height,
    )
}

@Composable
private fun TagMenu(onDeleteTag: () -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { isOpen = true }, modifier = Modifier.keepsFocus("tag-menu").focusRing(CircleShape, TouchTargetMargin)) {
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
                text = { Text(stringResource(R.string.delete_tag)) },
                onClick = {
                    isOpen = false
                    onDeleteTag()
                },
            )
        }
    }
}

@Composable
private fun contentState(rows: PrayerRows, onRetry: () -> Unit): ListContentState = when (rows) {
    PrayerRows.Loading -> ListContentState.Loading
    PrayerRows.Failed -> ListContentState.Error(stringResource(R.string.cant_load_prayers), onRetry)
    is PrayerRows.Loaded -> when {
        rows.items.isNotEmpty() -> ListContentState.Content
        rows.searchText.isNotBlank() -> ListContentState.NoResults(rows.searchText)
        else -> ListContentState.Empty(
            stringResource(
                when (rows.segment) {
                    PrayerSegment.Active -> R.string.no_active_prayers
                    PrayerSegment.Answered -> R.string.no_answered_prayers
                    PrayerSegment.All -> R.string.no_prayers
                },
            ),
        )
    }
}

private val sampleTag = PrayerTagRecord(1, "Family", "#B84040", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)

private val sampleRows = PrayerRows.Loaded(
    listOf(
        samplePrayer(1, "Peace for Eli", "Sarah Mitchell"),
        samplePrayer(2, "Healing after knee surgery", "Sarah Mitchell"),
        samplePrayer(3, "Mom’s move to the new apartment", "Aunt Rosa"),
        samplePrayer(4, "Patience with the kids this week", "Quick Add"),
    ),
)

@Composable
private fun TagPrayersPreview(state: TagPrayersUiState) {
    PracticingPrayerTheme {
        TagPrayersContent(state, searchText = "", actions = TagPrayersActions())
    }
}

@FormFactorPreviews
@Composable
private fun FilledTagPrayersPreview() = TagPrayersPreview(TagPrayersUiState(tag = sampleTag, rows = sampleRows))

@FormFactorPreviews
@Composable
private fun LoadingTagPrayersPreview() = TagPrayersPreview(TagPrayersUiState())

@FormFactorPreviews
@Composable
private fun EmptySystemTagPrayersPreview() = TagPrayersPreview(
    TagPrayersUiState(
        tag = sampleTag.copy(name = TagStore.recentlyNotifiedName, color = "#505050", isSystem = true),
        rows = PrayerRows.Loaded(emptyList()),
    ),
)

@FormFactorPreviews
@Composable
private fun FailedTagPrayersPreview() = TagPrayersPreview(
    TagPrayersUiState(
        tag = sampleTag.copy(name = "Unreached people groups of the world and the teams among them"),
        rows = PrayerRows.Failed,
    ),
)

@FormFactorPreviews
@Composable
private fun TagDeleteQuestionPreview() = TagPrayersPreview(
    TagPrayersUiState(tag = sampleTag, rows = sampleRows, isAskingTagDelete = true),
)
