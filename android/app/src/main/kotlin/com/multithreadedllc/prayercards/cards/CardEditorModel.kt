package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.CloseMarker
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.SavedValuesKey
import com.multithreadedllc.prayercards.confidential.onEachLock
import com.multithreadedllc.prayercards.confidential.provideSavedValues
import com.multithreadedllc.prayercards.confidential.savedValues
import com.multithreadedllc.prayercards.empty
import com.multithreadedllc.prayercards.fill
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
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.trimmed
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

    /** A write that would lower the card's protection is refused unless [ownerVerified]. */
    fun update(id: Long, draft: CardDraft, now: LocalDateTime, ownerVerified: Boolean)

    fun archiveLowersProtection(id: Long): Boolean

    fun unarchiveLowersProtection(id: Long): Boolean

    fun archive(id: Long, now: LocalDateTime, ownerVerified: Boolean)

    fun unarchive(id: Long, now: LocalDateTime, ownerVerified: Boolean)

    fun delete(id: Long)
}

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

    override fun update(id: Long, draft: CardDraft, now: LocalDateTime, ownerVerified: Boolean) =
        mutations.update(id, draft, now, ownerVerified)

    override fun archiveLowersProtection(id: Long): Boolean = mutations.archiveLowersProtection(id)

    override fun unarchiveLowersProtection(id: Long): Boolean = mutations.unarchiveLowersProtection(id)

    override fun archive(id: Long, now: LocalDateTime, ownerVerified: Boolean) =
        mutations.archive(id, now, ownerVerified)

    override fun unarchive(id: Long, now: LocalDateTime, ownerVerified: Boolean) =
        mutations.unarchive(id, now, ownerVerified)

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

    /** A lock hides the card. Its page is taken off by the lock, or closes itself. */
    Locked(closesCardPage = false),
}

/** What the editor shows, apart from the title, which its text field holds. */
data class CardEditorState(
    val isNew: Boolean,
    val phase: CardEditorPhase = CardEditorPhase.Ready,
    /** The first read has returned, whether or not it worked. */
    val isRead: Boolean = false,
    /** The chosen collection, where 0 is Loose Cards. */
    val boxId: Long = 0,
    /** The card's own setting, not what it takes from its collection. */
    val protection: CardProtectionMode = CardProtectionMode.Unprotected,
    /** What the editor opened with, which the fields are compared with. */
    val openedTitle: String = "",
    val openedBoxId: Long = 0,
    val openedProtection: CardProtectionMode = CardProtectionMode.Unprotected,
    /** The person's own collections that may be named, from A to Z. */
    val collections: List<ListedCollection> = emptyList(),
    /** The system collection or Archived Cards that holds the stored card. */
    val systemBox: CardBoxRecord? = null,
    /** The stored name, which the delete question shows. */
    val storedTitle: String? = null,
    val isArchived: Boolean = false,
    /** Every prayer on the card, and null until it is read. */
    val prayerCount: Int? = null,
    /** A save, archive or delete is running, or the owner check before one. */
    val isBusy: Boolean = false,
    /** Set when one of those ended well, so the editor closes. */
    val end: CardEditorEnd? = null,
    val failure: ChangeFailure? = null,
    /** How often "Save and Add Another" emptied the title. */
    val clearings: Int = 0,
) {
    private val isIdle: Boolean get() = !isBusy && end == null

    /** Whether the stored card can be archived, unarchived or deleted. */
    val canChangeStored: Boolean get() = !isNew && phase == CardEditorPhase.Ready && isRead && isIdle

    val canDelete: Boolean get() = canChangeStored && prayerCount != null

    fun isChanged(title: CharSequence): Boolean = phase == CardEditorPhase.Ready &&
        (title.toString() != openedTitle || boxId != openedBoxId || protection != openedProtection)

    fun canSave(title: CharSequence): Boolean =
        phase == CardEditorPhase.Ready && isRead && isIdle && title.toString().trimmed().isNotEmpty()
}

/** What has to survive process death, beside the title field. */
@Serializable
private data class KeptCard(
    val boxId: Long,
    val protection: CardProtectionMode,
    val openedTitle: String,
    val openedBoxId: Long,
    val openedProtection: CardProtectionMode,
    val isFilled: Boolean,
    val isStartSettled: Boolean,
    val clearings: Int,
)

private const val KEPT_KEY = "editor"
private const val TITLE_KEY = "title"

/**
 * The editor of a new card, or of the card [cardId]. A new card starts in [collectionId] when that is one
 * of the person's collections. The calls of [store] block, so they run on [ioDispatcher]. [announce]
 * shows a result message. [session] names the collections and asks the owner check.
 */
class CardEditorModel(
    private val cardId: Long?,
    collectionId: Long?,
    private val store: CardEditorStore,
    private val savedState: SavedStateHandle,
    private val announce: (message: Int) -> Unit,
    private val reconcileReminders: () -> Unit,
    private val session: ConfidentialSession,
    private val hidesCard: (id: Long) -> Boolean,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val saved = savedState.savedValues()

    /** The ended process saved only that this editor closes. */
    private val wasClosed = saved == CloseMarker

    val title = TextFieldState(saved?.get(TITLE_KEY) as String? ?: "")

    private val restored: KeptCard? = (saved?.get(KEPT_KEY) as String?)?.let { Json.decodeFromString<KeptCard>(it) }

    /** What the lock judges a stored card by. A restored editor was saved as unprotected, until its read. */
    private var isStoredProtected = cardId != null && saved == null

    /**
     * Whether the typed text has to stay out of the saved state. A stored card is judged by what is stored,
     * which is also what the lock closes its editor by. A new card is judged by the chosen collection and
     * protection, and a chosen collection that has not been read counts as protected.
     */
    val isProtected: Boolean
        get() = if (cardId != null) isStoredProtected else isChoiceProtected(state.value)

    /** Whether the stored card has filled the fields, which no later read may do again. */
    private var isFilled = restored?.isFilled ?: false

    /** Whether a new card's starting collection was checked against the stored ones. */
    private var isStartSettled = restored?.isStartSettled ?: false

    private val mutableState = MutableStateFlow(initialState(if (cardId == null) collectionId ?: 0 else 0))
    val state: StateFlow<CardEditorState> = mutableState.asStateFlow()

    private var isStarted = false

    /** The person's own collections from A to Z, Hidden ones among them, which the lock state lists. */
    private var ownBoxes: List<CardBoxRecord> = emptyList()

    init {
        if (wasClosed) savedState.remove<Any>(SavedValuesKey)
        savedState.provideSavedValues(::savedValues)
        viewModelScope.launch {
            session.isUnlocked.collect { unlocked ->
                mutableState.update { it.copy(collections = CollectionProtection.listed(ownBoxes, unlocked)) }
            }
        }
        onEachLock(session) {
            val id = cardId ?: return@onEachLock
            if (withContext(ioDispatcher) { hidesCard(id) }) {
                // Not over an end of the person's own, which can have a card page to close.
                mutableState.update { it.copy(end = it.end ?: CardEditorEnd.Locked) }
            }
        }
    }

    /** Reads the card and the collections, once. It never writes over an edit. */
    fun load() {
        if (isStarted || wasClosed) return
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
            // Before the fields fill, so that no protected title is ever saved as an open one.
            if (cardId != null) isStoredProtected = withContext(ioDispatcher) { hidesCard(cardId) }

            var boxes: List<CardBoxRecord>? = null
            var prayerCount: Int? = null
            var readError: Exception? = null
            try {
                withContext(ioDispatcher) {
                    boxes = store.collections()
                    if (cardId != null) prayerCount = store.prayerCount(cardId)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                readError = error
            }
            val stored = card
            // Restored means the system ended the editor, so the lock has to be judged before anything shows.
            if (restored != null && stored != null && !session.isUnlocked.value) {
                val known = boxes
                if (known == null) {
                    // Without its collection the card may be protected.
                    readError?.let(::unreadable)
                    return@launch
                }
                if (effectiveMode(stored, known) != CardProtectionMode.Unprotected) {
                    title.empty()
                    finish(CardEditorEnd.Locked)
                    return@launch
                }
            }
            show(card, folder, boxes, prayerCount, readError?.let { ChangeFailure(it.localizedMessage) })
        }
    }

    fun chooseCollection(id: Long) = change { it.copy(boxId = id) }

    fun chooseProtection(mode: CardProtectionMode) = change { it.copy(protection = mode) }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    fun save() {
        val current = state.value
        val typed = title.text.toString()
        if (!current.canSave(typed)) return
        perform {
            val now = LocalDateTime.now()
            val draft = CardDraft(typed.trimmed(), current.boxId, current.protection)
            if (cardId == null) {
                withContext(ioDispatcher) { store.create(draft, now) }
            } else if (current.isChanged(typed)) {
                val lowering = withContext(ioDispatcher) { lowersProtection(cardId, draft) }
                val verified = ownerCheck(lowering) ?: return@perform
                withContext(ioDispatcher) { store.update(cardId, draft, now, verified) }
            }
            reconcileReminders()
            announce(R.string.card_saved)
            finish(CardEditorEnd.Saved)
        }
    }

    /** Saves a new card, then empties the title and protection for the next one, in the same collection. */
    fun saveAndAddAnother() {
        val current = state.value
        val typed = title.text.toString()
        if (cardId != null || !current.canSave(typed)) return
        perform {
            val draft = CardDraft(typed.trimmed(), current.boxId, current.protection)
            withContext(ioDispatcher) { store.create(draft, LocalDateTime.now()) }
            reconcileReminders()
            announce(R.string.card_saved)
            // A title typed or a protection chosen while the save ran belongs to the next card.
            if (title.text.toString() == typed) title.empty()
            change {
                val chosenSince = it.protection != current.protection
                it.copy(
                    protection = if (chosenSince) it.protection else CardProtectionMode.Unprotected,
                    clearings = it.clearings + 1,
                )
            }
        }
    }

    // These write the stored card, so an unsaved title, collection or protection has no part in them.
    fun archive() = writeStored(CardEditorEnd.Archived, store::archiveLowersProtection) { id, verified ->
        store.archive(id, LocalDateTime.now(), verified)
    }

    fun unarchive() = writeStored(CardEditorEnd.Unarchived, store::unarchiveLowersProtection) { id, verified ->
        store.unarchive(id, LocalDateTime.now(), verified)
    }

    fun delete() {
        if (!state.value.canDelete) return
        writeStored(CardEditorEnd.Deleted, lowers = { false }) { id, _ -> store.delete(id) }
    }

    private fun writeStored(
        end: CardEditorEnd,
        lowers: (id: Long) -> Boolean,
        write: (id: Long, ownerVerified: Boolean) -> Unit,
    ) {
        val id = cardId ?: return
        if (!state.value.canChangeStored) return
        perform {
            val lowering = withContext(ioDispatcher) { lowers(id) }
            val verified = ownerCheck(lowering) ?: return@perform
            withContext(ioDispatcher) { write(id, verified) }
            reconcileReminders()
            finish(end)
        }
    }

    /** Whether writing [draft] over the stored card would lower its effective protection. Blocks. */
    private fun lowersProtection(id: Long, draft: CardDraft): Boolean {
        val stored = store.card(id) ?: throw CardMutationError.CardNotFound(id)
        val boxes = store.collections()
        val edited = stored.copy(boxId = draft.boxId, protectionMode = draft.protectionMode)
        return ProtectionPolicy.isLowering(effectiveMode(stored, boxes), effectiveMode(edited, boxes))
    }

    private fun effectiveMode(card: PrayerCardRecord, boxes: List<CardBoxRecord>): CardProtectionMode =
        ProtectionPolicy.effectiveMode(card, boxes.firstOrNull { it.id == card.boxId })

    /** What the write passes on as `ownerVerified`, or null when a needed check did not pass. */
    private suspend fun ownerCheck(lowering: Boolean): Boolean? =
        // A lock can close the editor during the check, after which nothing is written.
        session.ownerCheck(lowering).takeIf { state.value.end == null }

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
                    // The write may have protected the card before it failed.
                    if (cardId != null) isStoredProtected = withContext(ioDispatcher) { hidesCard(cardId) }
                    mutableState.update { it.copy(failure = ChangeFailure(error.localizedMessage)) }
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
        failure: ChangeFailure?,
    ) {
        // Hidden ones among them, which are kept as a starting collection without being named.
        val own = boxes?.filter { !it.isSystem && it.id != folder }
        val storedBoxId = card?.boxId ?: 0
        if (card != null && !isFilled) {
            isFilled = true
            title.fill(card.title)
            val mode = card.protectionMode ?: CardProtectionMode.Unprotected
            mutableState.update {
                it.copy(
                    boxId = storedBoxId,
                    protection = mode,
                    openedTitle = card.title,
                    openedBoxId = storedBoxId,
                    openedProtection = mode,
                )
            }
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
        ownBoxes = own.orEmpty().sortedWith(byName)
        change {
            it.copy(
                phase = CardEditorPhase.Ready,
                isRead = true,
                collections = CollectionProtection.listed(ownBoxes, session.isUnlocked.value),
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
        // An unread card counts as protected.
        isStoredProtected = cardId != null
        title.empty()
        mutableState.update {
            it.copy(
                phase = CardEditorPhase.Unreadable,
                isRead = true,
                failure = ChangeFailure(error.localizedMessage),
            )
        }
    }

    private fun initialState(start: Long): CardEditorState = CardEditorState(
        isNew = cardId == null,
        phase = if (cardId == null && !wasClosed) CardEditorPhase.Ready else CardEditorPhase.Loading,
        end = CardEditorEnd.Saved.takeIf { wasClosed },
        boxId = restored?.boxId ?: start,
        protection = restored?.protection ?: CardProtectionMode.Unprotected,
        openedTitle = restored?.openedTitle.orEmpty(),
        openedBoxId = restored?.openedBoxId ?: start,
        openedProtection = restored?.openedProtection ?: CardProtectionMode.Unprotected,
        clearings = restored?.clearings ?: 0,
    )

    private fun change(change: (CardEditorState) -> CardEditorState) = mutableState.update(change)

    private fun isChoiceProtected(current: CardEditorState): Boolean {
        if (current.protection != CardProtectionMode.Unprotected) return true
        if (current.boxId == 0L) return false
        val box = ownBoxes.firstOrNull { it.id == current.boxId } ?: return true
        return ProtectionPolicy.collectionMode(box) != CardProtectionMode.Unprotected
    }

    /** What the saved state holds when the system asks for it, whether or not a lock has run by then. */
    internal fun savedValues(): Map<String, Any?> {
        val current = state.value
        if (isProtected || current.isBusy || current.end != null) return CloseMarker
        val kept = KeptCard(
            boxId = current.boxId,
            protection = current.protection,
            openedTitle = current.openedTitle,
            openedBoxId = current.openedBoxId,
            openedProtection = current.openedProtection,
            isFilled = isFilled,
            isStartSettled = isStartSettled,
            clearings = current.clearings,
        )
        return mapOf(KEPT_KEY to Json.encodeToString(kept), TITLE_KEY to title.text.toString())
    }
}
