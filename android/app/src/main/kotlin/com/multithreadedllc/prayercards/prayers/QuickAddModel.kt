package com.multithreadedllc.prayercards.prayers

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.cards.FormCardPicker
import com.multithreadedllc.prayercards.cards.ListedCollection
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.fill
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddPrayer
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddRequest
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddSaver
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddSystemCard
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddTarget
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import com.multithreadedllc.prayercards.trimmed
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Quick Add's calls into the database. Every function blocks. */
interface QuickAddStore {
    fun collections(): List<CardBoxRecord>

    /** The Quick Add card under its real name, or null when the database has none. */
    fun systemCard(): QuickAddSystemCard?

    /** The name of the card [id], or null when it is gone, or protected from a locked session. */
    fun cardTitle(id: Long, isSessionUnlocked: Boolean): String?

    /** Saves to the target of [request] and returns how many prayers that was. */
    fun save(request: QuickAddRequest, now: LocalDateTime): Int

    /** Saves to the Quick Add card, which it creates when there is none. */
    fun saveToSystemCard(prayers: List<QuickAddPrayer>, now: LocalDateTime): Int
}

class DatabaseQuickAddStore(private val database: PrayerDatabase) : QuickAddStore {
    private val saver = QuickAddSaver(database)

    override fun collections(): List<CardBoxRecord> = CollectionStore(database).collections()

    override fun systemCard(): QuickAddSystemCard? = saver.systemCard()

    override fun cardTitle(id: Long, isSessionUnlocked: Boolean): String? = database
        .cardList(isSessionUnlocked = isSessionUnlocked)
        .sections
        .flatMap { it.cards }
        .firstOrNull { it.card.id == id && !it.isMasked }
        ?.card
        ?.title

    override fun save(request: QuickAddRequest, now: LocalDateTime): Int = saver.save(request, now).savedCount

    override fun saveToSystemCard(prayers: List<QuickAddPrayer>, now: LocalDateTime): Int =
        saver.saveToSystemCard(prayers, now).savedCount
}

/** The "Add To" choices, in the order they show. */
enum class QuickAddTo { NewCard, ExistingCard }

/** One prayer of the form, whose text its fields hold. [id] stays with it when another one is removed. */
@Stable
class QuickAddEntry(val id: Int, title: String = "", details: String = "") {
    val title = TextFieldState(title)
    val details = TextFieldState(details)
}

/** The text of an entry, as it is saved and compared. */
@Serializable
data class QuickAddText(val id: Int, val title: String, val details: String)

/** What the form shows, apart from the text that its fields hold. */
data class QuickAddState(
    val addTo: QuickAddTo,
    val entries: List<QuickAddEntry>,
    /** What the form opened with, which the entries and Card Title are compared with. */
    val startingEntries: List<QuickAddText>,
    val startingCardTitle: String = "",
    val preselectsSystemCard: Boolean = false,
    /** The new card's collection, where 0 is Loose Cards. */
    val collectionId: Long = 0,
    /** The person's own collections that may be named. */
    val collections: List<ListedCollection> = emptyList(),
    val pickedCardId: Long? = null,
    val pickedCardTitle: String? = null,
    val systemCardId: Long? = null,
    /** Masked when the card is protected, and null until it is read or when it cannot be. */
    val systemCardTitle: String? = null,
    val isSaving: Boolean = false,
    /** A save ended well, so the form closes. */
    val isSaved: Boolean = false,
    val saveFailure: ChangeFailure? = null,
    val readFailure: ChangeFailure? = null,
) {
    /** Whether "Existing Card" means the Quick Add card, which picking it in Select Card also does. */
    val targetsSystemCard: Boolean
        get() = preselectsSystemCard && addTo == QuickAddTo.ExistingCard &&
            (pickedCardId == null || pickedCardId == systemCardId)

    /** The card that "Existing Card" saves to, and null when there is none yet. */
    val selectedCardId: Long? get() = if (targetsSystemCard) systemCardId else pickedCardId

    fun canSave(cardTitle: CharSequence): Boolean = !isSaving && !isSaved &&
        entries.any { it.title.text.isFilled() } &&
        when (addTo) {
            QuickAddTo.NewCard -> cardTitle.isFilled()
            QuickAddTo.ExistingCard -> targetsSystemCard || pickedCardId != null
        }

    fun isChanged(cardTitle: CharSequence): Boolean =
        entries.map { it.text().trimmed() } != startingEntries.map { it.trimmed() } ||
            // "Existing Card" empties the field itself, which is no change of the person's.
            (addTo == QuickAddTo.NewCard && cardTitle.toString() != startingCardTitle) ||
            (pickedCardId != null && pickedCardId != systemCardId)
}

// The saver refuses what this calls blank, so Save is never on for a title it would not take.
private fun CharSequence.isFilled(): Boolean = any { !it.isUnicodeWhitespace() }

private fun QuickAddEntry.text() = QuickAddText(id, title.text.toString(), details.text.toString())

private fun QuickAddText.trimmed() =
    copy(title = title.trimmed(), details = details.trimmed())

/** What has to survive process death. A card's name is read again instead. */
@Serializable
private data class KeptQuickAdd(
    val addTo: QuickAddTo,
    val cardTitle: String,
    val collectionId: Long,
    val pickedCardId: Long?,
    val entries: List<QuickAddText>,
    val nextId: Int,
    val startingEntries: List<QuickAddText>,
    val startingCardTitle: String,
)

private const val KEPT_KEY = "quickAdd"

/**
 * The Quick Add form. It opens on "New Card" with [startingPrayers] and [startingCardTitle], or with
 * [preselectsSystemCard] on the Quick Add card. [saver] writes every save that does not go to that card.
 * The calls of [store] and [saver] block, so they run on [ioDispatcher]. [announce] shows the result.
 * Names and collections are shown as [session] allows.
 */
class QuickAddModel(
    private val store: QuickAddStore,
    private val session: ConfidentialSession,
    private val savedState: SavedStateHandle,
    private val announce: (savedCount: Int) -> Unit,
    startingPrayers: List<QuickAddPrayer> = emptyList(),
    startingCardTitle: String = "",
    private val preselectsSystemCard: Boolean = false,
    private val saver: (QuickAddRequest, LocalDateTime) -> Int = store::save,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val restored: KeptQuickAdd? =
        savedState.get<String>(KEPT_KEY)?.let { Json.decodeFromString<KeptQuickAdd>(it) }

    private val starting: List<QuickAddText> = restored?.startingEntries
        ?: startingPrayers.ifEmpty { listOf(QuickAddPrayer("")) }
            .mapIndexed { index, prayer -> QuickAddText(index, prayer.title, prayer.details.orEmpty()) }

    private var nextId = restored?.nextId ?: starting.size

    val cardTitle = TextFieldState(restored?.cardTitle ?: startingCardTitle)

    private val mutableState = MutableStateFlow(
        QuickAddState(
            addTo = restored?.addTo
                ?: if (preselectsSystemCard) QuickAddTo.ExistingCard else QuickAddTo.NewCard,
            entries = (restored?.entries ?: starting).map { QuickAddEntry(it.id, it.title, it.details) },
            startingEntries = starting,
            startingCardTitle = restored?.startingCardTitle ?: startingCardTitle,
            preselectsSystemCard = preselectsSystemCard,
            collectionId = restored?.collectionId ?: 0,
            pickedCardId = restored?.pickedCardId,
        ),
    )
    val state: StateFlow<QuickAddState> = mutableState.asStateFlow()

    private var reading: Job? = null

    internal val picker = FormCardPicker(
        savedState = savedState,
        scope = viewModelScope,
        session = session,
        readTitle = { store.cardTitle(it, isSessionUnlocked = true) },
        onPick = ::selectCard,
        ioDispatcher = ioDispatcher,
    )

    init {
        // Watches the typed text too, which changes no state.
        viewModelScope.launch {
            state.collectLatest { current ->
                snapshotFlow { kept(current) }.collect { savedState[KEPT_KEY] = Json.encodeToString(it) }
            }
        }
    }

    /**
     * Reads the collections, the picked card's name, and the Quick Add card when the form preselects it,
     * and reads them again at each lock and unlock. It writes nothing.
     */
    fun load() {
        reading?.cancel()
        reading = viewModelScope.launch { session.isUnlocked.collectLatest(::read) }
    }

    private suspend fun read(isSessionUnlocked: Boolean) {
        // Names that a locked session may not show go before the reads, which can be slow or fail.
        if (!isSessionUnlocked) {
            mutableState.update {
                val shown = it.collections.map(ListedCollection::box)
                it.copy(
                    collections = CollectionProtection.listed(shown, isSessionUnlocked = false),
                    systemCardTitle = null,
                    pickedCardTitle = null,
                )
            }
        }

        var failure: ChangeFailure? = null
        var collections = emptyList<ListedCollection>()
        try {
            collections = withContext(ioDispatcher) {
                val own = store.collections().filterNot { it.isSystem }
                CollectionProtection.listed(own, isSessionUnlocked)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            failure = ChangeFailure(error.localizedMessage)
        }

        var card: QuickAddSystemCard? = null
        var isCardRead = false
        if (preselectsSystemCard) {
            try {
                card = withContext(ioDispatcher) { store.systemCard() }
                isCardRead = true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // A read that a newer one replaced can still fail, and its failure says nothing now.
                currentCoroutineContext().ensureActive()
                failure = ChangeFailure(error.localizedMessage)
            }
        }

        val pickedId = state.value.pickedCardId
        var pickedTitle: String? = null
        var isPickRead = false
        if (pickedId != null) {
            try {
                pickedTitle = withContext(ioDispatcher) { store.cardTitle(pickedId, isSessionUnlocked) }
                isPickRead = true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                failure = ChangeFailure(error.localizedMessage)
            }
        }

        // A read of the unlocked names can end after a lock.
        if (isSessionUnlocked && !session.isUnlocked.value) return
        mutableState.update {
            val next = it.copy(
                collections = collections,
                systemCardId = if (isCardRead) card?.card?.id else it.systemCardId,
                // After a failed read, a name shown before may be one a locked session must not show.
                systemCardTitle = card?.let { system -> shownTitle(system, isSessionUnlocked) },
                readFailure = failure,
            )
            when {
                // The Quick Add card stays chosen, and a pick made while this ran is not the one read.
                next.targetsSystemCard || next.pickedCardId != pickedId -> next
                pickedTitle != null -> next.copy(pickedCardTitle = pickedTitle)
                // A card that cannot be read at a lock counts as protected.
                isPickRead || !isSessionUnlocked -> next.copy(pickedCardId = null, pickedCardTitle = null)
                else -> next
            }
        }
    }

    fun chooseAddTo(addTo: QuickAddTo) {
        val current = state.value
        if (addTo == current.addTo || current.isSaving) return
        cardTitle.fill(if (addTo == QuickAddTo.NewCard) current.startingCardTitle else "")
        mutableState.update {
            when (addTo) {
                QuickAddTo.NewCard -> it.copy(addTo = addTo, pickedCardId = null, pickedCardTitle = null)
                QuickAddTo.ExistingCard -> it.copy(addTo = addTo, collectionId = 0)
            }
        }
    }

    fun chooseCollection(id: Long) = mutableState.update { it.copy(collectionId = id) }

    fun selectCard(id: Long, title: String) = mutableState.update {
        // The Quick Add card's name is never kept, because each read masks it afresh.
        if (it.preselectsSystemCard && id == it.systemCardId) {
            it.copy(pickedCardId = null, pickedCardTitle = null)
        } else {
            it.copy(pickedCardId = id, pickedCardTitle = title)
        }
    }

    fun addPrayer() {
        if (state.value.isSaving) return
        val entry = QuickAddEntry(nextId++)
        mutableState.update { it.copy(entries = it.entries + entry) }
    }

    /** The last entry stays. */
    fun removePrayer(id: Int) {
        if (state.value.isSaving) return
        mutableState.update { current ->
            if (current.entries.size == 1) return@update current
            current.copy(entries = current.entries.filterNot { it.id == id })
        }
    }

    fun save() {
        val current = state.value
        val typedCardTitle = cardTitle.text.toString()
        if (!current.canSave(typedCardTitle)) return
        val prayers = current.entries.map { QuickAddPrayer(it.title.text.toString(), it.details.text.toString()) }
        val write: (LocalDateTime) -> Int = if (current.targetsSystemCard) {
            { now -> store.saveToSystemCard(prayers, now) }
        } else {
            val target = when (current.addTo) {
                QuickAddTo.NewCard -> QuickAddTarget.NewCard(typedCardTitle, current.collectionId)
                QuickAddTo.ExistingCard -> QuickAddTarget.ExistingCard(checkNotNull(current.pickedCardId))
            }
            { now -> saver(QuickAddRequest(target, prayers), now) }
        }
        mutableState.update { it.copy(isSaving = true, saveFailure = null) }
        viewModelScope.launch {
            // A write that has started finishes, and says so, when the form closes while it runs.
            withContext(NonCancellable) {
                try {
                    val count = withContext(ioDispatcher) { write(LocalDateTime.now()) }
                    announce(count)
                    mutableState.update { it.copy(isSaved = true) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    mutableState.update { it.copy(saveFailure = ChangeFailure(error.localizedMessage)) }
                }
                mutableState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun dismissSaveFailure() = mutableState.update { it.copy(saveFailure = null) }

    fun dismissReadFailure() = mutableState.update { it.copy(readFailure = null) }

    private fun shownTitle(system: QuickAddSystemCard, isSessionUnlocked: Boolean): String =
        if (ProtectionPolicy.isAccessBlocked(system.card, system.box, isSessionUnlocked)) {
            ProtectionPolicy.maskedTitle
        } else {
            system.card.title
        }

    private fun kept(current: QuickAddState) = KeptQuickAdd(
        addTo = current.addTo,
        cardTitle = cardTitle.text.toString(),
        collectionId = current.collectionId,
        pickedCardId = current.pickedCardId,
        entries = current.entries.map { it.text() },
        nextId = nextId,
        startingEntries = current.startingEntries,
        startingCardTitle = current.startingCardTitle,
    )
}
