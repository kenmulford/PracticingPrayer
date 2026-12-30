package com.multithreadedllc.prayercards.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ScrollToTopEffect
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** Registers the Settings list apart from the other screens, so that a UI test can show it alone. */
internal fun EntryProviderScope<NavKey>.settingsEntry(navigator: Navigator) {
    entry(AppTab.Settings) { SettingsView(navigator) }
}

private class SettingsRow(
    val route: SettingsRoute,
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
)

private val SettingsRows = listOf(
    SettingsRow(SettingsRoute.AppSettings, R.string.app_settings, R.drawable.ic_tune),
    SettingsRow(SettingsRoute.Collections, R.string.collections, R.drawable.ic_cards_stack),
    SettingsRow(SettingsRoute.Help, R.string.help, R.drawable.ic_help),
    SettingsRow(SettingsRoute.About, R.string.about, R.drawable.ic_info),
)

/** The first screen of the Settings destination. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsView(navigator: Navigator, modifier: Modifier = Modifier) {
    val list = rememberLazyListState()
    val topBar = rememberTopAppBarState()
    ScrollToTopEffect(navigator, AppTab.Settings) {
        list.scrollToItem(0)
        topBar.heightOffset = 0f
        topBar.contentOffset = 0f
    }
    SettingsContent(onOpen = navigator::open, modifier = modifier, list = list, topBarState = topBar)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsContent(
    onOpen: (SettingsRoute) -> Unit,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
    topBarState: TopAppBarState = rememberTopAppBarState(),
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
    ListScaffold(
        state = ListContentState.Content,
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            val typography = MaterialTheme.typography
            // Material draws this bar's open title in headline small, and the design has headline medium.
            MaterialTheme(typography = typography.copy(headlineSmall = typography.headlineMedium)) {
                MediumTopAppBar(
                    title = { Text(stringResource(R.string.settings)) },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { contentPadding ->
        // The width limit is the list's, because TalkBack's bounds of a ListItem ignore its modifier's.
        LazyColumn(Modifier.fillMaxSize().indexCardWidth(), state = list, contentPadding = contentPadding) {
            items(SettingsRows, key = { it.title }) { row ->
                ListItem(
                    headlineContent = { Text(stringResource(row.title)) },
                    modifier = Modifier.clickable(role = Role.Button) { onOpen(row.route) },
                    leadingContent = { Icon(painterResource(row.icon), contentDescription = null) },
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
