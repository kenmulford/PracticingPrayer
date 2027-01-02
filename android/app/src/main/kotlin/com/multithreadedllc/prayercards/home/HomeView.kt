package com.multithreadedllc.prayercards.home

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.DestinationTopBar
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListRows
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalColumnWidth
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ScrollToTopEffect
import com.multithreadedllc.prayercards.cards.IndexCard
import com.multithreadedllc.prayercards.cards.IndexCardScope
import com.multithreadedllc.prayercards.cards.IndexCardStack
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.formattedDay
import com.multithreadedllc.prayercards.groupedCount
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.talkBackStop
import com.multithreadedllc.prayercards.onboarding.TourTooltip
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingStage
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.homeMetrics
import com.multithreadedllc.prayercards.prayertime.AfterPrayerTime
import com.multithreadedllc.prayercards.prayertime.PrayerTimeButton
import com.multithreadedllc.prayercards.prayertime.PrayerTimeLauncher
import com.multithreadedllc.prayercards.prayertime.PrayerTimeLauncherContent
import com.multithreadedllc.prayercards.prayertime.PrayerTimeLauncherModel
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScreens
import com.multithreadedllc.prayercards.prayertime.PrayerTimeSheet
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDate
import java.time.LocalDateTime

// The rows of the Today card, by the names that TalkBack's focus finds them under.
private const val OVERDUE_STOP = "today-overdue"
private const val UNANSWERED_STOP = "today-unanswered"
private const val ACTIVE_CARDS_STOP = "today-active-cards"
private const val ANSWERED_STOP = "today-answered-on-this-day"

/** What a person does on [HomeContent]. */
internal data class HomeActions(
    val onRetry: () -> Unit = {},
    val onOpen: (HomeRoute) -> Unit = {},
    val onQuickAdd: () -> Unit = {},
)

internal fun EntryProviderScope<NavKey>.homeEntry(services: AppServices, navigator: Navigator) {
    entry(AppTab.Home) { HomeView(services, navigator) }
}

/** The first screen of the Home destination. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeView(services: AppServices, navigator: Navigator, modifier: Modifier = Modifier) {
    val model = viewModel {
        HomeModel(
            readMetrics = { now, isSessionUnlocked ->
                // Both are asked on each read, so a changed setting and a replaced database are used.
                checkNotNull(services.database)
                    .homeMetrics(now, services.preferences.overdueDayThreshold, isSessionUnlocked)
            },
            session = services.confidential,
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    val launcher = viewModel {
        PrayerTimeLauncherModel(
            savedState = createSavedStateHandle(),
            session = services.confidential,
            activePrayers = { isSessionUnlocked ->
                PrayerStore(checkNotNull(services.database)).prayers(
                    segment = PrayerSegment.Active,
                    isSessionUnlocked = isSessionUnlocked,
                    includesArchived = false,
                )
            },
            tagOptions = { PrayerTimeLauncher(checkNotNull(services.database)).tagOptions(it) },
            collectionOptions = { PrayerTimeLauncher(checkNotNull(services.database)).collectionOptions(it) },
            items = { scope, session, io ->
                PrayerTimeLauncher(checkNotNull(services.database)).items(scope, session, io)
            },
            startSession = { services.showPrayerTime(it) },
        )
    }
    val sheet by launcher.sheet.collectAsStateWithLifecycle()
    val failure by launcher.failure.collectAsStateWithLifecycle()
    val rows by launcher.rows.collectAsStateWithLifecycle()
    val selectedTagIds by launcher.selectedTagIds.collectAsStateWithLifecycle()
    val selectedCollectionId by launcher.selectedCollectionId.collectAsStateWithLifecycle()
    val onboarding by services.onboarding.state.collectAsStateWithLifecycle()
    // On the sheet and not on the tap, because a tap that cannot start Prayer Time leaves the tour here.
    LaunchedEffect(sheet) {
        if (sheet == PrayerTimeSheet.Choice) services.onboarding.advance(OnboardingStage.PrayerTime)
    }
    val list = rememberLazyListState()
    val topBar = rememberTopAppBarState()

    // The entry resumes again when an editor over it closes, so a change made there is read.
    LifecycleResumeEffect(model) {
        model.reload()
        onPauseOrDispose {}
    }
    AfterPrayerTime(services, model::reload)
    ScrollToTopEffect(navigator, AppTab.Home) {
        list.scrollToItem(0)
        topBar.heightOffset = 0f
        topBar.contentOffset = 0f
    }
    HomeContent(
        state = state,
        actions = HomeActions(
            onRetry = model::reload,
            onOpen = navigator::open,
            onQuickAdd = { navigator.open(EditorRoute.QuickAdd) },
        ),
        modifier = modifier,
        list = list,
        topBarState = topBar,
        prayerTime = {
            TourTooltip(
                isShown = onboarding.activeTip == OnboardingStage.PrayerTime,
                title = stringResource(R.string.prayer_time),
                message = stringResource(R.string.pray_one_by_one),
                onClose = { services.onboarding.advance(OnboardingStage.PrayerTime) },
            ) {
                PrayerTimeButton(onClick = launcher::openChoices)
            }
        },
    )
    // Its sheets and pickers are not screens of one pane, so their lists take no width limit from Home.
    CompositionLocalProvider(LocalColumnWidth provides Dp.Unspecified) {
        // Outside the list, so that scrolling or folding never drops an open sheet or screen.
        PrayerTimeLauncherContent(
            sheet = sheet,
            failure = failure,
            onStart = launcher::start,
            onChooseCards = launcher::chooseCards,
            eligibleCards = {
                PrayerTimeLauncher(checkNotNull(services.database)).eligibleCards(it, isSessionUnlocked = false)
            },
            onDismissSheet = launcher::dismissSheet,
            onDismissFailure = launcher::dismissFailure,
            rows = rows,
            onOpen = launcher::openScreen,
            screens = PrayerTimeScreens(
                tags = launcher.tags,
                collections = launcher.collections,
                selectedTagIds = selectedTagIds,
                selectedCollectionId = selectedCollectionId,
                onToggleTag = launcher::toggleTag,
                onChooseCollection = launcher::chooseCollection,
                onRetry = launcher::load,
            ),
        )
    }
}

/** [prayerTime] is the place above the "Last prayed" line, which takes no height while it is null. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeContent(
    state: HomeUiState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
    topBarState: TopAppBarState = rememberTopAppBarState(),
    prayerTime: (@Composable () -> Unit)? = null,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
    val values = state.values
    // The page is shorter while loading and would clamp a restored position, so it has its own.
    val isLoading = values == HomeValues.Loading || values is HomeValues.Relocking
    val shownList = if (isLoading) rememberLazyListState() else list

    ListScaffold(
        state = if (values == HomeValues.Failed) {
            ListContentState.Error(stringResource(R.string.unable_to_load_home), actions.onRetry)
        } else {
            ListContentState.Content
        },
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        // No list state, because every row is in the one item at its top.
        talkBackRows = ListRows(todayStops(values)),
        topBar = {
            DestinationTopBar(stringResource(R.string.home), scrollBehavior)
        },
        floatingActionButton = {
            QuickAddButton(
                expanded = !shownList.isScrollInProgress && !isLargeText(),
                onClick = actions.onQuickAdd,
            )
        },
    ) { contentPadding ->
        LazyColumn(Modifier.fillMaxSize(), state = shownList, contentPadding = contentPadding) {
            item {
                Column(
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp).indexCardWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    prayerTime?.invoke()
                    when (values) {
                        is HomeValues.Loaded -> LastPrayedLine(lastPrayedDay(values.lastPrayed, state.readAt))
                        is HomeValues.Relocking -> LastPrayedLine(lastPrayedDay(values.lastPrayed, state.readAt))
                        HomeValues.Loading, HomeValues.Failed -> {}
                    }
                    TodayCard(state.readAt.toLocalDate(), values as? HomeValues.Loaded, actions.onOpen)
                }
            }
        }
    }
}

/** The words of a "Last prayed" line, which It's Been a While also puts under each prayer. */
@Composable
internal fun lastPrayedWords(lastPrayed: LastPrayed): String = when (lastPrayed) {
    LastPrayed.Never -> stringResource(R.string.not_prayed_yet)
    LastPrayed.Today -> stringResource(R.string.last_prayed_today)
    LastPrayed.Yesterday -> stringResource(R.string.last_prayed_yesterday)
    is LastPrayed.ThisYear -> stringResource(R.string.last_prayed_date, formattedDay(lastPrayed.day, "MMMMd"))
    is LastPrayed.AnotherYear ->
        stringResource(R.string.last_prayed_date, formattedDay(lastPrayed.day, "yMMMMd"))
}

@Composable
private fun LastPrayedLine(lastPrayed: LastPrayed) {
    Text(
        text = lastPrayedWords(lastPrayed),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
    )
}

/** A row of the Today card, with what a screen reader says for it. */
private class TodayRow(val title: String, val count: Int?, val speech: String)

@Composable
private fun todayRow(@StringRes title: Int, count: Int?, @PluralsRes unit: Int): TodayRow {
    val words = stringResource(title)
    val speech = if (count == null) {
        words
    } else {
        stringResource(R.string.label_and_value, words, pluralStringResource(unit, count, count))
    }
    return TodayRow(words, count, speech)
}

// The rows of [TodayCard], and null until they are all known.
private fun todayStops(values: HomeValues): List<String>? = when (values) {
    is HomeValues.Loaded -> listOfNotNull(
        OVERDUE_STOP,
        UNANSWERED_STOP,
        ACTIVE_CARDS_STOP,
        ANSWERED_STOP.takeIf { values.answeredOnThisDay > 0 },
    )
    HomeValues.Failed -> emptyList()
    HomeValues.Loading, is HomeValues.Relocking -> null
}

/** A null [counts] draws the rows with no number, because a zero would say there is nothing. */
@Composable
private fun TodayCard(today: LocalDate, counts: HomeValues.Loaded?, onOpen: (HomeRoute) -> Unit) {
    val beenAWhile = todayRow(R.string.been_a_while, counts?.overdue, R.plurals.prayer_count)
    val unanswered = todayRow(R.string.unanswered, counts?.unanswered, R.plurals.prayer_count)
    val activeCards = todayRow(R.string.active_cards, counts?.activeCards, R.plurals.card_count)
    val answeredOnThisDay = counts?.answeredOnThisDay?.takeIf { it > 0 }?.let {
        todayRow(R.string.answered_on_this_day, it, R.plurals.prayer_count)
    }
    IndexCardStack {
        IndexCard(
            header = {
                Text(
                    stringResource(R.string.today),
                    modifier = Modifier.semantics { heading() },
                    style = PracticingPrayerTheme.typography.cardName,
                )
                Text(
                    formattedDay(today, "EEEEMMMMd"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
        ) {
            countLine(beenAWhile, OVERDUE_STOP) { onOpen(HomeRoute.Overdue) }
            countLine(unanswered, UNANSWERED_STOP) { onOpen(HomeRoute.Unanswered) }
            countLine(activeCards, ACTIVE_CARDS_STOP) { onOpen(HomeRoute.ActiveCards) }
            answeredOnThisDay?.let { row ->
                countLine(row, ANSWERED_STOP) { onOpen(HomeRoute.AnsweredOnThisDay) }
            }
        }
    }
}

private fun IndexCardScope.countLine(row: TodayRow, stop: String, onClick: () -> Unit) {
    line(
        Modifier
            .focusRing(RectangleShape)
            .talkBackStop(stop)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = row.speech },
    ) {
        // The row's description says both, so that neither is read a second time.
        val unread = Modifier.semantics { hideFromAccessibility() }
        Text(row.title, Modifier.weight(1f).then(unread), style = MaterialTheme.typography.bodyLarge)
        if (row.count != null) {
            Text(
                text = groupedCount(row.count, LocalConfiguration.current.locales[0]),
                modifier = unread,
                color = PracticingPrayerTheme.colors.accentText,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun QuickAddButton(expanded: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.quick_add)
    ExtendedFloatingActionButton(
        modifier = Modifier.keepsFocus("quick-add").focusRing(FloatingActionButtonDefaults.extendedFabShape),
        text = { Text(label) },
        // Material hides the text from screen readers, so the icon names the button in both forms.
        icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = label) },
        onClick = onClick,
        expanded = expanded,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    )
}

private val previewNow = LocalDateTime.of(2026, 12, 26, 9, 0)

@Composable
private fun HomePreview(values: HomeValues) {
    PracticingPrayerTheme {
        HomeContent(HomeUiState(previewNow, values), HomeActions(), prayerTime = { PrayerTimeButton(onClick = {}) })
    }
}

@FormFactorPreviews
@Composable
private fun LoadedHomePreview() = HomePreview(
    HomeValues.Loaded(
        overdue = 5,
        unanswered = 24,
        activeCards = 7,
        answeredOnThisDay = 2,
        lastPrayed = previewNow.minusDays(1),
    ),
)

@FormFactorPreviews
@Composable
private fun LoadingHomePreview() = HomePreview(HomeValues.Loading)

@FormFactorPreviews
@Composable
private fun EmptyHomePreview() = HomePreview(
    HomeValues.Loaded(overdue = 0, unanswered = 0, activeCards = 0, answeredOnThisDay = 0, lastPrayed = null),
)

@FormFactorPreviews
@Composable
private fun FailedHomePreview() = HomePreview(HomeValues.Failed)
