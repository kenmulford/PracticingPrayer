package com.multithreadedllc.prayercards.prayers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.DateField
import com.multithreadedllc.prayercards.DeleteButton
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.EditorScaffold
import com.multithreadedllc.prayercards.FormUnderPage
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TitleField
import com.multithreadedllc.prayercards.cards.CardPickerView
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.collections.rememberAnnouncer
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.confidential.ProtectedSavedState
import com.multithreadedllc.prayercards.editorEntry
import com.multithreadedllc.prayercards.fieldLabelPosition
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.notifications.NotificationAuthorization
import com.multithreadedllc.prayercards.notifications.SystemNotificationAuthorization
import com.multithreadedllc.prayercards.notifications.openNotificationSettings
import com.multithreadedllc.prayercards.notifications.rememberNotificationRequest
import com.multithreadedllc.prayercards.notifications.rememberNotificationStatus
import com.multithreadedllc.prayercards.opensPage
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import com.multithreadedllc.prayercards.settings.SharedPreferencesKeyValueStore
import com.multithreadedllc.prayercards.tags.TagPicker
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** The side padding of [EditorScaffold]'s fields, which a list row reaches over. */
internal val EditorSidePadding = 16.dp

private val FieldPadding = 12.dp

/**
 * Registers the prayer editor apart from the other screens, so that a UI test can show it alone.
 * [preferences] is null for the app's own settings file, and [notifications] for Android's own answer.
 */
internal fun EntryProviderScope<NavKey>.prayerEditorEntry(
    navigator: Navigator,
    reconcile: suspend () -> Unit,
    removeShownReminder: suspend (id: Long) -> Unit,
    session: ConfidentialSession,
    preferences: AppPreferences? = null,
    notifications: NotificationAuthorization? = null,
    database: () -> PrayerDatabase,
) {
    editorEntry<EditorRoute.PrayerEditor> { key ->
        PrayerEditorScreen(
            database = database(),
            session = session,
            prayerId = key.prayerId,
            cardId = key.cardId,
            // Only while the editor is on top, so that a second close never takes the screen under it.
            onClose = { navigator.goBack(key) },
            reconcile = reconcile,
            removeShownReminder = removeShownReminder,
            preferences = preferences,
            notifications = notifications,
        )
    }
}

/** The editor of a new prayer, or of the prayer [prayerId], in the window its caller gives it. */
@Composable
fun PrayerEditorScreen(
    database: PrayerDatabase,
    session: ConfidentialSession,
    prayerId: Long?,
    cardId: Long?,
    onClose: () -> Unit,
    reconcile: suspend () -> Unit,
    removeShownReminder: suspend (id: Long) -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    preferences: AppPreferences? = null,
    notifications: NotificationAuthorization? = null,
) {
    val announce = rememberAnnouncer()
    val screenContext = LocalContext.current
    val context = screenContext.applicationContext
    val model = viewModel {
        PrayerEditorModel(
            prayerId = prayerId,
            cardId = cardId,
            store = DatabasePrayerEditorStore(database),
            session = session,
            hidesCard = { ProtectedContent(database).hidesCard(it) },
            hidesPrayer = { ProtectedContent(database).hidesPrayer(it) },
            savedState = createSavedStateHandle(),
            announce = announce,
            preferences = preferences ?: AppPreferences(SharedPreferencesKeyValueStore.defaultFile(context)),
            reconcile = reconcile,
            removeShownReminder = removeShownReminder,
            ioDispatcher = ioDispatcher,
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    val isPickingCard by model.picker.isOpen.collectAsStateWithLifecycle()
    val isPickFailed by model.picker.hasFailed.collectAsStateWithLifecycle()
    val authorization = remember(notifications) { notifications ?: SystemNotificationAuthorization() }
    val status = rememberNotificationStatus(authorization)
    val requestNotifications = rememberNotificationRequest(authorization) { granted ->
        status.refresh()
        model.answerNotificationRequest(granted)
    }

    LaunchedEffect(model) { model.load() }
    LaunchedEffect(state.isFinished) { if (state.isFinished) onClose() }

    ProtectedSavedState(isProtected = { model.isProtected }) {
        var isPickingTags by rememberSaveable { mutableStateOf(false) }
        FormUnderPage(isPageOpen = isPickingCard || isPickingTags) {
            PrayerEditorContent(
                state = state,
                title = model.title,
                details = model.details,
                isNew = prayerId == null,
                onPickCard = model.picker::open,
                onPickTags = { isPickingTags = true },
                onAnsweredChange = model::setAnswered,
                onAnsweredOnChange = model::setAnsweredOn,
                onReminderChange = model::setReminder,
                onSave = model::save,
                onSaveAndAddAnother = model::saveAndAddAnother,
                onDelete = model::delete,
                onDismissRefusal = model::dismissRefusal,
                onDismissFailure = model::dismissFailure,
                onClose = onClose,
                areNotificationsRefused = status.current == NotificationPermissionStatus.Denied && !state.isAuthorizing,
                onRemindMeChange = { isOn -> if (model.setRemindMe(isOn, status.refresh())) requestNotifications() },
                onOpenSettings = { openNotificationSettings(screenContext) },
            )
        }
        if (isPickingCard) {
            CardPickerView(
                database = database,
                session = session,
                selectedCardId = state.cardId,
                onSelect = model::selectCard,
                onMaskedSelect = model.picker::pickMasked,
                onDismiss = model.picker::close,
                isPickFailed = isPickFailed,
                onRetryPick = model.picker::retry,
                ioDispatcher = ioDispatcher,
            )
        }
        TagPicker(
            isOpen = isPickingTags,
            selection = state.tagIds,
            onSelectionChange = model::selectTags,
            onClose = { isPickingTags = false },
            database = database,
        )
    }
}

/** What [PrayerEditorScreen] shows. */
@Composable
internal fun PrayerEditorContent(
    state: PrayerEditorState,
    title: TextFieldState,
    details: TextFieldState,
    isNew: Boolean,
    onPickCard: () -> Unit,
    onPickTags: () -> Unit,
    onAnsweredChange: (Boolean) -> Unit,
    onAnsweredOnChange: (LocalDate) -> Unit,
    onReminderChange: (ReminderValues) -> Unit,
    onSave: () -> Unit,
    onSaveAndAddAnother: () -> Unit,
    onDelete: () -> Unit,
    onDismissRefusal: () -> Unit,
    onDismissFailure: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    areNotificationsRefused: Boolean = false,
    onRemindMeChange: (Boolean) -> Unit = { onReminderChange(state.reminder.copy(isOn = it)) },
    onOpenSettings: () -> Unit = {},
) {
    val canSave by remember(state, title) { derivedStateOf { state.canSave(title.text) } }
    val isChanged by remember(state, title, details) {
        derivedStateOf { state.isChanged(title.text, details.text) }
    }
    var isAskingDelete by rememberSaveable { mutableStateOf(false) }
    val labelPosition = fieldLabelPosition()

    EditorScaffold(
        title = stringResource(if (isNew) R.string.new_prayer else R.string.edit_prayer),
        isChanged = isChanged,
        saveEnabled = canSave,
        isSaving = state.isBusy,
        onSave = onSave,
        onClose = onClose,
        modifier = modifier,
        snackbarHost = { AppSnackbarHost() },
        scrolls = false,
        titleLines = if (isLargeText()) 2 else 1,
    ) {
        BoxWithConstraints {
            // A Details field no taller than this scrolls its own text, which keeps its cursor line in view.
            val detailsMaxHeight = maxHeight - FieldPadding * 2
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = EditorSidePadding, vertical = FieldPadding),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (state.phase) {
                    PrayerEditorPhase.Loading -> AppProgressIndicator(
                        Modifier.align(Alignment.CenterHorizontally).padding(top = 32.dp),
                    )

                    PrayerEditorPhase.NotFound -> Text(
                        text = stringResource(R.string.prayer_not_found),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    )

                    PrayerEditorPhase.Ready -> {
                        CardField(
                            name = state.cardName?.takeIf { it.isNotEmpty() } ?: stringResource(R.string.select_card),
                            enabled = true,
                            onClick = onPickCard,
                            labelPosition = labelPosition,
                        )
                        TitleField(
                            title,
                            takesCursor = isNew,
                            clearings = state.clearings,
                            labelPosition = labelPosition,
                        )
                        DetailsField(details, detailsMaxHeight, labelPosition)
                        ReminderSection(
                            reminder = state.reminder,
                            firstDay = state.firstReminderDay,
                            enabled = !state.isBusy && !state.isAuthorizing,
                            onChange = onReminderChange,
                            onRemindMeChange = onRemindMeChange,
                            areNotificationsRefused = areNotificationsRefused,
                            onOpenSettings = onOpenSettings,
                        )
                        AnsweredRow(state.isAnswered, onAnsweredChange)
                        if (state.isAnswered) {
                            DateField(
                                label = stringResource(R.string.answered_on),
                                value = state.answeredOn,
                                onDateChange = onAnsweredOnChange,
                                lastDay = LocalDate.now(),
                            )
                        }
                        TagsRow(state.tagNames, onPickTags)
                        if (isNew) {
                            SaveAndAddAnotherButton(enabled = canSave, onClick = onSaveAndAddAnother)
                        } else {
                            DeleteButton(
                                R.string.delete_prayer,
                                enabled = !state.isBusy,
                                onClick = { isAskingDelete = true },
                            )
                        }
                    }
                }
            }
        }
    }

    // Its text quotes the title, which only a prayer that is shown may give.
    if (isAskingDelete && state.phase == PrayerEditorPhase.Ready) {
        DeletePrayerDialog(
            title = title.text.toString(),
            onDelete = {
                isAskingDelete = false
                onDelete()
            },
            onDismiss = { isAskingDelete = false },
        )
    }
    if (state.isRefused) {
        CollectionErrorDialog(
            title = stringResource(R.string.reminder),
            message = stringResource(R.string.pick_future_reminder_time),
            onDismiss = onDismissRefusal,
        )
    }
    state.failure?.let { CollectionErrorDialog(stringResource(R.string.couldnt_save), it.message, onDismissFailure) }
}

@Composable
private fun AnsweredRow(isAnswered: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.answered)) },
        modifier = Modifier
            .overSidePadding(EditorSidePadding)
            .focusRing(RectangleShape)
            .toggleable(value = isAnswered, role = Role.Switch, onValueChange = onChange),
        leadingContent = { Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null) },
        trailingContent = { Switch(checked = isAnswered, onCheckedChange = null) },
    )
}

/** The names sit beside "Tags", and at large text under it. */
@Composable
private fun TagsRow(names: List<String>, onClick: () -> Unit) {
    val chosen = names.joinToString()
    val under = isLargeText()
    val open = opensPage("tags", onClick)
    ListItem(
        headlineContent = {
            if (chosen.isEmpty() || under) {
                Text(stringResource(R.string.tags))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(R.string.tags), Modifier.alignByBaseline())
                    Text(
                        text = chosen,
                        modifier = Modifier.weight(1f).alignByBaseline(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.End,
                    )
                }
            }
        },
        modifier = Modifier
            .overSidePadding(EditorSidePadding)
            .keepsFocus("tags").focusRing(RectangleShape)
            .clickable(role = Role.Button, onClick = open)
            .semantics { heading() },
        supportingContent = if (under && chosen.isNotEmpty()) {
            { Text(chosen) }
        } else {
            null
        },
        leadingContent = { Icon(painterResource(R.drawable.ic_sell), contentDescription = null) },
    )
}

@Composable
private fun ColumnScope.SaveAndAddAnotherButton(enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRing(CircleShape),
        enabled = enabled,
    ) {
        Text(stringResource(R.string.save_and_add_another), textAlign = TextAlign.Center, style = ButtonTextStyle)
    }
}

/** Stretches a row over its parent's side [padding], so that the row's own padding lines it up with the fields. */
internal fun Modifier.overSidePadding(padding: Dp) = layout { measurable, constraints ->
    val side = padding.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = side * 2))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-side, 0) }
}

private val previewDay = LocalDate.of(2026, 3, 9)

private val previewTags = listOf("Health", "Unreached people groups of the world and the teams among them")
    .mapIndexed { index, name ->
        PrayerTagRecord(index + 1L, name, "#2E5A9A", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)
    }

@Composable
private fun PrayerEditorPreview(
    state: PrayerEditorState,
    isNew: Boolean,
    title: String = "",
    details: String = "",
) {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
    ) {
        PracticingPrayerTheme {
            PrayerEditorContent(
                state = state,
                title = rememberTextFieldState(title),
                details = rememberTextFieldState(details),
                isNew = isNew,
                onPickCard = {},
                onPickTags = {},
                onAnsweredChange = {},
                onAnsweredOnChange = {},
                onReminderChange = {},
                onSave = {},
                onSaveAndAddAnother = {},
                onDelete = {},
                onDismissRefusal = {},
                onDismissFailure = {},
                onClose = {},
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun NewPrayerEditorPreview() = PrayerEditorPreview(
    state = PrayerEditorState(
        answeredOn = previewDay,
        cardId = 1,
        cardName = "Sarah Mitchell",
        tags = previewTags,
        tagIds = setOf(1L),
    ),
    isNew = true,
    title = "Strength for physical therapy",
)

@FormFactorPreviews
@Composable
private fun RemindingPrayerEditorPreview() = PrayerEditorPreview(
    state = PrayerEditorState(
        answeredOn = previewDay,
        cardId = 1,
        cardName = "Sarah Mitchell",
        tags = previewTags,
        tagIds = setOf(1L),
        reminder = ReminderValues(
            isOn = true,
            frequency = PrayerFrequency.Weekly,
            minuteOfDay = 9 * 60,
            epochDay = previewDay.toEpochDay(),
            weekday = 1,
            dayOfMonth = previewDay.dayOfMonth,
        ),
    ),
    isNew = true,
    title = "Strength for physical therapy",
)

@FormFactorPreviews
@Composable
private fun AnsweredPrayerEditorPreview() = PrayerEditorPreview(
    state = PrayerEditorState(
        answeredOn = previewDay,
        cardId = 1,
        cardName = "Sarah Mitchell",
        isAnswered = true,
        tags = previewTags,
        tagIds = setOf(1L, 2L),
    ),
    isNew = false,
    title = "Strength for physical therapy and patience through the weeks of recovery",
    details = "Three sessions a week.\nThe first one is on Monday.",
)

@FormFactorPreviews
@Composable
private fun LoadingPrayerEditorPreview() = PrayerEditorPreview(
    state = PrayerEditorState(answeredOn = previewDay, phase = PrayerEditorPhase.Loading),
    isNew = false,
)

@FormFactorPreviews
@Composable
private fun MissingPrayerEditorPreview() = PrayerEditorPreview(
    state = PrayerEditorState(answeredOn = previewDay, phase = PrayerEditorPhase.NotFound),
    isNew = false,
)
