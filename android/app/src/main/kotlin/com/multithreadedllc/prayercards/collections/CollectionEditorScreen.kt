package com.multithreadedllc.prayercards.collections

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.EditorScaffold
import com.multithreadedllc.prayercards.NameField
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.editorEntry
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.Dispatchers

/** Registers the collection editor apart from the other screens, so that a UI test can show it alone. */
internal fun EntryProviderScope<NavKey>.collectionEditorEntry(services: AppServices, navigator: Navigator) {
    editorEntry<EditorRoute.CollectionEditor> { key ->
        CollectionEditorScreen(services, key.collectionId, onClose = navigator::goBack)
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
            ioDispatcher = Dispatchers.IO,
            announce = announce,
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var isLeaving by remember { mutableStateOf(false) }
    // A save or delete can end after Close, and a second pop would take the screen below.
    val close = {
        if (!isLeaving) {
            isLeaving = true
            onClose()
        }
    }

    LaunchedEffect(model) { model.load() }
    LaunchedEffect(state.isClosed) { if (state.isClosed) close() }

    CollectionEditorContent(
        state = state,
        isDeleting = deletingId != null,
        onNameChange = model::changeName,
        onSave = model::save,
        onClose = close,
        onDelete = { deletingId = collectionId },
        onDismissError = model::dismissError,
    )
    CollectionDeleteFlow(
        services = services,
        collectionId = deletingId,
        onDismiss = { deletingId = null },
        onDeleted = {
            deletingId = null
            close()
        },
    )
}

@Composable
internal fun CollectionEditorContent(
    state: CollectionEditorState,
    onNameChange: (String) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    onDelete: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    isDeleting: Boolean = false,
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
    ) {
        when {
            state.isLoading -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            state.isRead -> CollectionFields(state, isBusy, onNameChange, onDelete)
        }
    }
    state.error?.let { CollectionEditorErrorDialog(it, onDismissError) }
}

@Composable
private fun ColumnScope.CollectionFields(
    state: CollectionEditorState,
    isBusy: Boolean,
    onNameChange: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val name = rememberTextFieldState(state.name)
    val report by rememberUpdatedState(onNameChange)
    LaunchedEffect(name) { snapshotFlow { name.text.toString() }.collect { report(it) } }
    NameField(name, stringResource(R.string.name), imeAction = ImeAction.Done)

    if (!state.isNew) {
        TextButton(
            onClick = onDelete,
            modifier = Modifier.align(Alignment.Start),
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
