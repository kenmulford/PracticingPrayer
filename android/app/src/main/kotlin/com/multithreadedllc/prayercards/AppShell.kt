package com.multithreadedllc.prayercards

import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.DialogSceneStrategy
import androidx.navigation3.ui.NavDisplay
import com.multithreadedllc.prayercards.cards.cardDetailEntries
import com.multithreadedllc.prayercards.cards.cardEditorEntry
import com.multithreadedllc.prayercards.cards.cardsEntry
import com.multithreadedllc.prayercards.cards.collectionCardsEntry
import com.multithreadedllc.prayercards.collections.collectionEditorEntry
import com.multithreadedllc.prayercards.collections.collectionsEntry
import com.multithreadedllc.prayercards.home.homeEntry
import com.multithreadedllc.prayercards.home.homeListEntries
import com.multithreadedllc.prayercards.prayers.prayerDetailEntries
import com.multithreadedllc.prayercards.prayers.prayerEditorEntry
import com.multithreadedllc.prayercards.prayers.prayersEntry
import com.multithreadedllc.prayercards.prayers.quickAddEntry
import com.multithreadedllc.prayercards.settings.AboutView
import com.multithreadedllc.prayercards.settings.appSettingsEntry
import com.multithreadedllc.prayercards.settings.helpEntry
import com.multithreadedllc.prayercards.settings.settingsEntry
import com.multithreadedllc.prayercards.tags.tagEditorEntry
import com.multithreadedllc.prayercards.tags.tagPrayersEntries
import com.multithreadedllc.prayercards.tags.tagsEntry
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** Above this the labels of the navigation bar no longer fit on one line. */
private const val MAX_LABEL_FONT_SCALE = 1.3f

/** The window of an editor's dialog, which covers the screen. */
internal val EditorWindowProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

internal val EditorWindowMetadata = DialogSceneStrategy.dialog(EditorWindowProperties)

/** The app below the theme. */
@Composable
fun AppShell(services: AppServices, modifier: Modifier = Modifier) {
    val phase by services.phase.collectAsStateWithLifecycle()
    val databaseGeneration by services.databaseGeneration.collectAsStateWithLifecycle()
    AppShell(
        phase = phase,
        databaseGeneration = databaseGeneration,
        onTryAgain = { services.open() },
        modifier = modifier,
        entries = { navigator -> screenEntries(services, navigator) },
    )
}

/** The database's launch states, and the destinations once it is open. */
@Composable
fun AppShell(
    phase: AppServices.Phase,
    databaseGeneration: Int,
    onTryAgain: () -> Unit,
    modifier: Modifier = Modifier,
    entries: EntryProviderScope<NavKey>.(Navigator) -> Unit = {},
) {
    val navigator = rememberNavigator()
    LaunchedEffect(navigator, databaseGeneration) { navigator.onDatabaseGeneration(databaseGeneration) }
    Surface(modifier.fillMaxSize()) {
        when (phase) {
            AppServices.Phase.Opening -> OpeningState()
            AppServices.Phase.Failed -> FailedState(onTryAgain)
            AppServices.Phase.Open, AppServices.Phase.Restoring -> {
                Destinations(navigator, entries)
                if (phase == AppServices.Phase.Restoring) RestoringOverlay()
            }
        }
    }
}

/** Where each screen registers its keys, an editor's through [editorEntry]. */
private fun EntryProviderScope<NavKey>.screenEntries(services: AppServices, navigator: Navigator) {
    homeEntry(services, navigator)
    cardsEntry(services, navigator)
    prayersEntry(services, navigator)
    tagsEntry(services, navigator)
    collectionsEntry(services, navigator)
    settingsEntry(navigator)
    appSettingsEntry(services.preferences, navigator)
    prayerEditorEntry(navigator) { checkNotNull(services.database) }
    cardDetailEntries(services, navigator)
    helpEntry(navigator)
    collectionEditorEntry(services, navigator)
    tagEditorEntry(services, navigator)
    prayerDetailEntries({ checkNotNull(services.database) }, navigator)
    collectionCardsEntry(services, navigator)
    cardEditorEntry(services, navigator)
    tagPrayersEntries(services, navigator)
    homeListEntries(services, navigator)
    quickAddEntry(services, navigator)
    entry<SettingsRoute.About> { AboutView(services.diagnosticLog, onNavigateUp = navigator::goBack) }
}

/** Registers an editor, which covers the navigation bar in a full-screen dialog that the shell owns. */
internal inline fun <reified K : EditorRoute> EntryProviderScope<NavKey>.editorEntry(
    noinline content: @Composable (K) -> Unit,
) {
    entry<K>(metadata = EditorWindowMetadata) { key -> EditorWindow { content(key) } }
}

@Composable
internal fun EditorWindow(content: @Composable () -> Unit) {
    DialogSystemBars()
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
            content()
        }
    }
}

/** A dialog's window starts with light system bar icons, which would vanish into a light page. */
@Composable
private fun DialogSystemBars() {
    val view = LocalView.current
    val darkIcons = !isSystemInDarkTheme()
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkIcons
        }
    }
}

@Composable
private fun Destinations(
    navigator: Navigator,
    entries: EntryProviderScope<NavKey>.(Navigator) -> Unit,
) {
    val provider = remember(navigator, entries) {
        entryProvider<NavKey>(fallback = ::fallbackEntry) { entries(navigator) }
    }
    Scaffold(
        modifier = Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        bottomBar = { DestinationBar(selected = navigator.tab, onSelect = navigator::select) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { innerPadding ->
        NavDisplay(
            entries = rememberShellEntries(navigator, provider),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            sceneStrategies = listOf(remember { DialogSceneStrategy() }),
            onBack = navigator::goBack,
        )
    }
}

/** Home's screens under those of the destination that shows, each destination with its own saved state. */
@Composable
private fun rememberShellEntries(
    navigator: Navigator,
    provider: (NavKey) -> NavEntry<NavKey>,
): List<NavEntry<NavKey>> {
    val byDestination = AppTab.entries.associateWith { destination ->
        key(destination) {
            val keys = navigator.stack(destination).toList()
            val prefix = "${navigator.epoch}/$destination/"
            val entries = remember(keys, prefix, provider) {
                keys.map { navKey -> provider(navKey).withPrefix(navKey, prefix) }
            }
            rememberDecoratedNavEntries(
                entries = entries,
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
            )
        }
    }
    val home = byDestination.getValue(AppTab.Home)
    return if (navigator.tab == AppTab.Home) home else home + byDestination.getValue(navigator.tab)
}

// The same key can sit in two stacks, whose screens must not share their state.
private fun NavEntry<NavKey>.withPrefix(key: NavKey, prefix: String): NavEntry<NavKey> =
    NavEntry(key = key, contentKey = prefix + contentKey, metadata = metadata) { Content() }

private fun fallbackEntry(key: NavKey): NavEntry<NavKey> = when (key) {
    is AppTab -> NavEntry(key) { UntilRegistered(key.title) }
    is EditorRoute -> NavEntry(key, metadata = EditorWindowMetadata) { EditorWindow {} }
    else -> NavEntry(key) { Surface(Modifier.fillMaxSize()) {} }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UntilRegistered(@StringRes title: Int) {
    Surface(Modifier.fillMaxSize()) {
        Column {
            MediumTopAppBar(
                title = { Text(stringResource(title), style = MaterialTheme.typography.headlineMedium) },
            )
        }
    }
}

@Composable
private fun DestinationBar(selected: AppTab, onSelect: (AppTab) -> Unit) {
    ShortNavigationBar(modifier = Modifier.testTag("navigation-bar")) {
        AppTab.entries.forEach { destination ->
            ShortNavigationBarItem(
                selected = destination == selected,
                onClick = { onSelect(destination) },
                icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                label = { DestinationLabel(destination.label, destination == selected) },
                colors = ShortNavigationBarItemDefaults.colors(
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        }
    }
}

@Composable
private fun DestinationLabel(@StringRes label: Int, selected: Boolean) {
    val density = LocalDensity.current
    val capped = if (density.fontScale > MAX_LABEL_FONT_SCALE) {
        Density(density.density, MAX_LABEL_FONT_SCALE)
    } else {
        density
    }
    CompositionLocalProvider(LocalDensity provides capped) {
        Text(
            text = stringResource(label),
            fontWeight = if (selected) FontWeight.Bold else null,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** A launch state, centered, which scrolls where large text makes it taller than the screen. */
@Composable
private fun LaunchState(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
private fun OpeningState() {
    LaunchState { CircularProgressIndicator() }
}

@Composable
private fun FailedState(onTryAgain: () -> Unit) {
    LaunchState {
        Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
        Text(
            text = stringResource(R.string.cant_open_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onTryAgain, modifier = Modifier.heightIn(min = 56.dp)) {
            Text(stringResource(R.string.try_again))
        }
    }
}

// A window of its own, so that touch, TalkBack and system back all stop at it.
@Composable
private fun RestoringOverlay() {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        DialogSystemBars()
        RestoringState()
    }
}

@Composable
private fun RestoringState() {
    Surface(Modifier.fillMaxSize()) {
        LaunchState {
            CircularProgressIndicator()
            Text(
                text = stringResource(R.string.restoring_ellipsis),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun DestinationBarPreview() {
    PracticingPrayerTheme { DestinationBar(selected = AppTab.Home, onSelect = {}) }
}

@Composable
private fun LaunchPreview(content: @Composable () -> Unit) {
    PracticingPrayerTheme { Surface(Modifier.fillMaxSize(), content = content) }
}

@FormFactorPreviews
@Composable
private fun OpeningPreview() = LaunchPreview { OpeningState() }

@FormFactorPreviews
@Composable
private fun FailedPreview() = LaunchPreview { FailedState(onTryAgain = {}) }

@FormFactorPreviews
@Composable
private fun RestoringPreview() = LaunchPreview { RestoringState() }
