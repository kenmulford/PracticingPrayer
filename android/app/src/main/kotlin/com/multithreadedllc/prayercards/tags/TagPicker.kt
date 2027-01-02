package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.multithreadedllc.prayercards.EscapeActsAsBack
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListDialog
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SearchBar
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.trimmed
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.confidential.LocalIsProtected
import com.multithreadedllc.prayercards.confidential.ProtectedSavedState

private const val CREATE_ROW_KEY = "create"
private const val CREATE_ERROR_KEY = "create-error"

/**
 * A page where a person checks tags, searches them and creates them from the typed text, where a comma
 * ends a name. Each change to [selection] is reported at once, so closing has nothing to save or cancel.
 *
 * It opens no window, and [ListDialog] gives it its form in the caller's dialog, which the caller leaves
 * its own content out of while [isOpen].
 *
 * Keep it composed and turn [isOpen] off to close it, so that a create still running checks its tag.
 * A checked id that is not listed stays in [selection].
 */
@Composable
fun TagPicker(
    isOpen: Boolean,
    selection: Set<Long>,
    onSelectionChange: (Set<Long>) -> Unit,
    onClose: () -> Unit,
    database: PrayerDatabase,
) {
    val model = viewModel {
        val store = TagStore(database)
        TagPickerModel(readTags = { store.tags() }, createTag = store::createTag)
    }
    val state by model.state.collectAsStateWithLifecycle()
    var searchText by rememberSaveable { mutableStateOf("") }
    val snackbar = LocalAppSnackbar.current
    val resources = LocalResources.current
    // The messages name tags of what the editor edits, so a lock that would close it takes them down.
    val isProtected = LocalIsProtected.current

    LaunchedEffect(model, isOpen) {
        model.onOpenChange(isOpen)
        if (!isOpen) searchText = ""
    }
    val tagsToCheck = state.tagsToCheck
    LaunchedEffect(tagsToCheck) {
        if (tagsToCheck.isEmpty()) return@LaunchedEffect
        var checked = selection
        for ((tag, isNew, isFromCreateRow) in tagsToCheck) {
            if (isNew || tag.id !in checked) {
                val message = if (isNew) R.string.created_tag else R.string.added_tag
                snackbar.show(resources.getString(message, tag.name), namesHidden = isProtected())
            }
            checked = checked + tag.id
            // Only while the field still holds the name, or text typed after the tap would be lost.
            if (isFromCreateRow && searchText.trimmed() == tag.name) searchText = ""
        }
        if (checked != selection) onSelectionChange(checked)
        model.onTagsChecked(tagsToCheck.size)
    }
    val returnedNames = state.returnedNames
    LaunchedEffect(returnedNames) {
        if (returnedNames.isEmpty()) return@LaunchedEffect
        if (isOpen) {
            // Set here and not by the field's change, so that the create error stays.
            searchText = returnedNames.joinToString("") { "$it, " } + searchText
        } else {
            val names = returnedNames.joinToString()
            val message = resources.getQuantityString(R.plurals.couldnt_add_tags, returnedNames.size, names)
            snackbar.show(message, namesHidden = isProtected())
        }
        model.onNamesReturned(returnedNames.size)
    }

    fun endNames(text: String) {
        searchText = text.substringAfterLast(',').trimmed()
        model.addNames(commaEndedNames(text))
    }

    if (!isOpen) return
    // Composed after the caller's handlers and its dialog's own, so that back and Escape close only the page.
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        onBackCompleted = onClose,
    )
    EscapeActsAsBack()
    val listState = rememberLazyListState()
    ProtectedSavedState {
        TagPickerContent(
            state = state,
            searchText = searchText,
            selection = selection,
            onSearchTextChange = {
                model.clearCreateError()
                if (addsComma(searchText, it)) endNames(it) else searchText = it
            },
            onToggle = { id -> onSelectionChange(if (id in selection) selection - id else selection + id) },
            onCreate = { if (',' in searchText) endNames(searchText) else model.create(it) },
            onRetry = model::load,
            onClose = onClose,
            listState = listState,
        )
    }
}

/** What [TagPicker] shows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagPickerContent(
    state: TagPickerState,
    searchText: String,
    selection: Set<Long>,
    onSearchTextChange: (String) -> Unit,
    onToggle: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val visible = state.visibleTags(searchText)
    val candidate = state.createCandidate(searchText)
    val content = when {
        state.loadState == TagLoadState.Loading -> ListContentState.Loading
        state.loadState == TagLoadState.Failed ->
            ListContentState.Error(stringResource(R.string.cant_load_tags), onRetry)
        visible.isNotEmpty() || candidate != null -> ListContentState.Content
        searchText.isEmpty() -> ListContentState.Empty(
            title = stringResource(R.string.no_tags),
            description = stringResource(R.string.type_name_to_create_tag),
        )
        else -> ListContentState.NoResults(searchText)
    }

    ListDialog(
        title = stringResource(R.string.tags),
        state = content,
        onCloseRequest = onClose,
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tags)) },
                navigationIcon = {
                    IconButton(onClick = onClose, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.navigate_up),
                        )
                    }
                },
            )
        },
        header = {
            SearchBar(
                text = searchText,
                onTextChange = {
                    // The list otherwise holds its place on the first tag, with the Create row above it.
                    listState.requestScrollToItem(0)
                    onSearchTextChange(it)
                },
                placeholder = stringResource(R.string.search_or_create_tags),
            )
        },
    ) { contentPadding ->
        LazyColumn(Modifier.fillMaxWidth(), state = listState, contentPadding = contentPadding) {
            if (candidate != null) {
                item(key = CREATE_ROW_KEY) {
                    CreateRow(candidate, enabled = !state.isCreating, onClick = { onCreate(candidate) })
                }
                state.failedCreate?.let { failed ->
                    // A key for each failure, so that TalkBack meets a new message every time.
                    item(key = "$CREATE_ERROR_KEY-$failed") { CreateError() }
                }
            }
            items(visible, key = { it.id }) { tag ->
                TagCheckRow(tag, checked = tag.id in selection, onToggle = { onToggle(tag.id) })
            }
        }
    }
}

@Composable
private fun CreateRow(name: String, enabled: Boolean, onClick: () -> Unit) {
    val description = stringResource(R.string.create_name, name)
    val dimmed = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    ListItem(
        // Cleared, or TalkBack reads the quoted text after the description of the row.
        headlineContent = { Text(stringResource(R.string.create_quoted_name, name), Modifier.clearAndSetSemantics {}) },
        modifier = Modifier
            .focusRing(RectangleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            // Spoken without the quote marks.
            .semantics { contentDescription = description },
        leadingContent = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
        colors = if (enabled) {
            ListItemDefaults.colors()
        } else {
            ListItemDefaults.colors(headlineColor = dimmed, leadingIconColor = dimmed)
        },
    )
}

@Composable
private fun CreateError() {
    Text(
        text = stringResource(R.string.couldnt_create_tag),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
internal fun TagCheckRow(
    tag: PrayerTagRecord,
    checked: Boolean,
    onToggle: () -> Unit,
    colors: ListItemColors = ListItemDefaults.colors(),
) {
    ListItem(
        headlineContent = { Text(tag.name) },
        modifier = Modifier.focusRing(RectangleShape).toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() }),
        leadingContent = { TagDot(tag.color) },
        trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
        colors = colors,
    )
}

private val previewTags = listOf(
    "Family" to "#B84040",
    "Unreached people groups of the world and the teams that serve among them" to "#2E5A9A",
    "Week 2" to "#1E7870",
    "Week 10" to "#663C8C",
).mapIndexed { index, (name, color) ->
    PrayerTagRecord(index + 1L, name, color, isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)
}

private val previewState = TagPickerState(TagLoadState.Loaded, previewTags)

@Composable
private fun TagPickerPreview(state: TagPickerState, searchText: String = "", selection: Set<Long> = emptySet()) {
    PracticingPrayerTheme {
        TagPickerContent(
            state = state,
            searchText = searchText,
            selection = selection,
            onSearchTextChange = {},
            onToggle = {},
            onCreate = {},
            onRetry = {},
            onClose = {},
        )
    }
}

@FormFactorPreviews
@Composable
private fun FilledTagPickerPreview() = TagPickerPreview(previewState, selection = setOf(1L, 3L))

@FormFactorPreviews
@Composable
private fun CreateRowTagPickerPreview() = TagPickerPreview(previewState, searchText = "Week")

@FormFactorPreviews
@Composable
private fun FailedCreateTagPickerPreview() =
    TagPickerPreview(previewState.copy(failedCreate = 1), searchText = "Week")

@FormFactorPreviews
@Composable
private fun EmptyTagPickerPreview() = TagPickerPreview(TagPickerState(TagLoadState.Loaded))

@FormFactorPreviews
@Composable
private fun ReadErrorTagPickerPreview() = TagPickerPreview(TagPickerState(TagLoadState.Failed))
