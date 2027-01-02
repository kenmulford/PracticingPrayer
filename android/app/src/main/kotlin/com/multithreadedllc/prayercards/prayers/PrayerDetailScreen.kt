package com.multithreadedllc.prayercards.prayers

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.NamesPane
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ReloadOnWrite
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.detailPaneMetadata
import com.multithreadedllc.prayercards.deviceFormatted
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.talkBackStop
import com.multithreadedllc.prayercards.trimmed
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.interactionCount
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.sharing.ShareButton
import com.multithreadedllc.prayercards.sharing.ShareFailureDialog
import com.multithreadedllc.prayercards.sharing.ShareIconButton
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import com.multithreadedllc.prayercards.sharing.ShareSheetEffect
import com.multithreadedllc.prayercards.tags.TagChip
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDateTime

/** The content's 600 dp and the 16 dp margin on each side of it. */
private val PageWidth = 632.dp

/** Registers the prayer's page under each destination's own key, so that its links stay in that destination. */
internal fun EntryProviderScope<NavKey>.prayerDetailEntries(
    database: () -> PrayerDatabase,
    navigator: Navigator,
    session: ConfidentialSession,
    afterPrayerTime: @Composable (reload: () -> Unit) -> Unit = {},
    reconcile: suspend () -> Unit,
) {
    @Composable
    fun Page(prayerId: Long, key: NavKey, cardKey: (Long) -> NavKey, tagKey: (Long) -> NavKey) =
        PrayerDetailEntry(database(), prayerId, navigator, session, reconcile, afterPrayerTime, key, cardKey, tagKey)

    entry<HomeRoute.Prayer> { Page(it.id, it, HomeRoute::Card, HomeRoute::TagPrayers) }
    entry<CardsRoute.Prayer> { Page(it.id, it, CardsRoute::Card, CardsRoute::TagPrayers) }
    entry<PrayersRoute.Prayer>(metadata = detailPaneMetadata(AppTab.Prayers)) {
        Page(it.id, it, PrayersRoute::Card, PrayersRoute::TagPrayers)
    }
    entry<TagsRoute.Prayer>(metadata = detailPaneMetadata(AppTab.Tags)) {
        Page(it.id, it, TagsRoute::Card, TagsRoute::OpenedTag)
    }
}

@Composable
private fun PrayerDetailEntry(
    database: PrayerDatabase,
    prayerId: Long,
    navigator: Navigator,
    session: ConfidentialSession,
    reconcile: suspend () -> Unit,
    afterPrayerTime: @Composable (reload: () -> Unit) -> Unit,
    key: NavKey,
    cardKey: (Long) -> NavKey,
    tagKey: (Long) -> NavKey,
) {
    val panes = navigator.panesOf(key)
    PrayerDetailScreen(
        prayerId = prayerId,
        database = database,
        session = session,
        reconcile = reconcile,
        afterPrayerTime = afterPrayerTime,
        onNavigateUp = { navigator.goBack(key) },
        onEdit = { navigator.open(EditorRoute.PrayerEditor(prayerId, cardId = null)) },
        onOpenCard = { navigator.open(cardKey(it)) },
        onOpenTag = { navigator.open(tagKey(it)) },
        isOnPaneList = isInTwoPanes() && navigator.isOverPrayersList(key),
        revision = panes?.revision ?: 0,
        onWrite = { panes?.wrote() },
    )
}

@Composable
fun PrayerDetailScreen(
    prayerId: Long,
    database: PrayerDatabase,
    session: ConfidentialSession,
    reconcile: suspend () -> Unit,
    onNavigateUp: () -> Unit,
    onEdit: () -> Unit,
    onOpenCard: (Long) -> Unit,
    onOpenTag: (Long) -> Unit,
    modifier: Modifier = Modifier,
    afterPrayerTime: @Composable (reload: () -> Unit) -> Unit = {},
    /** The page lies on the list of the pane beside it, so it has no way up and closes with its prayer. */
    isOnPaneList: Boolean = false,
    revision: Int = 0,
    onWrite: () -> Unit = {},
) {
    val cacheDirectory = LocalContext.current.cacheDir
    val model = viewModel {
        val prayers = PrayerStore(database)
        val tags = TagStore(database)
        PrayerDetailModel(
            prayerId = prayerId,
            session = session,
            readPrayers = { isSessionUnlocked, includesArchived ->
                prayers.prayers(
                    PrayerSegment.All,
                    isSessionUnlocked = isSessionUnlocked,
                    includesArchived = includesArchived,
                )
            },
            readTags = tags::tags,
            countPrayed = database::interactionCount,
            writeAnswered = { id, now -> prayers.markAnswered(id, now = now) },
            writeActive = prayers::markActive,
            writeDelete = prayers::delete,
            reconcile = reconcile,
            shareLauncher = ShareLauncher({ database }, cacheDirectory),
            savedState = createSavedStateHandle(),
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    var isAskingDelete by rememberSaveable { mutableStateOf(false) }
    val snackbar = LocalAppSnackbar.current
    val resources = LocalResources.current
    val closePage by rememberUpdatedState(onNavigateUp)

    // Also after an editor closes, which leaves the entry started and resumes it.
    LifecycleResumeEffect(model) {
        model.load()
        onPauseOrDispose {}
    }
    afterPrayerTime(model::load)
    ReloadOnWrite(revision, model::load)
    LaunchedEffect(model, state.result) {
        val result = state.result ?: return@LaunchedEffect
        snackbar.show(resources.getString(result.message))
        model.onResultShown()
        onWrite()
        if (result == PrayerResult.Deleted) closePage()
    }
    // NotFound follows only a read that worked.
    val isClosed = state.page == PrayerPage.Closed || (isOnPaneList && state.page == PrayerPage.NotFound)
    LaunchedEffect(isClosed) {
        if (isClosed) closePage()
    }

    ShareSheetEffect(state.share.pending, model::shareOpened)

    PrayerDetailContent(
        // So that a page on its way out of the pane never says "Prayer Not Found".
        state = if (isClosed) state.copy(page = PrayerPage.Closed) else state,
        isAskingDelete = isAskingDelete,
        onAskingDeleteChange = { isAskingDelete = it },
        onNavigateUp = onNavigateUp,
        onEdit = {
            model.onEditorOpened()
            onEdit()
        },
        onOpenCard = onOpenCard,
        onOpenTag = onOpenTag,
        onMarkAnswered = { model.markAnswered() },
        onMarkActive = { model.markActive() },
        onDelete = model::delete,
        onErrorShown = model::onErrorShown,
        modifier = modifier,
        onRetry = model::retry,
        onShare = model::share,
        onShareFailureShown = model::shareFailureShown,
        showsNavigateUp = !isOnPaneList,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrayerDetailContent(
    state: PrayerDetailState,
    isAskingDelete: Boolean,
    onAskingDeleteChange: (Boolean) -> Unit,
    onNavigateUp: () -> Unit,
    onEdit: () -> Unit,
    onOpenCard: (Long) -> Unit,
    onOpenTag: (Long) -> Unit,
    onMarkAnswered: () -> Unit,
    onMarkActive: () -> Unit,
    onDelete: () -> Unit,
    onErrorShown: () -> Unit,
    modifier: Modifier = Modifier,
    // Above the loading state, so that a restored position waits there for the first read.
    scrollState: ScrollState = rememberScrollState(),
    onRetry: () -> Unit = {},
    onShare: () -> Unit = {},
    onShareFailureShown: () -> Unit = {},
    showsNavigateUp: Boolean = true,
) {
    val loaded = state.page as? PrayerPage.Loaded
    NamesPane(loaded?.prayer?.title)
    ListScaffold(
        state = when (val page = state.page) {
            PrayerPage.Loading -> ListContentState.Loading
            PrayerPage.NotFound -> ListContentState.Empty(stringResource(R.string.prayer_not_found))
            is PrayerPage.Failed ->
                ListContentState.Error(stringResource(R.string.couldnt_update_prayer), page.message, onRetry)
            is PrayerPage.Loaded, PrayerPage.Closed -> ListContentState.Content
        },
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    if (showsNavigateUp) {
                        IconButton(onClick = onNavigateUp, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                            Icon(
                                painterResource(R.drawable.ic_arrow_back),
                                contentDescription = stringResource(R.string.navigate_up),
                            )
                        }
                    }
                },
                actions = {
                    if (loaded != null) {
                        if (loaded.shareButton.isShown) ShareIconButton(onShare, loaded.shareButton.isEnabled)
                        IconButton(onClick = onEdit, enabled = !state.isChanging, modifier = Modifier.keepsFocus("edit").focusRing(CircleShape, TouchTargetMargin)) {
                            Icon(
                                painterResource(R.drawable.ic_edit),
                                contentDescription = stringResource(R.string.edit_prayer),
                            )
                        }
                    }
                },
            )
        },
    ) { contentPadding ->
        if (loaded != null) {
            PrayerColumn(
                page = loaded,
                isChanging = state.isChanging,
                onOpenCard = onOpenCard,
                onOpenTag = onOpenTag,
                onMarkAnswered = onMarkAnswered,
                onMarkActive = onMarkActive,
                onAskDelete = { onAskingDeleteChange(true) },
                contentPadding = contentPadding,
                scrollState = scrollState,
            )
        }
    }

    if (loaded != null && isAskingDelete) {
        DeletePrayerDialog(
            title = loaded.prayer.title,
            onDelete = {
                onAskingDeleteChange(false)
                onDelete()
            },
            onDismiss = { onAskingDeleteChange(false) },
        )
    }
    state.error?.let { CollectionErrorDialog(stringResource(R.string.couldnt_update_prayer), it, onErrorShown) }
    ShareFailureDialog(state.share.failure, onShareFailureShown)
}

@Composable
private fun PrayerColumn(
    page: PrayerPage.Loaded,
    isChanging: Boolean,
    onOpenCard: (Long) -> Unit,
    onOpenTag: (Long) -> Unit,
    onMarkAnswered: () -> Unit,
    onMarkActive: () -> Unit,
    onAskDelete: () -> Unit,
    contentPadding: PaddingValues,
    scrollState: ScrollState,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(contentPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = PageWidth).fillMaxWidth()) {
            TitleAndDetails(page.prayer)
            PrayerRows(page, onOpenCard)
            if (page.tags.isNotEmpty()) Tags(page.tags, onOpenTag)
            PrayerButtons(
                isAnswered = page.prayer.isAnswered,
                enabled = !isChanging,
                onMarkAnswered = onMarkAnswered,
                onMarkActive = onMarkActive,
                onAskDelete = onAskDelete,
            )
        }
    }
}

@Composable
private fun TitleAndDetails(prayer: PrayerRequestRecord) {
    Column(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = prayer.title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        val details = prayer.details
        if (details != null && details.trimmed().isNotEmpty()) {
            Text(
                text = details,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun PrayerRows(page: PrayerPage.Loaded, onOpenCard: (Long) -> Unit) {
    val prayer = page.prayer
    val started = deviceFormatted(prayer.createdAtTicks) { context ->
        PrayerDetailModel.mediumDate(prayer.createdAtTicks, context)
    }
    HorizontalDivider()
    DetailRow(
        label = stringResource(R.string.card),
        value = page.cardTitle,
        modifier = Modifier
            .focusRing(RectangleShape)
            .talkBackStop("card-link")
            .clickable(role = Role.Button) { onOpenCard(prayer.prayerCardId) },
        valueColor = PracticingPrayerTheme.colors.accentText,
        valueWeight = FontWeight.Medium,
    )
    DetailRow(stringResource(R.string.started), started)
    DetailRow(
        label = stringResource(R.string.reminder),
        value = deviceFormatted(prayer) { context -> PrayerDetailModel.reminderSummary(prayer, context) },
    )
    val answeredAt = prayer.answeredAtTicks
    if (prayer.isAnswered && answeredAt != null) {
        DetailRow(
            label = stringResource(R.string.answered),
            value = deviceFormatted(answeredAt) { context -> PrayerDetailModel.mediumDate(answeredAt, context) },
        )
    }
    if (page.prayedCount > 0) {
        DetailRow(
            label = stringResource(R.string.prayed),
            value = pluralStringResource(R.plurals.times_since, page.prayedCount, page.prayedCount, started),
        )
    }
    if (prayer.isImported == true) {
        DetailRow(stringResource(R.string.source), stringResource(R.string.imported))
    }
}

/** A label and its value, read by TalkBack as one item. [modifier] covers the whole row. */
@Composable
private fun DetailRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = Color.Unspecified,
    valueWeight: FontWeight? = null,
) {
    // At large text the label stands over its value, so size and color are what tell the two apart.
    val isStacked = isLargeText()
    val colors = MaterialTheme.colorScheme
    val row = modifier
        .semantics(mergeDescendants = true) {}
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .padding(horizontal = 16.dp, vertical = 8.dp)
    val valueText: @Composable (Modifier, TextAlign) -> Unit = { valueModifier, align ->
        Text(
            text = value,
            modifier = valueModifier,
            color = valueColor.takeOrElse { if (isStacked) colors.onSurface else colors.onSurfaceVariant },
            fontWeight = valueWeight,
            textAlign = align,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    if (isStacked) {
        Column(row, verticalArrangement = Arrangement.Center) {
            Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            valueText(Modifier, TextAlign.Start)
        }
    } else {
        Row(
            modifier = row,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            // The weight is the value's, so that a long one wraps and leaves the label whole.
            valueText(Modifier.weight(1f), TextAlign.End)
        }
    }
    HorizontalDivider()
}

@Composable
private fun Tags(tags: List<PrayerTagRecord>, onOpenTag: (Long) -> Unit) {
    Text(
        text = stringResource(R.string.tags),
        modifier = Modifier
            .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp)
            .semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
    FlowRow(
        modifier = Modifier.padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = if (isLargeText()) 1 else Int.MAX_VALUE,
    ) {
        tags.forEach { tag ->
            TagChip(
                tag.name,
                tag.color,
                onClick = { onOpenTag(tag.id) },
                modifier = Modifier.talkBackStop("chip-${tag.id}"),
            )
        }
    }
}

@Composable
private fun PrayerButtons(
    isAnswered: Boolean,
    enabled: Boolean,
    onMarkAnswered: () -> Unit,
    onMarkActive: () -> Unit,
    onAskDelete: () -> Unit,
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val size = Modifier.fillMaxWidth().heightIn(min = 56.dp)
        // One button for both states, so a tap never removes the element TalkBack is on.
        FilledTonalButton(
            onClick = if (isAnswered) onMarkActive else onMarkAnswered,
            modifier = size.focusRing(CircleShape),
            enabled = enabled,
        ) {
            Icon(
                painterResource(if (isAnswered) R.drawable.ic_undo else R.drawable.ic_check),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(
                text = stringResource(if (isAnswered) R.string.mark_active else R.string.mark_answered),
                textAlign = TextAlign.Center,
                style = ButtonTextStyle,
            )
        }
        TextButton(
            onClick = onAskDelete,
            modifier = size.keepsFocus("delete").focusRing(CircleShape),
            enabled = enabled,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Text(stringResource(R.string.delete_prayer), textAlign = TextAlign.Center, style = ButtonTextStyle)
        }
    }
}

internal val previewPage = PrayerPage.Loaded(
    prayer = PrayerRequestRecord(
        id = 1,
        prayerCardId = 1,
        title = "Healing after knee surgery",
        details = "Praying for patience through physical therapy.",
        canNotify = true,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        answeredAtTicks = null,
        notifyHour = 9,
        notifyMinute = 0,
        notifyDayOfWeek = 0,
        notifyDayOfMonth = -1,
        notifyDateTicks = null,
        isImported = null,
        createdAtTicks = LocalDateTime.of(2026, 12, 11, 9, 0).ticks,
        updatedAtTicks = 0,
    ),
    cardTitle = "Sarah Mitchell",
    tags = listOf("Family" to "#B84040", "Health" to "#2E5A9A").mapIndexed { index, (name, color) ->
        PrayerTagRecord(index + 1L, name, color, isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)
    },
    prayedCount = 4,
    shareButton = ShareButton(isShown = true, isEnabled = true),
)

private val previewLongPage = PrayerPage.Loaded(
    prayer = previewPage.prayer.copy(
        title = "Healing for a neighbor who is waiting on the results of a long test before the winter",
        prayerFrequency = PrayerFrequency.Monthly,
        notifyDayOfMonth = 23,
        isAnswered = true,
        answeredAtTicks = LocalDateTime.of(2026, 12, 20, 0, 0).ticks,
        isImported = true,
    ),
    cardTitle = "The Mitchell family and everyone on their street",
    tags = previewPage.tags + PrayerTagRecord(
        3,
        "Unreached people groups of the world and the teams that serve among them",
        "#1E7870",
        isSystem = false,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    prayedCount = 1,
)

@Composable
private fun PrayerDetailPreview(state: PrayerDetailState, isAskingDelete: Boolean = false) {
    PracticingPrayerTheme {
        PrayerDetailContent(
            state = state,
            isAskingDelete = isAskingDelete,
            onAskingDeleteChange = {},
            onNavigateUp = {},
            onEdit = {},
            onOpenCard = {},
            onOpenTag = {},
            onMarkAnswered = {},
            onMarkActive = {},
            onDelete = {},
            onErrorShown = {},
        )
    }
}

@FormFactorPreviews
@Composable
private fun ActivePrayerPreview() = PrayerDetailPreview(PrayerDetailState(previewPage))

@FormFactorPreviews
@Composable
private fun AnsweredLongPrayerPreview() = PrayerDetailPreview(PrayerDetailState(previewLongPage))

@FormFactorPreviews
@Composable
private fun DeleteQuestionPrayerPreview() =
    PrayerDetailPreview(PrayerDetailState(previewPage), isAskingDelete = true)

@FormFactorPreviews
@Composable
private fun LoadingPrayerPreview() = PrayerDetailPreview(PrayerDetailState())

@FormFactorPreviews
@Composable
private fun MissingPrayerPreview() = PrayerDetailPreview(PrayerDetailState(PrayerPage.NotFound))

@FormFactorPreviews
@Composable
private fun FailedChangePrayerPreview() =
    PrayerDetailPreview(PrayerDetailState(previewPage, error = "No prayer has the id 1"))
