package com.multithreadedllc.prayercards.prayerkit.backup

import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerInteractionRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy

/** Splits a snapshot into the confidential subtree and its scrubbed remainder, as the MAUI splitter. */
object ConfidentialExportSplitter {
    data class SplitResult(
        val confidentialCards: List<PrayerCardRecord>,
        val remainingCards: List<PrayerCardRecord>,
        val confidentialPrayers: List<PrayerRequestRecord>,
        val remainingPrayers: List<PrayerRequestRecord>,
        val confidentialInteractions: List<PrayerInteractionRecord>,
        val remainingInteractions: List<PrayerInteractionRecord>,
        val confidentialTagJunctions: List<PrayerCardTagRecord>,
        val remainingTagJunctions: List<PrayerCardTagRecord>,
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
        val (confidentialCards, remainingCards) = cards.partition { it.id in cardIds }
        val (confidentialPrayers, remainingPrayers) = prayers.partition { it.prayerCardId in cardIds }
        val prayerIds = confidentialPrayers.mapTo(mutableSetOf()) { it.id }
        val (confidentialInteractions, remainingInteractions) = interactions.partition { it.prayerId in prayerIds }
        // A zero or null PrayerRequestId is a legacy row no prayer owns, so it stays in the remainder.
        val (confidentialJunctions, remainingJunctions) =
            tagJunctions.partition { it.prayerRequestId != 0L && it.prayerRequestId in prayerIds }

        return SplitResult(
            confidentialCards = confidentialCards,
            remainingCards = remainingCards,
            confidentialPrayers = confidentialPrayers,
            remainingPrayers = remainingPrayers,
            confidentialInteractions = confidentialInteractions,
            remainingInteractions = remainingInteractions,
            confidentialTagJunctions = confidentialJunctions,
            remainingTagJunctions = remainingJunctions,
        )
    }
}
