package com.multithreadedllc.prayercards.prayers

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
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.localDateTimeFromTicks
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.tags.trimSpace
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The prayer editor's calls into the database. Every function blocks. */
interface PrayerEditorStore {
    /** Null when no prayer has the id, or it is on a card that is Locked or Hidden. */
    fun prayer(id: Long): PrayerListItem?

    /** The card's name as a locked session may show it, or null when the card is Hidden or gone. */
    fun cardName(id: Long): String?

    fun tags(): List<PrayerTagRecord>

    fun create(draft: PrayerDraft, now: LocalDateTime): Long

    fun update(id: Long, draft: PrayerDraft, now: LocalDateTime)

    fun markAnswered(id: Long, answeredDate: LocalDateTime, now: LocalDateTime)

    fun markActive(id: Long, now: LocalDateTime)

    fun delete(id: Long)
}

class DatabasePrayerEditorStore(private val database: PrayerDatabase) : PrayerEditorStore {
    private val prayers = PrayerStore(database)

    // A prayer on an archived card is not gone and not protected, so it opens.
    override fun prayer(id: Long): PrayerListItem? = prayers
        .prayers(PrayerSegment.All, isSessionUnlocked = false, includesArchived = true)
        .firstOrNull { it.record.id == id }

    override fun cardName(id: Long): String? = database.cardList(isSessionUnlocked = false)
        .sections
        .flatMap { it.cards }
        .firstOrNull { it.card.id == id }
        ?.card
        ?.title

    override fun tags(): List<PrayerTagRecord> = TagStore(database).tags(isSessionUnlocked = false).map { it.tag }

    override fun create(draft: PrayerDraft, now: LocalDateTime): Long = prayers.create(draft, now)

    override fun update(id: Long, draft: PrayerDraft, now: LocalDateTime) = prayers.update(id, draft, now)

    override fun markAnswered(id: Long, answeredDate: LocalDateTime, now: LocalDateTime) =
        prayers.markAnswered(id, answeredDate, now)

    override fun markActive(id: Long, now: LocalDateTime) = prayers.markActive(id, now)

    override fun delete(id: Long) = prayers.delete(id)
}

enum class PrayerEditorPhase {
    /** The first read of an existing prayer has not returned. */
    Loading,
    Ready,

    /** The existing prayer is gone, protected or could not be read. */
    NotFound,
}

/** The values a person can change. */
@Serializable
data class PrayerEditorValues(
    val cardId: Long? = null,
    val title: String = "",
    val details: String = "",
    val isAnswered: Boolean = false,
    /** The Answered On day as an epoch day. */
    val answeredDay: Long = 0,
    val tagIds: Set<Long> = emptySet(),
)

/** A read or write that failed. [message] is the exception's own, when it has one. */
data class PrayerEditorFailure(val message: String?)

/** What the editor shows, apart from the title and details, which their text fields hold. */
data class PrayerEditorState(
    val answeredOn: LocalDate,
    val phase: PrayerEditorPhase = PrayerEditorPhase.Ready,
    val cardId: Long? = null,
    val cardName: String? = null,
    val isAnswered: Boolean = false,
    val tagIds: Set<Long> = emptySet(),
    val tags: List<PrayerTagRecord> = emptyList(),
    /** What the editor opened with, which the fields are compared with. */
    val opened: PrayerEditorValues = PrayerEditorValues(answeredDay = answeredOn.toEpochDay()),
    /** A save or a delete is running. */
    val isBusy: Boolean = false,
    /** A save or a delete ended well, so the editor closes. */
    val isFinished: Boolean = false,
    val failure: PrayerEditorFailure? = null,
    /** How often "Save and Add Another" emptied the fields. */
    val clearings: Int = 0,
) {
    val tagNames: List<String> get() = tags.filter { it.id in tagIds }.map { it.name }

    fun values(title: CharSequence, details: CharSequence) = PrayerEditorValues(
        cardId = cardId,
        title = title.toString(),
        details = details.toString(),
        isAnswered = isAnswered,
        answeredDay = answeredOn.toEpochDay(),
        tagIds = tagIds,
    )

    fun isChanged(title: CharSequence, details: CharSequence): Boolean =
        phase == PrayerEditorPhase.Ready && values(title, details) != opened

    fun canSave(title: CharSequence): Boolean =
        phase == PrayerEditorPhase.Ready && title.toString().trimSpace().isNotEmpty() && cardId != null &&
            !isBusy && !isFinished
}

/** What has to survive process death, beside the two text fields. */
@Serializable
private data class Kept(
    val cardId: Long?,
    val cardName: String?,
    val isAnswered: Boolean,
    val answeredDay: Long,
    val tagIds: Set<Long>,
    val opened: PrayerEditorValues,
    val clearings: Int,
    val isLoaded: Boolean,
    val isCardResolved: Boolean,
    val createdId: Long?,
    val originalAnswered: Boolean,
)

private const val KEPT_KEY = "editor"

private data class TagsAndPrayer(
    val tags: List<PrayerTagRecord>,
    val prayer: PrayerListItem?,
    val passedCardName: String?,
)

/**
 * The editor of a new prayer, or of the prayer [prayerId]. [cardId] is the card a new prayer starts
 * on. The calls of [store] block, so they run on [ioDispatcher]. [announce] shows a result message.
 */
@OptIn(SavedStateHandleSaveableApi::class)
class PrayerEditorModel(
    private val prayerId: Long?,
    private val cardId: Long?,
    private val store: PrayerEditorStore,
    private val savedState: SavedStateHandle,
    private val announce: (message: Int) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val today: LocalDate = LocalDate.now(),
) : ViewModel() {
    val title: TextFieldState = savedState.saveable("title", saver = TextFieldState.Saver) { TextFieldState() }
    val details: TextFieldState = savedState.saveable("details", saver = TextFieldState.Saver) { TextFieldState() }

    private val restored: Kept? = savedState.get<String>(KEPT_KEY)?.let { Json.decodeFromString<Kept>(it) }

    private var isLoaded = restored?.isLoaded ?: false
    private var isCardResolved = restored?.isCardResolved ?: false

    /** The prayer a save created, which a retry updates. */
    private var createdId = restored?.createdId

    /** Whether the stored prayer is answered, so that a save with Answered off has to make it active. */
    private var originalAnswered = restored?.originalAnswered ?: false

    private val mutableState = MutableStateFlow(initialState())
    val state: StateFlow<PrayerEditorState> = mutableState.asStateFlow()

    private var isStarted = false
    private var reading: Job? = null

    /** Reads the tags, and the prayer or the passed card, once. It never writes over an edit. */
    fun load() {
        if (isStarted) return
        isStarted = true
        val needsPrayer = prayerId != null && !isLoaded
        val needsCard = prayerId == null && cardId != null && !isCardResolved
        reading = viewModelScope.launch {
            try {
                val read = withContext(ioDispatcher) {
                    TagsAndPrayer(
                        tags = store.tags(),
                        prayer = if (needsPrayer) store.prayer(checkNotNull(prayerId)) else null,
                        passedCardName = if (needsCard) store.cardName(checkNotNull(cardId)) else null,
                    )
                }
                if (needsPrayer) show(read.prayer)
                if (needsCard) preselect(read.passedCardName)
                mutableState.update { it.copy(tags = read.tags) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        phase = if (needsPrayer) PrayerEditorPhase.NotFound else it.phase,
                        failure = PrayerEditorFailure(error.localizedMessage),
                    )
                }
            }
        }
    }

    fun selectCard(id: Long, name: String) = change { it.copy(cardId = id, cardName = name) }

    /** Takes the chosen set of the tag picker, and reads the tags again, because it can create one. */
    fun selectTags(ids: Set<Long>) {
        change { it.copy(tagIds = ids) }
        val earlier = reading
        reading = viewModelScope.launch {
            // Waits, because cancelling would drop the first read and ending first would show an older list.
            earlier?.join()
            try {
                val tags = withContext(ioDispatcher) { store.tags() }
                mutableState.update { it.copy(tags = tags) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                fail(error)
            }
        }
    }

    fun setAnswered(isAnswered: Boolean) = change { it.copy(isAnswered = isAnswered) }

    fun setAnsweredOn(day: LocalDate) = change { it.copy(answeredOn = day) }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    fun save() {
        if (!state.value.canSave(title.text)) return
        val entry = entry()
        perform {
            write(entry)
            announce(R.string.prayer_saved)
            mutableState.update { it.copy(isFinished = true) }
        }
    }

    /** Saves a new prayer and empties the fields for the next one, on the same card. */
    fun saveAndAddAnother() {
        if (prayerId != null || !state.value.canSave(title.text)) return
        val entry = entry()
        perform {
            write(entry)
            announce(R.string.prayer_saved)
            createdId = null
            originalAnswered = false
            title.empty()
            details.empty()
            change {
                val cleared = it.copy(
                    isAnswered = false,
                    answeredOn = today,
                    tagIds = emptySet(),
                    clearings = it.clearings + 1,
                )
                cleared.copy(opened = cleared.values(title = "", details = ""))
            }
        }
    }

    fun delete() {
        val id = prayerId ?: return
        val current = state.value
        if (current.phase != PrayerEditorPhase.Ready || current.isBusy || current.isFinished) return
        perform {
            withContext(ioDispatcher) { store.delete(id) }
            announce(R.string.prayer_deleted)
            mutableState.update { it.copy(isFinished = true) }
        }
    }

    private class Entry(val draft: PrayerDraft, val answeredOn: LocalDateTime?)

    /** The values at the moment of the tap, which every call of one save writes. */
    private fun entry(): Entry {
        val current = state.value
        val typedDetails = details.text.toString()
        return Entry(
            draft = PrayerDraft(
                prayerCardId = checkNotNull(current.cardId),
                title = title.text.toString().trimSpace(),
                details = typedDetails.takeIf { it.trimSpace().isNotEmpty() },
                tagIds = current.tagIds.sorted(),
            ),
            answeredOn = if (current.isAnswered) current.answeredOn.atStartOfDay() else null,
        )
    }

    private suspend fun write(entry: Entry) {
        val now = LocalDateTime.now()
        val storedId = prayerId ?: createdId
        val id = if (storedId != null) {
            withContext(ioDispatcher) { store.update(storedId, entry.draft, now) }
            storedId
        } else {
            withContext(ioDispatcher) { store.create(entry.draft, now) }.also {
                // Kept before any later step can fail, so that a retry never creates a second prayer.
                createdId = it
                keep()
            }
        }
        if (entry.answeredOn != null) {
            withContext(ioDispatcher) { store.markAnswered(id, entry.answeredOn, now) }
            originalAnswered = true
        } else if (originalAnswered) {
            withContext(ioDispatcher) { store.markActive(id, now) }
            originalAnswered = false
        }
        keep()
    }

    private fun perform(work: suspend () -> Unit) {
        mutableState.update { it.copy(isBusy = true, failure = null) }
        viewModelScope.launch {
            // Closing the editor must not split a create from its mark or drop the result message.
            withContext(NonCancellable) {
                try {
                    work()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    fail(error)
                }
                mutableState.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun fail(error: Exception) {
        mutableState.update { it.copy(failure = PrayerEditorFailure(error.localizedMessage)) }
    }

    private fun show(item: PrayerListItem?) {
        if (item == null) {
            mutableState.update { it.copy(phase = PrayerEditorPhase.NotFound) }
            return
        }
        val record = item.record
        title.fill(record.title)
        details.fill(record.details.orEmpty())
        isLoaded = true
        originalAnswered = record.isAnswered
        change {
            val shown = it.copy(
                phase = PrayerEditorPhase.Ready,
                cardId = record.prayerCardId,
                cardName = item.cardTitle,
                isAnswered = record.isAnswered,
                answeredOn = record.answeredAtTicks?.let { ticks -> localDateTimeFromTicks(ticks).toLocalDate() }
                    ?: today,
                tagIds = item.tagIds.toSet(),
            )
            shown.copy(opened = shown.values(title.text, details.text))
        }
    }

    /** A passed card counts as no change, and a pick made before this read stays. */
    private fun preselect(name: String?) {
        isCardResolved = true
        change {
            when {
                name == null -> it
                it.cardId == null -> it.copy(cardId = cardId, cardName = name, opened = it.opened.copy(cardId = cardId))
                else -> it.copy(opened = it.opened.copy(cardId = cardId))
            }
        }
    }

    private fun initialState(): PrayerEditorState {
        val phase = if (prayerId != null && !isLoaded) PrayerEditorPhase.Loading else PrayerEditorPhase.Ready
        val kept = restored ?: return PrayerEditorState(answeredOn = today, phase = phase)
        return PrayerEditorState(
            answeredOn = LocalDate.ofEpochDay(kept.answeredDay),
            phase = phase,
            cardId = kept.cardId,
            cardName = kept.cardName,
            isAnswered = kept.isAnswered,
            tagIds = kept.tagIds,
            opened = kept.opened,
            clearings = kept.clearings,
        )
    }

    private fun change(change: (PrayerEditorState) -> PrayerEditorState) {
        mutableState.update(change)
        keep()
    }

    private fun keep() {
        val current = state.value
        savedState[KEPT_KEY] = Json.encodeToString(
            Kept(
                cardId = current.cardId,
                cardName = current.cardName,
                isAnswered = current.isAnswered,
                answeredDay = current.answeredOn.toEpochDay(),
                tagIds = current.tagIds,
                opened = current.opened,
                clearings = current.clearings,
                isLoaded = isLoaded,
                isCardResolved = isCardResolved,
                createdId = createdId,
                originalAnswered = originalAnswered,
            ),
        )
    }

    // With no undo history, because undo must not bring back another prayer's text.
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
