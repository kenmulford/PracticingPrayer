package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.CountRow
import com.multithreadedllc.prayercards.DestinationSuite
import com.multithreadedllc.prayercards.DetailPaneContent
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.DestinationTopBar
import com.multithreadedllc.prayercards.FoldLayout
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListPaneContent
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.LocalFoldLayout
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PanePlaceholder
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ReloadOnWrite
import com.multithreadedllc.prayercards.RowCount
import com.multithreadedllc.prayercards.ScrollToTopEffect
import com.multithreadedllc.prayercards.StateAction
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.detailPaneMetadata
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.listPaneMetadata
import com.multithreadedllc.prayercards.rememberListDetailScene
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.PrayerRows
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.prayertime.AfterPrayerTime
import com.multithreadedllc.prayercards.rememberListFocus
import com.multithreadedllc.prayercards.row
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** What a person does on [TagsContent]. */
internal data class TagsActions(
    val onRetry: () -> Unit = {},
    val onNewTag: () -> Unit = {},
    val onOpen: (id: Long) -> Unit = {},
    val onEdit: (id: Long) -> Unit = {},
    val onRequestDelete: (id: Long) -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onDismissDelete: () -> Unit = {},
    val onResultShown: () -> Unit = {},
    val onFailureShown: () -> Unit = {},
)

internal fun EntryProviderScope<NavKey>.tagsEntry(services: AppServices, navigator: Navigator) {
    entry(AppTab.Tags, metadata = tagsPaneMetadata()) { TagsScreen(services, navigator) }
}

private fun tagsPaneMetadata() = listPaneMetadata(AppTab.Tags) {
    PanePlaceholder(title = stringResource(R.string.select_a_tag), icon = R.drawable.ic_sell, isShown = true)
}

/** The first screen of the Tags destination. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagsScreen(services: AppServices, navigator: Navigator, modifier: Modifier = Modifier) {
    val viewModel = viewModel {
        // Made for each call, so that a database that replaced the open one is the one used.
        fun store() = TagStore(checkNotNull(services.database))
        TagsViewModel(
            savedState = createSavedStateHandle(),
            session = services.confidential,
            readTags = { isSessionUnlocked -> store().tags(isSessionUnlocked) },
            delete = { id -> store().deleteTag(id) },
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Above the loading branch, so that a restored position waits there for the first read.
    val list = rememberLazyListState()
    val topBar = rememberTopAppBarState()

    // The entry resumes again when an editor over it closes, so a change made there is read.
    LifecycleResumeEffect(viewModel) {
        viewModel.reload()
        onPauseOrDispose {}
    }
    AfterPrayerTime(services, viewModel::reload)
    val panes = navigator.tagsPanes
    ReloadOnWrite(panes.revision, viewModel::reload)
    // Null with one pane, which marks no row.
    val openTagId = navigator.openTagId.takeIf { isInTwoPanes() }
    // Keyed on the open tag too, which a restored stack can name before or after the read.
    LaunchedEffect(state.rows, navigator.openTagId) { navigator.closeGoneTag(state.rows) }
    ScrollToTopEffect(navigator, AppTab.Tags) {
        list.scrollToItem(0)
        topBar.heightOffset = 0f
        topBar.contentOffset = 0f
    }
    TagsContent(
        state = state,
        actions = TagsActions(
            onRetry = viewModel::reload,
            onNewTag = { navigator.open(EditorRoute.TagEditor(tagId = null)) },
            onOpen = navigator::openTagFromList,
            onEdit = { navigator.open(EditorRoute.TagEditor(tagId = it)) },
            onRequestDelete = viewModel::requestDelete,
            onConfirmDelete = viewModel::confirmDelete,
            onDismissDelete = viewModel::dismissDelete,
            onResultShown = {
                panes.wrote()
                viewModel.resultShown()
            },
            onFailureShown = viewModel::failureShown,
        ),
        modifier = modifier,
        list = list,
        topBarState = topBar,
        openTagId = openTagId,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagsContent(
    state: TagsUiState,
    actions: TagsActions,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
    topBarState: TopAppBarState = rememberTopAppBarState(),
    /** The tag whose page the other pane shows, which its row is marked for. */
    openTagId: Long? = null,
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

    val content = when (val rows = state.rows) {
        TagRows.Loading -> ListContentState.Loading
        TagRows.Failed -> ListContentState.Error(stringResource(R.string.cant_load_tags), actions.onRetry)
        is TagRows.Loaded -> if (rows.tags.isNotEmpty()) {
            ListContentState.Content
        } else {
            ListContentState.Empty(
                title = stringResource(R.string.no_tags),
                action = StateAction(stringResource(R.string.new_tag), actions.onNewTag),
            )
        }
    }
    val rows = rememberListFocus((state.rows as? TagRows.Loaded)?.tags?.map { it.tag.id })

    ListScaffold(
        state = content,
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            DestinationTopBar(stringResource(R.string.tags), scrollBehavior)
        },
        floatingActionButton = {
            FloatingActionButton(
                modifier = Modifier.focusRequester(rows.fallback).keepsFocus("new-tag").focusRing(FloatingActionButtonDefaults.shape),
                onClick = actions.onNewTag,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.new_tag))
            }
        },
    ) { contentPadding ->
        val tags = (state.rows as? TagRows.Loaded)?.tags.orEmpty()
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = contentPadding) {
            items(tags, key = { it.tag.id }) { summary ->
                val id = summary.tag.id
                Box(rows.row(id), propagateMinConstraints = true) {
                    TagRow(
                        summary = summary,
                        onOpen = { actions.onOpen(id) },
                        onEdit = { actions.onEdit(id) },
                        onDelete = { actions.onRequestDelete(id) },
                        isMarked = id == openTagId,
                    )
                }
            }
        }
    }

    state.deleting?.let { DeleteTagDialog(it.tag.name, actions.onConfirmDelete, actions.onDismissDelete) }
    state.failure?.let {
        CollectionErrorDialog(
            title = stringResource(R.string.couldnt_delete_tag),
            message = it.message,
            onDismiss = actions.onFailureShown,
        )
    }
}

/** Asks before a tag is deleted. */
@Composable
internal fun DeleteTagDialog(name: String, onDelete: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.delete_named, name),
        confirm = DialogAction(stringResource(R.string.delete_tag), onDelete, destructive = true),
        onDismiss = onDismiss,
        message = stringResource(R.string.removed_from_all_prayers),
    )
}

/** A tag, with a menu to edit or delete it unless it is the system tag. */
@Composable
private fun TagRow(
    summary: TagSummary,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    isMarked: Boolean,
) {
    val tag = summary.tag
    val isSystem = tag.isSystem == true
    val editLabel = stringResource(R.string.edit_tag)
    val deleteLabel = stringResource(R.string.delete_tag)
    var isMenuOpen by rememberSaveable { mutableStateOf(false) }
    val rowModifier = if (isSystem) {
        Modifier.ignoreLongPress()
    } else {
        Modifier.semantics {
            customActions = listOf(
                CustomAccessibilityAction(editLabel) {
                    onEdit()
                    true
                },
                CustomAccessibilityAction(deleteLabel) {
                    onDelete()
                    true
                },
            )
        }
    }
    Box {
        CountRow(
            name = tag.name,
            onClick = onOpen,
            modifier = rowModifier,
            secondLine = if (isSystem) stringResource(R.string.system) else null,
            count = RowCount(summary.prayerCount, R.plurals.prayer_count),
            onLongClick = if (isSystem) null else ({ isMenuOpen = true }),
            leading = { TagDot(tag.color) },
            isMarked = isMarked,
        )
        DropdownMenu(
            expanded = isMenuOpen,
            onDismissRequest = { isMenuOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            SecureMenuWindow()
            DropdownMenuItem(
                modifier = Modifier.focusRing(RectangleShape),
                text = { Text(editLabel) },
                onClick = {
                    isMenuOpen = false
                    onEdit()
                },
                leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
            )
            DropdownMenuItem(
                modifier = Modifier.focusRing(RectangleShape),
                text = { Text(deleteLabel) },
                onClick = {
                    isMenuOpen = false
                    onDelete()
                },
                leadingIcon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
            )
        }
    }
}

// A clickable with no long-press action takes the release of a held press as a tap. Consuming that
// release stops it, without offering TalkBack a long press that does nothing.
private fun Modifier.ignoreLongPress() = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
        if (up.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) up.consume()
    }
}

private fun sampleTag(id: Long, name: String, color: String, count: Int, isSystem: Boolean = false) = TagSummary(
    PrayerTagRecord(
        id = id,
        name = name,
        color = color,
        isSystem = isSystem,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    count,
)

private val sampleTags = UserColorStore.defaultPaletteHexValues.let { palette ->
    listOf(
        sampleTag(1, TagStore.recentlyNotifiedName, TagStore.recentlyNotifiedColor, 0, isSystem = true),
        sampleTag(2, "Family", palette[0], 4),
        sampleTag(3, "Gratitude", palette[1], 3),
        sampleTag(4, "Guidance", palette[3], 3),
        sampleTag(5, "Health", palette[4], 3),
        sampleTag(6, "Missions", palette[5], 3),
        sampleTag(7, "Unreached people groups", palette[6], 0),
        sampleTag(8, "Work", palette[2], 2),
    )
}

@Composable
private fun TagsPreview(state: TagsUiState) {
    PracticingPrayerTheme { TagsContent(state = state, actions = TagsActions()) }
}

@FormFactorPreviews
@Composable
private fun TagsListPreview() = TagsPreview(TagsUiState(TagRows.Loaded(sampleTags)))

/** Tags beside the pane of the tag [openTagId], where the window has the room. A foldable's is an upright fold. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun TagsPanes(openTagId: Long?) {
    val size = currentWindowDpSize()
    val middle = size.width / 2
    val fold = FoldLayout.Fold(DpRect(middle, 0.dp, middle, size.height), runsTopToBottom = true, isHalfFolded = false)
        .takeIf { size.width >= 600.dp && size.width < 840.dp }
    val list = NavEntry<NavKey>(AppTab.Tags, metadata = tagsPaneMetadata()) {
        ListPaneContent {
            TagsContent(
                state = TagsUiState(TagRows.Loaded(sampleTags)),
                actions = TagsActions(),
                openTagId = openTagId.takeIf { isInTwoPanes() },
            )
        }
    }
    val detail = openTagId?.let { id ->
        NavEntry<NavKey>(TagsRoute.TagPrayers(id), metadata = detailPaneMetadata(AppTab.Tags)) {
            DetailPaneContent {
                TagPrayersContent(
                    state = TagPrayersUiState(
                        tag = sampleTags.first { it.tag.id == id }.tag,
                        rows = PrayerRows.Loaded(
                            listOf(
                                samplePrayer(1, "Peace for Eli", "Sarah Mitchell"),
                                samplePrayer(2, "Healing after knee surgery", "Sarah Mitchell"),
                                samplePrayer(3, "Mom’s move to the new apartment", "Aunt Rosa"),
                                samplePrayer(4, "Patience with the kids this week", "Quick Add"),
                            ),
                        ),
                    ),
                    searchText = "",
                    actions = TagPrayersActions(),
                    // With one pane the page keeps its way up.
                    showsNavigateUp = !isInTwoPanes(),
                )
            }
        }
    }
    PracticingPrayerTheme {
        CompositionLocalProvider(
            LocalFoldLayout provides FoldLayout.pick(size, fold),
            // The renderer has no back dispatcher, which NavDisplay needs.
            LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
        ) {
            DestinationSuite(selected = AppTab.Tags, onSelect = {}) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    NavDisplay(
                        entries = listOfNotNull(list, detail),
                        sceneStrategies = listOf(rememberListDetailScene(maxHeight)),
                        onBack = {},
                    )
                }
            }
        }
    }
}

@FormFactorPreviews
@Composable
private fun TagsPanesPreview() = TagsPanes(openTagId = 2)

@FormFactorPreviews
@Composable
private fun TagsPanesNoTagPreview() = TagsPanes(openTagId = null)

@FormFactorPreviews
@Composable
private fun LoadingTagsPreview() = TagsPreview(TagsUiState())

@FormFactorPreviews
@Composable
private fun EmptyTagsPreview() = TagsPreview(TagsUiState(TagRows.Loaded(emptyList())))

@FormFactorPreviews
@Composable
private fun FailedTagsPreview() = TagsPreview(TagsUiState(TagRows.Failed))

@FormFactorPreviews
@Composable
private fun DeleteTagPreview() = TagsPreview(TagsUiState(TagRows.Loaded(sampleTags), deletingId = 2))

@FormFactorPreviews
@Composable
private fun FailedDeleteTagPreview() = TagsPreview(
    TagsUiState(TagRows.Loaded(sampleTags), failure = ChangeFailure("The disk is full")),
)
