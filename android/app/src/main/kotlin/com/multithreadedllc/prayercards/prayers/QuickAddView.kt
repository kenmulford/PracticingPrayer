package com.multithreadedllc.prayercards.prayers

import android.content.Context
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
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
import com.multithreadedllc.prayercards.FormUnderPage
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.NameField
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SegmentButtons
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.boxAboveKeyboard
import com.multithreadedllc.prayercards.cards.CardPickerView
import com.multithreadedllc.prayercards.cards.CollectionChoice
import com.multithreadedllc.prayercards.cards.CollectionField
import com.multithreadedllc.prayercards.cards.ListedCollection
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.collections.rememberAnnouncer
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.editorEntry
import com.multithreadedllc.prayercards.editorFieldColors
import com.multithreadedllc.prayercards.fieldKeys
import com.multithreadedllc.prayercards.fieldLabelPosition
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.keptAfterRebuild
import com.multithreadedllc.prayercards.opensPage
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.rememberListFocus
import com.multithreadedllc.prayercards.row
import com.multithreadedllc.prayercards.talkBackStop
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

private val ListPadding = 12.dp

/** Room for the label and one line at 200% text, which a Details field keeps in a space shorter than that. */
private val MinDetailsHeight = 120.dp

/** Registers Quick Add apart from the other screens, so that a UI test can show it alone. */
internal fun EntryProviderScope<NavKey>.quickAddEntry(services: AppServices, navigator: Navigator) {
    editorEntry<EditorRoute.QuickAdd> { key ->
        val database = checkNotNull(services.database)
        val announce = rememberSavedAnnouncer()
        val say = rememberAnnouncer()
        val model = viewModel {
            QuickAddModel(
                store = DatabaseQuickAddStore(database),
                session = services.confidential,
                savedState = createSavedStateHandle(),
                announce = announce,
                preselectsSystemCard = true,
                announceUnlock = { say(R.string.confidential_cards_unlocked) },
            )
        }
        QuickAddView(
            database = database,
            session = services.confidential,
            title = stringResource(R.string.quick_add),
            model = model,
            // Only while the form is on top, so that a second close never takes the screen under it.
            onClose = { navigator.goBack(key) },
        )
    }
}

// The model keeps this past the screen, so it holds no activity. With [isSpoken] the announcer says the
// message too, for a save after which TalkBack's focus moves.
@Composable
internal fun rememberSavedAnnouncer(isSpoken: Boolean = false): (Int) -> Unit {
    val context = LocalContext.current.applicationContext
    val snackbar = LocalAppSnackbar.current
    return remember(context, snackbar, isSpoken) {
        { count ->
            val message = savedMessage(context, count)
            if (isSpoken) snackbar.showAndSpeak(message) else snackbar.show(message)
        }
    }
}

private fun savedMessage(context: Context, count: Int): String = if (count == 1) {
    context.getString(R.string.prayer_saved)
} else {
    context.getString(R.string.prayers_saved, count)
}

/**
 * The form of [model] under [title], in the window its caller gives it. [extra] adds items between the last
 * prayer and "Add Prayer". [onRemovePrayer] takes the place of the delete button's call into [model].
 */
@Composable
internal fun QuickAddView(
    database: PrayerDatabase,
    session: ConfidentialSession,
    title: String,
    model: QuickAddModel,
    onClose: () -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    onRemovePrayer: (Int) -> Unit = { model.removePrayer(it) },
    extra: LazyListScope.(QuickAddState) -> Unit = {},
) {
    val state by model.state.collectAsStateWithLifecycle()
    val isPickingCard by model.picker.isOpen.collectAsStateWithLifecycle()
    val isPickFailed by model.picker.hasFailed.collectAsStateWithLifecycle()

    LaunchedEffect(model) { model.load() }
    LaunchedEffect(state.isSaved) { if (state.isSaved) onClose() }

    FormUnderPage(isPageOpen = isPickingCard) {
        QuickAddContent(
            title = title,
            state = state,
            cardTitle = model.cardTitle,
            onAddToChange = model::chooseAddTo,
            onCollectionChange = model::chooseCollection,
            onPickCard = model.picker::open,
            onAddPrayer = model::addPrayer,
            onRemovePrayer = onRemovePrayer,
            onSave = model::save,
            onDismissSaveFailure = model::dismissSaveFailure,
            onDismissReadFailure = model::dismissReadFailure,
            onClose = onClose,
            extra = extra,
        )
    }
    if (isPickingCard) {
        CardPickerView(
            database = database,
            session = session,
            selectedCardId = state.selectedCardId,
            onSelect = model::selectCard,
            onMaskedSelect = model.picker::pickMasked,
            onDismiss = model.picker::close,
            isPickFailed = isPickFailed,
            onRetryPick = model.picker::retry,
            ioDispatcher = ioDispatcher,
        )
    }
}

/** What [QuickAddView] shows. */
@Composable
internal fun QuickAddContent(
    title: String,
    state: QuickAddState,
    cardTitle: TextFieldState,
    onAddToChange: (QuickAddTo) -> Unit,
    onCollectionChange: (Long) -> Unit,
    onPickCard: () -> Unit,
    onAddPrayer: () -> Unit,
    onRemovePrayer: (Int) -> Unit,
    onSave: () -> Unit,
    onDismissSaveFailure: () -> Unit,
    onDismissReadFailure: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    extra: LazyListScope.(QuickAddState) -> Unit = {},
) {
    val canSave by remember(state, cardTitle) { derivedStateOf { state.canSave(cardTitle.text) } }
    val isChanged by remember(state, cardTitle) { derivedStateOf { state.isChanged(cardTitle.text) } }
    val enabled = !state.isSaving
    val labelPosition = fieldLabelPosition()

    EditorScaffold(
        title = title,
        isChanged = isChanged,
        saveEnabled = canSave,
        isSaving = state.isSaving,
        onSave = onSave,
        onClose = onClose,
        modifier = modifier,
        snackbarHost = { AppSnackbarHost() },
        scrolls = false,
        titleLines = 2,
    ) {
        BoxWithConstraints {
            // A Details field no taller than this scrolls its own text, which keeps its cursor line in view.
            val detailsMaxHeight = maxHeight - ListPadding * 2
            val rows = rememberListFocus(state.entries.map { it.id })
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                state = rememberLazyListState(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = ListPadding),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "target") {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        AddTo(state.addTo, enabled, onAddToChange)
                        when (state.addTo) {
                            QuickAddTo.NewCard -> {
                                NameField(
                                    state = cardTitle,
                                    label = stringResource(R.string.card_title),
                                    enabled = enabled,
                                    labelPosition = labelPosition,
                                )
                                CollectionField(
                                    choices = collectionChoices(state.collections),
                                    selectedId = state.collectionId,
                                    onSelect = onCollectionChange,
                                    enabled = enabled,
                                    labelPosition = labelPosition,
                                )
                            }

                            QuickAddTo.ExistingCard -> CardField(
                                name = if (state.targetsSystemCard) {
                                    state.systemCardTitle ?: stringResource(R.string.quick_add)
                                } else {
                                    state.pickedCardTitle ?: stringResource(R.string.none)
                                },
                                enabled = enabled,
                                labelPosition = labelPosition,
                                onClick = onPickCard,
                            )
                        }
                    }
                }
                itemsIndexed(state.entries, key = { _, entry -> entry.id }) { index, entry ->
                    Column(
                        rows.row(entry.id, keepsFocus = false).testTag(prayerTestTag(entry.id)),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        PrayerFields(
                            entry = entry,
                            number = index + 1,
                            enabled = enabled,
                            labelPosition = labelPosition,
                            detailsMaxHeight = detailsMaxHeight,
                            onRemove = if (state.entries.size > 1 || entry.id in state.addedBack) {
                                { onRemovePrayer(entry.id) }
                            } else {
                                null
                            },
                        )
                    }
                }
                extra(state)
                item(key = "add-prayer") { AddPrayerButton(enabled, onAddPrayer) }
            }
            if (state.isSaving) AppProgressIndicator(Modifier.align(Alignment.Center))
        }
    }

    state.saveFailure?.let {
        CollectionErrorDialog(stringResource(R.string.couldnt_save), it.message, onDismissSaveFailure)
    }
    state.readFailure?.let {
        CollectionErrorDialog(stringResource(R.string.cant_load_cards), it.message, onDismissReadFailure)
    }
}

/** The tag of the fields of the prayer with the entry ID [id], by which a test tells them apart. */
internal fun prayerTestTag(id: Int): String = "prayer-$id"

@Composable
internal fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.semantics { heading() },
        color = PracticingPrayerTheme.colors.accentText,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun AddTo(selected: QuickAddTo, enabled: Boolean, onSelect: (QuickAddTo) -> Unit) {
    Column {
        SectionHeading(stringResource(R.string.add_to), Modifier.padding(bottom = 4.dp))
        SegmentButtons(
            choices = QuickAddTo.entries,
            selected = selected,
            onSelect = onSelect,
            label = {
                when (it) {
                    QuickAddTo.NewCard -> stringResource(R.string.new_card)
                    QuickAddTo.ExistingCard -> stringResource(R.string.existing_card)
                }
            },
            enabled = enabled,
        )
    }
}

/** Loose Cards, then the person's collections. */
@Composable
private fun collectionChoices(collections: List<ListedCollection>): List<CollectionChoice> =
    listOf(CollectionChoice(0, stringResource(R.string.loose_cards))) +
        collections.map { CollectionChoice(it.id, it.name, it.isLocked) }

/** The chosen card in an outlined field that is one button, so it takes no cursor and shows no keyboard. */
@Composable
internal fun CardField(
    name: String,
    enabled: Boolean,
    onClick: () -> Unit,
    labelPosition: TextFieldLabelPosition = TextFieldLabelPosition.Attached(),
) {
    val label = stringResource(R.string.card)
    val spoken = stringResource(R.string.label_and_value, label, name)
    val interactions = remember { MutableInteractionSource() }
    val text = remember(name) { TextFieldState(name) }
    val open = opensPage("card", onClick)
    Box(
        // The TalkBack stop is here, because these semantics clear those of the button over the field.
        Modifier.fillMaxWidth().talkBackStop("card").clearAndSetSemantics {
            contentDescription = spoken
            role = Role.Button
            if (!enabled) disabled()
            onClick {
                if (enabled) open()
                true
            }
        },
    ) {
        OutlinedTextField(
            state = text,
            modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false },
            enabled = enabled,
            readOnly = true,
            labelPosition = labelPosition,
            label = { Text(label) },
            trailingIcon = { Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null) },
            colors = editorFieldColors(),
            // Draws the focused outline and label while the button over the field has the focus.
            interactionSource = interactions,
        )
        // Over the field, which would otherwise take the tap for itself.
        Box(
            Modifier.matchParentSize().keptAfterRebuild("card").focusRing(RoundedCornerShape(4.dp)).clickable(
                interactionSource = interactions,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = open,
            ),
        )
    }
}

/** The heading and fields of one prayer, with [onRemove] null for one that cannot be deleted. */
@Composable
private fun ColumnScope.PrayerFields(
    entry: QuickAddEntry,
    number: Int,
    enabled: Boolean,
    labelPosition: TextFieldLabelPosition,
    detailsMaxHeight: Dp,
    onRemove: (() -> Unit)?,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SectionHeading(stringResource(R.string.prayer_number, number), Modifier.weight(1f))
        if (onRemove != null) {
            IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    contentDescription = stringResource(R.string.delete_prayer_number, number),
                )
            }
        }
    }
    NameField(
        state = entry.title,
        label = stringResource(R.string.title),
        enabled = enabled,
        labelPosition = labelPosition,
        focusName = "title-${entry.id}",
    )
    DetailsField(
        details = entry.details,
        maxHeight = detailsMaxHeight,
        labelPosition = labelPosition,
        enabled = enabled,
        focusName = "details-${entry.id}",
    )
}

/**
 * The Details of a prayer, no taller than [maxHeight], the space its editor has, so that its box can sit
 * above the keyboard. It keeps [MinDetailsHeight] in a shorter space.
 */
@Composable
internal fun DetailsField(
    details: TextFieldState,
    maxHeight: Dp,
    labelPosition: TextFieldLabelPosition,
    enabled: Boolean = true,
    focusName: String = stringResource(R.string.details),
) {
    OutlinedTextField(
        state = details,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight.coerceAtLeast(MinDetailsHeight))
            .keepsFocus(focusName)
            .boxAboveKeyboard()
            .fieldKeys(),
        enabled = enabled,
        labelPosition = labelPosition,
        label = { Text(stringResource(R.string.details)) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8),
        colors = editorFieldColors(),
    )
}

@Composable
private fun AddPrayerButton(enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRing(CircleShape),
        enabled = enabled,
    ) {
        Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.add_prayer), textAlign = TextAlign.Center, style = ButtonTextStyle)
    }
}

private const val LONG_NAME = "Unreached people groups of the world and the teams that serve among them"

private val previewCollections = listOf("Church", LONG_NAME).mapIndexed { index, name ->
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

private fun previewState(
    addTo: QuickAddTo = QuickAddTo.ExistingCard,
    entries: List<QuickAddEntry> = listOf(QuickAddEntry(0, "Safe travel for Mom")),
) = QuickAddState(
    addTo = addTo,
    entries = entries,
    startingEntries = listOf(QuickAddText(0, "", "")),
    preselectsSystemCard = true,
    collections = previewCollections,
)

@Composable
private fun QuickAddPreview(state: QuickAddState, cardTitle: String = "") {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
    ) {
        PracticingPrayerTheme {
            QuickAddContent(
                title = stringResource(R.string.quick_add),
                state = state,
                cardTitle = rememberTextFieldState(cardTitle),
                onAddToChange = {},
                onCollectionChange = {},
                onPickCard = {},
                onAddPrayer = {},
                onRemovePrayer = {},
                onSave = {},
                onDismissSaveFailure = {},
                onDismissReadFailure = {},
                onClose = {},
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun QuickAddExistingCardPreview() = QuickAddPreview(previewState())

@FormFactorPreviews
@Composable
private fun QuickAddNewCardPreview() = QuickAddPreview(
    state = previewState(
        addTo = QuickAddTo.NewCard,
        entries = listOf(
            QuickAddEntry(0, "Safe travel for Mom", "She drives home on Friday."),
            QuickAddEntry(1),
        ),
    ).copy(collectionId = 2),
    cardTitle = "Sarah Mitchell and her family as they settle into a new town",
)

@FormFactorPreviews
@Composable
private fun QuickAddSavingPreview() = QuickAddPreview(previewState().copy(isSaving = true))

@FormFactorPreviews
@Composable
private fun QuickAddCouldntSavePreview() =
    QuickAddPreview(previewState().copy(saveFailure = ChangeFailure("The database is full.")))

@FormFactorPreviews
@Composable
private fun QuickAddCantLoadPreview() =
    QuickAddPreview(previewState().copy(readFailure = ChangeFailure("The database is busy.")))
