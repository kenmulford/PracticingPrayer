package com.multithreadedllc.prayercards.home

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListRows
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.prayerStop
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.answeredOnThisDay
import com.multithreadedllc.prayercards.prayerkit.prayers.overduePrayers
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.DeletePrayerDialog
import com.multithreadedllc.prayercards.prayers.PrayerRow
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.prayertime.AfterPrayerTime
import com.multithreadedllc.prayercards.prayertime.PrayBar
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
import java.io.Serializable
import java.time.LocalDateTime

/** What a person does on [HomeListContent]. */
data class HomeListActions(
    val onNavigateUp: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpen: (Long) -> Unit = {},
    val onSetAnswered: (id: Long, answered: Boolean) -> Unit = { _, _ -> },
    val onRequestDelete: (Long) -> Unit = {},
    val onConfirmDelete: () -> Unit = {},
    val onDismissDelete: () -> Unit = {},
    val onResultShown: () -> Unit = {},
    val onFailureShown: () -> Unit = {},
    val onPray: () -> Unit = {},
    val onShare: (Long) -> Unit = {},
    val onShareFailureShown: () -> Unit = {},
)

internal fun EntryProviderScope<NavKey>.homeListEntries(services: AppServices, navigator: Navigator) {
    entry<HomeRoute.Overdue> { HomeListScreen(services, navigator, it, HomeListScope.Overdue) }
    entry<HomeRoute.Unanswered> { HomeListScreen(services, navigator, it, HomeListScope.Unanswered) }
    entry<HomeRoute.ActiveCards> { HomeListScreen(services, navigator, it, HomeListScope.ActiveCards) }
    entry<HomeRoute.AnsweredOnThisDay> { HomeListScreen(services, navigator, it, HomeListScope.AnsweredOnThisDay) }
}

@Composable
internal fun HomeListScreen(
    services: AppServices,
    navigator: Navigator,
    key: NavKey,
    scope: HomeListScope,
    modifier: Modifier = Modifier,
) {
    val cacheDirectory = LocalContext.current.cacheDir
    val viewModel = viewModel { homeListViewModel(scope, createSavedStateHandle(), services, cacheDirectory) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val prayerTime = prayerTimeStartModel(services)
    // Above the loading branch, so that a restored position waits there for the first read.
    val list = rememberLazyListState()

    // Also after a prayer's page closes, and each time the app returns to the foreground.
    LifecycleResumeEffect(viewModel) {
        viewModel.reload()
        onPauseOrDispose {}
    }
    AfterPrayerTime(services, viewModel::reload)
    ShareSheetEffect(state.share.pending, viewModel::shareOpened)
    HomeListContent(
        scope = scope,
        state = state,
        actions = HomeListActions(
            onNavigateUp = { navigator.goBack(key) },
            onRetry = viewModel::reload,
            onOpen = { navigator.open(HomeRoute.Prayer(it)) },
            onSetAnswered = viewModel::setAnswered,
            onRequestDelete = viewModel::requestDelete,
            onConfirmDelete = viewModel::confirmDelete,
            onDismissDelete = viewModel::dismissDelete,
            onResultShown = viewModel::resultShown,
            onFailureShown = viewModel::failureShown,
            onPray = { state.prayScope?.let(prayerTime::start) },
            onShare = viewModel::share,
            onShareFailureShown = viewModel::shareFailureShown,
        ),
        modifier = modifier,
        list = list,
    )
    PrayerTimeStartDialog(prayerTime)
}

private fun homeListViewModel(
    scope: HomeListScope,
    savedState: SavedStateHandle,
    services: AppServices,
    cacheDirectory: File,
): HomeListViewModel {
    // Made for each call, so that a database that replaced the open one is the one used.
    fun database() = checkNotNull(services.database)
    fun store() = PrayerStore(database())
    return HomeListViewModel(
        scope = scope,
        savedState = savedState,
        session = services.confidential,
        hidesPrayer = { ProtectedContent(services).hidesPrayer(it) },
        readPrayers = { segment, isSessionUnlocked, includesArchived ->
            store().prayers(
                segment = segment,
                isSessionUnlocked = isSessionUnlocked,
                includesArchived = includesArchived,
            )
        },
        readOverdue = { now, days, isSessionUnlocked -> database().overduePrayers(now, days, isSessionUnlocked) },
        readAnsweredOnThisDay = { now, isSessionUnlocked -> database().answeredOnThisDay(now, isSessionUnlocked) },
        readCardList = { isSessionUnlocked -> database().cardList(isSessionUnlocked = isSessionUnlocked) },
        markAnswered = { id, now -> store().markAnswered(id, now = now) },
        markActive = { id, now -> store().markActive(id, now) },
        delete = { id -> store().delete(id) },
        reconcileReminders = { services.reconcileReminders() },
        overdueDayThreshold = { services.preferences.overdueDayThreshold },
        shareLauncher = ShareLauncher(::database, cacheDirectory),
    )
}

@Composable
internal fun HomeListContent(
    scope: HomeListScope,
    state: HomeListUiState,
    actions: HomeListActions,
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

    val rows = rememberListFocus(
        (state.rows as? HomeListRows.Loaded)?.sections?.flatMap { section -> section.items.map { it.record.id } },
    )

    ListScaffold(
        state = contentState(scope, state.rows, actions.onRetry),
        talkBackRows = ListRows(talkBackItems(state.rows), list),
        modifier = modifier,
        topBar = { HomeListTopBar(scope, actions.onNavigateUp) },
        bottomBar = { if (state.prayScope != null) PrayBar(enabled = true, onPray = actions.onPray) },
    ) { contentPadding ->
        val loaded = state.rows as? HomeListRows.Loaded
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = contentPadding) {
            loaded?.overdue?.let { overdue ->
                item(key = "explanation", contentType = "explanation") { Explanation(overdue.days) }
            }
            loaded?.sections?.forEach { section ->
                section.collection?.let { collection ->
                    item(key = CollectionKey(collection.id), contentType = "collection") {
                        CollectionHeading(collection)
                    }
                }
                section.title?.let { title ->
                    item(key = CardKey(section.id), contentType = "card") { CardHeading(title) }
                }
                items(section.items, key = { it.record.id }, contentType = { "prayer" }) { item ->
                    val id = item.record.id
                    PrayerRow(
                        modifier = rows.row(id),
                        item = item,
                        onOpen = { actions.onOpen(id) },
                        onSetAnswered = { actions.onSetAnswered(id, it) },
                        onDelete = { actions.onRequestDelete(id) },
                        onShare = { actions.onShare(id) }.takeIf { item.record.prayerCardId in state.shareableCardIds },
                        secondLine = loaded.overdue?.let { overdue ->
                            overdue.lastPrayed[id]?.let { lastPrayedWords(lastPrayedDay(it, overdue.readAt)) }
                        },
                    )
                }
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

// One entry for each item of the lazy list, in its order, with null for an item that is no row.
private fun talkBackItems(rows: HomeListRows): List<String?>? = when (rows) {
    HomeListRows.Loading -> null
    is HomeListRows.Loaded -> buildList {
        if (rows.overdue != null) add(null)
        rows.sections.forEach { section ->
            if (section.collection != null) add(null)
            if (section.title != null) add(null)
            section.items.forEach { add(prayerStop(it.record.id)) }
        }
    }
    HomeListRows.Failed -> emptyList()
}

// The list saves each item's state under its key, which a Bundle has to take.
private data class CollectionKey(val id: Long) : Serializable

private data class CardKey(val id: Long) : Serializable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeListTopBar(scope: HomeListScope, onNavigateUp: () -> Unit) {
    val large = isLargeText()
    TopAppBar(
        title = {
            Text(stringResource(scope.title), maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis)
        },
        navigationIcon = {
            IconButton(onClick = onNavigateUp, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_up))
            }
        },
        expandedHeight = topBarHeight(large),
    )
}

@Composable
private fun Explanation(days: Int) {
    Text(
        pluralStringResource(R.plurals.not_prayed_in_days, days, days),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun CollectionHeading(collection: HomeListCollection) {
    Heading(
        text = when (collection) {
            is HomeListCollection.Listed -> collection.name
            HomeListCollection.LooseCards -> stringResource(R.string.loose_cards)
        },
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        bottom = 0.dp,
    )
}

@Composable
private fun CardHeading(name: String) {
    Heading(
        text = name,
        style = MaterialTheme.typography.titleSmall,
        color = PracticingPrayerTheme.colors.accentText,
        bottom = 8.dp,
    )
}

@Composable
private fun Heading(text: String, style: TextStyle, color: Color, bottom: Dp) {
    Text(
        text,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { heading() }
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = bottom),
        color = color,
        style = style,
    )
}

@get:StringRes
private val HomeListScope.title: Int
    get() = when (this) {
        HomeListScope.Overdue -> R.string.been_a_while
        HomeListScope.Unanswered -> R.string.unanswered
        HomeListScope.ActiveCards -> R.string.active_cards
        HomeListScope.AnsweredOnThisDay -> R.string.answered_on_this_day
    }

@get:StringRes
private val HomeListScope.emptyWords: Int
    get() = when (this) {
        HomeListScope.Overdue -> R.string.all_prayed_for
        HomeListScope.Unanswered -> R.string.no_unanswered_prayers
        HomeListScope.ActiveCards -> R.string.no_active_cards
        HomeListScope.AnsweredOnThisDay -> R.string.no_answered_prayers
    }

@Composable
private fun contentState(scope: HomeListScope, rows: HomeListRows, onRetry: () -> Unit): ListContentState =
    when (rows) {
        HomeListRows.Loading -> ListContentState.Loading
        HomeListRows.Failed -> ListContentState.Error(stringResource(R.string.cant_load_prayers), onRetry)
        is HomeListRows.Loaded ->
            if (rows.isEmpty) {
                ListContentState.Empty(stringResource(scope.emptyWords))
            } else {
                ListContentState.Content
            }
    }

private val sampleSections = listOf(
    HomeListSection(
        id = 1,
        title = "Sarah Mitchell",
        items = listOf(
            samplePrayer(1, "Healing after knee surgery", "Sarah Mitchell"),
            samplePrayer(2, "Peace for Eli", "Sarah Mitchell", isImported = true),
        ),
        collection = HomeListCollection.Listed(1, "Church"),
    ),
    HomeListSection(
        id = 2,
        title = "Small Group",
        items = listOf(
            samplePrayer(3, "New members to feel welcome, and time to get to know each other", "Small Group"),
        ),
    ),
    HomeListSection(
        id = 3,
        title = "Neighbors",
        items = listOf(samplePrayer(4, "Safe travel for the retreat", "Neighbors")),
        collection = HomeListCollection.LooseCards,
    ),
)

private val sampleOverdue = OverdueDetails(
    days = 30,
    readAt = LocalDateTime.of(2026, 12, 29, 9, 30),
    lastPrayed = mapOf(
        1L to LocalDateTime.of(2025, 12, 3, 9, 30),
        2L to LocalDateTime.of(2026, 10, 14, 9, 30),
        3L to LocalDateTime.of(2026, 11, 3, 9, 30),
        4L to LocalDateTime.of(2026, 11, 20, 9, 30),
    ),
)

private val sampleFlat = HomeListRows.Loaded(
    listOf(HomeListSection(id = 0, title = null, items = sampleSections.flatMap { it.items })),
)

@Composable
private fun HomeListPreview(scope: HomeListScope, state: HomeListUiState) {
    PracticingPrayerTheme {
        HomeListContent(scope, state, actions = HomeListActions())
    }
}

@FormFactorPreviews
@Composable
private fun OverdueListPreview() = HomeListPreview(
    HomeListScope.Overdue,
    HomeListUiState(HomeListRows.Loaded(sampleSections, sampleOverdue)),
)

@FormFactorPreviews
@Composable
private fun ActiveCardsListPreview() = HomeListPreview(
    HomeListScope.ActiveCards,
    HomeListUiState(HomeListRows.Loaded(sampleSections.map { it.copy(collection = null) })),
)

@FormFactorPreviews
@Composable
private fun UnansweredListPreview() =
    HomeListPreview(HomeListScope.Unanswered, HomeListUiState(sampleFlat))

@FormFactorPreviews
@Composable
private fun EmptyAnsweredOnThisDayPreview() = HomeListPreview(
    HomeListScope.AnsweredOnThisDay,
    HomeListUiState(HomeListRows.Loaded(emptyList())),
)

@FormFactorPreviews
@Composable
private fun LoadingHomeListPreview() = HomeListPreview(HomeListScope.AnsweredOnThisDay, HomeListUiState())

@FormFactorPreviews
@Composable
private fun FailedHomeListPreview() =
    HomeListPreview(HomeListScope.Unanswered, HomeListUiState(HomeListRows.Failed))

@FormFactorPreviews
@Composable
private fun HomeListDeleteQuestionPreview() =
    HomeListPreview(HomeListScope.Unanswered, HomeListUiState(sampleFlat, deletingId = 2))

@FormFactorPreviews
@Composable
private fun HomeListFailedChangePreview() = HomeListPreview(
    HomeListScope.Unanswered,
    HomeListUiState(sampleFlat, failure = ChangeFailure("The disk is full")),
)
