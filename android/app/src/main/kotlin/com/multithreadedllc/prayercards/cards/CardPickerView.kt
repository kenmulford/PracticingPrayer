package com.multithreadedllc.prayercards.cards

import android.util.Log
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.multithreadedllc.prayercards.AnnounceResult
import com.multithreadedllc.prayercards.EscapeActsAsBack
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.HighPriorityAnnouncementHost
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListDialog
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ResultAnnouncement
import com.multithreadedllc.prayercards.SearchBar
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.trimmed
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListFilter
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.confidential.ProtectedSavedState
import java.io.Serializable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The test tag of the chosen card's check, which TalkBack passes over. */
internal const val CARD_PICKER_CHECK_TAG = "card-picker-check"

/** A collection's cards as the picker draws them. */
internal data class PickerSection(val section: CardSection, val isLocked: Boolean)

/** A collection with no card to list is left out, and so is a Hidden one while locked. */
internal fun pickerSections(list: CardList, isSessionUnlocked: Boolean): List<PickerSection> =
    list.sections.mapNotNull { section ->
        val box = section.box
        when {
            section.cards.isEmpty() -> null
            box == null -> PickerSection(section, isLocked = false)
            else -> CollectionProtection.listed(listOf(box), isSessionUnlocked)
                .firstOrNull()
                ?.let { PickerSection(section, it.isLocked) }
        }
    }

internal sealed interface CardPickerState {
    data object Loading : CardPickerState

    /**
     * [searchText] is what [sections] were read with, which the field can be ahead of, and
     * [isSessionUnlocked] the lock state of that read.
     */
    data class Loaded(
        val sections: List<PickerSection>,
        val searchText: String = "",
        val isSessionUnlocked: Boolean = false,
    ) : CardPickerState

    data object Failed : CardPickerState
}

// Serializable, because a lazy list saves its keys.
private data class CollectionKey(val id: Long) : Serializable

private data class CardKey(val id: Long) : Serializable

/**
 * The "Select Card" picker, a page that opens no window and takes its form from [ListDialog] in the
 * caller's dialog, which the caller leaves its own content out of meanwhile. A tap on a card calls [onSelect]
 * and then [onDismiss], and closing without a choice calls [onDismiss] alone. A tap on a masked card
 * calls [onMaskedSelect] alone, and [isPickFailed] says that its card could not be read after the
 * unlock. The caller holds whether the picker shows, in saveable state. [announce] speaks how many cards a
 * search leaves.
 */
@Composable
fun CardPickerView(
    database: PrayerDatabase,
    session: ConfidentialSession,
    selectedCardId: Long?,
    onSelect: (cardId: Long, title: String) -> Unit,
    onMaskedSelect: (cardId: Long) -> Unit,
    onDismiss: () -> Unit,
    isPickFailed: Boolean = false,
    onRetryPick: () -> Unit = {},
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    announce: (message: String) -> Unit = HighPriorityAnnouncement::post,
) {
    // Not tied to the lifecycle, because the lock comes as the app stops and no name may wait for the return.
    val isUnlocked by session.isUnlocked.collectAsState()
    var searchText by rememberSaveable { mutableStateOf("") }
    // Above the loading branch, so that a restored position waits there for the first read.
    val listState = rememberLazyListState()
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<CardPickerState>(CardPickerState.Loading) }
    // Two fingers can tap two rows before the caller takes the picker away.
    var isPicked by remember { mutableStateOf(false) }

    LaunchedEffect(database, searchText, attempt, isUnlocked) {
        val query = searchText
        val isSessionUnlocked = isUnlocked
        val result = try {
            withContext(ioDispatcher) {
                val list = database.cardList(CardListFilter(searchText = query), isSessionUnlocked)
                CardPickerState.Loaded(pickerSections(list, isSessionUnlocked), query, isSessionUnlocked)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            // The class only, because an exception's message can quote a card.
            Log.w("CardPickerView", "Could not read the cards: ${error.javaClass.simpleName}")
            CardPickerState.Failed
        }
        // A read of the unlocked names can end after a lock.
        if (session.isOutdated(isSessionUnlocked)) return@LaunchedEffect
        val shown = state as? CardPickerState.Loaded
        // The list would otherwise hold on to its first row, with the rows of a wider search above it.
        if (shown != null && shown.searchText != query) listState.requestScrollToItem(0)
        state = result
    }

    // Beside the search text, so that what was said is saved with it.
    AnnouncePickerResult(
        state = if (isPickFailed) CardPickerState.Failed else state,
        searchText = searchText,
        isSessionUnlocked = isUnlocked,
        announce = announce,
    )

    // Composed after the caller's handlers and its dialog's own, so that back and Escape close only the page.
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        onBackCompleted = onDismiss,
    )
    EscapeActsAsBack()
    ProtectedSavedState {
        CardPickerContent(
            state = if (isPickFailed) CardPickerState.Failed else state,
            searchText = searchText,
            selectedCardId = selectedCardId,
            onSearchTextChange = { searchText = it },
            onPick = { cardId, title ->
                if (!isPicked) {
                    isPicked = true
                    onSelect(cardId, title)
                    onDismiss()
                }
            },
            onPickMasked = { cardId -> if (!isPicked) onMaskedSelect(cardId) },
            onRetry = {
                onRetryPick()
                attempt++
            },
            onNavigateUp = onDismiss,
            listState = listState,
            isSessionUnlocked = isUnlocked,
        )
    }
    HighPriorityAnnouncementHost()
}

@Composable
private fun AnnouncePickerResult(
    state: CardPickerState,
    searchText: String,
    isSessionUnlocked: Boolean,
    announce: (message: String) -> Unit,
) {
    val search = searchText.trimmed()
    val isNarrowed = state != CardPickerState.Failed && search.isNotEmpty()
    // Not the rows of an earlier search, and not the names of an unlocked read after a lock.
    val listed = (state as? CardPickerState.Loaded)
        ?.takeIf { it.searchText == searchText && !(it.isSessionUnlocked && !isSessionUnlocked) }
    val text = listed?.let {
        val count = it.sections.sumOf { shown -> shown.section.cards.size }
        ResultAnnouncement.text(
            isNarrowed = isNarrowed,
            count = count,
            countText = pluralStringResource(R.plurals.card_count, count, count),
            emptyTitle = stringResource(R.string.no_results_for, it.searchText),
            filteredBy = null,
        )
    }
    AnnounceResult(isNarrowed, search, text, announce)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardPickerContent(
    state: CardPickerState,
    searchText: String,
    selectedCardId: Long?,
    onSearchTextChange: (String) -> Unit,
    onPick: (cardId: Long, title: String) -> Unit,
    onPickMasked: (cardId: Long) -> Unit,
    onRetry: () -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    isSessionUnlocked: Boolean = false,
) {
    // The locked read starts after this composition and can be slow or fail, so it cannot be what hides them.
    val isStale = state is CardPickerState.Loaded && state.isSessionUnlocked && !isSessionUnlocked
    val shown = if (isStale) CardPickerState.Loading else state
    val content = when (shown) {
        CardPickerState.Loading -> ListContentState.Loading
        CardPickerState.Failed -> ListContentState.Error(stringResource(R.string.cant_load_cards), onRetry)
        is CardPickerState.Loaded -> when {
            shown.sections.isNotEmpty() -> ListContentState.Content
            shown.searchText.isEmpty() -> ListContentState.Empty(stringResource(R.string.no_cards))
            else -> ListContentState.NoResults(shown.searchText)
        }
    }
    ListDialog(
        title = stringResource(R.string.select_card),
        state = content,
        onCloseRequest = onNavigateUp,
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.select_card)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.navigate_up),
                        )
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
        },
        header = {
            SearchBar(
                text = searchText,
                onTextChange = onSearchTextChange,
                placeholder = stringResource(R.string.search_cards),
            )
        },
    ) { contentPadding ->
        val sections = (shown as? CardPickerState.Loaded)?.sections.orEmpty()
        LazyColumn(Modifier.fillMaxWidth(), state = listState, contentPadding = contentPadding) {
            sections.forEach { (section, isLocked) ->
                item(key = CollectionKey(section.boxId), contentType = "header") {
                    val name = section.box?.name ?: stringResource(R.string.loose_cards)
                    CollectionHeader(name, isLocked)
                }
                items(section.cards, key = { CardKey(it.card.id) }, contentType = { "card" }) { item ->
                    CardRow(
                        item = item,
                        isChosen = item.card.id == selectedCardId,
                        onClick = {
                            if (item.isMasked) onPickMasked(item.card.id) else onPick(item.card.id, item.card.title)
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun CollectionHeader(
    name: String,
    isLocked: Boolean,
    color: Color = PracticingPrayerTheme.colors.accentText,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    CompositionLocalProvider(LocalContentColor provides color) {
        ProvideTextStyle(style) {
            CollectionNameLabel(
                name = name,
                isLocked = isLocked,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) { heading() }
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
    }
}

/** A Locked card's row never draws the card's name, and a tap on it asks to unlock. */
@Composable
private fun CardRow(item: CardListItem, isChosen: Boolean, onClick: () -> Unit) {
    val lockedDescription = stringResource(R.string.protected_locked)
    ListItem(
        headlineContent = {
            if (item.isMasked) {
                // Compose reads the words inside a row after the row's own description.
                Text(stringResource(R.string.protected_label), Modifier.semantics { hideFromAccessibility() })
            } else {
                Text(item.card.title)
            }
        },
        modifier = Modifier
            .focusRing(RectangleShape)
            .selectable(selected = isChosen, onClick = onClick)
            .semantics { if (item.isMasked) contentDescription = lockedDescription },
        leadingContent = if (item.isMasked) {
            { Icon(painterResource(R.drawable.ic_lock), contentDescription = null) }
        } else {
            null
        },
        trailingContent = if (isChosen) {
            {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.testTag(CARD_PICKER_CHECK_TAG),
                )
            }
        } else {
            null
        },
    )
}

/**
 * Asks for the device owner and reads the name of the masked card [cardId] with [readTitle], which blocks.
 * Null when nothing may be picked. A failed read is thrown.
 */
internal suspend fun unlockedTitle(
    session: ConfidentialSession,
    cardId: Long,
    readTitle: (cardId: Long) -> String?,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): String? {
    // The picker closes on the pick, so the caller says the unlock once it can be heard.
    if (!session.authenticate(R.string.open_protected_card, announces = false)) return null
    val title = withContext(ioDispatcher) { readTitle(cardId) }
    // The app can have locked again while the prompt was ending or the card was being read.
    return title.takeIf { session.isUnlocked.value }
}

private const val OPEN_KEY = "isPickingCard"

/**
 * The card picker of a form: whether it shows, and the unlock that a tap on a masked card asks for. The
 * form's model holds it, so that a rotation while the prompt is up loses no pick. [readTitle] blocks.
 */
internal class FormCardPicker(
    private val savedState: SavedStateHandle,
    private val scope: CoroutineScope,
    private val session: ConfidentialSession,
    private val readTitle: (cardId: Long) -> String?,
    private val onPick: (cardId: Long, title: String) -> Unit,
    private val ioDispatcher: CoroutineDispatcher,
    /** Called after a tap here has unlocked the session, once the pick has closed the picker or has failed. */
    private val onUnlock: () -> Unit = {},
) {
    val isOpen: StateFlow<Boolean> = savedState.getStateFlow(OPEN_KEY, false)

    private val mutableHasFailed = MutableStateFlow(false)

    /** The card could not be read after the unlock. */
    val hasFailed: StateFlow<Boolean> = mutableHasFailed.asStateFlow()

    private var asking: Job? = null

    fun open() {
        savedState[OPEN_KEY] = true
    }

    /** A prompt that is still up then picks nothing. */
    fun close() {
        asking?.cancel()
        mutableHasFailed.value = false
        savedState[OPEN_KEY] = false
    }

    fun retry() {
        mutableHasFailed.value = false
    }

    fun pickMasked(cardId: Long) {
        if (asking?.isActive == true) return
        asking = scope.launch {
            val wasLocked = !session.isUnlocked.value
            try {
                val title = unlockedTitle(session, cardId, readTitle, ioDispatcher)
                if (title != null) {
                    onPick(cardId, title)
                    close()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                mutableHasFailed.value = true
            }
            if (wasLocked && session.isUnlocked.value) onUnlock()
        }
    }
}

private fun sampleCard(id: Long, title: String, isMasked: Boolean = false) = CardListItem(
    card = PrayerCardRecord(
        id = id,
        title = title,
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        isFavorite = false,
        isSystem = false,
        isImported = false,
        protectionMode = null,
        boxId = null,
        preArchiveBoxId = null,
        systemKey = null,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    activePrayerCount = null,
    previewTitles = emptyList(),
    hasAnsweredPrayers = null,
    isMasked = isMasked,
)

private fun sampleSection(id: Long, name: String?, isLocked: Boolean, vararg cards: CardListItem) = PickerSection(
    section = CardSection(
        boxId = id,
        box = name?.let {
            CardBoxRecord(
                id = id,
                name = it,
                isSystem = false,
                systemKey = null,
                sortOrder = 0,
                protectAllCards = isLocked,
                cardProtectionMode = CardProtectionMode.Unprotected,
                createdAtTicks = 0,
                updatedAtTicks = 0,
            )
        },
        cards = cards.toList(),
    ),
    isLocked = isLocked,
)

@FormFactorPreviews
@Composable
private fun CardPickerPreview() {
    PracticingPrayerTheme {
        CardPickerContent(
            state = CardPickerState.Loaded(
                listOf(
                    sampleSection(
                        0,
                        name = null,
                        isLocked = false,
                        sampleCard(1, "Sarah Mitchell"),
                        sampleCard(2, "Protected", isMasked = true),
                    ),
                    sampleSection(1, "Church", isLocked = true, sampleCard(3, "Protected", isMasked = true)),
                    sampleSection(
                        2,
                        "A collection with a name long enough to wrap onto a second line of a phone",
                        isLocked = false,
                        sampleCard(4, "Healing for a neighbor who is waiting on the results of a long test"),
                    ),
                ),
            ),
            searchText = "",
            selectedCardId = 1,
            onSearchTextChange = {},
            onPick = { _, _ -> },
            onPickMasked = {},
            onRetry = {},
            onNavigateUp = {},
        )
    }
}
