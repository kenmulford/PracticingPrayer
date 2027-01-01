package com.multithreadedllc.prayercards.prayertime

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.multithreadedllc.prayercards.BoundOverlayWindow
import com.multithreadedllc.prayercards.EditorWindowProperties
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.ui.AppModalBottomSheet
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import kotlinx.coroutines.launch

/** The sheet or screen that Home's Prayer Time button has open. */
internal enum class PrayerTimeSheet {
    /** The list of what to pray. */
    Choice,

    /** The screen where a person checks the cards to pray. */
    ChooseCards,

    /** By Tags. */
    Tags,

    /** By Collection. */
    Collection,
}

/** What By Tags and By Collection show, and what a person does on them. */
internal data class PrayerTimeScreens(
    val tags: ScopeLoad<List<PrayerTimeOption>> = ScopeLoad.Loading,
    val collections: ScopeLoad<List<PrayerTimeOption>> = ScopeLoad.Loading,
    val selectedTagIds: Set<Long> = emptySet(),
    val selectedCollectionId: Long? = null,
    val onToggleTag: (Long) -> Unit = {},
    val onChooseCollection: (Long) -> Unit = {},
    val onRetry: (PrayerTimeSheet) -> Unit = {},
)

/** Home's Prayer Time button. */
@Composable
internal fun PrayerTimeButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).keepsFocus("prayer-time").focusRing(CircleShape)) {
        Icon(painterResource(R.drawable.ic_folded_hands), contentDescription = null, Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.prayer_time), textAlign = TextAlign.Center, style = ButtonTextStyle)
    }
}

/**
 * The sheet, the screens and the dialog of the Prayer Time button, which take no place on the page. The
 * caller holds which of them shows. [onDismissSheet] closes the sheet and a screen alike, and
 * [eligibleCards] blocks.
 */
@Composable
internal fun PrayerTimeLauncherContent(
    sheet: PrayerTimeSheet?,
    failure: PrayerTimeFailure?,
    onStart: (PrayerTimeScope) -> Unit,
    onChooseCards: () -> Unit,
    eligibleCards: (search: String) -> List<PrayerTimeSection>,
    onDismissSheet: () -> Unit,
    onDismissFailure: () -> Unit,
    rows: PrayerTimeRows = PrayerTimeRows(),
    onOpen: (PrayerTimeSheet) -> Unit = {},
    screens: PrayerTimeScreens = PrayerTimeScreens(),
) {
    when (sheet) {
        PrayerTimeSheet.Choice -> PrayerTimeChoiceSheet(rows, onStart, onChooseCards, onOpen, onDismissSheet)
        PrayerTimeSheet.ChooseCards -> ChooseCardsSheet(
            eligibleCards = eligibleCards,
            onStart = { onStart(PrayerTimeScope.Cards(it)) },
            onDismiss = onDismissSheet,
        )
        PrayerTimeSheet.Tags -> {
            // Above the dialog, so that a restored position waits there for the list.
            val list = rememberLazyListState()
            ScopeDialog(onDismissSheet) {
                ChooseTagsSheet(
                    state = screens.tags,
                    selected = screens.selectedTagIds,
                    onToggle = screens.onToggleTag,
                    onRetry = { screens.onRetry(PrayerTimeSheet.Tags) },
                    onStart = { onStart(PrayerTimeScope.Tags(screens.selectedTagIds)) },
                    onClose = onDismissSheet,
                    list = list,
                )
            }
        }
        PrayerTimeSheet.Collection -> {
            val list = rememberLazyListState()
            ScopeDialog(onDismissSheet) {
                ChooseCollectionSheet(
                    state = screens.collections,
                    selected = screens.selectedCollectionId,
                    onChoose = screens.onChooseCollection,
                    onRetry = { screens.onRetry(PrayerTimeSheet.Collection) },
                    onStart = { screens.selectedCollectionId?.let { onStart(PrayerTimeScope.Collection(it)) } },
                    onClose = onDismissSheet,
                    list = list,
                )
            }
        }
        null -> Unit
    }
    failure?.let {
        CollectionErrorDialog(
            title = stringResource(R.string.couldnt_start_prayer_time),
            message = when (it) {
                is PrayerTimeFailure.NothingToPray -> stringResource(R.string.no_active_prayers_to_pray)
                is PrayerTimeFailure.ReadFailed -> it.message
            },
            onDismiss = onDismissFailure,
        )
    }
}

/** The full-screen window of By Tags and By Collection. */
@Composable
private fun ScopeDialog(onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = EditorWindowProperties) {
        content()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrayerTimeChoiceSheet(
    rows: PrayerTimeRows,
    onStart: (PrayerTimeScope) -> Unit,
    onChooseCards: () -> Unit,
    onOpen: (PrayerTimeSheet) -> Unit,
    onDismiss: () -> Unit,
) {
    // With a half-open step, one back or one swipe would stop there and not close the sheet.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    // Gone before the choice is made, so that no dialog of the choice opens under the sheet.
    fun hideThen(choose: () -> Unit) {
        coroutineScope.launch { sheetState.hide() }.invokeOnCompletion {
            if (!sheetState.isVisible) choose()
        }
    }
    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        BoundOverlayWindow()
        PrayerTimeChoices(
            rows = rows,
            onStart = { chosen -> hideThen { onStart(chosen) } },
            onChooseCards = { hideThen(onChooseCards) },
            onOpen = { screen -> hideThen { onOpen(screen) } },
        )
    }
}

/** The inside of the sheet, apart so that a preview can draw it, which has no window for a sheet. */
@Composable
private fun PrayerTimeChoices(
    rows: PrayerTimeRows,
    onStart: (PrayerTimeScope) -> Unit,
    onChooseCards: () -> Unit,
    onOpen: (PrayerTimeSheet) -> Unit,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(
            stringResource(R.string.prayer_time),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .semantics { heading() },
        )
        ChoiceRow(R.string.all_prayers, R.drawable.ic_folded_hands) { onStart(PrayerTimeScope.All) }
        ChoiceRow(R.string.choose_cards_ellipsis, R.drawable.ic_cards_stack, onChooseCards)
        if (rows.byTags) {
            ChoiceRow(R.string.by_tags_ellipsis, R.drawable.ic_sell) { onOpen(PrayerTimeSheet.Tags) }
        }
        if (rows.byCollection) {
            ChoiceRow(R.string.by_collection_ellipsis, R.drawable.ic_archive) {
                onOpen(PrayerTimeSheet.Collection)
            }
        }
    }
}

@Composable
private fun ChoiceRow(@StringRes label: Int, @DrawableRes icon: Int, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        modifier = Modifier.focusRing(RectangleShape).clickable(role = Role.Button, onClick = onClick),
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        // The sheet's own color shows through.
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun ChoicesPreview(rows: PrayerTimeRows) = PreviewPage {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        PrayerTimeChoices(rows, onStart = {}, onChooseCards = {}, onOpen = {})
    }
}

@FormFactorPreviews
@Composable
private fun PrayerTimeChoicesPreview() = ChoicesPreview(PrayerTimeRows(byTags = true, byCollection = true))

@FormFactorPreviews
@Composable
private fun NoScopeRowsPreview() = ChoicesPreview(PrayerTimeRows())

@FormFactorPreviews
@Composable
private fun NothingToPrayPreview() = PracticingPrayerTheme {
    // The page is drawn too, because a preview of a dialog alone has no size to render.
    Surface(Modifier.fillMaxSize()) {
        PrayerTimeLauncherContent(
            sheet = null,
            failure = PrayerTimeFailure.NothingToPray,
            onStart = {},
            onChooseCards = {},
            eligibleCards = { emptyList() },
            onDismissSheet = {},
            onDismissFailure = {},
        )
    }
}
