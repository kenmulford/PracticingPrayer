package com.multithreadedllc.prayercards.prayertime

import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.items

/** Reads the prayers of a session. It blocks, so call it off the main thread. */
internal class PrayerTimeLauncher(private val database: PrayerDatabase) {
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
            is PrayerTimeScope.Collection -> activeOn(eligibleCardIds(scope.id, isSessionUnlocked))
        }
    }

    /** The collection's cards that a session over it takes, which leaves out system cards and Archived. */
    private fun eligibleCardIds(boxId: Long, isSessionUnlocked: Boolean): Set<Long> =
        database.cardList(isSessionUnlocked = isSessionUnlocked).sections
            .filter { it.boxId == boxId && it.box?.systemKey != "archived" }
            .flatMap { it.cards }
            .filter { !it.isMasked && it.card.isSystem != true }
            .mapTo(mutableSetOf()) { it.card.id }
}
