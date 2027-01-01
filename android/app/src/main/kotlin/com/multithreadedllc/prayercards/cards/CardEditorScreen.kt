package com.multithreadedllc.prayercards.cards

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DeleteButton
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.EditorScaffold
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SegmentButtons
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.TitleField
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.collections.rememberAnnouncer
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.confidential.ProtectedSavedState
import com.multithreadedllc.prayercards.editorEntry
import com.multithreadedllc.prayercards.fieldLabelPosition
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** Registers the card editor apart from the other screens, so that a UI test can show it alone. */
internal fun EntryProviderScope<NavKey>.cardEditorEntry(services: AppServices, navigator: Navigator) {
    editorEntry<EditorRoute.CardEditor> { key ->
        CardEditorScreen(
            services = services,
            cardId = key.cardId,
            collectionId = key.collectionId,
            onClose = { closesCardPage -> navigator.closeCardEditor(key, closesCardPage) },
        )
    }
}

private fun Navigator.closeCardEditor(key: EditorRoute.CardEditor, closesCardPage: Boolean) {
    // Only while the editor is on top, so that a second close never takes the screen under it.
    if (stack(tab).lastOrNull() != key) return
    goBack()
    val cardId = key.cardId ?: return
    if (closesCardPage && stack(tab).lastOrNull()?.showsCard(cardId) == true) goBack()
}

// Each destination has its own key for a card's page.
private fun NavKey.showsCard(id: Long): Boolean = this == HomeRoute.Card(id) || this == CardsRoute.Card(id) ||
    this == PrayersRoute.Card(id) || this == TagsRoute.Card(id)

@Composable
private fun CardEditorScreen(
    services: AppServices,
    cardId: Long?,
    collectionId: Long?,
    onClose: (closesCardPage: Boolean) -> Unit,
) {
    val announce = rememberAnnouncer()
    val model = viewModel {
        CardEditorModel(
            cardId = cardId,
            collectionId = collectionId,
            store = DatabaseCardEditorStore(checkNotNull(services.database), services.preferences),
            savedState = createSavedStateHandle(),
            announce = announce,
            reconcileReminders = { services.reconcileReminders() },
            session = services.confidential,
            hidesCard = { ProtectedContent(services).hidesCard(it) },
        )
    }
    val state by model.state.collectAsStateWithLifecycle()

    LaunchedEffect(model) { model.load() }
    LaunchedEffect(state.end) { state.end?.let { onClose(it.closesCardPage) } }

    ProtectedSavedState(isProtected = { model.isProtected }) {
        CardEditorContent(
            state = state,
            title = model.title,
            onCollectionChange = model::chooseCollection,
            onProtectionChange = model::chooseProtection,
            onSave = model::save,
            onSaveAndAddAnother = model::saveAndAddAnother,
            onArchive = model::archive,
            onUnarchive = model::unarchive,
            onDelete = model::delete,
            onDismissFailure = model::dismissFailure,
            onClose = { onClose(false) },
        )
    }
}

/** What the card editor shows. */
@Composable
internal fun CardEditorContent(
    state: CardEditorState,
    title: TextFieldState,
    onCollectionChange: (Long) -> Unit,
    onProtectionChange: (CardProtectionMode) -> Unit,
    onSave: () -> Unit,
    onSaveAndAddAnother: () -> Unit,
    onArchive: () -> Unit,
    onUnarchive: () -> Unit,
    onDelete: () -> Unit,
    onDismissFailure: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canSave by remember(state, title) { derivedStateOf { state.canSave(title.text) } }
    val isChanged by remember(state, title) { derivedStateOf { state.isChanged(title.text) } }
    var isAskingDelete by rememberSaveable { mutableStateOf(false) }

    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.new_card else R.string.edit_card),
        isChanged = isChanged,
        saveEnabled = canSave,
        isSaving = state.isBusy,
        onSave = onSave,
        onClose = onClose,
        modifier = modifier,
        snackbarHost = { AppSnackbarHost() },
        titleLines = if (isLargeText()) 2 else 1,
    ) {
        if (state.phase == CardEditorPhase.Loading) {
            AppProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(top = 32.dp))
        } else {
            val labelPosition = fieldLabelPosition()
            TitleField(
                title = title,
                takesCursor = state.isNew,
                clearings = state.clearings,
                imeAction = ImeAction.Done,
                labelPosition = labelPosition,
            )
            CollectionField(
                choices = collectionChoices(state),
                selectedId = state.boxId.takeIf { state.phase == CardEditorPhase.Ready },
                onSelect = onCollectionChange,
                labelPosition = labelPosition,
            )
            // Not for a card that could not be read, whose setting is unknown.
            if (state.phase == CardEditorPhase.Ready) ProtectionField(state.protection, onProtectionChange)
            if (state.isNew) {
                SecondaryButton(R.string.save_and_add_another, enabled = canSave, onClick = onSaveAndAddAnother)
            } else {
                SecondaryButton(
                    label = if (state.isArchived) R.string.unarchive_card else R.string.archive_card,
                    enabled = state.canChangeStored,
                    onClick = if (state.isArchived) onUnarchive else onArchive,
                )
                DeleteButton(R.string.delete_card, enabled = state.canDelete, onClick = { isAskingDelete = true })
            }
        }
    }

    val storedTitle = state.storedTitle
    val prayerCount = state.prayerCount
    if (isAskingDelete && storedTitle != null && prayerCount != null) {
        DeleteQuestion(
            name = storedTitle,
            prayerCount = prayerCount,
            onDelete = {
                isAskingDelete = false
                onDelete()
            },
            onCancel = { isAskingDelete = false },
        )
    }
    state.failure?.let {
        CollectionErrorDialog(stringResource(R.string.couldnt_save), it.message, onDismissFailure)
    }
}

/** Where the card is now when that is no choice of the person's, then Loose Cards and their collections. */
@Composable
private fun collectionChoices(state: CardEditorState): List<CollectionChoice> = buildList {
    state.systemBox?.let { add(CollectionChoice(it.id, it.name, isEnabled = false)) }
    add(CollectionChoice(0, stringResource(R.string.loose_cards)))
    state.collections.forEach { add(CollectionChoice(it.id, it.name, it.isLocked)) }
}

/** The Protection choices and the note on the chosen one, about the card's own setting alone. */
@Composable
private fun ProtectionField(selected: CardProtectionMode, onSelect: (CardProtectionMode) -> Unit) {
    val name = stringResource(R.string.protection)
    // One group with the note, so that TalkBack reads it straight after the choices.
    Column(
        modifier = Modifier.semantics { isTraversalGroup = true },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SegmentButtons(
            choices = CardProtectionMode.entries,
            selected = selected,
            onSelect = onSelect,
            label = {
                stringResource(
                    when (it) {
                        CardProtectionMode.Unprotected -> R.string.off
                        CardProtectionMode.LockedVisible -> R.string.locked
                        CardProtectionMode.Hidden -> R.string.hidden
                    },
                )
            },
            // The choices have no visible label, so this is what names them to TalkBack.
            modifier = Modifier.semantics { contentDescription = name },
        )
        Text(
            text = stringResource(
                when (selected) {
                    CardProtectionMode.Unprotected -> R.string.anyone_can_see_card
                    CardProtectionMode.LockedVisible -> R.string.locked_card_note
                    CardProtectionMode.Hidden -> R.string.hidden_card_note
                },
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ColumnScope.SecondaryButton(@StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRing(CircleShape),
        enabled = enabled,
    ) {
        Text(stringResource(label), textAlign = TextAlign.Center, style = ButtonTextStyle)
    }
}

@Composable
private fun DeleteQuestion(name: String, prayerCount: Int, onDelete: () -> Unit, onCancel: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.delete_named, name),
        confirm = DialogAction(stringResource(R.string.delete_card), onDelete, destructive = true),
        onDismiss = onCancel,
        message = if (prayerCount == 0) {
            stringResource(R.string.card_has_no_prayers)
        } else {
            pluralStringResource(R.plurals.also_deletes_prayers, prayerCount, prayerCount)
        },
    )
}

private val previewCollections = listOf("Church", "Unreached people groups of the world and the teams among them")
    .mapIndexed { index, name ->
        ListedCollection(
            CardBoxRecord(
                id = index + 1L,
                name = name,
                isSystem = false,
                systemKey = null,
                sortOrder = 0,
                protectAllCards = false,
                cardProtectionMode = CardProtectionMode.Unprotected,
                createdAtTicks = 0,
                updatedAtTicks = 0,
            ),
            isLocked = false,
        )
    }

@Composable
private fun CardEditorPreview(state: CardEditorState, title: String = "") {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
    ) {
        PracticingPrayerTheme {
            CardEditorContent(
                state = state,
                title = rememberTextFieldState(title),
                onCollectionChange = {},
                onProtectionChange = {},
                onSave = {},
                onSaveAndAddAnother = {},
                onArchive = {},
                onUnarchive = {},
                onDelete = {},
                onDismissFailure = {},
                onClose = {},
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun NewCardEditorPreview() = CardEditorPreview(
    CardEditorState(isNew = true, isRead = true, boxId = 1, openedBoxId = 1, collections = previewCollections),
)

@FormFactorPreviews
@Composable
private fun ExistingCardEditorPreview() = CardEditorPreview(
    state = CardEditorState(
        isNew = false,
        isRead = true,
        boxId = 2,
        openedBoxId = 2,
        collections = previewCollections,
        prayerCount = 3,
    ),
    title = "Sarah Mitchell and her family as they settle into a new town",
)

@FormFactorPreviews
@Composable
private fun LockedCardEditorPreview() = CardEditorPreview(
    state = CardEditorState(
        isNew = false,
        isRead = true,
        protection = CardProtectionMode.LockedVisible,
        openedProtection = CardProtectionMode.LockedVisible,
        collections = previewCollections,
        prayerCount = 3,
    ),
    title = "Sarah Mitchell",
)

@FormFactorPreviews
@Composable
private fun HiddenCardEditorPreview() = CardEditorPreview(
    state = CardEditorState(
        isNew = true,
        isRead = true,
        protection = CardProtectionMode.Hidden,
        collections = previewCollections,
    ),
)

@FormFactorPreviews
@Composable
private fun LoadingCardEditorPreview() =
    CardEditorPreview(CardEditorState(isNew = false, phase = CardEditorPhase.Loading))

/** The page is drawn too, because a preview of a dialog alone has no size to render. */
@FormFactorPreviews
@Composable
private fun CardDeleteQuestionPreview() {
    PracticingPrayerTheme {
        Surface(Modifier.fillMaxSize()) {
            DeleteQuestion(name = "Sarah Mitchell", prayerCount = 3, onDelete = {}, onCancel = {})
        }
    }
}
