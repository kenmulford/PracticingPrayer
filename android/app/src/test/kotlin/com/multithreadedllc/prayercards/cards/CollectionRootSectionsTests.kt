package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import org.junit.Assert.assertEquals
import org.junit.Test

private fun rootBox(
    id: Long,
    mode: CardProtectionMode = CardProtectionMode.Unprotected,
    systemKey: String? = null,
) = CardBoxRecord(
    id = id,
    name = "Root box $id",
    isSystem = systemKey != null,
    systemKey = systemKey,
    sortOrder = 0,
    protectAllCards = mode != CardProtectionMode.Unprotected,
    cardProtectionMode = mode,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

private fun rootSection(id: Long, box: CardBoxRecord? = rootBox(id)) = CardSection(id, box, cards = emptyList())

private val LOOSE = rootSection(0, box = null)
private val OPEN = rootSection(1)
private val LOCKED = rootSection(2, rootBox(2, CardProtectionMode.LockedVisible))
private val HIDDEN = rootSection(3, rootBox(3, CardProtectionMode.Hidden))
private val SYSTEM = rootSection(4, rootBox(4, systemKey = "system"))
private val ARCHIVED = rootSection(5, rootBox(5, systemKey = "archived"))

private val SECTIONS = listOf(LOOSE, OPEN, LOCKED, HIDDEN, SYSTEM, ARCHIVED)

class CollectionRootSectionsTests {
    @Test
    fun rootSectionsDoNotContainAHiddenCollectionWhileLocked() {
        val root = CollectionProtection.rootSections(SECTIONS, isSessionUnlocked = false)

        assertEquals(listOf(LOOSE, OPEN, LOCKED), root.user)
        assertEquals(listOf(SYSTEM, ARCHIVED), root.system)
    }

    @Test
    fun aLockedCollectionStaysOnTheRootListAsLocked() {
        val states = SECTIONS.map { CollectionProtection.rootState(it.box, isSessionUnlocked = false) }

        assertEquals(
            listOf(
                CollectionRootState.Normal,
                CollectionRootState.Normal,
                CollectionRootState.Locked,
                CollectionRootState.Hidden,
                CollectionRootState.Normal,
                CollectionRootState.Normal,
            ),
            states,
        )
    }

    @Test
    fun anUnlockedSessionListsEveryCollectionAsNormal() {
        val root = CollectionProtection.rootSections(SECTIONS, isSessionUnlocked = true)

        assertEquals(listOf(LOOSE, OPEN, LOCKED, HIDDEN), root.user)
        assertEquals(listOf(SYSTEM, ARCHIVED), root.system)
        SECTIONS.forEach {
            assertEquals(CollectionRootState.Normal, CollectionProtection.rootState(it.box, isSessionUnlocked = true))
        }
    }
}
