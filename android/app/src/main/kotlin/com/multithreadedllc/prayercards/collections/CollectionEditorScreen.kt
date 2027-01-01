package com.multithreadedllc.prayercards.collections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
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
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.EditorScaffold
import com.multithreadedllc.prayercards.NameField
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SegmentButtons
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.confidential.ProtectedSavedState
import com.multithreadedllc.prayercards.editorEntry
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayers.EditorSidePadding
import com.multithreadedllc.prayercards.prayers.overSidePadding
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.Dispatchers

/** Registers the collection editor apart from the other screens, so that a UI test can show it alone. */
internal fun EntryProviderScope<NavKey>.collectionEditorEntry(services: AppServices, navigator: Navigator) {
    editorEntry<EditorRoute.CollectionEditor> { key ->
        CollectionEditorScreen(services, key.collectionId, onClose = { navigator.goBack(key) })
    }
}

@Composable
internal fun CollectionEditorScreen(services: AppServices, collectionId: Long?, onClose: () -> Unit) {
    val announce = rememberAnnouncer()
    val model = viewModel {
        CollectionEditorModel(
            collectionId = collectionId,
            savedState = createSavedStateHandle(),
            calls = StoreCollectionCalls { checkNotNull(services.database) },
            session = services.confidential,
            hidesCollection = { ProtectedContent(services).hidesCollection(it) },
            ioDispatcher = Dispatchers.IO,
            reconcileReminders = { services.reconcileReminders() },
            announce = announce,
        )
    }
    val state by model.state.collectAsStateWithLifecycle()

    LaunchedEffect(model) { model.load() }
    LaunchedEffect(state.isClosed) { if (state.isClosed) onClose() }

    ProtectedSavedState(isProtected = { model.isProtected }) {
        var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
        CollectionEditorContent(
            state = state,
            name = model.nameField,
            isDeleting = deletingId != null,
            onNameChange = model::changeName,
            onProtectAllChange = model::changeProtectAllCards,
            onProtectionModeChange = model::changeProtectionMode,
            onSave = model::save,
            onClose = onClose,
            onDelete = { deletingId = collectionId },
            onDismissError = model::dismissError,
        )
        CollectionDeleteFlow(
            services = services,
            collectionId = deletingId,
            onDismiss = { deletingId = null },
            onDeleted = {
                deletingId = null
                onClose()
            },
        )
    }
}

@Composable
internal fun CollectionEditorContent(
    state: CollectionEditorState,
    onNameChange: (String) -> Unit,
    onProtectAllChange: (Boolean) -> Unit,
    onProtectionModeChange: (CardProtectionMode) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    onDelete: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    isDeleting: Boolean = false,
    /** The model's own field, so that its text is saved only as the model saves it. */
    name: TextFieldState = rememberTextFieldState(state.name),
) {
    val isBusy = state.isSaving || isDeleting
    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.new_collection else R.string.edit_collection),
        isChanged = state.isChanged,
        saveEnabled = state.canSave,
        isSaving = isBusy,
        onSave = onSave,
        onClose = onClose,
        modifier = modifier,
        snackbarHost = { AppSnackbarHost() },
    ) {
        when {
            state.isLoading -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            state.isRead -> CollectionFields(
                state = state,
                name = name,
                isBusy = isBusy,
                onNameChange = onNameChange,
                onProtectAllChange = onProtectAllChange,
                onProtectionModeChange = onProtectionModeChange,
                onDelete = onDelete,
            )
        }
    }
    state.error?.let { CollectionEditorErrorDialog(it, onDismissError) }
}

@Composable
private fun ColumnScope.CollectionFields(
    state: CollectionEditorState,
    name: TextFieldState,
    isBusy: Boolean,
    onNameChange: (String) -> Unit,
    onProtectAllChange: (Boolean) -> Unit,
    onProtectionModeChange: (CardProtectionMode) -> Unit,
    onDelete: () -> Unit,
) {
    val report by rememberUpdatedState(onNameChange)
    LaunchedEffect(name) { snapshotFlow { name.text.toString() }.collect { report(it) } }
    NameField(
        state = name,
        label = stringResource(R.string.name),
        imeAction = ImeAction.Done,
        labelPosition = if (isLargeText()) TextFieldLabelPosition.Above() else TextFieldLabelPosition.Attached(),
    )

    ListItem(
        headlineContent = { Text(stringResource(R.string.protect_all_cards)) },
        modifier = Modifier
            .overSidePadding(EditorSidePadding)
            .focusRing(RectangleShape)
            .toggleable(value = state.protectAllCards, role = Role.Switch, onValueChange = onProtectAllChange),
        trailingContent = { Switch(checked = state.protectAllCards, onCheckedChange = null) },
    )
    // One group with the note, so that TalkBack reads it straight after the choices.
    Column(
        modifier = Modifier.semantics { isTraversalGroup = true },
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (state.protectAllCards) {
            val protection = stringResource(R.string.protection)
            SegmentButtons(
                choices = listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden),
                selected = state.protectionMode,
                onSelect = onProtectionModeChange,
                label = { stringResource(if (it == CardProtectionMode.Hidden) R.string.hidden else R.string.locked) },
                modifier = Modifier.semantics { contentDescription = protection },
            )
        }
        Text(
            stringResource(R.string.inherited_protection_note),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    if (!state.isNew) {
        TextButton(
            onClick = onDelete,
            modifier = Modifier.align(Alignment.Start).keepsFocus("delete").focusRing(CircleShape, 0.dp, TouchTargetMargin),
            enabled = !isBusy,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Text(stringResource(R.string.delete_collection))
        }
    }
}

@Composable
private fun CollectionEditorErrorDialog(error: CollectionEditorError, onDismiss: () -> Unit) {
    when (error) {
        is CollectionEditorError.DuplicateName -> CollectionErrorDialog(
            title = stringResource(R.string.duplicate_collection_name),
            message = stringResource(R.string.duplicate_collection_name_message, error.name),
            onDismiss = onDismiss,
        )

        is CollectionEditorError.Failure -> CollectionErrorDialog(
            title = stringResource(R.string.couldnt_save),
            message = error.message,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun CollectionEditorPreview(state: CollectionEditorState) {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
    ) {
        PracticingPrayerTheme {
            CollectionEditorContent(
                state = state,
                onNameChange = {},
                onProtectAllChange = {},
                onProtectionModeChange = {},
                onSave = {},
                onClose = {},
                onDelete = {},
                onDismissError = {},
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun NewCollectionPreview() =
    CollectionEditorPreview(CollectionEditorState(isNew = true, openedName = "", isRead = true))

@FormFactorPreviews
@Composable
private fun EditCollectionPreview() {
    val name = "Neighbors and friends who asked us to keep praying"
    CollectionEditorPreview(CollectionEditorState(isNew = false, name = name, openedName = name, isRead = true))
}

@FormFactorPreviews
@Composable
private fun ProtectedCollectionPreview() = CollectionEditorPreview(
    CollectionEditorState(
        isNew = false,
        name = "Counseling",
        openedName = "Counseling",
        protectAllCards = true,
        openedProtectAllCards = true,
        storedMode = CardProtectionMode.LockedVisible,
        isRead = true,
    ),
)
