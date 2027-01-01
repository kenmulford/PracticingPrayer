package com.multithreadedllc.prayercards.prayertime

import androidx.annotation.StringRes
import androidx.compose.ui.unit.IntSize
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import java.io.Serializable
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One of a session's cards, with its prayers in session order. */
internal data class SessionCard(
    val id: Long,
    val title: String,
    /** Null for Loose Cards. */
    val collection: CardBoxRecord?,
    val prayers: List<PrayerListItem>,
)

/** The places TalkBack's focus can be that a move cares about. A face is keyed by its id. */
internal sealed class PrayerCardFocus(
    /** The element's test tag, which TalkBack's node of it carries as its resource name. */
    val tag: String,
) {
    data class Name(val face: Long) : PrayerCardFocus("focus-name-$face")
    data class FaceNumber(val face: Long) : PrayerCardFocus("focus-face-number-$face")
    data class Title(val prayer: Long) : PrayerCardFocus("focus-title-$prayer")
    data class Details(val prayer: Long) : PrayerCardFocus("focus-details-$prayer")
    data class Checkbox(val prayer: Long) : PrayerCardFocus("focus-checkbox-$prayer")
    data class More(val prayer: Long) : PrayerCardFocus("focus-more-$prayer")
    data class AnsweredMark(val prayer: Long) : PrayerCardFocus("focus-answered-$prayer")
    data class CheckedLine(val face: Long) : PrayerCardFocus("focus-checked-line-$face")
    data object CompletionTitle : PrayerCardFocus("focus-completion")
    data object Previous : PrayerCardFocus("focus-previous")
    data object PauseResume : PrayerCardFocus("focus-pause-resume")
    data object Next : PrayerCardFocus("focus-next")
    data object Done : PrayerCardFocus("focus-done")
    data object AutoAdvance : PrayerCardFocus("focus-auto-advance")

    companion object {
        /** The place [tag] names, or null for the tag of any other element. */
        fun of(tag: String?): PrayerCardFocus? {
            if (tag == null) return null
            val id = tag.substringAfterLast('-').toLongOrNull()
            val places = if (id == null) {
                listOf(CompletionTitle, Previous, PauseResume, Next, Done, AutoAdvance)
            } else {
                listOf(
                    Name(id), FaceNumber(id), Title(id), Details(id), Checkbox(id), More(id), AnsweredMark(id),
                    CheckedLine(id),
                )
            }
            return places.firstOrNull { it.tag == tag }
        }
    }
}

/** Words for the screen to fill from its resources. */
internal data class SpokenWords(@StringRes val text: Int, val args: List<Any> = emptyList())

/** A move the screen has yet to tell of, and where TalkBack's focus was when it was asked for. */
internal data class MoveResult(
    /** The count of moves at this one, which tells two alike apart. */
    val move: Int,
    val held: PrayerCardFocus?,
)

/**
 * A write that failed, the card its move was on the way to, or null for the next face, and where TalkBack's
 * focus was when it was asked for.
 */
internal data class RecordingFailure(val message: String?, val card: Int?, val held: PrayerCardFocus? = null)

/** A prayer marked from its menu, which the screen has yet to tell of. */
internal data class MarkResult(val title: String, val isAnswered: Boolean, val isProtected: Boolean = false)

internal data class PrayerSessionState(
    val cards: List<SessionCard>,
    /** The cards' prayers in order, one face to a card until every height is measured. */
    val faces: List<PrayerSession.Face> = cards.mapIndexed { index, card ->
        PrayerSession.Face(cardIndex = index, number = 1, count = 1, items = card.prayers)
    },
    /** The place of the face on screen, or the number of faces on the end screen. */
    val faceIndex: Int = 0,
    /** Counts the moves to another face. */
    val moves: Int = 0,
    val shownCardIds: Set<Long> = setOfNotNull(faces.getOrNull(faceIndex)?.let { cards[it.cardIndex].id }),
    val recordedIds: Set<Long> = emptySet(),
    val isRecording: Boolean = false,
    val recordingFailure: RecordingFailure? = null,
    /**
     * The first prayer of the face the last move showed, or null before any move and on the end screen.
     * Every regrouping reads this one: taken from the face on screen, a grow and then a shrink would go
     * back to prayers already recorded.
     */
    val movedToId: Long? = null,
    /** The end screen has no buttons, so the faces split there are split again after going back. */
    val measuredAtEnd: Boolean = false,
    val showsLastFace: Boolean = false,
    val isAuto: Boolean = false,
    val isPaused: Boolean = false,
    /** The seconds auto advance gives each face. */
    val interval: Int = PrayerSession.DEFAULT_INTERVAL,
    val secondsRemaining: Int = interval,
    /** The prayers whose "I Prayed" box is checked, by id, so that a new split of the faces keeps them. */
    val checkedIds: Set<Long> = emptySet(),
    val answeredIds: Set<Long> = cards.flatMap { it.prayers }
        .filter { it.record.isAnswered }
        .mapTo(mutableSetOf()) { it.record.id },
    /** Why a mark failed, empty for an error with no message. Apart from [recordingFailure]. */
    val errorMessage: String? = null,
    val markResult: MarkResult? = null,
    val moveResult: MoveResult? = null,
) {
    /** Null on the end screen. */
    val face: PrayerSession.Face? get() = faces.getOrNull(faceIndex)

    /** Null on the end screen. */
    val card: SessionCard? get() = face?.let { cards[it.cardIndex] }

    /** The face Next brings up, read with no write. Null on the last face and on the end screen. */
    val nextFace: PrayerSession.Face? get() = faces.getOrNull(faceIndex + 1)
    val cardCount: Int get() = cards.size
    val isFirst: Boolean get() = faceIndex == 0
    val isComplete: Boolean get() = faceIndex >= faces.size
    val wasEveryCardShown: Boolean get() = cards.all { it.id in shownCardIds }
    val canAutoAdvance: Boolean get() = !isComplete
    val isCountingDown: Boolean get() = isAuto && !isPaused && !isComplete

    /** What a move says of where it arrived. */
    val positionAnnouncement: SpokenWords
        get() {
            val face = face ?: return SpokenWords(R.string.prayer_session_complete)
            val position = listOf(face.cardIndex + 1, cardCount, cards[face.cardIndex].title)
            return if (face.count > 1) {
                SpokenWords(R.string.card_position_face_description, position + listOf(face.number, face.count))
            } else {
                SpokenWords(R.string.card_position_description, position)
            }
        }

    /** Where TalkBack's focus goes once a move is on screen, from where it was before. Null leaves it alone. */
    fun focus(afterMoveFrom: PrayerCardFocus?): PrayerCardFocus? {
        if (afterMoveFrom == null) return null
        // The end takes the buttons away as well as the card.
        val face = face ?: return PrayerCardFocus.CompletionTitle
        return when (afterMoveFrom) {
            PrayerCardFocus.Previous,
            PrayerCardFocus.PauseResume,
            PrayerCardFocus.Next,
            PrayerCardFocus.AutoAdvance,
            -> null
            else -> PrayerCardFocus.Name(face.id)
        }
    }

    /** True once every prayer on the card has been recorded in this session. */
    fun isPrayed(card: SessionCard): Boolean = card.prayers.all { it.record.id in recordedIds }

    /** The buttons under the card, which the end screen has none of. */
    fun barControls(isAuto: Boolean): List<PrayerSession.BarControl> = when {
        isComplete -> emptyList()
        isAuto -> PrayerSession.BarControl.entries
        else -> listOf(PrayerSession.BarControl.Previous, PrayerSession.BarControl.Next)
    }

    /** The place of the face that holds the prayer, or the end for no prayer. */
    fun faceIndexHolding(prayerId: Long?): Int =
        if (prayerId == null) faces.size else faces.indexOfFirst { prayerId in it }

    fun movedTo(index: Int, held: PrayerCardFocus?): PrayerSessionState {
        val shown = faces.getOrNull(index)
        return copy(
            faceIndex = index,
            moves = moves + 1,
            moveResult = MoveResult(moves + 1, held),
            shownCardIds = shownCardIds + listOfNotNull(shown?.let { cards[it.cardIndex].id }),
            recordingFailure = null,
            movedToId = shown?.id,
            measuredAtEnd = false,
            showsLastFace = false,
            isAuto = isAuto && shown != null,
            isPaused = isPaused && shown != null,
            secondsRemaining = interval,
        )
    }

    /**
     * Shows [split] in place of the faces, at the face that holds the first prayer of the face last moved
     * to. It records nothing and is no move.
     */
    fun regrouped(split: List<PrayerSession.Face>): PrayerSessionState {
        if (split == faces) return this
        val index = when {
            isComplete -> split.size
            showsLastFace -> split.lastIndex
            else -> split.indexOfFirst { face -> movedToId?.let { it in face } == true }.coerceAtLeast(0)
        }
        return copy(faces = split, faceIndex = index)
    }
}

/** What a session needs to open again after the system ends the app's process. */
internal data class PrayerSessionSnapshot(
    val prayerIds: List<Long>,
    val movedToId: Long?,
    val showsEnd: Boolean,
    val shownCardIds: List<Long>,
    val recordedIds: List<Long>,
    val checkedIds: List<Long>,
    val holdsLandscape: Boolean? = null,
    val isAuto: Boolean = false,
) : Serializable

/** One Prayer Time. Its moves are asked for on the main thread, and its writes run on [ioDispatcher]. */
internal class PrayerSession private constructor(
    val items: List<PrayerListItem>,
    initial: PrayerSessionState,
    private val protectedCardIds: Set<Long>,
    private val recordPrayed: (List<Long>) -> Unit,
    private val markAnswered: (Long) -> Unit,
    private val markActive: (Long) -> Unit,
    private val reconcile: () -> Unit,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
) {
    /** One card face: the prayers of a card that fit under its name. */
    data class Face(
        /** The card's place among the session's cards, from 0. */
        val cardIndex: Int,
        /** This face's place among its card's faces, from 1. */
        val number: Int,
        val count: Int,
        val items: List<PrayerListItem>,
    ) {
        val id: Long get() = items.first().record.id

        operator fun contains(prayerId: Long): Boolean = items.any { it.record.id == prayerId }
    }

    /**
     * What the screen measures for the face split, in pixels. Name heights include the red rule and are
     * keyed by card id, and prayer heights are keyed by prayer id.
     */
    data class FaceMeasurements(
        /** The card inside its border. */
        val faceSize: IntSize = IntSize.Zero,
        /** The space the card and the buttons share, which alone tells of a new height on the end screen. */
        val spaceHeight: Int = 0,
        val spacing: Int = 0,
        val isAccessibilitySize: Boolean = false,
        val nameHeights: Map<Long, Int> = emptyMap(),
        /** The name with the face number beside it, which can wrap a long name. */
        val numberedNameHeights: Map<Long, Int> = emptyMap(),
        val prayerHeights: Map<Long, Int> = emptyMap(),
        /** The line about checked prayers at the bottom of a card. */
        val checkedLineHeight: Int = 0,
    )

    private val mutableState = MutableStateFlow(initial)
    val state: StateFlow<PrayerSessionState> = mutableState.asStateFlow()

    /**
     * Whether Prayer Time keeps a phone in landscape until it is turned there, and null until the session
     * is first shown. Read and written on the main thread.
     */
    var holdsLandscape: Boolean? = null

    private val marks = Mutex()

    /** [held] is where TalkBack's focus is as the move is asked for, here and in the moves below. */
    fun next(held: PrayerCardFocus? = null) = leaveFace(card = null, held)

    /** Goes to the first face of the card at [cardIndex], recording the face left. The current card stays as it is. */
    fun goTo(cardIndex: Int, held: PrayerCardFocus? = null) {
        val face = mutableState.value.face ?: return
        if (cardIndex != face.cardIndex) leaveFace(cardIndex, held)
    }

    fun previous(held: PrayerCardFocus? = null) {
        mutableState.update {
            if (it.isRecording || it.isFirst) {
                it
            } else {
                it.movedTo(it.faceIndex - 1, held).copy(showsLastFace = it.isComplete && it.measuredAtEnd)
            }
        }
    }

    /** Splits the cards into faces again. Until the card's space and every height are in, it changes none. */
    fun regroup(measurements: FaceMeasurements) {
        mutableState.update { state ->
            val seen = if (state.isComplete) state.copy(measuredAtEnd = true) else state
            split(state.cards, measurements)?.let(seen::regrouped) ?: seen
        }
    }

    /** The failed move again, from the face then on screen. */
    fun tryAgain() {
        val failure = mutableState.value.recordingFailure ?: return
        if (failure.card == null) next(failure.held) else goTo(failure.card, failure.held)
    }

    /** Makes the failed move without a write, so a write that keeps failing strands nobody. */
    fun continueWithoutRecording() {
        mutableState.update { state ->
            val failure = state.recordingFailure
            if (failure == null || state.face == null) return@update state
            val card = failure.card
            state.movedTo(
                if (card == null) state.faceIndex + 1 else state.faces.indexOfFirst { it.cardIndex == card },
                failure.held,
            )
        }
    }

    fun dismissRecordingFailure() {
        mutableState.update { it.copy(recordingFailure = null) }
    }

    /** Turns auto advance on, running with a full interval ahead, or off. */
    fun setAuto(isOn: Boolean) {
        mutableState.update {
            if (isOn && !it.canAutoAdvance) it else it.copy(isAuto = isOn, isPaused = false, secondsRemaining = it.interval)
        }
    }

    fun pause() {
        mutableState.update { if (it.isAuto) it.copy(isPaused = true) else it }
    }

    fun resume() {
        mutableState.update { if (it.isPaused) it.copy(isPaused = false, secondsRemaining = it.interval) else it }
    }

    /** The interval the session already has restarts nothing. */
    fun setInterval(seconds: Int) {
        mutableState.update { if (seconds == it.interval) it else it.copy(interval = seconds, secondsRemaining = seconds) }
    }

    /**
     * Counts the seconds left down and, when none is left, does what [next] does. It returns after that
     * or once auto advance stops running, and the screen starts it again for each face. [heldFocus] is
     * asked as the move is made.
     */
    suspend fun countDown(heldFocus: () -> PrayerCardFocus? = { null }) {
        while (true) {
            delay(1.seconds)
            // Read after each wait, because a stopped app composes nothing and so cancels nothing.
            val now = mutableState.updateAndGet {
                if (it.isCountingDown) it.copy(secondsRemaining = it.secondsRemaining - 1) else it
            }
            if (!now.isCountingDown) return
            if (now.secondsRemaining <= 0) return next(heldFocus())
        }
    }

    fun setChecked(prayerId: Long, checked: Boolean) {
        mutableState.update {
            it.copy(checkedIds = if (checked) it.checkedIds + prayerId else it.checkedIds - prayerId)
        }
    }

    /** Marks the prayer answered, or active when it is answered. */
    fun toggleAnswered(item: PrayerListItem) {
        val id = item.record.id
        // Undispatched, so that taps wait for the lock in the order they are made.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            marks.withLock {
                val wasAnswered = id in mutableState.value.answeredIds
                try {
                    withContext(ioDispatcher) { if (wasAnswered) markActive(id) else markAnswered(id) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    mutableState.update { it.copy(errorMessage = error.localizedMessage.orEmpty()) }
                    return@withLock
                }
                mutableState.update {
                    it.copy(
                        answeredIds = if (wasAnswered) it.answeredIds - id else it.answeredIds + id,
                        markResult = MarkResult(
                            title = item.record.title,
                            isAnswered = !wasAnswered,
                            isProtected = item.record.prayerCardId in protectedCardIds,
                        ),
                    )
                }
                reconcile()
            }
        }
    }

    fun dismissError() {
        mutableState.update { it.copy(errorMessage = null) }
    }

    fun onResultShown() {
        mutableState.update { it.copy(markResult = null) }
    }

    fun onMoveShown() {
        mutableState.update { it.copy(moveResult = null) }
    }

    fun snapshot(): PrayerSessionSnapshot = state.value.let { state ->
        PrayerSessionSnapshot(
            prayerIds = items.map { it.record.id },
            movedToId = state.movedToId,
            showsEnd = state.isComplete,
            shownCardIds = state.shownCardIds.toList(),
            recordedIds = state.recordedIds.toList(),
            checkedIds = state.checkedIds.toList(),
            holdsLandscape = holdsLandscape,
            isAuto = state.isAuto,
        )
    }

    // One write at a time, so that a second tap neither records the face again nor moves past the next.
    private fun leaveFace(card: Int?, held: PrayerCardFocus?) {
        val before = mutableState.getAndUpdate {
            if (it.face == null) it else it.copy(isRecording = true, recordingFailure = null)
        }
        val face = before.face
        if (face == null || before.isRecording) return
        val shown = face.items.map { it.record.id }
        // With none checked, seeing the face counts for all of it.
        val ids = shown.filter { it in before.checkedIds }.ifEmpty { shown }
        // Named by a prayer, because the cards can be split again while the write runs.
        val target = if (card == null) {
            before.faces.getOrNull(before.faceIndex + 1)?.id
        } else {
            before.faces.first { it.cardIndex == card }.id
        }
        scope.launch(ioDispatcher) {
            try {
                recordPrayed(ids)
                mutableState.update {
                    it.movedTo(it.faceIndexHolding(target), held)
                        .copy(recordedIds = it.recordedIds + ids, isRecording = false)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        isRecording = false,
                        recordingFailure = RecordingFailure(error.localizedMessage, card, held),
                        isPaused = isPaused(it.isPaused, it.isAuto, recordingFailed = true),
                    )
                }
            }
        }
    }

    enum class BarControl { Previous, PauseResume, Next }

    companion object {
        const val DEFAULT_INTERVAL = 30
        val AUTO_INTERVALS = listOf(DEFAULT_INTERVAL, 60, 120)

        /** The interval a stored value stands for. */
        fun autoInterval(stored: Int): Int = if (stored in AUTO_INTERVALS) stored else DEFAULT_INTERVAL

        /** A failed recording pauses a running auto advance, so that the timer makes no second try. */
        fun isPaused(isPaused: Boolean, isAuto: Boolean, recordingFailed: Boolean): Boolean =
            isPaused || (isAuto && recordingFailed)

        /** Fills faces with whole prayers in order. A prayer taller than a face has one to itself. */
        fun faceRanges(
            prayerHeights: List<Int>,
            spacing: Int,
            available: Int,
            isAccessibilitySize: Boolean,
        ): List<IntRange> {
            if (isAccessibilitySize) return prayerHeights.indices.map { it..it }
            val ranges = mutableListOf<IntRange>()
            var start = 0
            var used = 0
            prayerHeights.forEachIndexed { index, height ->
                if (index > start && used + spacing + height > available) {
                    ranges += start until index
                    start = index
                    used = height
                } else {
                    used += if (index > start) spacing + height else height
                }
            }
            if (start < prayerHeights.size) ranges += start until prayerHeights.size
            return ranges
        }

        /** Null until the card's space and every height are measured. */
        private fun split(cards: List<SessionCard>, measured: FaceMeasurements): List<Face>? {
            if (measured.faceSize.height <= 0) return null
            return cards.flatMapIndexed { cardIndex, card ->
                val heights = card.prayers.map { measured.prayerHeights[it.record.id] ?: return null }
                val name = measured.nameHeights[card.id] ?: return null
                val numberedName = measured.numberedNameHeights[card.id] ?: return null

                fun under(nameHeight: Int) = faceRanges(
                    prayerHeights = heights,
                    spacing = measured.spacing,
                    // The line's room is kept whether or not it shows, so that checking a box moves nothing.
                    available = measured.faceSize.height - nameHeight - measured.spacing - measured.checkedLineHeight,
                    isAccessibilitySize = measured.isAccessibilitySize,
                )

                val ranges = under(name).let { if (it.size > 1) under(numberedName) else it }
                ranges.mapIndexed { index, range ->
                    Face(cardIndex, number = index + 1, count = ranges.size, items = card.prayers.slice(range))
                }
            }
        }

        /**
         * Null when [items] is empty. The cards run by collection in the order of [cardList] and then by
         * name, or in the order of [items] with [keepsOrder]. [restoring] opens a session as it was left,
         * and its [items] are already in their order.
         */
        fun of(
            items: List<PrayerListItem>,
            cardList: CardList,
            recordPrayed: (List<Long>) -> Unit,
            markAnswered: (Long) -> Unit,
            markActive: (Long) -> Unit,
            reconcile: () -> Unit,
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
            val protectedCardIds = cardList.sections.flatMap { section ->
                section.cards.filter {
                    ProtectionPolicy.effectiveMode(it.card, section.box) != CardProtectionMode.Unprotected
                }
            }.mapTo(HashSet()) { it.card.id }
            val cards = ordered.groupBy { it.record.prayerCardId }.map { (cardId, prayers) ->
                SessionCard(cardId, prayers.first().cardTitle, collections[cardId], prayers)
            }
            val initial = if (restoring == null) PrayerSessionState(cards) else restored(cards, restoring)
            return PrayerSession(
                ordered, initial, protectedCardIds, recordPrayed, markAnswered, markActive, reconcile, scope,
                ioDispatcher,
            ).also { it.holdsLandscape = restoring?.holdsLandscape }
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
            val initial = PrayerSessionState(cards, movedToId = snapshot.movedToId)
            val faceIndex = if (snapshot.showsEnd) {
                initial.faces.size
            } else {
                snapshot.movedToId?.let(initial::faceIndexHolding)?.coerceAtLeast(0) ?: 0
            }
            val isAuto = snapshot.isAuto && !snapshot.showsEnd
            return initial.copy(
                faceIndex = faceIndex,
                shownCardIds = snapshot.shownCardIds.toSet() +
                    setOfNotNull(initial.faces.getOrNull(faceIndex)?.let { cards[it.cardIndex].id }),
                recordedIds = snapshot.recordedIds.toSet(),
                isAuto = isAuto,
                // Paused, because nobody may be looking when the app comes back.
                isPaused = isAuto,
                checkedIds = snapshot.checkedIds.toSet(),
            )
        }
    }
}
