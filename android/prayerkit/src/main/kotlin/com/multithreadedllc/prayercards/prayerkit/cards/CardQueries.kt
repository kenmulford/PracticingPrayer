package com.multithreadedllc.prayercards.prayerkit.cards

import androidx.sqlite.SQLiteConnection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.data.TextSearch
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace

data class CardListFilter(val searchText: String = "", val tagIds: Set<Long> = emptySet())

data class CardListItem(
    val card: PrayerCardRecord,
    val activePrayerCount: Int?,
    /** At most two, and empty when masked. */
    val previewTitles: List<String>,
    /** Null when masked. */
    val hasAnsweredPrayers: Boolean?,
    val isMasked: Boolean,
)

data class CardSection(
    /** 0 is Loose Cards. */
    val boxId: Long,
    val box: CardBoxRecord?,
    val cards: List<CardListItem>,
)

data class CardList(val sections: List<CardSection>, val totalMatchCount: Int)

/** Blocks, so call it off the main thread. */
fun PrayerDatabase.cardList(filter: CardListFilter = CardListFilter(), isSessionUnlocked: Boolean): CardList {
    // One block, so that no write lands between the protection check and the prayers.
    val (boxes, cards, requests, tagRows) = read { connection ->
        Rows(
            boxes = CardBoxRecord.fetchAll(connection),
            cards = PrayerCardRecord.fetchAll(connection),
            requests = PrayerRequestRecord.fetchAll(connection),
            tagRows = PrayerCardTagRecord.fetchAll(connection),
        )
    }

    val (answeredRequests, activeRequests) = requests.partition { it.isAnswered }
    val activeByCard = activeRequests.groupBy { it.prayerCardId }
    val answeredCardIds = answeredRequests.mapTo(mutableSetOf()) { it.prayerCardId }
    val requestToCard = activeRequests.associate { it.id to it.prayerCardId }

    val cardTagIds = mutableMapOf<Long, MutableSet<Long>>()
    for (row in tagRows) {
        val requestId = row.prayerRequestId?.takeIf { it > 0 } ?: continue
        val cardId = requestToCard[requestId] ?: continue
        cardTagIds.getOrPut(cardId) { mutableSetOf() }.add(row.prayerTagId)
    }

    val query = filter.searchText.trim { it.isUnicodeWhitespace() }
    // `distinctBy` keeps the first collection of an id, where `associateBy` alone keeps the last.
    val boxesById = boxes.distinctBy { it.id }.associateBy { it.id }
    fun isBlocked(card: PrayerCardRecord): Boolean =
        ProtectionPolicy.isAccessBlocked(card, boxesById[card.boxId ?: 0], isSessionUnlocked)

    val narrowed = query.isNotEmpty() || filter.tagIds.isNotEmpty()
    val visible = cards.filterNot { card ->
        if (narrowed) {
            isBlocked(card)
        } else {
            ProtectionPolicy.isHiddenWhileLocked(card, boxesById[card.boxId ?: 0], isSessionUnlocked)
        }
    }
    // The stored titles are sorted on, so a masked card keeps its place.
    val titleOrder = TextOrder.localizedCaseInsensitive()
    val cardOrder = compareByDescending<PrayerCardRecord> { it.isFavorite }
        .thenBy(titleOrder) { it.title }
        .thenBy { it.id }
    val visibleByBox = visible.sortedWith(cardOrder).groupBy { it.boxId ?: 0 }

    fun matches(card: PrayerCardRecord): Boolean =
        (query.isEmpty() || TextSearch.contains(card.title, query)) &&
            (filter.tagIds.isEmpty() || cardTagIds[card.id].orEmpty().any { it in filter.tagIds })

    fun item(card: PrayerCardRecord): CardListItem {
        if (isBlocked(card)) {
            return CardListItem(
                card = card.copy(title = ProtectionPolicy.maskedTitle),
                activePrayerCount = null,
                previewTitles = emptyList(),
                hasAnsweredPrayers = null,
                isMasked = true,
            )
        }
        val active = activeByCard[card.id].orEmpty().sortedWith(PrayerStore.onCardOrder)
        return CardListItem(
            card = card,
            activePrayerCount = active.size,
            previewTitles = active.take(2).map { it.title },
            hasAnsweredPrayers = card.id in answeredCardIds,
            isMasked = false,
        )
    }

    fun section(boxId: Long, box: CardBoxRecord?) =
        CardSection(boxId, box, visibleByBox[boxId].orEmpty().filter(::matches).map(::item))

    val userBoxes = boxes.filterNot { it.isSystem }
        .sortedWith(compareBy<CardBoxRecord, String>(titleOrder) { it.name }.thenBy { it.id })
    val byId = boxes.sortedBy { it.id }
    val system = byId.firstOrNull { it.systemKey == "system" }
    val archived = byId.firstOrNull { it.systemKey == "archived" }

    val sections = buildList {
        if (0L in visibleByBox) add(section(boxId = 0, box = null))
        userBoxes.forEach { add(section(it.id, it)) }
        if (system != null && system.id in visibleByBox) add(section(system.id, system))
        if (archived != null) add(section(archived.id, archived))
    }
    return CardList(sections, totalMatchCount = sections.sumOf { it.cards.size })
}

/** The card [id] as [cardList] shows it, masked for a protected one, or null when it lists no such card. Blocks. */
fun PrayerDatabase.listedCard(id: Long, isSessionUnlocked: Boolean): CardListItem? =
    cardList(isSessionUnlocked = isSessionUnlocked).sections.flatMap { it.cards }.firstOrNull { it.card.id == id }

/**
 * The mode that governs one card (its own, else its collection's), or null when the card is gone.
 * Blocks, so call it off the main thread.
 */
fun PrayerDatabase.effectiveProtectionMode(cardId: Long): CardProtectionMode? = read { connection ->
    PrayerCardRecord.fetch(connection, cardId)?.let { card ->
        ProtectionPolicy.effectiveMode(card, PrayerDatabase.collection(of = card, connection))
    }
}

/** Takes the connection of the caller's [PrayerDatabase.read] or [PrayerDatabase.write] block. */
internal fun PrayerDatabase.Companion.collection(of: PrayerCardRecord, connection: SQLiteConnection): CardBoxRecord? =
    of.boxId?.let { CardBoxRecord.fetch(connection, it) }

private data class Rows(
    val boxes: List<CardBoxRecord>,
    val cards: List<PrayerCardRecord>,
    val requests: List<PrayerRequestRecord>,
    val tagRows: List<PrayerCardTagRecord>,
)
