package com.multithreadedllc.prayercards.prayertime

import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem

/** Which prayers a Prayer Time session holds. */
internal sealed interface PrayerTimeScope {
    data object All : PrayerTimeScope

    data class Cards(val ids: Set<Long>) : PrayerTimeScope

    data class Tags(val ids: Set<Long>) : PrayerTimeScope

    data class Collection(val id: Long) : PrayerTimeScope

    data class Prayers(val ids: List<Long>) : PrayerTimeScope

    /** As [Prayers], for a session that keeps the order of [ids] instead of running by collection. */
    data class Overdue(val ids: List<Long>) : PrayerTimeScope

    companion object {
        /** These prayers less the answered ones, in their order, or null when that leaves none. */
        fun activePrayers(items: List<PrayerListItem>): PrayerTimeScope? {
            val ids = items.filterNot { it.record.isAnswered }.map { it.record.id }
            return if (ids.isEmpty()) null else Prayers(ids)
        }
    }
}
