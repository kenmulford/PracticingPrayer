package com.multithreadedllc.prayercards.`import`

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.EditorScaffold
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.HighPriorityAnnouncementHost
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.collections.rememberAnnouncer
import com.multithreadedllc.prayercards.defaultAppSnackbar
import com.multithreadedllc.prayercards.editorEntry
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.prayerkit.`import`.ImportResolver
import com.multithreadedllc.prayercards.prayers.QuickAddContent
import com.multithreadedllc.prayercards.prayers.QuickAddEntry
import com.multithreadedllc.prayercards.prayers.QuickAddModel
import com.multithreadedllc.prayercards.prayers.QuickAddState
import com.multithreadedllc.prayercards.prayers.QuickAddTo
import com.multithreadedllc.prayercards.prayers.QuickAddView
import com.multithreadedllc.prayercards.prayers.SectionHeading
import com.multithreadedllc.prayercards.prayers.rememberSavedAnnouncer
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal sealed interface DraftRead {
    data object Reading : DraftRead

    data object Missing : DraftRead

    data class Found(val draft: ConfirmImportDraft) : DraftRead
}

/** Reads the draft [id] once, and holds it past a rotation. */
internal class ConfirmImportReader(drafts: ConfirmImportDrafts, id: String) : ViewModel() {
    val draft: StateFlow<DraftRead> =
        flow<DraftRead> { emit(drafts.read(id)?.let(DraftRead::Found) ?: DraftRead.Missing) }
            .stateIn(viewModelScope, SharingStarted.Lazily, DraftRead.Reading)
}

internal fun EntryProviderScope<NavKey>.confirmImportEntry(services: AppServices, navigator: Navigator) {
    editorEntry<EditorRoute.ConfirmImport> { key ->
        val reader = viewModel { ConfirmImportReader(services.importDrafts, key.draftId) }
        val read by reader.draft.collectAsStateWithLifecycle()
        val announceSaved = rememberSavedAnnouncer(isSpoken = true)
        val saved = viewModel { ConfirmImportSaved(announceSaved) }
        val close: () -> Unit = {
            // A save can end after the person closed the form, and its close then opens nothing.
            val isOpen = navigator.holds { it == key }
            services.importDrafts.close(key.draftId)
            // Only while the screen is on top, so that a second close never takes the screen under it.
            navigator.goBack(key)
            // In the same step as the close: after it, because no page opens over an editor, and before the
            // next shared item's form, which goes over the card.
            val card = saved.card
            if (isOpen && card != null && (!card.isHidden || services.confidential.isUnlocked.value)) {
                navigator.openSavedCard(card.cardId, card.collectionId)
            }
        }
        when (val current = read) {
            DraftRead.Reading -> ConfirmImportLoading(close)
            DraftRead.Missing -> LaunchedEffect(Unit) { navigator.goBack(key) }
            is DraftRead.Found -> ConfirmImport(services, current.draft, saved, close)
        }
    }
}

/**
 * What a save leaves for the close of its form, kept past a rotation. It says the saved message with [say]
 * once the form has left for good, because the announcer of the form's window would take the message with it.
 */
internal class ConfirmImportSaved(private val say: (savedCount: Int) -> Unit) : ViewModel() {
    var card: SavedImportCard? = null
    private var savedCount: Int? = null
    private var hasLeft = false

    fun announce(count: Int) {
        // The person can close the form while its save runs.
        if (hasLeft) say(count) else savedCount = count
    }

    override fun onCleared() {
        hasLeft = true
        val count = savedCount ?: return
        // Posted to a later turn of the main thread, by which the window is gone.
        MainScope().launch { say(count) }
    }
}

@Composable
private fun ConfirmImport(
    services: AppServices,
    draft: ConfirmImportDraft,
    saved: ConfirmImportSaved,
    onClose: () -> Unit,
) {
    val database = checkNotNull(services.database)
    val say = rememberAnnouncer()
    val form = viewModel {
        confirmImportForm(
            database = database,
            draft = draft,
            drafts = services.importDrafts,
            session = services.confidential,
            savedState = createSavedStateHandle(),
            announce = saved::announce,
            announceUnlock = { say(R.string.confidential_cards_unlocked) },
            onSaved = { saved.card = it },
        )
    }
    val model = viewModel {
        ConfirmImportModel(form, ImportResolver(database, services.importDrafts.dateFormatter()))
    }
    val state by form.state.collectAsStateWithLifecycle()
    val isChanged by remember(state, form) { derivedStateOf { state.isChanged(form.cardTitle.text) } }
    // The dialog would close an unchanged form itself and leave the draft behind.
    BackCloses(enabled = !isChanged, onClose = onClose)

    val snackbar = LocalAppSnackbar.current
    val addedName = stringResource(R.string.added_name)
    val returnedName = stringResource(R.string.returned_name)
    QuickAddView(
        database = database,
        session = services.confidential,
        title = stringResource(R.string.confirm_import),
        model = form,
        onClose = onClose,
        onRemovePrayer = { id -> removePrayer(id, form, returnedName) },
        extra = { shown ->
            alreadyOnCardItems(shown) { entry -> addBack(entry, model, addedName, snackbar) }
        },
    )
    // The dialog is a window of its own, which the announcer needs a host in.
    HighPriorityAnnouncementHost()
}

@Composable
private fun BackCloses(enabled: Boolean, onClose: () -> Unit) {
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = enabled,
        onBackCompleted = onClose,
    )
}

/** Puts [entry] back in the form and says so with [addedName], which takes the title. */
internal fun addBack(
    entry: QuickAddEntry,
    model: ConfirmImportModel,
    addedName: String,
    snackbar: AppSnackbar = defaultAppSnackbar,
    // The row leaves the list and TalkBack's focus moves, so the announcer speaks and the snackbar only shows.
    announce: (String) -> Unit = snackbar::showAndSpeak,
) {
    model.addBack(entry.id)
    announce(addedName.format(entry.title.text))
}

/** Deletes the prayer [id], and says so with [returnedName] when it went back to the ones set aside. */
internal fun removePrayer(
    id: Int,
    form: QuickAddModel,
    returnedName: String,
    // Nothing on screen names the return, so it is spoken with no snackbar.
    announce: (String) -> Unit = HighPriorityAnnouncement::post,
) {
    val returned = form.removePrayer(id) ?: return
    announce(returnedName.format(returned.title.text))
}

internal fun LazyListScope.alreadyOnCardItems(state: QuickAddState, onAdd: (QuickAddEntry) -> Unit) {
    // A card without a name yet has not been checked against the lock, so no title shows under it.
    val card = state.pickedCardTitle ?: return
    if (state.addTo != QuickAddTo.ExistingCard || state.isMatching || state.alreadyOnCard.isEmpty()) return
    if (state.entries.isEmpty()) {
        item(key = "everything-on-card") {
            Text(
                stringResource(R.string.everything_already_on_card, card),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
    item(key = "already-on-card") {
        SectionHeading(stringResource(R.string.already_on_this_card_count, state.alreadyOnCard.size))
    }
    items(state.alreadyOnCard, key = { "duplicate-${it.id}" }) { entry ->
        DuplicateRow(
            title = entry.title.text.toString(),
            enabled = !state.isSaving,
            onAdd = { onAdd(entry) },
        )
    }
    item(key = "wont-be-added") {
        Text(
            stringResource(R.string.wont_be_added),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun DuplicateRow(title: String, enabled: Boolean, onAdd: () -> Unit) {
    val spoken = stringResource(R.string.add_name, title)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.already_on_this_card),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        TextButton(
            onClick = onAdd,
            modifier = Modifier.semantics { contentDescription = spoken }.focusRing(CircleShape, 0.dp, TouchTargetMargin),
            enabled = enabled,
            colors = accentTextButtonColors(),
        ) {
            Text(stringResource(R.string.add), maxLines = 1)
        }
    }
}

/** What shows until the draft is read. */
@Composable
internal fun ConfirmImportLoading(onClose: () -> Unit) {
    BackCloses(enabled = true, onClose = onClose)
    EditorScaffold(
        title = stringResource(R.string.confirm_import),
        isChanged = false,
        saveEnabled = false,
        isSaving = false,
        onSave = {},
        onClose = onClose,
        scrolls = false,
        titleLines = 2,
    ) {
        AppProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
    }
}

@Composable
private fun ConfirmImportPreview(content: @Composable () -> Unit) {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
    ) {
        PracticingPrayerTheme(content = content)
    }
}

@Composable
private fun DuplicatesPreview(entries: List<QuickAddEntry>) = ConfirmImportPreview {
    QuickAddContent(
        title = stringResource(R.string.confirm_import),
        state = QuickAddState(
            addTo = QuickAddTo.ExistingCard,
            entries = entries,
            alreadyOnCard = listOf(
                QuickAddEntry(0, "Safe travel for Mom"),
                QuickAddEntry(1, "Unreached people groups of the world and the teams that serve among them"),
            ),
            startingEntries = emptyList(),
            pickedCardId = 1,
            pickedCardTitle = "Family",
        ),
        cardTitle = rememberTextFieldState(),
        onAddToChange = {},
        onCollectionChange = {},
        onPickCard = {},
        onAddPrayer = {},
        onRemovePrayer = {},
        onSave = {},
        onDismissSaveFailure = {},
        onDismissReadFailure = {},
        onClose = {},
        extra = { alreadyOnCardItems(it) {} },
    )
}

@FormFactorPreviews
@Composable
private fun ConfirmImportDuplicatesPreview() = DuplicatesPreview(listOf(QuickAddEntry(2, "Dad's new job")))

@FormFactorPreviews
@Composable
private fun ConfirmImportAllOnCardPreview() = DuplicatesPreview(emptyList())

@FormFactorPreviews
@Composable
private fun ConfirmImportLoadingPreview() = ConfirmImportPreview { ConfirmImportLoading(onClose = {}) }
