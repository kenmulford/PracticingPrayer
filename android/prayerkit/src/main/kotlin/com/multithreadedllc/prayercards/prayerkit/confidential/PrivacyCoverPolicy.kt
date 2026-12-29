package com.multithreadedllc.prayercards.prayerkit.confidential

import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy

object PrivacyCoverPolicy {
    fun isCovered(isSceneActive: Boolean, hasProtectedCards: Boolean): Boolean = !isSceneActive && hasProtectedCards

    fun hasProtectedCards(cards: List<PrayerCardRecord>, boxes: List<CardBoxRecord>): Boolean =
        ProtectionPolicy.blockedCardIds(cards, boxes, isSessionUnlocked = false).isNotEmpty()

    /**
     * Fails closed: an unreadable database is treated as holding protected cards. It blocks, so call
     * it off the main thread.
     */
    fun hasProtectedCards(database: PrayerDatabase): Boolean =
        try {
            // One `read` block, so that no write lands between the two tables.
            val (cards, boxes) = database.read { PrayerCardRecord.fetchAll(it) to CardBoxRecord.fetchAll(it) }
            hasProtectedCards(cards, boxes)
        } catch (_: Exception) {
            true
        }
}
