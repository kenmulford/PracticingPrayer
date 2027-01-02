package com.multithreadedllc.prayercards

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.material3.adaptive.layout.AdaptStrategy
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldDefaults
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.LocalListDetailSceneScope
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.window.core.layout.WindowSizeClass
import com.multithreadedllc.prayercards.cards.cardsPanes
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** The list's width beside the other pane, where no upright fold sets it. */
internal val ListPaneWidth = 400.dp

// Stacked panes meet at the middle of a level fold, and each keeps 20 dp from it.
private val FoldSpacer = 40.dp

// The preferred width of every other pane. Under what the list leaves, so that the pane takes the rest and the
// list is never scaled down to make room for it.
private val RestOfWidth = 1.dp

/** The space each side of a marked row, which the row takes off its own side padding. */
internal val MarkedRowMargin = 8.dp

internal val MarkedRowShape = RoundedCornerShape(20.dp)

/** What the two panes take from the window: the library's directive, and what keeps it on a level fold. */
internal data class PaneLayout(val directive: PaneScaffoldDirective, val bottomPadding: Dp = 0.dp)

/**
 * The panes of [layout] in an area [areaHeight] high that starts at the window's top, as the screens beside the
 * rail or over the bar do.
 */
internal fun paneLayout(layout: FoldLayout, areaHeight: Dp, density: Density): PaneLayout {
    val fold = layout.fold
    return when (layout.arrangement) {
        FoldLayout.Arrangement.OneColumn -> PaneLayout(directive(columns = 1, rows = 1))
        FoldLayout.Arrangement.TwoColumns -> {
            val upright = fold?.takeIf { it.runsTopToBottom }
            val excluded = listOfNotNull(upright?.let { with(density) { it.bounds.toRect() } })
            PaneLayout(directive(columns = 2, rows = 1, excluded = excluded))
        }
        FoldLayout.Arrangement.SplitAboveAndBelow -> {
            val bounds = checkNotNull(fold).bounds
            val middle = (bounds.top + bounds.bottom) / 2
            // The library gives the lower pane half the area at most, so a fold above the middle of the area
            // takes off the area's bottom until the fold is centered.
            val padding = (areaHeight - middle * 2).coerceAtLeast(0.dp)
            val lower = (areaHeight - padding - middle - FoldSpacer / 2).coerceAtLeast(1.dp)
            PaneLayout(directive(columns = 1, rows = 2, lowerHeight = lower), bottomPadding = padding)
        }
    }
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private fun directive(
    columns: Int,
    rows: Int,
    lowerHeight: Dp = RestOfWidth,
    excluded: List<Rect> = emptyList(),
) = PaneScaffoldDirective(
    maxHorizontalPartitions = columns,
    horizontalPartitionSpacerSize = 0.dp,
    maxVerticalPartitions = rows,
    verticalPartitionSpacerSize = if (rows > 1) FoldSpacer else 0.dp,
    defaultPanePreferredWidth = RestOfWidth,
    defaultPanePreferredHeight = lowerHeight,
    excludedBounds = excluded,
    // The library focuses the pane a row opened, which in touch puts the cursor in its first field and raises
    // the keyboard unasked.
    shouldAutoFocusCurrentDestination = false,
)

// Where there is room for one column only, what the list opens goes under the list.
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private val AdaptStrategies = ListDetailPaneScaffoldDefaults.adaptStrategies(
    detailPaneAdaptStrategy = AdaptStrategy.Reflow(reflowUnder = ListDetailPaneScaffoldRole.List),
)

/**
 * The scene of a list beside what its rows open, for a `NavDisplay` whose area is [areaHeight] high. The list's
 * entry takes [listPaneMetadata] and the entries of the other pane [detailPaneMetadata], with the same scene
 * key. With one pane it makes no scene, so the top page fills the window.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun <T : Any> rememberListDetailScene(areaHeight: Dp): SceneStrategy<T> {
    val panes = paneLayout(LocalFoldLayout.current, areaHeight, LocalDensity.current)
    // The default goes back past every page that the other pane's page opened.
    val strategy = rememberPanesStrategy<T>(panes, BackNavigationBehavior.PopLatest)
    // No page of the list changes what the panes show, so this goes back past them all, and NavDisplay
    // previews the screen under them.
    val leaving = rememberPanesStrategy<T>(panes, BackNavigationBehavior.PopUntilScaffoldValueChange)
    return remember(strategy, leaving, panes) {
        SceneStrategy<T> { entries ->
            val chosen = if (entries.last().metadata[BACK_LEAVES_PANES] == null) strategy else leaving
            with(chosen) { calculateScene(entries) }?.let {
                PaddedScene(it, panes.bottomPadding, panes.directive.defaultPanePreferredHeight)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun <T : Any> rememberPanesStrategy(panes: PaneLayout, back: BackNavigationBehavior) =
    rememberListDetailSceneStrategy<T>(
        shouldHandleSinglePaneLayout = panes.directive.maxVerticalPartitions > 1,
        backNavigationBehavior = back,
        directive = panes.directive,
        adaptStrategies = AdaptStrategies,
    )

private const val BACK_LEAVES_PANES = "back-leaves-panes"

/** The metadata of a top entry from which system back leaves the list's page and this one together. */
internal val BackLeavesPanesMetadata: Map<String, Any> = mapOf(BACK_LEAVES_PANES to true)

// Whether the lower pane of two above and below a level fold is to show above it, which the pane says and its
// scene reads.
private val LocalLowerPaneRaised = staticCompositionLocalOf<MutableState<Boolean>?> { null }

/**
 * [content], which ends with a lower pane [lowerHeight] high, moved up while that pane is raised, until the pane
 * starts where the content did. It is moved and not composed again, so that its field keeps focus and text.
 */
@Composable
private fun RaisesLowerPane(lowerHeight: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val isRaised = remember { mutableStateOf(false) }
    Box(
        modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                val up = if (isRaised.value) placeable.height - lowerHeight.roundToPx() else 0
                placeable.place(0, -up)
            }
        },
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalLowerPaneRaised provides isRaised, content = content)
    }
}

private class PaddedScene<T : Any>(private val scene: Scene<T>, private val bottom: Dp, private val lowerHeight: Dp) :
    Scene<T> by scene {
    override val content: @Composable () -> Unit = {
        RaisesLowerPane(lowerHeight, Modifier.padding(bottom = bottom)) { scene.content() }
    }

    override fun equals(other: Any?): Boolean =
        other is PaddedScene<*> && other.scene == scene && other.bottom == bottom && other.lowerHeight == lowerHeight

    override fun hashCode(): Int = listOf(scene, bottom, lowerHeight).hashCode()
}

/** The metadata of the list's entry. [placeholder] fills the other pane while no row's page is open. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal fun listPaneMetadata(sceneKey: Any, placeholder: @Composable () -> Unit = {}): Map<String, Any> =
    ListDetailSceneStrategy.listPane(sceneKey) { DetailPaneContent(content = placeholder) } +
        ListDetailSceneStrategy.preferredPaneSize(width = ListPaneWidth)

/** The metadata of an entry that the other pane shows. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal fun detailPaneMetadata(sceneKey: Any): Map<String, Any> = ListDetailSceneStrategy.detailPane(sceneKey)

/**
 * [entries] in the list-detail scene beside the destinations of [tab], for a preview of any size. A window of
 * medium width is taken for a foldable's, with an upright fold at its middle. [arrange] is for a destination
 * that takes another arrangement than the window's.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun ListDetailPreview(
    tab: AppTab,
    entries: List<NavEntry<NavKey>>,
    arrange: (FoldLayout) -> FoldLayout.Arrangement = FoldLayout::arrangement,
) {
    val size = currentWindowDpSize()
    val middle = size.width / 2
    val fold = FoldLayout.Fold(DpRect(middle, 0.dp, middle, size.height), runsTopToBottom = true, isHalfFolded = false)
        .takeIf {
            size.width >= WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp &&
                size.width < WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND.dp
        }
    val layout = FoldLayout.pick(size, fold)
    PracticingPrayerTheme {
        CompositionLocalProvider(
            LocalFoldLayout provides layout.copy(arrangement = arrange(layout)),
            // The renderer has no back dispatcher, which NavDisplay needs.
            LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
        ) {
            DestinationSuite(selected = tab, onSelect = {}) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    NavDisplay(
                        entries = entries,
                        sceneStrategies = listOf(rememberListDetailScene(maxHeight)),
                        onBack = {},
                    )
                }
            }
        }
    }
}

// The entry's own key, from which the scene above and below a level fold finds the page of each half.
private const val CARDS_KEY = "cards-key"

private val LocalIsInCardsSplit = staticCompositionLocalOf { false }

/** The metadata of an entry of Cards where the two panes are above and below a level fold. */
internal fun cardsSplitMetadata(key: NavKey): Map<String, Any> = mapOf(CARDS_KEY to key)

/**
 * The scene of Cards above and below a level fold, for a `NavDisplay` whose area is [areaHeight] high and whose
 * Cards entries take [cardsSplitMetadata]. The list-detail scene would put what its list opens under the list,
 * and here the open collection is over Collections and over the card opened from it. [placeholder] stands for
 * the upper half while no collection is open.
 */
@Composable
internal fun <T : Any> rememberCardsSplitScene(
    areaHeight: Dp,
    placeholder: @Composable () -> Unit,
): SceneStrategy<T> {
    val layout = LocalFoldLayout.current
    val panes = paneLayout(layout, areaHeight, LocalDensity.current)
    val isSplit = layout.arrangement == FoldLayout.Arrangement.SplitAboveAndBelow
    val latestPlaceholder by rememberUpdatedState(placeholder)
    return remember(isSplit, panes) {
        SceneStrategy<T> { entries ->
            if (!isSplit || entries.last().metadata[CARDS_KEY] == null) return@SceneStrategy null
            val keys = entries.mapNotNull { it.metadata[CARDS_KEY] as? NavKey }
            val pages = checkNotNull(cardsPanes(keys, FoldLayout.Arrangement.SplitAboveAndBelow))
            fun entryOf(key: NavKey) = entries.last { it.metadata[CARDS_KEY] == key }
            CardsSplitScene(
                upper = pages.first?.let(::entryOf),
                lower = entryOf(checkNotNull(pages.second)),
                previousEntries = entries.dropLast(if (entries.last().metadata[BACK_LEAVES_PANES] == null) 1 else 2),
                bottom = panes.bottomPadding,
                lowerHeight = panes.directive.defaultPanePreferredHeight,
                placeholder = { latestPlaceholder() },
            )
        }
    }
}

private class CardsSplitScene<T : Any>(
    private val upper: NavEntry<T>?,
    private val lower: NavEntry<T>,
    override val previousEntries: List<NavEntry<T>>,
    private val bottom: Dp,
    private val lowerHeight: Dp,
    private val placeholder: @Composable () -> Unit,
) : Scene<T> {
    override val key: Any = AppTab.Cards

    override val entries: List<NavEntry<T>> = listOfNotNull(upper, lower)

    override val content: @Composable () -> Unit = {
        CompositionLocalProvider(LocalIsInCardsSplit provides true) {
            // The lower pane's height comes from the area and the fold alone, so the keyboard covers that pane
            // unless it is moved up.
            RaisesLowerPane(lowerHeight, Modifier.fillMaxSize().padding(bottom = bottom)) {
                Column {
                    Box(Modifier.weight(1f).fillMaxWidth(), propagateMinConstraints = true) {
                        if (upper == null) {
                            ListPaneContent { placeholder() }
                        } else {
                            key(upper.contentKey) { upper.Content() }
                        }
                    }
                    Spacer(Modifier.height(FoldSpacer))
                    Box(Modifier.height(lowerHeight).fillMaxWidth(), propagateMinConstraints = true) {
                        key(lower.contentKey) { lower.Content() }
                    }
                }
            }
        }
    }

    override fun equals(other: Any?): Boolean = other is CardsSplitScene<*> &&
        other.upper == upper && other.lower == lower &&
        other.previousEntries == previousEntries && other.bottom == bottom && other.lowerHeight == lowerHeight

    override fun hashCode(): Int = listOf(upper, lower, previousEntries, bottom, lowerHeight).hashCode()
}

/** Whether this screen is one of two panes. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun isInTwoPanes(): Boolean = LocalListDetailSceneScope.current != null || LocalIsInCardsSplit.current

// The pane title of the page, which [NamesPane] sets.
private val LocalPaneName = staticCompositionLocalOf<MutableState<String?>?> { null }

/**
 * A page under the test tag [tag]. While it is the [isOpened] page of two panes, a screen reader says the name
 * that it gives to [NamesPane] as the pane's title, and leaves its own focus where it is.
 */
@Composable
internal fun Page(tag: String, isOpened: Boolean, content: @Composable () -> Unit) {
    val name = remember { mutableStateOf<String?>(null) }
    val title = name.value.takeIf { isOpened && isInTwoPanes() }
    Box(
        Modifier.semantics {
            testTag = tag
            if (title != null) paneTitle = title
        },
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalPaneName provides name, content = content)
    }
}

/** Gives the [Page] around this content the [name] that it shows, or none while it has nothing to show. */
@Composable
internal fun NamesPane(name: String?) {
    val title = LocalPaneName.current ?: return
    DisposableEffect(title, name) {
        title.value = name
        onDispose { title.value = null }
    }
}

/** [content] as the list's pane, with the divider that it has at its end where no upright fold parts the panes. */
@Composable
internal fun ListPaneContent(content: @Composable () -> Unit) {
    val layout = LocalFoldLayout.current
    val inPane = isInTwoPanes()
    val isStacked = layout.arrangement == FoldLayout.Arrangement.SplitAboveAndBelow
    val shared = sharedEdge(inPane, if (isStacked) WindowInsetsSides.Bottom else WindowInsetsSides.End)
    // A group of its own, so that focus and a screen reader go through one pane before the other.
    Row(Modifier.fillMaxSize().consumeWindowInsets(shared).focusGroup().semantics { isTraversalGroup = true }) {
        Box(Modifier.weight(1f).fillMaxHeight(), propagateMinConstraints = true) { content() }
        if (inPane && !isStacked && layout.fold?.runsTopToBottom != true) VerticalDivider()
    }
}

/** [content] as a page of the pane beside the list's, or as a screen of its own with one pane. */
@Composable
internal fun DetailPaneContent(content: @Composable () -> Unit) {
    val inPane = isInTwoPanes()
    val isStacked = LocalFoldLayout.current.arrangement == FoldLayout.Arrangement.SplitAboveAndBelow
    var hasFocus by remember { mutableStateOf(false) }
    val isKeyboardUp = isKeyboardUp()
    // Half of a table holds little more than a top bar above the on-screen keyboard, so the lower pane shows
    // above the fold while it is typed in. A dialog's field raises the keyboard too, and takes the window's focus.
    val isRaised = inPane && isStacked && hasFocus && isKeyboardUp && LocalWindowInfo.current.isWindowFocused
    val raised = LocalLowerPaneRaised.current
    if (isRaised && raised != null) {
        DisposableEffect(raised) {
            raised.value = true
            onDispose { raised.value = false }
        }
    }
    val shared = sharedEdge(
        inPane,
        when {
            !isStacked -> WindowInsetsSides.Start
            // Raised, the pane starts at the window's top and its lower edge is the one at the fold.
            isRaised -> WindowInsetsSides.Bottom
            else -> WindowInsetsSides.Top
        },
    )
    Box(
        Modifier.fillMaxSize()
            .onFocusChanged { hasFocus = it.hasFocus }
            .consumeWindowInsets(shared)
            .focusGroup()
            .semantics { isTraversalGroup = true },
        propagateMinConstraints = true,
    ) {
        content()
    }
}

@Composable
private fun isKeyboardUp(): Boolean {
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    // Derived, so that the frames of the keyboard's slide compose nothing again.
    val isUp by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    return isUp
}

// The insets of the edge that a pane shares with the other one, which nothing in it pads for.
@Composable
private fun sharedEdge(inPane: Boolean, side: WindowInsetsSides): WindowInsets =
    if (inPane) WindowInsets.safeDrawing.only(side) else WindowInsets(0, 0, 0, 0)

/** The other pane while no row's page is open: [title] under [icon], or nothing without [isShown]. */
@Composable
internal fun PanePlaceholder(title: String, @DrawableRes icon: Int, isShown: Boolean) {
    Surface(Modifier.fillMaxSize()) {
        if (isShown) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            }
        }
    }
}

/** What the two panes of one destination tell each other. */
@Stable
internal class PaneLink {
    /** Whether the list shows any row, which the empty pane beside it follows. */
    var listHasRows by mutableStateOf(false)

    /** Rises after each write, so that the pages of both panes read again. */
    var revision by mutableIntStateOf(0)
        private set

    fun wrote() {
        revision++
    }
}

/** Calls [reload] when [revision] rises while the page shows. A page reads for itself as it first shows. */
@Composable
internal fun ReloadOnWrite(revision: Int, reload: () -> Unit) {
    var read by remember { mutableIntStateOf(revision) }
    val latest by rememberUpdatedState(reload)
    LaunchedEffect(revision) {
        if (revision != read) {
            read = revision
            latest()
        }
    }
}

/**
 * What marks the row whose page the other pane shows, when [isMarked]: a fill, an outline [outline] wide, and
 * the selected state. The row takes [MarkedRowMargin] off its own side padding.
 */
@Composable
internal fun markedRow(isMarked: Boolean, outline: Dp, shape: Shape = MarkedRowShape): Modifier {
    if (!isMarked) return Modifier
    return Modifier
        .padding(horizontal = MarkedRowMargin)
        .clip(shape)
        .background(MaterialTheme.colorScheme.secondaryContainer)
        .chosenOutline(outline, shape)
        .semantics { selected = true }
}
