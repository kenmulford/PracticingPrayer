package com.multithreadedllc.prayercards.cards

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.Reset
import com.multithreadedllc.prayercards.collections.collection
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun row(id: Long, mode: CardProtectionMode = CardProtectionMode.Unprotected) = CardSection(
    boxId = id,
    box = collection(id, "Collection $id", protectAllCards = mode != CardProtectionMode.Unprotected, mode = mode),
    cards = emptyList(),
)

private val open = listOf(row(1), row(2), row(3))
private val locked = row(9, CardProtectionMode.LockedVisible)

private fun selection(
    rows: List<CardSection>,
    shownBefore: List<CardSection> = rows,
    current: CardSection? = null,
    isSessionUnlocked: Boolean = false,
) = CollectionProtection.selection(rows, shownBefore.map { it.boxId }, current?.boxId, isSessionUnlocked)

class CollectionSelectionTests {
    @Test
    fun `The first unlocked row is selected, skipping Locked ones`() {
        assertEquals(open[0].boxId, selection(listOf(locked, open[0], open[1])))
        assertEquals(locked.boxId, selection(listOf(locked, open[0]), isSessionUnlocked = true))
    }

    @Test
    fun `Nothing is selected without an unlocked row`() {
        assertNull(selection(listOf(locked)))
        assertNull(selection(emptyList()))
        assertNull(selection(emptyList(), shownBefore = open, current = open[0]))
    }

    @Test
    fun `The selection is kept while its row stays unlocked`() {
        assertEquals(open[1].boxId, selection(open, current = open[1]))
        assertEquals(open[1].boxId, selection(listOf(open[1], open[0]), shownBefore = open, current = open[1]))
    }

    @Test
    fun `A removed selection moves to the first unlocked row after its former place`() {
        assertEquals(open[2].boxId, selection(listOf(open[0], open[2]), shownBefore = open, current = open[1]))
        val before = listOf(open[0], open[1], locked, open[2])

        val after = selection(listOf(open[0], locked, open[2]), shownBefore = before, current = open[1])

        assertEquals(open[2].boxId, after)
    }

    @Test
    fun `A selection that becomes Locked moves to the next unlocked row`() {
        assertEquals(open[1].boxId, selection(listOf(open[0], locked, open[1]), current = locked))
    }

    @Test
    fun `The row after a removed one wraps to the first unlocked row`() {
        val before = listOf(locked, open[0], open[1], open[2])

        val after = selection(listOf(locked, open[0], open[1]), shownBefore = before, current = open[2])

        assertEquals(open[0].boxId, after)
    }

    @Test
    fun `No collection is open when there are no cards at all`() {
        val navigator = Navigator(
            selected = mutableStateOf<NavKey>(AppTab.Cards),
            stacks = AppTab.entries.associateWith { NavBackStack<NavKey>(it) },
            reset = mutableStateOf(Reset()),
        )

        navigator.fillCollectionPane(CardsState.Loaded(CardList(open, totalMatchCount = 0)))

        assertEquals(listOf<NavKey>(AppTab.Cards), navigator.stack(AppTab.Cards))
        assertNull(navigator.heldCollectionId)
        assertTrue(navigator.hasNoCollectionToOpen)
    }
}
