package com.multithreadedllc.prayercards.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PageScaffold
import com.multithreadedllc.prayercards.NamesPane
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.detailPaneMetadata
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** Registers the Help page apart from the other screens, so that a UI test can show it alone. */
internal fun EntryProviderScope<NavKey>.helpEntry(navigator: Navigator, onReplayTour: () -> Unit) {
    entry<SettingsRoute.Help>(metadata = detailPaneMetadata(AppTab.Settings)) { key ->
        HelpView(
            onReplayTour = onReplayTour,
            onNavigateUp = { navigator.goBack(key) },
            showsNavigateUp = !isInTwoPanes(),
        )
    }
}

private val OpenIdsSaver = listSaver<Set<Int>, Int>(save = { it.toList() }, restore = { it.toSet() })

@Composable
fun HelpView(
    onReplayTour: () -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    showsNavigateUp: Boolean = true,
) {
    // Saved with the page's navigation entry, so a page that was left starts closed again.
    var openIds by rememberSaveable(stateSaver = OpenIdsSaver) { mutableStateOf(emptySet<Int>()) }
    HelpContent(
        openIds = openIds,
        onToggle = { id -> openIds = if (id in openIds) openIds - id else openIds + id },
        onReplayTour = onReplayTour,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
        showsNavigateUp = showsNavigateUp,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HelpContent(
    openIds: Set<Int>,
    onToggle: (Int) -> Unit,
    onReplayTour: () -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    showsNavigateUp: Boolean = true,
) {
    NamesPane(stringResource(R.string.help))
    PageScaffold(
        modifier = modifier,
        snackbarHost = { AppSnackbarHost() },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.help)) },
                navigationIcon = {
                    if (showsNavigateUp) {
                        IconButton(onClick = onNavigateUp, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                            Icon(
                                painterResource(R.drawable.ic_arrow_back),
                                contentDescription = stringResource(R.string.navigate_up),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().indexCardWidth(),
            state = rememberLazyListState(),
            contentPadding = innerPadding,
        ) {
            item(key = "tour") {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.take_the_tour_again)) },
                    modifier = Modifier.focusRing(RectangleShape).clickable(role = Role.Button, onClick = onReplayTour),
                    leadingContent = {
                        Icon(painterResource(R.drawable.ic_contact_support), contentDescription = null)
                    },
                )
            }
            items(FaqItem.all, key = { it.id }) { item ->
                FaqRow(item, isOpen = item.id in openIds, onClick = { onToggle(item.id) })
            }
        }
    }
}

/** A question, which opens and closes on a tap, and its answer under it. */
@Composable
private fun FaqRow(item: FaqItem, isOpen: Boolean, onClick: () -> Unit) {
    val state = stringResource(if (isOpen) R.string.expanded else R.string.collapsed)
    Column {
        ListItem(
            headlineContent = { Text(stringResource(item.question)) },
            modifier = Modifier
                .focusRing(RectangleShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { stateDescription = state },
            trailingContent = {
                Icon(
                    painterResource(if (isOpen) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                    contentDescription = null,
                )
            },
        )
        AnimatedVisibility(visible = isOpen) {
            Text(
                text = stringResource(item.answer),
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun HelpPreview(openIds: Set<Int>) {
    PracticingPrayerTheme { HelpContent(openIds, onToggle = {}, onReplayTour = {}, onNavigateUp = {}) }
}

@FormFactorPreviews
@Composable
private fun HelpCollapsedPreview() = HelpPreview(openIds = emptySet())

@FormFactorPreviews
@Composable
private fun HelpOneOpenPreview() = HelpPreview(openIds = setOf(1))
