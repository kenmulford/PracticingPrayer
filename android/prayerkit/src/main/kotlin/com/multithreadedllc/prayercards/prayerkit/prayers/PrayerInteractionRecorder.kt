package com.multithreadedllc.prayercards.prayerkit.prayers

import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.execute
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import java.time.LocalDateTime

class PrayerInteractionRecorder(private val database: PrayerDatabase) {
    /**
     * Records each prayer and clears its Recently Notified tag in one transaction, so a throw keeps
     * none of it. It blocks, so call it off the main thread.
     */
    fun recordPrayed(prayerIds: List<Long>, now: LocalDateTime) {
        val ticks = now.ticks
        database.write { connection ->
            for (prayerId in prayerIds) {
                // Not the record's insert, which writes `Id`.
                connection.execute(
                    "INSERT INTO PrayerInteraction (PrayerId, InteractionType, InteractionAt, CreatedAt, UpdatedAt) " +
                        "VALUES (?, 'Prayed', ?, ?, ?)",
                    listOf(prayerId, ticks, ticks, ticks),
                )
                TagStore.removeRecentlyNotified(prayerId, connection)
            }
        }
    }
}
