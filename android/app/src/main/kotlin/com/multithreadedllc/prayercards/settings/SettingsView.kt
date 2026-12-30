package com.multithreadedllc.prayercards.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CollectionsMarkedRowShape
import com.multithreadedllc.prayercards.CountRow
import com.multithreadedllc.prayercards.DestinationSuite
import com.multithreadedllc.prayercards.DestinationTopBar
import com.multithreadedllc.prayercards.FoldLayout
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalFoldLayout
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ScrollToTopEffect
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.listPaneMetadata
import com.multithreadedllc.prayercards.rememberListDetailScene
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalTime

/**
 * Registers the Settings list apart from the other screens, so that a UI test can show it alone.
 * [defaultPage] shows in the other pane while no row was tapped.
 */
internal fun EntryProviderScope<NavKey>.settingsEntry(
    navigator: Navigator,
    appSettings: AppSettingsHeld? = null,
    defaultPage: @Composable () -> Unit = {},
) {
    val metadata = listPaneMetadata(AppTab.Settings) {
        SettingsPane(isList = false, inPane = true, content = defaultPage)
    }
    entry(AppTab.Settings, metadata = metadata) { SettingsView(navigator, appSettings = appSettings) }
}

private class SettingsRow(
    val route: SettingsRoute,
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
)

private val SettingsRows = listOf(
    SettingsRow(SettingsRoute.AppSettings, R.string.app_settings, R.drawable.ic_tune),
    SettingsRow(SettingsRoute.Collections, R.string.collections, R.drawable.ic_cards_stack),
    SettingsRow(SettingsRoute.Backup, R.string.backup_and_restore, R.drawable.ic_download),
    SettingsRow(SettingsRoute.Help, R.string.help, R.drawable.ic_help),
    SettingsRow(SettingsRoute.About, R.string.about, R.drawable.ic_info),
)

/** The first screen of the Settings destination. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsView(
    navigator: Navigator,
    modifier: Modifier = Modifier,
    appSettings: AppSettingsHeld? = null,
) {
    val list = rememberLazyListState()
    val topBar = rememberTopAppBarState()
    ScrollToTopEffect(navigator, AppTab.Settings) {
        list.scrollToItem(0)
        topBar.heightOffset = 0f
        topBar.contentOffset = 0f
    }
    val inTwoPanes = isInTwoPanes()
    val chosen = navigator.chosenSettingsPage.takeIf { inTwoPanes }
    SettingsContent(
        onOpen = { route ->
            // App Settings keeps its place while it shows beside the list, and otherwise opens at its top.
            if (route == SettingsRoute.AppSettings && chosen != route) appSettings?.showFromTop()
            navigator.openFromSettingsList(route)
        },
        modifier = modifier,
        chosen = chosen,
        list = list,
        topBarState = topBar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsContent(
    onOpen: (SettingsRoute) -> Unit,
    modifier: Modifier = Modifier,
    chosen: SettingsRoute? = null,
    list: LazyListState = rememberLazyListState(),
    topBarState: TopAppBarState = rememberTopAppBarState(),
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
    ListScaffold(
        state = ListContentState.Content,
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            DestinationTopBar(stringResource(R.string.settings), scrollBehavior)
        },
    ) { contentPadding ->
        LazyColumn(Modifier.fillMaxSize().indexCardWidth(), state = list, contentPadding = contentPadding) {
            items(SettingsRows, key = { it.title }) { row ->
                CountRow(
                    nameContent = { Text(stringResource(row.title)) },
                    onClick = { onOpen(row.route) },
                    leading = { Icon(painterResource(row.icon), contentDescription = null) },
                    isMarked = row.route == chosen,
                    markedShape = CollectionsMarkedRowShape,
                    role = Role.Button,
                )
            }
        }
    }
}

@FormFactorPreviews
@Composable
private fun SettingsListPreview() {
    PracticingPrayerTheme { SettingsContent(onOpen = {}) }
}

/** The list beside App Settings, where the window has the room. A foldable's is an upright fold. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@FormFactorPreviews
@Composable
private fun SettingsPanesPreview() {
    val size = currentWindowDpSize()
    val middle = size.width / 2
    val fold = FoldLayout.Fold(DpRect(middle, 0.dp, middle, size.height), runsTopToBottom = true, isHalfFolded = false)
        .takeIf { size.width >= 600.dp && size.width < 840.dp }
    val layout = FoldLayout.pick(size, fold)
    val defaultPage = @Composable {
        AppSettingsContent(
            settings = AppSettings(
                allowNotifications = true,
                reminderTime = LocalTime.of(9, 0),
                overdueDays = 30,
                landscapeMode = false,
            ),
            actions = AppSettingsActions(),
            showPrayerTime = false,
            showsNavigateUp = false,
        )
    }
    val metadata = listPaneMetadata(AppTab.Settings) {
        SettingsPane(isList = false, inPane = true, content = defaultPage)
    }
    val list = NavEntry<NavKey>(AppTab.Settings, metadata = metadata) {
        SettingsPane(isList = true) {
            SettingsContent(onOpen = {}, chosen = SettingsRoute.AppSettings.takeIf { isInTwoPanes() })
        }
    }
    PracticingPrayerTheme {
        CompositionLocalProvider(
            LocalFoldLayout provides layout.copy(arrangement = SettingsLayout.pick(layout)),
            // The renderer has no back dispatcher, which NavDisplay needs.
            LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
        ) {
            DestinationSuite(selected = AppTab.Settings, onSelect = {}) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    NavDisplay(
                        entries = listOf(list),
                        sceneStrategies = listOf(rememberListDetailScene(maxHeight)),
                        onBack = {},
                    )
                }
            }
        }
    }
}
