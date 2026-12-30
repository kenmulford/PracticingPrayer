package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy

/** A collection a list may name in the current session state. */
data class ListedCollection(val box: CardBoxRecord, val isLocked: Boolean) {
    val id: Long get() = box.id
    val name: String get() = box.name
}

/**
 * The one place a collection list reads a box's protection. It never reads cards or prayers, so a
 * locked list reveals neither a count nor a masked prayer.
 */
object CollectionProtection {
    /** [boxes] in their order, without the Hidden ones and with the Locked ones marked, while locked. */
    fun listed(boxes: List<CardBoxRecord>, isSessionUnlocked: Boolean): List<ListedCollection> =
        boxes.mapNotNull { box ->
            val mode = if (isSessionUnlocked) {
                CardProtectionMode.Unprotected
            } else {
                ProtectionPolicy.collectionMode(box)
            }
            when (mode) {
                CardProtectionMode.Unprotected -> ListedCollection(box, isLocked = false)
                CardProtectionMode.LockedVisible -> ListedCollection(box, isLocked = true)
                CardProtectionMode.Hidden -> null
            }
        }
}
