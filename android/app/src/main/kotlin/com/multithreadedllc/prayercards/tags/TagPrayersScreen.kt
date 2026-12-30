package com.multithreadedllc.prayercards.tags

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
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
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SearchBar
import com.multithreadedllc.prayercards.SegmentButtons
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayers.DeletePrayerDialog
import com.multithreadedllc.prayercards.prayers.PrayerRow
import com.multithreadedllc.prayercards.prayers.PrayerRows
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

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
)

/** Registers the tag's page under each destination's own key, so that its links stay in that destination. */
internal fun EntryProviderScope<NavKey>.tagPrayersEntries(services: AppServices, navigator: Navigator) {
    entry<HomeRoute.TagPrayers> {
        TagPrayersScreen(services, navigator, it.id, AppTab.Home, it, HomeRoute::Prayer)
    }
    entry<CardsRoute.TagPrayers> {
        TagPrayersScreen(services, navigator, it.id, AppTab.Cards, it, CardsRoute::Prayer)
    }
    entry<PrayersRoute.TagPrayers> {
        TagPrayersScreen(services, navigator, it.id, AppTab.Prayers, it, PrayersRoute::Prayer)
    }
    entry<TagsRoute.TagPrayers> {
        TagPrayersScreen(services, navigator, it.id, AppTab.Tags, it, TagsRoute::Prayer)
    }
    entry<TagsRoute.OpenedTag> {
        TagPrayersScreen(services, navigator, it.id, AppTab.Tags, it, TagsRoute::Prayer)
    }
}

/** The page of the tag [tagId], which sits under [key] on the stack of [destination]. */
@Composable
internal fun TagPrayersScreen(
    services: AppServices,
    navigator: Navigator,
    tagId: Long,
    destination: AppTab,
    key: NavKey,
    prayerKey: (Long) -> NavKey,
    modifier: Modifier = Modifier,
) {
    val viewModel = viewModel { tagPrayersViewModel(tagId, createSavedStateHandle(), services) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Above the loading branch, so that a restored position waits there for the first read.
    val list = rememberLazyListState()

    // Also after an editor closes, which leaves this screen on the back stack below full resume.
    LifecycleResumeEffect(viewModel) {
        viewModel.reload()
        onPauseOrDispose {}
    }
    TagPrayersContent(
        state = state,
        searchText = viewModel.searchText,
        actions = TagPrayersActions(
            onNavigateUp = navigator::goBack,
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
            onResultShown = viewModel::resultShown,
            onFailureShown = viewModel::failureShown,
        ),
        modifier = modifier,
        list = list,
    )
    // After the content, so that the result is queued before the page goes.
    LaunchedEffect(state.isClosed) {
        if (state.isClosed) navigator.remove(destination, key)
    }
}

private fun tagPrayersViewModel(
    tagId: Long,
    savedState: SavedStateHandle,
    services: AppServices,
): TagPrayersViewModel {
    // Made for each call, so that a database that replaced the open one is the one used.
    fun prayers() = PrayerStore(checkNotNull(services.database))
    fun tags() = TagStore(checkNotNull(services.database))
    return TagPrayersViewModel(
        tagId = tagId,
        savedState = savedState,
        readTags = { isSessionUnlocked -> tags().tags(isSessionUnlocked) },
        readPrayers = { segment, search, tagIds, isSessionUnlocked, includesArchived ->
            prayers().prayers(segment, search, tagIds, isSessionUnlocked, includesArchived)
        },
        markAnswered = { id, now -> prayers().markAnswered(id, now = now) },
        markActive = { id, now -> prayers().markActive(id, now) },
        delete = { id -> prayers().delete(id) },
        deleteTag = { id -> tags().deleteTag(id) },
    )
}

@Composable
internal fun TagPrayersContent(
    state: TagPrayersUiState,
    searchText: String,
    actions: TagPrayersActions,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
) {
    val snackbar = LocalAppSnackbar.current
    val result = state.result?.let { stringResource(it) }
    LaunchedEffect(result) {
        if (result != null) {
            snackbar.show(result)
            actions.onResultShown()
        }
    }

    ListScaffold(
        state = contentState(state.rows, actions.onRetry),
        modifier = modifier,
        topBar = { TagTopBar(state.tag, state.canDelete, actions) },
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
                    item = item,
                    onOpen = { actions.onOpen(id) },
                    onSetAnswered = { actions.onSetAnswered(id, it) },
                    onDelete = { actions.onRequestDelete(id) },
                    onEdit = { actions.onEdit(id) },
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
        ConfirmDialog(
            title = stringResource(R.string.delete_named, tag.name),
            confirm = DialogAction(
                stringResource(R.string.delete_tag),
                actions.onConfirmTagDelete,
                destructive = true,
            ),
            onDismiss = actions.onDismissTagDelete,
            message = stringResource(R.string.removed_from_all_prayers),
        )
    }
    state.failure?.let {
        CollectionErrorDialog(stringResource(it.title), it.change.message, actions.onFailureShown)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagTopBar(tag: PrayerTagRecord?, canDelete: Boolean, actions: TagPrayersActions) {
    val large = isLargeText()
    val lineHeight = MaterialTheme.typography.titleLarge.lineHeight
    // The bar keeps its height whatever its title needs, so two large lines ask for their own.
    val height = if (large) {
        max(TopAppBarDefaults.TopAppBarExpandedHeight, with(LocalDensity.current) { lineHeight.toDp() } * 2)
    } else {
        TopAppBarDefaults.TopAppBarExpandedHeight
    }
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
            IconButton(onClick = actions.onNavigateUp) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_up))
            }
        },
        actions = {
            IconButton(onClick = actions.onEditTag) {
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
        IconButton(onClick = { isOpen = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete_tag)) },
                onClick = {
                    isOpen = false
                    onDeleteTag()
                },
            )
        }
    }
}

@get:StringRes
private val PrayerSegment.label: Int
    get() = when (this) {
        PrayerSegment.Active -> R.string.active
        PrayerSegment.Answered -> R.string.answered
        PrayerSegment.All -> R.string.all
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
