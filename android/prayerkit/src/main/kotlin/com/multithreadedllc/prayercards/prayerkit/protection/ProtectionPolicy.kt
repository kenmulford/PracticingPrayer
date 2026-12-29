package com.multithreadedllc.prayercards.prayerkit.protection

import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord

sealed class ProtectionError(message: String) : Exception(message) {
    class OwnerVerificationRequired : ProtectionError("The owner must be verified first")
}

/** Port of the 1.7.2 effective-protection rule (`PrayerCard.GetEffectiveProtectionMode`, `ProtectionPolicy.IsAccessBlocked`). */
object ProtectionPolicy {
    const val maskedTitle = "Protected"

    fun effectiveMode(card: PrayerCardRecord, box: CardBoxRecord?): CardProtectionMode {
        val own = card.protectionMode
        if (own != null && own != CardProtectionMode.Unprotected) return own
        if (box != null && box.protectAllCards) return box.cardProtectionMode
        return CardProtectionMode.Unprotected
    }

    /** What a collection protects as a whole. A system collection is never protected. */
    fun collectionMode(box: CardBoxRecord): CardProtectionMode =
        if (!box.isSystem && box.protectAllCards) box.cardProtectionMode else CardProtectionMode.Unprotected

    /** Lowering is the change that exposes cards, so it needs a fresh owner check. */
    fun isLowering(from: CardProtectionMode, to: CardProtectionMode): Boolean = rank(to) < rank(from)

    private fun rank(mode: CardProtectionMode): Int = when (mode) {
        CardProtectionMode.Unprotected -> 0
        CardProtectionMode.LockedVisible -> 1
        CardProtectionMode.Hidden -> 2
    }

    fun isAccessBlocked(card: PrayerCardRecord, box: CardBoxRecord?, isSessionUnlocked: Boolean): Boolean =
        effectiveMode(card, box) != CardProtectionMode.Unprotected && !isSessionUnlocked

    fun isHiddenWhileLocked(card: PrayerCardRecord, box: CardBoxRecord?, isSessionUnlocked: Boolean): Boolean =
        !isSessionUnlocked && effectiveMode(card, box) == CardProtectionMode.Hidden

    fun blockedCardIds(
        cards: List<PrayerCardRecord>,
        boxes: List<CardBoxRecord>,
        isSessionUnlocked: Boolean,
    ): Set<Long> {
        if (isSessionUnlocked) return emptySet()
        // `distinctBy` keeps the first collection of an id, where `associateBy` alone keeps the last.
        val boxesById = boxes.distinctBy { it.id }.associateBy { it.id }
        return cards
            .filter { isAccessBlocked(it, boxesById[it.boxId ?: 0], isSessionUnlocked) }
            .mapTo(mutableSetOf()) { it.id }
    }
}
