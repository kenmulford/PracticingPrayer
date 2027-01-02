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
import com.multithreadedllc.prayercards.confidential.CloseMarker
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.SavedValuesKey
import com.multithreadedllc.prayercards.confidential.provideSavedValues
import com.multithreadedllc.prayercards.confidential.savedValues
import com.multithreadedllc.prayercards.fill
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.listedCard
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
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

    override fun cardTitle(id: Long, isSessionUnlocked: Boolean): String? =
        database.listedCard(id, isSessionUnlocked)?.takeUnless { it.isMasked }?.card?.title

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
    /** The prayers set aside from the form because the chosen card has them, which no save writes. */
    val alreadyOnCard: List<QuickAddEntry> = emptyList(),
    /** The IDs of the entries that were put back from [alreadyOnCard], which deleting one returns it to. */
    val addedBack: Set<Int> = emptySet(),
    /** The card that the prayers were last compared with, and null before that and after its answer is dropped. */
    val matchedCardId: Long? = null,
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
    /** The caller's work on a new target runs, and Save waits for it. */
    val isMatching: Boolean = false,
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

    fun canSave(cardTitle: CharSequence): Boolean = !isSaving && !isSaved && !isMatching &&
        entries.any { it.title.text.isFilled() } &&
        when (addTo) {
            QuickAddTo.NewCard -> cardTitle.isFilled()
            QuickAddTo.ExistingCard -> targetsSystemCard || pickedCardId != null
        }

    fun isChanged(cardTitle: CharSequence): Boolean =
        entries.map { it.text().trimmed() } != startingEntries.map { it.trimmed() } ||
            // A form that opened on "New Card" was changed by the choice itself.
            (!preselectsSystemCard && addTo == QuickAddTo.ExistingCard) ||
            // "Existing Card" empties the field itself, which is no change of the person's.
            (addTo == QuickAddTo.NewCard && cardTitle.toString() != startingCardTitle) ||
            (pickedCardId != null && pickedCardId != systemCardId)
}

// The saver refuses what this calls blank, so Save is never on for a title it would not take.
private fun CharSequence.isFilled(): Boolean = any { !it.isUnicodeWhitespace() }

private fun QuickAddEntry.text() = QuickAddText(id, title.text.toString(), details.text.toString())

private fun QuickAddText.entry() = QuickAddEntry(id, title, details)

private fun QuickAddText.trimmed() =
    copy(title = title.trimmed(), details = details.trimmed())

/** What has to survive process death. A card's name is read again instead. */
@Serializable
data class KeptQuickAdd(
    val addTo: QuickAddTo,
    val cardTitle: String,
    val collectionId: Long,
    val pickedCardId: Long?,
    val entries: List<QuickAddText>,
    val nextId: Int,
    val startingEntries: List<QuickAddText>,
    val startingCardTitle: String,
    val alreadyOnCard: List<QuickAddText> = emptyList(),
    val matchedCardId: Long? = null,
    val addedBack: Set<Int> = emptySet(),
)

/** A form's own place for what has to survive process death, instead of the saved state. */
interface QuickAddDraftStore {
    fun read(): KeptQuickAdd?

    /** Called on the main thread at each change, so it must not block. */
    fun write(kept: KeptQuickAdd)
}

private const val KEPT_KEY = "quickAdd"

/**
 * The Quick Add form. It opens on "New Card" with [startingPrayers] and [startingCardTitle], or with
 * [preselectsSystemCard] on the Quick Add card. [saver] writes every save that does not go to that card.
 * The calls of [store] and [saver] block, so they run on [ioDispatcher]. [announce] shows the result.
 * Names and collections are shown as [session] allows. What the saved state holds, or [draftStore] when the
 * form has one, takes the place of the starting values.
 */
class QuickAddModel(
    private val store: QuickAddStore,
    private val session: ConfidentialSession,
    private val savedState: SavedStateHandle,
    private val announce: (savedCount: Int) -> Unit,
    startingPrayers: List<QuickAddPrayer> = listOf(QuickAddPrayer("")),
    startingCardTitle: String = "",
    private val preselectsSystemCard: Boolean = false,
    private val saver: (QuickAddRequest, LocalDateTime) -> Int = store::save,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val draftStore: QuickAddDraftStore? = null,
    /** Says that a tap in the picker has unlocked the session, which the picker covers while it happens. */
    announceUnlock: () -> Unit = {},
) : ViewModel() {
    /** The ended process saved only that this form closes. */
    private val wasClosed = draftStore == null && savedState.savedValues() == CloseMarker

    private val restored: KeptQuickAdd? = if (draftStore != null) {
        draftStore.read()
    } else {
        (savedState.savedValues()?.get(KEPT_KEY) as String?)?.let { Json.decodeFromString(it) }
    }

    private val starting: List<QuickAddText> = restored?.startingEntries
        ?: startingPrayers.mapIndexed { index, prayer ->
            QuickAddText(index, prayer.title, prayer.details.orEmpty())
        }

    private var nextId = restored?.nextId ?: starting.size

    val cardTitle = TextFieldState(restored?.cardTitle ?: startingCardTitle)

    private val mutableState = MutableStateFlow(
        QuickAddState(
            addTo = restored?.addTo
                ?: if (preselectsSystemCard) QuickAddTo.ExistingCard else QuickAddTo.NewCard,
            entries = (restored?.entries ?: starting).map { it.entry() },
            alreadyOnCard = restored?.alreadyOnCard.orEmpty().map { it.entry() },
            addedBack = restored?.addedBack.orEmpty(),
            matchedCardId = restored?.matchedCardId,
            startingEntries = starting,
            startingCardTitle = restored?.startingCardTitle ?: startingCardTitle,
            preselectsSystemCard = preselectsSystemCard,
            collectionId = restored?.collectionId ?: 0,
            pickedCardId = restored?.pickedCardId,
            isSaved = wasClosed,
        ),
    )
    val state: StateFlow<QuickAddState> = mutableState.asStateFlow()

    private var reading: Job? = null

    /** Protected until [read] answers, and again after a read of it fails. */
    private var isSystemCardProtected = true

    /** Of the picked card, protected until its read answers, and again after that read fails. */
    private var isPickProtected = true

    /** A locked session dropped the pick that the typed prayers were aimed at. */
    private var isPickDropped = false

    private var targetChange: (suspend () -> Unit)? = null

    private var changing: Job? = null

    internal val picker = FormCardPicker(
        savedState = savedState,
        scope = viewModelScope,
        session = session,
        readTitle = { store.cardTitle(it, isSessionUnlocked = true) },
        onPick = ::selectCard,
        ioDispatcher = ioDispatcher,
        onUnlock = announceUnlock,
    )

    init {
        // A form with a draft file, as Confirm Import's, keeps nothing in the saved state.
        if (draftStore == null) {
            if (wasClosed) savedState.remove<Any>(SavedValuesKey)
            savedState.provideSavedValues(::savedValues)
        } else {
            // Watches the typed text too, which changes no state.
            viewModelScope.launch {
                state.collectLatest { current ->
                    snapshotFlow { kept(current) }.collect(draftStore::write)
                }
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
            isSystemCardProtected = !isCardRead || card?.let {
                ProtectionPolicy.effectiveMode(it.card, it.box) != CardProtectionMode.Unprotected
            } == true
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
            judgePick(pickedId)
        }

        // A read of the unlocked names can end after a lock.
        if (session.isOutdated(isSessionUnlocked)) return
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
                next.targetsSystemCard || pickedId == null || next.pickedCardId != pickedId -> next
                pickedTitle != null -> next.copy(pickedCardTitle = pickedTitle)
                // A card that cannot be read at a lock counts as protected.
                isPickRead || !isSessionUnlocked -> {
                    if (!isSessionUnlocked) isPickDropped = true
                    next.copy(pickedCardId = null, pickedCardTitle = null)
                }
                else -> next
            }
        }
        if (pickedId != null && state.value.pickedCardId == null) targetChanged()
    }

    /**
     * Runs [change] now, and again each time "Add To" or the card changes, which cancels the run before it.
     * Save is off while it runs.
     */
    fun onTargetChange(change: suspend () -> Unit) {
        targetChange = change
        targetChanged()
    }

    private fun targetChanged() {
        val change = targetChange ?: return
        changing?.cancel()
        mutableState.update { it.copy(isMatching = true) }
        changing = viewModelScope.launch {
            change()
            mutableState.update { it.copy(isMatching = false) }
        }
    }

    /**
     * Weighs every prayer again, those set aside included, and sets aside the ones that [isOnCard] picks
     * out. Both lists are then in the order the prayers came. [cardId] is the card that was asked, or null.
     */
    fun setAside(cardId: Long?, isOnCard: (title: String) -> Boolean) = mutableState.update { current ->
        val (onCard, rest) = (current.entries + current.alreadyOnCard)
            .sortedBy(QuickAddEntry::id)
            .partition { isOnCard(it.title.text.toString()) }
        current.copy(entries = rest, alreadyOnCard = onCard, addedBack = emptySet(), matchedCardId = cardId)
    }

    /** Puts a prayer that was set aside back as the last one of the form. */
    fun addBack(id: Int) {
        if (state.value.isSaving) return
        mutableState.update { current ->
            val entry = current.alreadyOnCard.firstOrNull { it.id == id } ?: return@update current
            current.copy(
                entries = current.entries + entry,
                alreadyOnCard = current.alreadyOnCard - entry,
                addedBack = current.addedBack + id,
            )
        }
    }

    fun chooseAddTo(addTo: QuickAddTo) {
        val current = state.value
        if (addTo == current.addTo || current.isSaving) return
        isPickDropped = false
        cardTitle.fill(if (addTo == QuickAddTo.NewCard) current.startingCardTitle else "")
        mutableState.update {
            when (addTo) {
                QuickAddTo.NewCard -> it.copy(addTo = addTo, pickedCardId = null, pickedCardTitle = null)
                QuickAddTo.ExistingCard -> it.copy(addTo = addTo, collectionId = 0)
            }
        }
        targetChanged()
    }

    fun chooseCollection(id: Long) = mutableState.update { it.copy(collectionId = id) }

    fun selectCard(id: Long, title: String) {
        isPickDropped = false
        isPickProtected = true
        mutableState.update {
            // The Quick Add card's name is never kept, because each read masks it afresh.
            if (it.preselectsSystemCard && id == it.systemCardId) {
                it.copy(pickedCardId = null, pickedCardTitle = null)
            } else {
                it.copy(pickedCardId = id, pickedCardTitle = title)
            }
        }
        targetChanged()
        val picked = state.value.pickedCardId ?: return
        viewModelScope.launch { judgePick(picked) }
    }

    /** Reads whether a locked session may show the card [id]. A card that cannot be read stays protected. */
    private suspend fun judgePick(id: Long) {
        val isProtected = try {
            withContext(ioDispatcher) { store.cardTitle(id, isSessionUnlocked = false) == null }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            true
        }
        if (state.value.pickedCardId == id) isPickProtected = isProtected
    }

    /** Shows a read that a caller of the form made and that failed, as the form's own reads do. */
    fun failRead(failure: ChangeFailure) = mutableState.update { it.copy(readFailure = failure) }

    fun addPrayer() {
        if (state.value.isSaving) return
        val entry = QuickAddEntry(nextId++)
        mutableState.update { it.copy(entries = it.entries + entry) }
    }

    /**
     * Takes the entry [id] out of the form. One that was added back goes back to the ones set aside and is
     * returned. Any other one is dropped, unless it is the last entry, which stays, and the result is null.
     */
    fun removePrayer(id: Int): QuickAddEntry? {
        val current = state.value
        if (current.isSaving) return null
        val entry = current.entries.firstOrNull { it.id == id } ?: return null
        val returns = id in current.addedBack
        if (!returns && current.entries.size == 1) return null
        mutableState.update {
            val setAside = if (returns) (it.alreadyOnCard + entry).sortedBy(QuickAddEntry::id) else it.alreadyOnCard
            it.copy(entries = it.entries - entry, alreadyOnCard = setAside, addedBack = it.addedBack - id)
        }
        return entry.takeIf { returns }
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

    /**
     * What the saved state holds when the system asks for it, whether or not a lock has run by then. It names
     * no card. A form aimed at a protected collection or card, or at one whose protection is not read, saves
     * only the close marker. So does one whose pick a lock dropped, until the person changes "Add To" or the
     * card, because its prayers were typed for that card.
     */
    internal fun savedValues(): Map<String, Any?> {
        val current = state.value
        if (current.isSaving || current.isSaved || isProtected(current)) return CloseMarker
        return mapOf(KEPT_KEY to Json.encodeToString(kept(current)))
    }

    // Judged from what is already held, because this answers on the main thread and the store blocks.
    private fun isProtected(current: QuickAddState): Boolean = when {
        isPickDropped -> true
        current.addTo == QuickAddTo.NewCard -> current.collectionId != 0L && isProtectedCollection(current)
        current.targetsSystemCard -> isSystemCardProtected
        else -> current.pickedCardId != null && isPickProtected
    }

    // One that is not listed has not been read, or is Hidden from a locked session.
    private fun isProtectedCollection(current: QuickAddState): Boolean {
        val box = current.collections.firstOrNull { it.id == current.collectionId }?.box ?: return true
        return ProtectionPolicy.collectionMode(box) != CardProtectionMode.Unprotected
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
        alreadyOnCard = current.alreadyOnCard.map { it.text() },
        addedBack = current.addedBack,
        matchedCardId = current.matchedCardId,
    )
}
