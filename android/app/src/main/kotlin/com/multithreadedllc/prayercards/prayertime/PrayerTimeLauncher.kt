package com.multithreadedllc.prayercards.prayertime

import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.cards.CollectionRootState
import com.multithreadedllc.prayercards.prayerkit.cards.CardListFilter
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.items
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore

/** The cards of one collection that a session can take. A [boxId] of 0 is Loose Cards, which has no [box]. */
internal data class PrayerTimeSection(val boxId: Long, val box: CardBoxRecord?, val cards: List<CardListItem>)

/** A tag or a collection to pray over. A collection has no [color]. */
internal data class PrayerTimeOption(val id: Long, val name: String, val color: String?, val activeCount: Int)

/** Reads what a session is chosen from and its prayers. It blocks, so call it off the main thread. */
internal class PrayerTimeLauncher(private val database: PrayerDatabase) {
    /** The tags with a prayer to pray, in the order and with the counts of the Tags tab. */
    fun tagOptions(isSessionUnlocked: Boolean = false): List<PrayerTimeOption> =
        TagStore(database).tags(isSessionUnlocked)
            .filter { it.prayerCount > 0 }
            .map {
                val color = it.tag.color ?: UserColorStore.defaultPaletteHexValues[0]
                PrayerTimeOption(it.tag.id, it.tag.name, color, it.prayerCount)
            }

    /** The person's own collections with a prayer to pray, by name, without the Hidden ones while locked. */
    fun collectionOptions(isSessionUnlocked: Boolean = false): List<PrayerTimeOption> =
        eligibleCards(isSessionUnlocked = isSessionUnlocked).mapNotNull { section ->
            val box = section.box
            if (box == null || box.isSystem ||
                CollectionProtection.rootState(box, isSessionUnlocked) == CollectionRootState.Hidden
            ) {
                null
            } else {
                val count = section.cards.sumOf { it.activePrayerCount ?: 0 }
                PrayerTimeOption(box.id, box.name, color = null, activeCount = count)
            }
        }

    /** The active prayers of [scope] by card name and then prayer title, or in the order of the chosen prayers. */
    fun items(scope: PrayerTimeScope, isSessionUnlocked: Boolean = false): List<PrayerListItem> {
        fun active(includesArchived: Boolean, tagIds: Set<Long> = emptySet()) = PrayerStore(database).prayers(
            segment = PrayerSegment.Active,
            tagIds = tagIds,
            isSessionUnlocked = isSessionUnlocked,
            includesArchived = includesArchived,
        )

        fun activeOn(cardIds: Set<Long>) = active(includesArchived = true).filter { it.record.prayerCardId in cardIds }

        return when (scope) {
            PrayerTimeScope.All -> active(includesArchived = false)
            is PrayerTimeScope.Tags -> active(includesArchived = false, tagIds = scope.ids)
            is PrayerTimeScope.Cards -> activeOn(scope.ids)
            is PrayerTimeScope.Prayers -> active(includesArchived = true).items(withIds = scope.ids)
            is PrayerTimeScope.Overdue -> active(includesArchived = true).items(withIds = scope.ids)
            is PrayerTimeScope.Collection -> activeOn(eligibleCardIds(scope.id, isSessionUnlocked))
        }
    }

    /**
     * The cards a session can take whose names match [search], by collection in the order of Collections.
     * It leaves out system cards, Archived, protected cards and cards with no active prayer, and a
     * collection that keeps no card.
     */
    fun eligibleCards(search: String = "", isSessionUnlocked: Boolean = false): List<PrayerTimeSection> =
        database.cardList(CardListFilter(searchText = search), isSessionUnlocked).sections.mapNotNull { section ->
            val cards = section.cards.filter {
                !it.isMasked && it.card.isSystem != true && (it.activePrayerCount ?: 0) > 0
            }
            if (section.box?.systemKey == "archived" || cards.isEmpty()) {
                null
            } else {
                PrayerTimeSection(section.boxId, section.box, cards)
            }
        }

    private fun eligibleCardIds(boxId: Long, isSessionUnlocked: Boolean): Set<Long> =
        eligibleCards(isSessionUnlocked = isSessionUnlocked)
            .filter { it.boxId == boxId }
            .flatMap { it.cards }
            .mapTo(mutableSetOf()) { it.card.id }
}
