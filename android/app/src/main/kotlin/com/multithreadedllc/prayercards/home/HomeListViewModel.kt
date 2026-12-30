package com.multithreadedllc.prayercards.home

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.cards.LOOSE_CARDS_ID
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.onEachLock
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.OverduePrayer
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.items
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayertime.PrayerTimeScope
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import com.multithreadedllc.prayercards.sharing.ShareRequests
import com.multithreadedllc.prayercards.sharing.ShareState
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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

private const val DELETING = "deleting"

/** Which of the four lists that Home opens. */
enum class HomeListScope { Overdue, Unanswered, ActiveCards, AnsweredOnThisDay }

/** What heads a collection's cards. Loose Cards has no collection record, so it is a case of its own. */
sealed interface HomeListCollection {
    val id: Long

    data class Listed(override val id: Long, val name: String) : HomeListCollection

    data object LooseCards : HomeListCollection {
        override val id = LOOSE_CARDS_ID
    }
}

/** The prayers under one heading. */
data class HomeListSection(
    /** The card's id, and 0 where the list has no headings. */
    val id: Long,
    /** The card's name, and null where the list has no headings. */
    val title: String?,
    val items: List<PrayerListItem>,
    /** Set on a collection's first card only. */
    val collection: HomeListCollection? = null,
)

/** What It's Been a While says beside its prayers, as of the read that found them. */
data class OverdueDetails(
    val days: Int,
    val readAt: LocalDateTime,
    val lastPrayed: Map<Long, LocalDateTime>,
)

/** What the last read of the list gave. */
sealed interface HomeListRows {
    /** No read has returned yet. */
    data object Loading : HomeListRows

    data object Failed : HomeListRows

    data class Loaded(
        val sections: List<HomeListSection>,
        /** Null outside It's Been a While. */
        val overdue: OverdueDetails? = null,
        val isSessionUnlocked: Boolean = false,
    ) : HomeListRows {
        val isEmpty: Boolean get() = sections.all { it.items.isEmpty() }
    }
}

data class HomeListUiState(
    val rows: HomeListRows = HomeListRows.Loading,
    /** The prayer that awaits an answer to the delete question. */
    val deletingId: Long? = null,
    /** The result of a change, until the screen has shown it. */
    @param:StringRes val result: Int? = null,
    val failure: ChangeFailure? = null,
    /** The cards whose rows offer Share. */
    val shareableCardIds: Set<Long> = emptySet(),
    val share: ShareState = ShareState(),
) {
    val deleting: PrayerListItem?
        get() = (rows as? HomeListRows.Loaded)?.sections
            ?.firstNotNullOfOrNull { section -> section.items.firstOrNull { it.record.id == deletingId } }

    /** What "Pray" takes, in the order listed, and null unless It's Been a While lists a prayer. */
    internal val prayScope: PrayerTimeScope?
        get() {
            val loaded = (rows as? HomeListRows.Loaded)?.takeIf { it.overdue != null } ?: return null
            val listed = PrayerTimeScope.activePrayers(loaded.sections.flatMap { it.items })
            return (listed as? PrayerTimeScope.Prayers)?.let { PrayerTimeScope.Overdue(it.ids) }
        }
}

/** One of the lists that Home opens. The calls into the stores block, so each runs on [dispatcher]. */
class HomeListViewModel(
    private val scope: HomeListScope,
    private val savedState: SavedStateHandle,
    private val session: ConfidentialSession,
    private val hidesPrayer: (id: Long) -> Boolean,
    private val readPrayers: (
        segment: PrayerSegment,
        isSessionUnlocked: Boolean,
        includesArchived: Boolean,
    ) -> List<PrayerListItem>,
    private val readOverdue: (now: LocalDateTime, days: Int, isSessionUnlocked: Boolean) -> List<OverduePrayer>,
    private val readAnsweredOnThisDay: (now: LocalDateTime, isSessionUnlocked: Boolean) -> List<PrayerRequestRecord>,
    private val readCardList: (isSessionUnlocked: Boolean) -> CardList,
    private val markAnswered: (id: Long, now: LocalDateTime) -> Unit,
    private val markActive: (id: Long, now: LocalDateTime) -> Unit,
    private val delete: (id: Long) -> Unit,
    private val reconcileReminders: () -> Unit,
    private val overdueDayThreshold: () -> Int,
    private val shareLauncher: ShareLauncher,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> LocalDateTime = LocalDateTime::now,
) : ViewModel() {
    private val mutableState = MutableStateFlow(HomeListUiState(deletingId = savedState[DELETING]))
    val state: StateFlow<HomeListUiState> = mutableState.asStateFlow()

    private val shareRequests = ShareRequests(
        shareLauncher,
        viewModelScope,
        shown = { state.value.share },
        show = { share -> mutableState.update { it.copy(share = share) } },
        nothingToSend = ::reload,
    )

    private data class Query(val isSessionUnlocked: Boolean, val reload: Int = 0)

    // One flow for every input, so that a newer read cancels an older one before it can land.
    private val query = MutableStateFlow(Query(session.isUnlocked.value))

    init {
        viewModelScope.launch { session.isUnlocked.collect(::sessionChanged) }
        viewModelScope.launch { query.collectLatest { read(it.isSessionUnlocked) } }
        onEachLock(session) {
            val id = state.value.deletingId ?: return@onEachLock
            if (withContext(dispatcher) { hidesPrayer(id) }) dismissDelete()
        }
    }

    // A lock drops the rows here and not in the read, so that nothing read unlocked stays up while the
    // locked read runs or after it fails.
    private fun sessionChanged(isSessionUnlocked: Boolean) {
        mutableState.update {
            val isExposed = (it.rows as? HomeListRows.Loaded)?.let { read -> session.isOutdated(read.isSessionUnlocked) } == true
            if (isExposed) it.copy(rows = HomeListRows.Loading) else it
        }
        query.update { it.copy(isSessionUnlocked = isSessionUnlocked) }
    }

    /** Reads the list again, keeping the shown rows until the new ones arrive. A lock drops them. */
    fun reload() {
        query.update { it.copy(reload = it.reload + 1) }
    }

    fun setAnswered(id: Long, answered: Boolean) {
        val time = now()
        if (answered) {
            change(R.string.prayer_marked_answered) { markAnswered(id, time) }
        } else {
            change(R.string.prayer_marked_active) { markActive(id, time) }
        }
    }

    fun requestDelete(id: Long) = setDeleting(id)

    fun dismissDelete() = setDeleting(null)

    fun confirmDelete() {
        val id = state.value.deletingId ?: return
        dismissDelete()
        change(R.string.prayer_deleted) { delete(id) }
    }

    fun share(id: Long) = shareRequests.prayer(id)

    fun shareOpened() = shareRequests.opened()

    fun shareFailureShown() = shareRequests.failureShown()

    fun resultShown() {
        mutableState.update { it.copy(result = null) }
    }

    fun failureShown() {
        mutableState.update { it.copy(failure = null) }
    }

    private fun setDeleting(id: Long?) {
        savedState[DELETING] = id
        mutableState.update { it.copy(deletingId = id) }
    }

    private suspend fun read(isSessionUnlocked: Boolean) {
        val (rows, shareableCardIds) = try {
            withContext(dispatcher) {
                val loaded = load(isSessionUnlocked)
                val cardIds = loaded.sections.flatMap { section -> section.items.map { it.record.prayerCardId } }
                loaded to shareLauncher.shareableCardIds(cardIds)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            HomeListRows.Failed to emptySet()
        }
        // A lock can come between the end of the read and the cancel that it brings.
        if (session.isOutdated(isSessionUnlocked)) return
        mutableState.update { it.copy(rows = rows, shareableCardIds = shareableCardIds) }
        // The question goes with a prayer that the list no longer holds.
        val isListRead = rows is HomeListRows.Loaded
        if (isListRead && state.value.deletingId != null && state.value.deleting == null) dismissDelete()
    }

    // No list shows Archived Cards.
    private fun load(isSessionUnlocked: Boolean): HomeListRows.Loaded {
        val time = now()
        val segment =
            if (scope == HomeListScope.AnsweredOnThisDay) PrayerSegment.Answered else PrayerSegment.Active
        val listed = readPrayers(segment, isSessionUnlocked, false)
        val loaded = when (scope) {
            HomeListScope.Overdue -> overdue(listed, time, isSessionUnlocked)
            HomeListScope.Unanswered -> flat(listed)
            HomeListScope.ActiveCards -> HomeListRows.Loaded(cardSections(listed))
            HomeListScope.AnsweredOnThisDay ->
                flat(listed.items(withIds = readAnsweredOnThisDay(time, isSessionUnlocked).map { it.id }))
        }
        return loaded.copy(isSessionUnlocked = isSessionUnlocked)
    }

    private fun flat(items: List<PrayerListItem>) =
        HomeListRows.Loaded(listOf(HomeListSection(id = 0, title = null, items = items)))

    private fun overdue(
        listed: List<PrayerListItem>,
        time: LocalDateTime,
        isSessionUnlocked: Boolean,
    ): HomeListRows.Loaded {
        val days = maxOf(1, overdueDayThreshold())
        val overdue = readOverdue(time, days, isSessionUnlocked)
        val items = listed.items(withIds = overdue.map { it.record.id })
        return HomeListRows.Loaded(
            sections = collectionSections(items, isSessionUnlocked),
            overdue = OverdueDetails(
                days = days,
                readAt = time,
                lastPrayed = overdue.associate { it.record.id to it.lastPrayed },
            ),
        )
    }

    /** One section for each card, in the order the cards first appear. */
    private fun cardSections(items: List<PrayerListItem>): List<HomeListSection> =
        items.groupBy { it.record.prayerCardId }
            .map { (cardId, prayers) -> HomeListSection(cardId, prayers.first().cardTitle, prayers) }

    /** The card sections gathered by collection, in the order the collections first appear. */
    private fun collectionSections(
        items: List<PrayerListItem>,
        isSessionUnlocked: Boolean,
    ): List<HomeListSection> {
        val list = readCardList(isSessionUnlocked)
        val names = CollectionProtection.listed(list.sections.mapNotNull { it.box }, isSessionUnlocked)
            .associate { it.id to it.name }
        val boxIds = list.sections
            .flatMap { section -> section.cards.map { it.card.id to section.boxId } }
            .toMap()
        return cardSections(items)
            .groupBy { boxIds[it.id] ?: LOOSE_CARDS_ID }
            .flatMap { (boxId, cards) ->
                val collection = if (boxId == LOOSE_CARDS_ID) {
                    HomeListCollection.LooseCards
                } else {
                    names[boxId]?.let { HomeListCollection.Listed(boxId, it) }
                }
                listOf(cards.first().copy(collection = collection)) + cards.drop(1)
            }
    }

    private fun change(@StringRes result: Int, write: () -> Unit) {
        viewModelScope.launch {
            try {
                // A screen that closes at once must still ask for the rebuild.
                withContext(NonCancellable + dispatcher) {
                    write()
                    reconcileReminders()
                }
                mutableState.update { it.copy(result = result) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update { it.copy(failure = ChangeFailure(error.localizedMessage)) }
            }
            reload()
        }
    }
}
