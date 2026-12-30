package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.SavedStateHandleSaveableApi
import androidx.lifecycle.viewmodel.compose.saveable
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutationError
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.tags.trimSpace
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The card editor's calls into the database. Every function blocks. */
interface CardEditorStore {
    /** The stored card under its real name, or null when none has the id. */
    fun card(id: Long): PrayerCardRecord?

    fun collections(): List<CardBoxRecord>

    /** 0 when there is no Archived Cards. */
    fun archivedFolderId(): Long

    fun prayerCount(cardId: Long): Int

    fun create(draft: CardDraft, now: LocalDateTime)

    fun update(id: Long, draft: CardDraft, now: LocalDateTime)

    fun archive(id: Long, now: LocalDateTime)

    fun unarchive(id: Long, now: LocalDateTime)

    fun delete(id: Long)
}

/** No owner is verified here, so the database refuses a write that would lower a card's protection. */
class DatabaseCardEditorStore(
    private val database: PrayerDatabase,
    private val preferences: AppPreferences,
) : CardEditorStore {
    private val mutations = CardMutations(database, preferences)

    // The row itself, because a list query masks a locked name, which a save would then keep.
    override fun card(id: Long): PrayerCardRecord? = database.read { PrayerCardRecord.fetch(it, id) }

    override fun collections(): List<CardBoxRecord> = CollectionStore(database).collections()

    override fun archivedFolderId(): Long = preferences.archivedFolderId.toLong()

    override fun prayerCount(cardId: Long): Int = PrayerStore(database).prayers(cardId).size

    override fun create(draft: CardDraft, now: LocalDateTime) {
        mutations.create(draft, now)
    }

    override fun update(id: Long, draft: CardDraft, now: LocalDateTime) =
        mutations.update(id, draft, now, ownerVerified = false)

    override fun archive(id: Long, now: LocalDateTime) = mutations.archive(id, now, ownerVerified = false)

    override fun unarchive(id: Long, now: LocalDateTime) = mutations.unarchive(id, now, ownerVerified = false)

    override fun delete(id: Long) = mutations.delete(id)
}

enum class CardEditorPhase {
    /** The first read of an existing card has not returned. */
    Loading,
    Ready,

    /** The existing card is gone or could not be read. */
    Unreadable,
}

/** How the editor's work ended. [closesCardPage] is for a card that its page no longer shows. */
enum class CardEditorEnd(val closesCardPage: Boolean) {
    Saved(closesCardPage = false),
    Archived(closesCardPage = true),
    Unarchived(closesCardPage = false),
    Deleted(closesCardPage = true),
}

/** A read or write that failed. [message] is the exception's own, when it has one. */
data class CardEditorFailure(val message: String?)

/** What the editor shows, apart from the title, which its text field holds. */
data class CardEditorState(
    val isNew: Boolean,
    val phase: CardEditorPhase = CardEditorPhase.Ready,
    /** The first read has returned, whether or not it worked. */
    val isRead: Boolean = false,
    /** The chosen collection, where 0 is Loose Cards. */
    val boxId: Long = 0,
    /** What the editor opened with, which the fields are compared with. */
    val openedTitle: String = "",
    val openedBoxId: Long = 0,
    /** The person's own collections that may be named, from A to Z. */
    val collections: List<ListedCollection> = emptyList(),
    /** The system collection or Archived Cards that holds the stored card. */
    val systemBox: CardBoxRecord? = null,
    /** The stored name, which the delete question shows. */
    val storedTitle: String? = null,
    val isArchived: Boolean = false,
    /** Every prayer on the card, and null until it is read. */
    val prayerCount: Int? = null,
    /** A save, archive or delete is running. */
    val isBusy: Boolean = false,
    /** Set when one of those ended well, so the editor closes. */
    val end: CardEditorEnd? = null,
    val failure: CardEditorFailure? = null,
    /** How often "Save and Add Another" emptied the title. */
    val clearings: Int = 0,
) {
    private val isIdle: Boolean get() = !isBusy && end == null

    /** Whether the stored card can be archived, unarchived or deleted. */
    val canChangeStored: Boolean get() = !isNew && phase == CardEditorPhase.Ready && isRead && isIdle

    val canDelete: Boolean get() = canChangeStored && prayerCount != null

    fun isChanged(title: CharSequence): Boolean =
        phase == CardEditorPhase.Ready && (title.toString() != openedTitle || boxId != openedBoxId)

    fun canSave(title: CharSequence): Boolean =
        phase == CardEditorPhase.Ready && isRead && isIdle && title.toString().trimSpace().isNotEmpty()
}

/** What has to survive process death, beside the title field. */
@Serializable
private data class KeptCard(
    val boxId: Long,
    val openedTitle: String,
    val openedBoxId: Long,
    val isFilled: Boolean,
    val isStartSettled: Boolean,
    val clearings: Int,
)

private const val KEPT_KEY = "editor"

/**
 * The editor of a new card, or of the card [cardId]. A new card starts in [collectionId] when that is one
 * of the person's collections. The calls of [store] block, so they run on [ioDispatcher]. [announce]
 * shows a result message.
 */
@OptIn(SavedStateHandleSaveableApi::class)
class CardEditorModel(
    private val cardId: Long?,
    collectionId: Long?,
    private val store: CardEditorStore,
    private val savedState: SavedStateHandle,
    private val announce: (message: Int) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    val title: TextFieldState = savedState.saveable("title", saver = TextFieldState.Saver) { TextFieldState() }

    private val restored: KeptCard? = savedState.get<String>(KEPT_KEY)?.let { Json.decodeFromString<KeptCard>(it) }

    /** Whether the stored card has filled the fields, which no later read may do again. */
    private var isFilled = restored?.isFilled ?: false

    /** Whether a new card's starting collection was checked against the stored ones. */
    private var isStartSettled = restored?.isStartSettled ?: false

    private val mutableState = MutableStateFlow(initialState(if (cardId == null) collectionId ?: 0 else 0))
    val state: StateFlow<CardEditorState> = mutableState.asStateFlow()

    private var isStarted = false

    /** Reads the card and the collections, once. It never writes over an edit. */
    fun load() {
        if (isStarted) return
        isStarted = true
        viewModelScope.launch {
            var card: PrayerCardRecord? = null
            var folder = 0L
            try {
                withContext(ioDispatcher) {
                    folder = store.archivedFolderId()
                    if (cardId != null) card = store.card(cardId) ?: throw CardMutationError.CardNotFound(cardId)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                unreadable(error)
                return@launch
            }

            var boxes: List<CardBoxRecord>? = null
            var prayerCount: Int? = null
            var failure: CardEditorFailure? = null
            try {
                withContext(ioDispatcher) {
                    boxes = store.collections()
                    if (cardId != null) prayerCount = store.prayerCount(cardId)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failure = CardEditorFailure(error.localizedMessage)
            }
            show(card, folder, boxes, prayerCount, failure)
        }
    }

    fun chooseCollection(id: Long) = change { it.copy(boxId = id) }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    fun save() {
        val current = state.value
        val typed = title.text.toString()
        if (!current.canSave(typed)) return
        perform {
            val now = LocalDateTime.now()
            if (cardId == null) {
                withContext(ioDispatcher) { store.create(CardDraft(typed.trimSpace(), current.boxId), now) }
            } else if (current.isChanged(typed)) {
                withContext(ioDispatcher) {
                    // The editor has no protection field, so what is stored now goes back.
                    val stored = store.card(cardId) ?: throw CardMutationError.CardNotFound(cardId)
                    val mode = stored.protectionMode ?: CardProtectionMode.Unprotected
                    store.update(cardId, CardDraft(typed.trimSpace(), current.boxId, mode), now)
                }
            }
            announce(R.string.card_saved)
            finish(CardEditorEnd.Saved)
        }
    }

    /** Saves a new card and empties the title for the next one, in the same collection. */
    fun saveAndAddAnother() {
        val current = state.value
        val typed = title.text.toString()
        if (cardId != null || !current.canSave(typed)) return
        perform {
            withContext(ioDispatcher) {
                store.create(CardDraft(typed.trimSpace(), current.boxId), LocalDateTime.now())
            }
            announce(R.string.card_saved)
            title.empty()
            change { it.copy(clearings = it.clearings + 1) }
        }
    }

    // These write the stored card, so an unsaved title or collection has no part in them.
    fun archive() = writeStored(CardEditorEnd.Archived) { store.archive(it, LocalDateTime.now()) }

    fun unarchive() = writeStored(CardEditorEnd.Unarchived) { store.unarchive(it, LocalDateTime.now()) }

    fun delete() {
        if (state.value.canDelete) writeStored(CardEditorEnd.Deleted, store::delete)
    }

    private fun writeStored(end: CardEditorEnd, write: (Long) -> Unit) {
        val id = cardId ?: return
        if (!state.value.canChangeStored) return
        perform {
            withContext(ioDispatcher) { write(id) }
            finish(end)
        }
    }

    private fun finish(end: CardEditorEnd) = mutableState.update { it.copy(end = end) }

    private fun perform(work: suspend () -> Unit) {
        mutableState.update { it.copy(isBusy = true, failure = null) }
        viewModelScope.launch {
            // A write that has started finishes, and says so, when the editor closes while it runs.
            withContext(NonCancellable) {
                try {
                    work()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    mutableState.update { it.copy(failure = CardEditorFailure(error.localizedMessage)) }
                }
                mutableState.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun show(
        card: PrayerCardRecord?,
        folder: Long,
        boxes: List<CardBoxRecord>?,
        prayerCount: Int?,
        failure: CardEditorFailure?,
    ) {
        // Hidden ones among them, which are kept as a starting collection without being named.
        val own = boxes?.filter { !it.isSystem && it.id != folder }
        val storedBoxId = card?.boxId ?: 0
        if (card != null && !isFilled) {
            isFilled = true
            title.fill(card.title)
            mutableState.update { it.copy(boxId = storedBoxId, openedTitle = card.title, openedBoxId = storedBoxId) }
        }
        if (cardId == null && own != null && !isStartSettled) {
            isStartSettled = true
            mutableState.update { current ->
                val opened = current.openedBoxId
                val start = if (own.any { it.id == opened }) opened else 0
                // A pick made before this read stays.
                current.copy(boxId = if (current.boxId == opened) start else current.boxId, openedBoxId = start)
            }
        }
        val byName = compareBy<CardBoxRecord, String>(TextOrder.localizedCaseInsensitive()) { it.name }
            .thenBy { it.id }
        change {
            it.copy(
                phase = CardEditorPhase.Ready,
                isRead = true,
                collections = CollectionProtection.listed(own.orEmpty().sortedWith(byName), isSessionUnlocked = false),
                systemBox = if (card == null) {
                    null
                } else {
                    boxes?.firstOrNull { box -> box.id == storedBoxId && (box.isSystem || box.id == folder) }
                },
                storedTitle = card?.title,
                isArchived = card != null && folder != 0L && storedBoxId == folder,
                prayerCount = prayerCount,
                failure = failure,
            )
        }
    }

    private fun unreadable(error: Exception) {
        title.empty()
        mutableState.update {
            it.copy(
                phase = CardEditorPhase.Unreadable,
                isRead = true,
                failure = CardEditorFailure(error.localizedMessage),
            )
        }
    }

    private fun initialState(start: Long): CardEditorState = CardEditorState(
        isNew = cardId == null,
        phase = if (cardId == null) CardEditorPhase.Ready else CardEditorPhase.Loading,
        boxId = restored?.boxId ?: start,
        openedTitle = restored?.openedTitle.orEmpty(),
        openedBoxId = restored?.openedBoxId ?: start,
        clearings = restored?.clearings ?: 0,
    )

    private fun change(change: (CardEditorState) -> CardEditorState) {
        mutableState.update(change)
        val current = state.value
        savedState[KEPT_KEY] = Json.encodeToString(
            KeptCard(
                boxId = current.boxId,
                openedTitle = current.openedTitle,
                openedBoxId = current.openedBoxId,
                isFilled = isFilled,
                isStartSettled = isStartSettled,
                clearings = current.clearings,
            ),
        )
    }

    // With no undo history, because undo must not bring back what was there before.
    @OptIn(ExperimentalFoundationApi::class)
    private fun TextFieldState.fill(text: String) {
        setTextAndPlaceCursorAtEnd(text)
        undoState.clearHistory()
    }

    @OptIn(ExperimentalFoundationApi::class)
    private fun TextFieldState.empty() {
        clearText()
        undoState.clearHistory()
    }
}
