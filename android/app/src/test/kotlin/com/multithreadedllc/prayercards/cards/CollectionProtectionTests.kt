package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.collections.collection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import org.junit.Assert.assertEquals
import org.junit.Test

private fun guarded(
    id: Long,
    name: String = "Guarded $id",
    mode: CardProtectionMode = CardProtectionMode.LockedVisible,
    protectAllCards: Boolean = true,
    isSystem: Boolean = false,
) = collection(id, name, isSystem = isSystem, protectAllCards = protectAllCards, mode = mode)

private fun state(box: CardBoxRecord?, isSessionUnlocked: Boolean = false) =
    CollectionProtection.rootState(box, isSessionUnlocked)

class CollectionProtectionTests {
    @Test
    fun aLockedCollectionIsLockedWhileLocked() {
        assertEquals(CollectionRootState.Locked, state(guarded(1)))
    }

    @Test
    fun aHiddenCollectionIsHiddenWhileLocked() {
        assertEquals(CollectionRootState.Hidden, state(guarded(1, mode = CardProtectionMode.Hidden)))
    }

    @Test
    fun protectedCollectionsAreNormalWhileUnlocked() {
        for (mode in listOf(CardProtectionMode.LockedVisible, CardProtectionMode.Hidden)) {
            assertEquals(CollectionRootState.Normal, state(guarded(1, mode = mode), isSessionUnlocked = true))
        }
    }

    @Test
    fun aCollectionThatProtectsNotAllItsCardsIsNormal() {
        val box = guarded(1, mode = CardProtectionMode.Hidden, protectAllCards = false)

        assertEquals(CollectionRootState.Normal, state(box))
    }

    @Test
    fun looseCardsAndASystemCollectionAreNormal() {
        assertEquals(CollectionRootState.Normal, state(null))
        assertEquals(CollectionRootState.Normal, state(guarded(1, mode = CardProtectionMode.Hidden, isSystem = true)))
    }

    @Test
    fun aListLeavesOutHiddenAndMarksLockedInTheOrderItWasGiven() {
        val boxes = listOf(
            guarded(4),
            guarded(3, mode = CardProtectionMode.Hidden),
            guarded(2, mode = CardProtectionMode.Hidden, protectAllCards = false),
            guarded(1, mode = CardProtectionMode.Hidden, isSystem = true),
        )

        val locked = CollectionProtection.listed(boxes, isSessionUnlocked = false)
        val unlocked = CollectionProtection.listed(boxes, isSessionUnlocked = true)

        assertEquals(listOf(4L, 2L, 1L), locked.map { it.id })
        assertEquals(listOf(true, false, false), locked.map { it.isLocked })
        assertEquals(listOf(4L, 3L, 2L, 1L), unlocked.map { it.id })
        assertEquals(listOf(false, false, false, false), unlocked.map { it.isLocked })
    }

    @Test
    fun theMoveToListFollowsTheSession() {
        val boxes = listOf(
            guarded(1, "Locked"),
            guarded(2, "Open", mode = CardProtectionMode.Unprotected, protectAllCards = false),
            guarded(3, "Hidden", mode = CardProtectionMode.Hidden),
        )

        val locked = CollectionProtection.moveTargets(boxes, isSessionUnlocked = false)
        val unlocked = CollectionProtection.moveTargets(boxes, isSessionUnlocked = true)

        assertEquals(listOf(1L, 2L), locked.map { it.id })
        assertEquals(listOf(true, false), locked.map { it.isLocked })
        assertEquals(listOf(3L, 1L, 2L), unlocked.map { it.id })
        assertEquals(listOf(false, false, false), unlocked.map { it.isLocked })
    }
}
