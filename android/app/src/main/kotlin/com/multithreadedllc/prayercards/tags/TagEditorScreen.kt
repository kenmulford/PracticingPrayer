package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.BoundOverlayWindow
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.EditorScaffold
import com.multithreadedllc.prayercards.NameField
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.collections.rememberAnnouncer
import com.multithreadedllc.prayercards.editorEntry
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.ui.AppModalBottomSheet
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.Dispatchers

/** Registers the tag editor apart from the other screens, so that a UI test can show it alone. */
internal fun EntryProviderScope<NavKey>.tagEditorEntry(services: AppServices, navigator: Navigator) {
    editorEntry<EditorRoute.TagEditor> { key ->
        TagEditorScreen(services, key.tagId, onClose = { navigator.goBack(key) })
    }
}

/** What the person does with the custom colors. */
internal class TagColorActions(
    val onOpenDialog: () -> Unit = {},
    val onDismissDialog: () -> Unit = {},
    val onSave: (String) -> Unit = {},
    val onAskDelete: (TagEditorModel.Swatch) -> Unit = {},
    /** Gets the replacement color of the delete that awaits an answer. */
    val onDelete: (String) -> Unit = {},
    val onDismissDelete: () -> Unit = {},
)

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

    LaunchedEffect(model) { model.load() }
    LaunchedEffect(state.isClosed) { if (state.isClosed) onClose() }

    TagEditorContent(
        state = state,
        name = model.nameField,
        onNameChange = model::changeName,
        onSelectColor = model::select,
        onSave = model::save,
        onClose = onClose,
        onDelete = { isAskingToDelete = true },
        onConfirmDelete = {
            isAskingToDelete = false
            model.delete()
        },
        onDismissDelete = { isAskingToDelete = false },
        onDismissError = model::dismissError,
        isAskingToDelete = isAskingToDelete,
        colorActions = remember(model) {
            TagColorActions(
                onOpenDialog = model::openColorDialog,
                onDismissDialog = model::dismissColorDialog,
                onSave = model::addCustomColor,
                onAskDelete = model::askToDeleteColor,
                onDelete = model::deleteColor,
                onDismissDelete = model::dismissColorDelete,
            )
        },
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
    colorActions: TagColorActions = TagColorActions(),
    /** The model's own field, so that its text is saved only as the model saves it. */
    name: TextFieldState = rememberTextFieldState(state.name),
) {
    EditorScaffold(
        title = stringResource(if (state.isNew) R.string.new_tag else R.string.edit_tag),
        isChanged = state.isChanged,
        saveEnabled = state.canSave,
        isSaving = state.isBusy,
        onSave = onSave,
        onClose = onClose,
        modifier = modifier,
        snackbarHost = { AppSnackbarHost() },
    ) {
        when {
            state.isLoading -> AppProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            state.hasFields -> TagFields(state, name, onNameChange, onSelectColor, onDelete, colorActions)
        }
    }
    // A restored question waits here until the tag is read again.
    if (isAskingToDelete && state.canDelete) {
        DeleteTagDialog(state.openedName.orEmpty(), onConfirmDelete, onDismissDelete)
    }
    // A restored dialog waits here, with its values, until the swatches are read again.
    if (state.isColorDialogOpen && state.isRead) {
        CustomColorDialog(
            startHex = state.selectedHex,
            isSaving = state.isSavingColor,
            onConfirm = colorActions.onSave,
            onDismiss = colorActions.onDismissDialog,
        )
    }
    state.colorDelete?.let { ColorDeleteQuestion(it, state.swatches, colorActions) }
    // Last, so that it is on top of a dialog that is still open.
    state.error?.let { TagEditorErrorDialog(it, onDismissError) }
}

@Composable
private fun ColumnScope.TagFields(
    state: TagEditorState,
    name: TextFieldState,
    onNameChange: (String) -> Unit,
    onSelectColor: (String) -> Unit,
    onDelete: () -> Unit,
    colorActions: TagColorActions,
) {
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
        Swatches(state, onSelectColor, colorActions)
    }

    if (state.canDelete) {
        TextButton(
            onClick = onDelete,
            modifier = Modifier.align(Alignment.Start).keepsFocus("delete").focusRing(CircleShape, 0.dp, TouchTargetMargin),
            enabled = !state.isBusy,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Text(stringResource(R.string.delete_tag))
        }
    }
}

@Composable
private fun Swatches(state: TagEditorState, onSelect: (String) -> Unit, colorActions: TagColorActions) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.swatches.forEach { swatch ->
            key(swatch.id) {
                ColorSwatch(
                    colorHex = swatch.hex,
                    name = spokenName(TagEditorModel.label(swatch, state.swatches)),
                    selected = swatch.hex.equals(state.selectedHex, ignoreCase = true),
                    onClick = { onSelect(swatch.hex) },
                    onDelete = if (swatch.isDefault) null else ({ colorActions.onAskDelete(swatch) }),
                )
            }
        }
        if (state.isRead) CustomColorSwatch(state.offChoiceHex, onClick = colorActions.onOpenDialog)
    }
}

/** Asks before a color no tag has is deleted, and otherwise which color its tags get. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorDeleteQuestion(
    question: ColorDelete,
    swatches: List<TagEditorModel.Swatch>,
    actions: TagColorActions,
) {
    val title = stringResource(
        R.string.delete_named,
        spokenName(TagEditorModel.label(question.swatch, swatches)),
    )
    if (question.isUsed) {
        AppModalBottomSheet(
            onDismissRequest = actions.onDismissDelete,
            // All of it at once, so that large text does not leave names below the edge of the screen.
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            BoundOverlayWindow()
            ReplacementColors(title, question.swatch, swatches, actions.onDelete, actions.onDismissDelete)
        }
    } else {
        ConfirmDialog(
            title = title,
            confirm = DialogAction(
                stringResource(R.string.delete_color),
                { actions.onDelete(UserColorStore.defaultPaletteHexValues.first()) },
                destructive = true,
            ),
            onDismiss = actions.onDismissDelete,
        )
    }
}

/** The inside of the sheet, apart so that a preview can draw it, which has no window for a sheet. */
@Composable
private fun ReplacementColors(
    title: String,
    deleted: TagEditorModel.Swatch,
    swatches: List<TagEditorModel.Swatch>,
    onSelect: (String) -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        Text(
            text = title,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        swatches.filter { it.id != deleted.id }.forEach { swatch ->
            key(swatch.id) {
                ListItem(
                    headlineContent = { Text(spokenName(TagEditorModel.label(swatch, swatches))) },
                    modifier = Modifier.focusRing(RectangleShape).clickable(role = Role.Button) { onSelect(swatch.hex) },
                    // The sheet's own color shows through.
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
        TextButton(
            onClick = onCancel,
            modifier = Modifier
                .align(Alignment.End)
                .padding(horizontal = 16.dp, vertical = 8.dp).focusRing(CircleShape, 0.dp, TouchTargetMargin),
            colors = accentTextButtonColors(),
        ) {
            Text(stringResource(R.string.cancel))
        }
    }
}

@Composable
internal fun spokenName(label: SwatchLabel): String {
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

@FormFactorPreviews
@Composable
private fun ReplacementColorsPreview() = PreviewPage {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        ReplacementColors(
            title = "Delete “Dark Blue”?",
            deleted = previewSwatches[8],
            swatches = previewSwatches,
            onSelect = {},
            onCancel = {},
        )
    }
}
