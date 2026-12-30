package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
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
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.EditorScaffold
import com.multithreadedllc.prayercards.NameField
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.collections.rememberAnnouncer
import com.multithreadedllc.prayercards.editorEntry
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.Dispatchers

/** Registers the tag editor apart from the other screens, so that a UI test can show it alone. */
internal fun EntryProviderScope<NavKey>.tagEditorEntry(services: AppServices, navigator: Navigator) {
    editorEntry<EditorRoute.TagEditor> { key ->
        TagEditorScreen(services, key.tagId, onClose = navigator::goBack)
    }
}

@Composable
internal fun TagEditorScreen(services: AppServices, tagId: Long?, onClose: () -> Unit) {
    val announce = rememberAnnouncer()
    val model = viewModel {
        TagEditorModel(
            tagId = tagId,
            savedState = createSavedStateHandle(),
            calls = StoreTagCalls { checkNotNull(services.database) },
            ioDispatcher = Dispatchers.IO,
            announce = announce,
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    var isAskingToDelete by rememberSaveable { mutableStateOf(false) }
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

    TagEditorContent(
        state = state,
        onNameChange = model::changeName,
        onSelectColor = model::select,
        onSave = model::save,
        onClose = close,
        onDelete = { isAskingToDelete = true },
        onConfirmDelete = {
            isAskingToDelete = false
            model.delete()
        },
        onDismissDelete = { isAskingToDelete = false },
        onDismissError = model::dismissError,
        isAskingToDelete = isAskingToDelete,
    )
}

@Composable
internal fun TagEditorContent(
    state: TagEditorState,
    onNameChange: (String) -> Unit,
    onSelectColor: (String) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    onDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    isAskingToDelete: Boolean = false,
) {
    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.new_tag else R.string.edit_tag),
        isChanged = state.isChanged,
        saveEnabled = state.canSave,
        isSaving = state.isBusy,
        onSave = onSave,
        onClose = onClose,
        modifier = modifier,
    ) {
        when {
            state.isLoading -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            state.hasFields -> TagFields(state, onNameChange, onSelectColor, onDelete)
        }
    }
    // A restored question waits here until the tag is read again.
    if (isAskingToDelete && state.canDelete) {
        ConfirmDialog(
            title = stringResource(R.string.delete_named, state.openedName.orEmpty()),
            confirm = DialogAction(stringResource(R.string.delete_tag), onConfirmDelete, destructive = true),
            onDismiss = onDismissDelete,
            message = stringResource(R.string.removed_from_all_prayers),
        )
    }
    state.error?.let { TagEditorErrorDialog(it, onDismissError) }
}

@Composable
private fun ColumnScope.TagFields(
    state: TagEditorState,
    onNameChange: (String) -> Unit,
    onSelectColor: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val name = rememberTextFieldState(state.name)
    val report by rememberUpdatedState(onNameChange)
    LaunchedEffect(name) { snapshotFlow { name.text.toString() }.collect { report(it) } }
    NameField(name, stringResource(R.string.name), enabled = !state.isSystem, imeAction = ImeAction.Done)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.color),
            modifier = Modifier.semantics { heading() },
            color = PracticingPrayerTheme.colors.accentText,
            style = MaterialTheme.typography.titleSmall,
        )
        Swatches(state.swatches, state.selectedHex, onSelectColor)
    }

    if (state.canDelete) {
        TextButton(
            onClick = onDelete,
            modifier = Modifier.align(Alignment.Start),
            enabled = !state.isBusy,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Text(stringResource(R.string.delete_tag))
        }
    }
}

@Composable
private fun Swatches(swatches: List<TagEditorModel.Swatch>, selectedHex: String?, onSelect: (String) -> Unit) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        swatches.forEach { swatch ->
            key(swatch.id) {
                ColorSwatch(
                    colorHex = swatch.hex,
                    name = spokenName(TagEditorModel.label(swatch, swatches)),
                    selected = swatch.hex.equals(selectedHex, ignoreCase = true),
                    onClick = { onSelect(swatch.hex) },
                )
            }
        }
    }
}

@Composable
private fun spokenName(label: SwatchLabel): String {
    val base = stringResource(label.name.base)
    val name = label.name.shade?.let { stringResource(it, base) } ?: base
    return if (label.count > 1) {
        stringResource(R.string.name_position_of_total, name, label.place, label.count)
    } else {
        name
    }
}

@Composable
private fun TagEditorErrorDialog(error: TagEditorError, onDismiss: () -> Unit) {
    when (error) {
        is TagEditorError.DuplicateName -> CollectionErrorDialog(
            title = stringResource(R.string.duplicate_tag_name),
            message = stringResource(R.string.duplicate_tag_name_message, error.name),
            onDismiss = onDismiss,
        )

        is TagEditorError.SaveFailed -> CollectionErrorDialog(
            title = stringResource(R.string.couldnt_save),
            message = error.message,
            onDismiss = onDismiss,
        )

        is TagEditorError.DeleteFailed -> CollectionErrorDialog(
            title = stringResource(R.string.couldnt_delete),
            message = error.message,
            onDismiss = onDismiss,
        )
    }
}

private val previewSwatches = (UserColorStore.defaultPaletteHexValues + listOf("#112233", "#FF0000"))
    .mapIndexed { index, hex -> TagEditorModel.Swatch(index + 1L, hex, isDefault = index < 8) }

@Composable
private fun TagEditorPreview(state: TagEditorState) {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
    ) {
        PracticingPrayerTheme {
            TagEditorContent(
                state = state,
                onNameChange = {},
                onSelectColor = {},
                onSave = {},
                onClose = {},
                onDelete = {},
                onConfirmDelete = {},
                onDismissDelete = {},
                onDismissError = {},
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun NewTagPreview() = TagEditorPreview(
    TagEditorState(
        isNew = true,
        openedName = "",
        selectedHex = previewSwatches.first().hex,
        openedHex = previewSwatches.first().hex,
        swatches = previewSwatches,
        isRead = true,
    ),
)

@FormFactorPreviews
@Composable
private fun EditTagPreview() {
    val name = "Unreached people groups of the world and the teams that serve among them"
    val hex = previewSwatches[4].hex
    TagEditorPreview(
        TagEditorState(
            isNew = false,
            name = name,
            openedName = name,
            selectedHex = hex,
            openedHex = hex,
            swatches = previewSwatches,
            isRead = true,
        ),
    )
}
