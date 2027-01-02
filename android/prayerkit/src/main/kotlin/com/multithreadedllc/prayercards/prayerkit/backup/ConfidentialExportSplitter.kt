package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy

/** Picks the confidential subtree out of a snapshot, as the MAUI splitter. */
object ConfidentialExportSplitter {
    data class SplitResult(
        val confidentialCards: List<PrayerCardRecord>,
        val confidentialPrayers: List<PrayerRequestRecord>,
        val confidentialInteractions: List<PrayerInteractionRecord>,
        val confidentialTagJunctions: List<PrayerCardTagRecord>,
        /** Their rows stay in the database and only their names are confidential, cards or none. */
        val hiddenCollections: List<CardBoxRecord>,
    )

    fun split(
        cards: List<PrayerCardRecord>,
        boxes: List<CardBoxRecord>,
        prayers: List<PrayerRequestRecord>,
        interactions: List<PrayerInteractionRecord>,
        tagJunctions: List<PrayerCardTagRecord>,
    ): SplitResult {
        // The cards a locked session blocks are the protected ones.
        val cardIds = ProtectionPolicy.blockedCardIds(cards, boxes, isSessionUnlocked = false)
        val confidentialCards = cards.filter { it.id in cardIds }
        val confidentialPrayers = prayers.filter { it.prayerCardId in cardIds }
        val prayerIds = confidentialPrayers.mapTo(mutableSetOf()) { it.id }
        val confidentialInteractions = interactions.filter { it.prayerId in prayerIds }
        // A zero or null PrayerRequestId is a legacy row no prayer owns, so it is never confidential.
        val confidentialJunctions =
            tagJunctions.filter { it.prayerRequestId != 0L && it.prayerRequestId in prayerIds }

        return SplitResult(
            confidentialCards = confidentialCards,
            confidentialPrayers = confidentialPrayers,
            confidentialInteractions = confidentialInteractions,
            confidentialTagJunctions = confidentialJunctions,
            // A Locked collection is left out, because the app shows its name while locked.
            hiddenCollections = boxes.filter { ProtectionPolicy.collectionMode(it) == CardProtectionMode.Hidden },
        )
    }
}
