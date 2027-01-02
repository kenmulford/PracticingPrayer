package com.multithreadedllc.prayercards

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** What a [ListScaffold] shows under its header. */
sealed interface ListContentState {
    data object Loading : ListContentState

    /** Nothing to list. A filter that matches nothing uses this too, with its own words. */
    data class Empty(
        val title: String,
        val description: String? = null,
        val action: StateAction? = null,
    ) : ListContentState

    /** A search that matches nothing. */
    data class NoResults(val searchText: String) : ListContentState

    /** [description] is what went wrong, under [message]. */
    data class Error(val message: String, val description: String?, val onRetry: () -> Unit) : ListContentState {
        constructor(message: String, onRetry: () -> Unit) : this(message, null, onRetry)
    }

    data object Content : ListContentState
}

/** The button of an empty state. */
data class StateAction(val label: String, val onClick: () -> Unit)

/** The space under the last row beside the floating button's own height. */
private val FloatingButtonClearance = 32.dp

/** The space a Material scaffold puts under its floating button. */
private val FloatingButtonSpacing = 16.dp

/** The height a tall header leaves to the list under it. */
private val ListRoom = 96.dp

/**
 * A list screen. [topBar], [header], [floatingActionButton] and [bottomBar] stay in place in every
 * [state]. [header] and what shows under it keep to [LocalColumnWidth], and the bars and the floating button
 * stay at the screen's edges.
 *
 * [list] shows for [ListContentState.Content] and scrolls behind the floating button, the bottom bar
 * and the keyboard, so it passes its argument to its lazy list as the content padding.
 */
@Composable
fun ListScaffold(
    state: ListContentState,
    modifier: Modifier = Modifier,
    topBar: (@Composable () -> Unit)? = null,
    header: @Composable ColumnScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    talkBackRows: ListRows? = null,
    list: @Composable (contentPadding: PaddingValues) -> Unit,
) {
    var buttonHeight by remember { mutableIntStateOf(0) }
    var snackbarHeight by remember { mutableIntStateOf(0) }
    // Material puts a snackbar above the floating button. The two trade places here, so that the
    // message stays low and moves the button up.
    val lift by animateIntAsState(snackbarHeight, label = "snackbarLift")

    PageScaffold(
        modifier = modifier,
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHost = {
            AppSnackbarHost(
                Modifier
                    .offset {
                        val under = if (buttonHeight > 0) {
                            buttonHeight + FloatingButtonSpacing.roundToPx()
                        } else {
                            0
                        }
                        IntOffset(0, under)
                    }
                    .onSizeChanged { snackbarHeight = it.height },
            )
        },
        floatingActionButton = {
            Box(
                Modifier
                    .offset { IntOffset(0, -lift) }
                    // Not onSizeChanged, which the lookahead pass never calls, so that a page returning inside a
                    // LookaheadScope measured its list there with no room for the button and lost some scroll.
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        buttonHeight = placeable.height
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    },
            ) {
                floatingActionButton()
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing,
        talkBackRows = talkBackRows,
    ) { innerPadding ->
        val direction = LocalLayoutDirection.current
        val buttonRoom = if (buttonHeight > 0) {
            with(LocalDensity.current) { buttonHeight.toDp() } + FloatingButtonClearance
        } else {
            0.dp
        }
        val bottomPadding = PaddingValues(bottom = innerPadding.calculateBottomPadding() + buttonRoom)
        ListBody(
            state = state,
            bottomPadding = bottomPadding,
            spinnerBottom = innerPadding.calculateBottomPadding(),
            fills = true,
            header = header,
            list = list,
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(direction),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(direction),
                )
                .consumeWindowInsets(innerPadding),
        )
    }
}

/** A [ListScaffold]'s screen in an [AdaptiveDialog], which as a centered dialog is only as tall as what it holds. */
@Composable
internal fun ListDialog(
    title: String,
    state: ListContentState,
    onCloseRequest: () -> Unit,
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable ColumnScope.() -> Unit = {},
    list: @Composable (contentPadding: PaddingValues) -> Unit,
) {
    val fills = !LocalFoldLayout.current.hasRail
    AdaptiveDialog(title = title, onCloseRequest = onCloseRequest, modifier = modifier, topBar = topBar) {
        ListBody(
            state = state,
            bottomPadding = PaddingValues(),
            spinnerBottom = 0.dp,
            fills = fills,
            header = header,
            list = list,
        )
    }
}

/** [header] over the state's words or the list, which [fills] the height it is given or keeps its own. */
@Composable
private fun ListBody(
    state: ListContentState,
    bottomPadding: PaddingValues,
    spinnerBottom: Dp,
    fills: Boolean,
    header: @Composable ColumnScope.() -> Unit,
    list: @Composable (contentPadding: PaddingValues) -> Unit,
    modifier: Modifier = Modifier,
) {
    val columnWidth = LocalColumnWidth.current
    val headerScroll = rememberScrollState()
    // Half of a window that a level fold parts can be shorter than the header at large text, which then
    // scrolls, so that it is not cut off and the list keeps a height.
    val headerBounds = if (isLargeText()) Modifier.leavesListRoom().verticalScroll(headerScroll) else Modifier
    Column(modifier) {
        Column(Modifier.indexCardWidth(columnWidth).then(headerBounds), content = header)
        Box(Modifier.weight(1f, fill = fills).indexCardWidth(columnWidth)) {
            when (state) {
                ListContentState.Loading -> AppProgressIndicator(
                    Modifier
                        .align(Alignment.Center)
                        .padding(bottom = spinnerBottom)
                        .padding(if (fills) 0.dp else 32.dp),
                )
                ListContentState.Content -> list(bottomPadding)
                is ListContentState.Empty -> StateWords(
                    title = state.title,
                    description = state.description,
                    contentPadding = bottomPadding,
                    fills = fills,
                ) {
                    state.action?.let {
                        FilledTonalButton(onClick = it.onClick, modifier = Modifier.keepsFocus("empty-action").focusRing(CircleShape, 0.dp, TouchTargetMargin)) { ButtonLabel(it.label) }
                    }
                }
                is ListContentState.NoResults -> StateWords(
                    title = if (state.searchText.trimmed().isEmpty()) {
                        stringResource(R.string.no_results)
                    } else {
                        stringResource(R.string.no_results_for, state.searchText)
                    },
                    description = stringResource(R.string.check_spelling),
                    contentPadding = bottomPadding,
                    fills = fills,
                )
                is ListContentState.Error -> StateWords(
                    title = state.message,
                    description = state.description,
                    contentPadding = bottomPadding,
                    fills = fills,
                ) {
                    Button(onClick = state.onRetry, modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) { ButtonLabel(stringResource(R.string.retry)) }
                }
            }
        }
    }
}

// All but [ListRoom] of the height, and half of it where that is more.
private fun Modifier.leavesListRoom(): Modifier = layout { measurable, constraints ->
    val bounded = if (constraints.hasBoundedHeight) {
        val max = maxOf(constraints.maxHeight / 2, constraints.maxHeight - ListRoom.roundToPx())
        constraints.copy(minHeight = 0, maxHeight = max)
    } else {
        constraints
    }
    val placeable = measurable.measure(bounded)
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** The medium top bar of a destination's first screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DestinationTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val typography = MaterialTheme.typography
    // Material draws this bar's open title in headline small, and the design has headline medium.
    MaterialTheme(typography = typography.copy(headlineSmall = typography.headlineMedium)) {
        MediumTopAppBar(
            title = { Text(title, Modifier.semantics { heading() }) },
            actions = actions,
            scrollBehavior = scrollBehavior,
        )
    }
}

/**
 * The height of a top bar whose title takes two lines when it is [large], with [padding] around them. The
 * bar keeps its height whatever its title needs, so two large lines ask for their own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun topBarHeight(large: Boolean, padding: Dp = 0.dp): Dp {
    if (!large) return TopAppBarDefaults.TopAppBarExpandedHeight
    val twoLines = with(LocalDensity.current) { (MaterialTheme.typography.titleLarge.lineHeight * 2).toDp() }
    return max(TopAppBarDefaults.TopAppBarExpandedHeight, twoLines + padding)
}

@Composable
private fun ButtonLabel(text: String) {
    Text(text, textAlign = TextAlign.Center)
}

/** The centered words of a state, which scroll when they do not fit. */
@Composable
private fun StateWords(
    title: String,
    contentPadding: PaddingValues,
    fills: Boolean,
    description: String? = null,
    button: @Composable () -> Unit = {},
) {
    StateMessage(
        title = title,
        modifier = (if (fills) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
        description = description,
        button = button,
    )
}

/** The words of a state and its button, for a screen that scrolls them with other content. TalkBack can be sent to them. */
@Composable
internal fun StateMessage(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    button: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            title,
            Modifier.talkBackStop(STATE_WORDS),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        if (description != null) {
            Text(
                description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        }
        button()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListScaffoldPreview(state: ListContentState) {
    PracticingPrayerTheme {
        ListScaffold(
            state = state,
            topBar = { TopAppBar(title = { Text("Prayers") }) },
            header = {
                SearchBar(text = "", onTextChange = {}, placeholder = stringResource(R.string.search_prayers))
                SegmentButtons(
                    choices = listOf(R.string.active, R.string.answered, R.string.all),
                    selected = R.string.active,
                    onSelect = {},
                    label = { stringResource(it) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            },
            floatingActionButton = {
                FloatingActionButton(
                    modifier = Modifier.keepsFocus("dialog-add").focusRing(FloatingActionButtonDefaults.shape),
                    onClick = {},
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                }
            },
        ) { contentPadding ->
            LazyColumn(contentPadding = contentPadding) {
                items(12) {
                    CountRow(name = "Healing after knee surgery", onClick = {}, secondLine = "Sarah Mitchell")
                }
            }
        }
    }
}

@FormFactorPreviews
@Composable
private fun LoadingListPreview() = ListScaffoldPreview(ListContentState.Loading)

@FormFactorPreviews
@Composable
private fun EmptyListPreview() = ListScaffoldPreview(
    ListContentState.Empty(
        title = stringResource(R.string.no_active_prayers),
        description = stringResource(R.string.add_a_prayer_to_this_card),
        action = StateAction("Add Prayer") {},
    ),
)

@FormFactorPreviews
@Composable
private fun NoResultsListPreview() = ListScaffoldPreview(ListContentState.NoResults("peace"))

@FormFactorPreviews
@Composable
private fun ErrorListPreview() =
    ListScaffoldPreview(ListContentState.Error(stringResource(R.string.cant_load_prayers)) {})

@FormFactorPreviews
@Composable
private fun FilledListPreview() = ListScaffoldPreview(ListContentState.Content)
