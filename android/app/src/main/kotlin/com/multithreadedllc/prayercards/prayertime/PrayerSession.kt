package com.multithreadedllc.prayercards.prayertime

import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import java.io.Serializable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One of a session's cards, with its prayers in session order. */
internal data class SessionCard(
    val id: Long,
    val title: String,
    /** Null for Loose Cards. */
    val collection: CardBoxRecord?,
    val prayers: List<PrayerListItem>,
)

/** A write that failed, and the place among the cards that its move was on the way to. */
internal data class RecordingFailure(val message: String?, val target: Int)

internal data class PrayerSessionState(
    val cards: List<SessionCard>,
    /** The place of the card on screen, or the number of cards on the end screen. */
    val faceIndex: Int = 0,
    /** Counts the moves to another card. */
    val moves: Int = 0,
    val shownCardIds: Set<Long> = setOfNotNull(cards.getOrNull(faceIndex)?.id),
    val recordedIds: Set<Long> = emptySet(),
    val isRecording: Boolean = false,
    val recordingFailure: RecordingFailure? = null,
) {
    /** Null on the end screen. */
    val card: SessionCard? get() = cards.getOrNull(faceIndex)
    val cardCount: Int get() = cards.size
    val isFirst: Boolean get() = faceIndex == 0
    val isComplete: Boolean get() = faceIndex >= cards.size
    val wasEveryCardShown: Boolean get() = cards.all { it.id in shownCardIds }

    /** True once every prayer on the card has been recorded in this session. */
    fun isPrayed(card: SessionCard): Boolean = card.prayers.all { it.record.id in recordedIds }

    fun movedTo(index: Int): PrayerSessionState = copy(
        faceIndex = index,
        moves = moves + 1,
        shownCardIds = shownCardIds + listOfNotNull(cards.getOrNull(index)?.id),
        recordingFailure = null,
    )
}

/** What a session needs to open again after the system ends the app's process. */
internal data class PrayerSessionSnapshot(
    val prayerIds: List<Long>,
    /** The first prayer of the card on screen, or null on the end screen. */
    val cardPrayerId: Long?,
    val shownCardIds: List<Long>,
    val recordedIds: List<Long>,
) : Serializable

/** One Prayer Time. Its moves are asked for on the main thread, and its writes run on [ioDispatcher]. */
internal class PrayerSession private constructor(
    val items: List<PrayerListItem>,
    initial: PrayerSessionState,
    private val recordPrayed: (List<Long>) -> Unit,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
) {
    private val mutableState = MutableStateFlow(initial)
    val state: StateFlow<PrayerSessionState> = mutableState.asStateFlow()

    fun next() = leaveCard(mutableState.value.faceIndex + 1)

    /** Goes to the card at [cardIndex], recording the card left. The current card stays as it is. */
    fun goTo(cardIndex: Int) {
        if (cardIndex != mutableState.value.faceIndex) leaveCard(cardIndex)
    }

    fun previous() {
        mutableState.update { if (it.isRecording || it.isFirst) it else it.movedTo(it.faceIndex - 1) }
    }

    fun tryAgain() {
        mutableState.value.recordingFailure?.let { leaveCard(it.target) }
    }

    /** Makes the failed move without a write, so a write that keeps failing strands nobody. */
    fun continueWithoutRecording() {
        mutableState.update { state -> state.recordingFailure?.let { state.movedTo(it.target) } ?: state }
    }

    fun dismissRecordingFailure() {
        mutableState.update { it.copy(recordingFailure = null) }
    }

    fun snapshot(): PrayerSessionSnapshot = state.value.let { state ->
        PrayerSessionSnapshot(
            prayerIds = items.map { it.record.id },
            cardPrayerId = state.card?.prayers?.first()?.record?.id,
            shownCardIds = state.shownCardIds.toList(),
            recordedIds = state.recordedIds.toList(),
        )
    }

    // One write at a time, so that a second tap neither records the card again nor moves past the next.
    private fun leaveCard(target: Int) {
        val before = mutableState.getAndUpdate {
            if (it.card == null) it else it.copy(isRecording = true, recordingFailure = null)
        }
        val card = before.card
        if (card == null || before.isRecording) return
        val ids = card.prayers.map { it.record.id }
        scope.launch(ioDispatcher) {
            try {
                recordPrayed(ids)
                mutableState.update {
                    it.movedTo(target).copy(recordedIds = it.recordedIds + ids, isRecording = false)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(isRecording = false, recordingFailure = RecordingFailure(error.localizedMessage, target))
                }
            }
        }
    }

    companion object {
        /**
         * Null when [items] is empty. The cards run by collection in the order of [cardList] and then by
         * name, or in the order of [items] with [keepsOrder]. [restoring] opens a session as it was left,
         * and its [items] are already in their order.
         */
        fun of(
            items: List<PrayerListItem>,
            cardList: CardList,
            recordPrayed: (List<Long>) -> Unit,
            scope: CoroutineScope,
            ioDispatcher: CoroutineDispatcher,
            keepsOrder: Boolean = false,
            restoring: PrayerSessionSnapshot? = null,
        ): PrayerSession? {
            if (items.isEmpty()) return null
            val ordered = if (keepsOrder || restoring != null) items else arranged(items, cardList)
            val collections = cardList.sections.flatMap { section ->
                section.box?.let { box -> section.cards.map { it.card.id to box } }.orEmpty()
            }.toMap()
            val cards = ordered.groupBy { it.record.prayerCardId }.map { (cardId, prayers) ->
                SessionCard(cardId, prayers.first().cardTitle, collections[cardId], prayers)
            }
            val initial = if (restoring == null) PrayerSessionState(cards) else restored(cards, restoring)
            return PrayerSession(ordered, initial, recordPrayed, scope, ioDispatcher)
        }

        // Not the list's own order within a section, which puts favorites first.
        private fun arranged(items: List<PrayerListItem>, list: CardList): List<PrayerListItem> {
            // Loose Cards leads the list and has no section when it holds no card, so its place is 0 by number.
            val places = buildMap {
                list.sections.forEachIndexed { index, section ->
                    if (section.boxId != 0L) section.cards.forEach { put(it.card.id, index + 1) }
                }
            }
            val titleOrder = TextOrder.localizedCaseInsensitive()
            return items.sortedWith(
                compareBy<PrayerListItem> { places[it.record.prayerCardId] ?: 0 }
                    .thenBy(titleOrder) { it.cardTitle }
                    .thenBy { it.record.prayerCardId },
            )
        }

        private fun restored(cards: List<SessionCard>, snapshot: PrayerSessionSnapshot): PrayerSessionState {
            val saved = snapshot.cardPrayerId
            val faceIndex = if (saved == null) {
                cards.size
            } else {
                cards.indexOfFirst { card -> card.prayers.any { it.record.id == saved } }.coerceAtLeast(0)
            }
            return PrayerSessionState(
                cards = cards,
                faceIndex = faceIndex,
                shownCardIds = snapshot.shownCardIds.toSet() + setOfNotNull(cards.getOrNull(faceIndex)?.id),
                recordedIds = snapshot.recordedIds.toSet(),
            )
        }
    }
}
