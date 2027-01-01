package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import java.io.File
import java.time.Instant

/** A database that was set aside as `prayer_app_kept_<id>.db`, which nothing deletes. */
class KeptDatabase(val file: File, val lastChanged: Instant, val reading: Reading) {
    sealed interface Reading {
        class Read(val contents: Contents) : Reading

        /** It fails the checks a restore runs. */
        data object Damaged : Reading

        /** The checks didn't finish, so nothing is known about what it holds. */
        data object Unread : Reading
    }

    /** What the counts are made from. No caller can read it back, because it holds names. */
    class Contents(
        private val cards: List<PrayerCardRecord>,
        private val boxes: List<CardBoxRecord>,
        private val prayerCardIds: List<Long>,
    ) {
        internal fun counts(isSessionUnlocked: Boolean): Counts {
            val blocked = ProtectionPolicy.blockedCardIds(cards, boxes, isSessionUnlocked)
            return Counts(
                cards = cards.count { it.isSystem != true && it.id !in blocked },
                prayers = prayerCardIds.count { it !in blocked },
            )
        }
    }

    data class Counts(val cards: Int, val prayers: Int)

    /** What the person added, less what is protected while locked. Null when the file wasn't read. */
    fun counts(isSessionUnlocked: Boolean): Counts? =
        (reading as? Reading.Read)?.contents?.counts(isSessionUnlocked)
}
