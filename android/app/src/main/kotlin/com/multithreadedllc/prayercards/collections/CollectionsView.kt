package com.multithreadedllc.prayercards.collections

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CountRow
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListRows
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.collectionStop
import com.multithreadedllc.prayercards.talkBackStop
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.NamesPane
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.RowCount
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.StateMessage
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.cards.CollectionNameLabel
import com.multithreadedllc.prayercards.cards.ListedCollection
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.detailPaneMetadata
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayertime.AfterPrayerTime
import com.multithreadedllc.prayercards.rememberListFocus
import com.multithreadedllc.prayercards.row
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** What a person does on [CollectionsContent]. */
internal data class CollectionsActions(
    val onNavigateUp: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onNewCollection: () -> Unit = {},
    val onEdit: (id: Long) -> Unit = {},
    val onRequestDelete: (id: Long) -> Unit = {},
    val onOpenMenu: (id: Long) -> Unit = {},
    val onCloseMenu: () -> Unit = {},
)

/** Registers the Collections page apart from the other screens, so that a UI test can show it alone. */
internal fun EntryProviderScope<NavKey>.collectionsEntry(services: AppServices, navigator: Navigator) {
    entry<SettingsRoute.Collections>(metadata = detailPaneMetadata(AppTab.Settings)) {
        CollectionsView(services, navigator, showsNavigateUp = !isInTwoPanes())
    }
}

@Composable
internal fun CollectionsView(
    services: AppServices,
    navigator: Navigator,
    modifier: Modifier = Modifier,
    showsNavigateUp: Boolean = true,
) {
    val viewModel = viewModel {
        // Asked for on each read, so that a database that replaced the open one is the one used.
        fun database() = checkNotNull(services.database)
        CollectionsViewModel(
            readCollections = { CollectionStore(database()).collections() },
            readCards = { isSessionUnlocked -> database().cardList(isSessionUnlocked = isSessionUnlocked) },
            session = services.confidential,
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Above the loading branch, so that a restored position waits there for the first read.
    val list = rememberLazyListState()
    var menuId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }

    // The entry resumes again when the editor over it closes, so a change made there is read.
    LifecycleResumeEffect(viewModel) {
        viewModel.reload()
        onPauseOrDispose {}
    }
    AfterPrayerTime(services, viewModel::reload)
    CollectionsContent(
        state = state,
        actions = CollectionsActions(
            onNavigateUp = { navigator.goBack(SettingsRoute.Collections) },
            onRetry = viewModel::reload,
            onNewCollection = { navigator.open(EditorRoute.CollectionEditor(collectionId = null)) },
            onEdit = { navigator.open(EditorRoute.CollectionEditor(collectionId = it)) },
            onRequestDelete = { deletingId = it },
            onOpenMenu = { menuId = it },
            onCloseMenu = { menuId = null },
        ),
        modifier = modifier,
        menuId = menuId,
        list = list,
        showsNavigateUp = showsNavigateUp,
    )
    CollectionDeleteFlow(
        services = services,
        collectionId = deletingId,
        onDismiss = { deletingId = null },
        onDeleted = {
            deletingId = null
            viewModel.reload()
        },
    )
}

/** [menuId] is the collection whose menu is open. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollectionsContent(
    state: CollectionsState,
    actions: CollectionsActions,
    modifier: Modifier = Modifier,
    menuId: Long? = null,
    list: LazyListState = rememberLazyListState(),
    showsNavigateUp: Boolean = true,
) {
    val content = when (state) {
        CollectionsState.Loading -> ListContentState.Loading
        CollectionsState.Failed ->
            ListContentState.Error(stringResource(R.string.cant_load_collections), actions.onRetry)
        is CollectionsState.Loaded -> ListContentState.Content
    }
    val rows = rememberListFocus((state as? CollectionsState.Loaded)?.collections?.map { it.id })

    NamesPane(stringResource(R.string.collections).takeIf { state is CollectionsState.Loaded })
    ListScaffold(
        state = content,
        talkBackRows = ListRows(
            when (state) {
                CollectionsState.Loading -> null
                is CollectionsState.Loaded -> state.collections.map { collectionStop(it.id) }
                CollectionsState.Failed -> emptyList()
            },
            list,
        ),
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.collections)) },
                navigationIcon = {
                    if (showsNavigateUp) {
                        IconButton(onClick = actions.onNavigateUp, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                            Icon(
                                painterResource(R.drawable.ic_arrow_back),
                                contentDescription = stringResource(R.string.navigate_up),
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                modifier = Modifier.focusRequester(rows.fallback).keepsFocus("new-collection").focusRing(FloatingActionButtonDefaults.shape),
                onClick = actions.onNewCollection,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_collection))
            }
        },
    ) { contentPadding ->
        val loaded = state as? CollectionsState.Loaded ?: return@ListScaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize().indexCardWidth(),
            state = list,
            contentPadding = contentPadding,
        ) {
            items(loaded.collections, key = { it.id }) { collection ->
                Box(rows.row(collection.id), propagateMinConstraints = true) {
                    CollectionListRow(
                        collection = collection,
                        cardCount = loaded.counts[collection.id] ?: 0,
                        isMenuOpen = menuId == collection.id,
                        actions = actions,
                    )
                }
            }
            // An item under the system rows, which stay, rather than the scaffold's empty state.
            if (loaded.collections.all { it.box.isSystem }) {
                item(key = "none") { NoCollectionsYet(actions.onNewCollection) }
            }
        }
    }
}

/** A collection. Only one the person made can be tapped or held, and has a menu to edit or delete it. */
@Composable
private fun CollectionListRow(
    collection: ListedCollection,
    cardCount: Int,
    isMenuOpen: Boolean,
    actions: CollectionsActions,
) {
    val id = collection.id
    val isSystem = collection.box.isSystem
    val hasMenu = !isSystem
    val large = isLargeText()
    val system = stringResource(R.string.system)
    val editLabel = stringResource(R.string.edit_collection)
    val deleteLabel = stringResource(R.string.delete_collection_ellipsis)
    val rowModifier = Modifier.talkBackStop(collectionStop(id)).then(
        if (hasMenu) {
            Modifier.semantics {
                customActions = listOf(
                    CustomAccessibilityAction(editLabel) {
                        actions.onEdit(id)
                        true
                    },
                    CustomAccessibilityAction(deleteLabel) {
                        actions.onRequestDelete(id)
                        true
                    },
                )
            }
        } else {
            Modifier
        },
    )
    Box {
        CountRow(
            nameContent = { CollectionNameLabel(collection.name, collection.isLocked) },
            onClick = if (hasMenu) ({ actions.onEdit(id) }) else null,
            modifier = rowModifier,
            secondLine = system.takeIf { isSystem && large },
            count = RowCount(cardCount, R.plurals.card_count).takeUnless { isSystem },
            onLongClick = if (hasMenu) ({ actions.onOpenMenu(id) }) else null,
            trailing = if (isSystem && !large) {
                { Text(system, style = MaterialTheme.typography.bodyMedium) }
            } else {
                null
            },
        )
        if (hasMenu) {
            DropdownMenu(
                expanded = isMenuOpen,
                onDismissRequest = actions.onCloseMenu,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                SecureMenuWindow()
                DropdownMenuItem(
                    modifier = Modifier.focusRing(RectangleShape),
                    text = { Text(editLabel) },
                    onClick = {
                        actions.onCloseMenu()
                        actions.onEdit(id)
                    },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
                )
                DropdownMenuItem(
                    modifier = Modifier.focusRing(RectangleShape),
                    text = { Text(deleteLabel) },
                    onClick = {
                        actions.onCloseMenu()
                        actions.onRequestDelete(id)
                    },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
                )
            }
        }
    }
}

@Composable
private fun NoCollectionsYet(onNewCollection: () -> Unit) {
    StateMessage(title = stringResource(R.string.no_collections_yet), modifier = Modifier.fillMaxWidth()) {
        FilledTonalButton(onClick = onNewCollection, modifier = Modifier.keepsFocus("new-collection-empty").focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
            Text(stringResource(R.string.add_collection), textAlign = TextAlign.Center)
        }
    }
}

private fun sampleCollection(
    id: Long,
    name: String,
    systemKey: String? = null,
    isLocked: Boolean = false,
) = ListedCollection(
    CardBoxRecord(
        id = id,
        name = name,
        isSystem = systemKey != null,
        systemKey = systemKey,
        sortOrder = 0,
        protectAllCards = isLocked,
        cardProtectionMode = if (isLocked) CardProtectionMode.LockedVisible else CardProtectionMode.Unprotected,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    isLocked,
)

private val sampleSystemCollections = listOf(
    sampleCollection(5, "System", systemKey = "system"),
    sampleCollection(6, "Archived", systemKey = "archived"),
)

private val sampleCollections = listOf(
    sampleCollection(1, "A collection with a name long enough to wrap onto a second line of a phone"),
    sampleCollection(2, "Church"),
    sampleCollection(3, "Counseling", isLocked = true),
    sampleCollection(4, "Family"),
) + sampleSystemCollections

@Composable
private fun CollectionsPreview(state: CollectionsState) {
    PracticingPrayerTheme { CollectionsContent(state = state, actions = CollectionsActions()) }
}

@FormFactorPreviews
@Composable
private fun CollectionsListPreview() = CollectionsPreview(
    CollectionsState.Loaded(sampleCollections, mapOf(2L to 5, 3L to 2, 4L to 1)),
)

@FormFactorPreviews
@Composable
private fun UnlockedCollectionsPreview() = CollectionsPreview(
    CollectionsState.Loaded(
        collections = sampleCollections.map { it.copy(isLocked = false) },
        counts = mapOf(2L to 5, 3L to 2, 4L to 1),
        isSessionUnlocked = true,
    ),
)

@FormFactorPreviews
@Composable
private fun LoadingCollectionsPreview() = CollectionsPreview(CollectionsState.Loading)

@FormFactorPreviews
@Composable
private fun EmptyCollectionsPreview() = CollectionsPreview(CollectionsState.Loaded(sampleSystemCollections))

@FormFactorPreviews
@Composable
private fun FailedCollectionsPreview() = CollectionsPreview(CollectionsState.Failed)
