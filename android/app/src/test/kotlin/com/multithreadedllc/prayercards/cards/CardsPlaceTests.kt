package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.collections.collection
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import org.junit.Assert.assertEquals
import org.junit.Test

private const val OPEN = 1L
private const val OTHER = 2L
private const val LOCKED = 3L
private const val HIDDEN = 4L
private const val PLAIN_CARD = 10L
private const val LOCKED_CARD = 11L
private const val GONE = 999_999L

private fun row(id: Long, mode: CardProtectionMode = CardProtectionMode.Unprotected) = CardSection(
    boxId = id,
    box = collection(id, "Collection $id", protectAllCards = mode != CardProtectionMode.Unprotected, mode = mode),
    cards = emptyList(),
)

private val rows = listOf(
    row(OPEN),
    row(OTHER),
    row(LOCKED, CardProtectionMode.LockedVisible),
    row(HIDDEN, CardProtectionMode.Hidden),
)

private val modes = mapOf(
    PLAIN_CARD to CardProtectionMode.Unprotected,
    LOCKED_CARD to CardProtectionMode.LockedVisible,
)

private fun CardsPlace.shown(
    pages: List<CardsRoute> = emptyList(),
    collection: Long?,
    isSessionUnlocked: Boolean = false,
) = shownOnFolding(pages, collection, rows, modes::get, isSessionUnlocked)

// As unfolding on the list does.
private fun unfoldedOnTheList() = CardsPlace().appSelectedCollection()

class CardsPlaceTests {
    @Test
    fun `No tap after unfolding on the list goes back to the list`() {
        assertEquals(CardsPlace.Shown.List, unfoldedOnTheList().shown(collection = OPEN))
    }

    @Test
    fun `No tap after unfolding on a collection keeps the collection`() {
        assertEquals(CardsPlace.Shown.Collection, CardsPlace().personTapped().shown(collection = OPEN))
    }

    @Test
    fun `No tap after unfolding on a card keeps the card`() {
        val shown = unfoldedOnTheList().shown(listOf(CardsRoute.Card(PLAIN_CARD)), collection = OPEN)

        assertEquals(CardsPlace.Shown.Page, shown)
    }

    @Test
    fun `No tap after unfolding on a prayer keeps the prayer`() {
        val pages = listOf(CardsRoute.Card(PLAIN_CARD), CardsRoute.Prayer(5))

        assertEquals(CardsPlace.Shown.Page, CardsPlace().shown(pages, collection = OPEN))
    }

    @Test
    fun `A tap on another collection keeps that collection`() {
        val place = unfoldedOnTheList().personTapped()

        assertEquals(CardsPlace.Shown.Collection, place.shown(collection = OTHER))
    }

    @Test
    fun `A tap on the selected collection keeps it`() {
        val place = unfoldedOnTheList().personTapped()

        assertEquals(CardsPlace.Shown.Collection, place.shown(collection = OPEN))
    }

    @Test
    fun `Back while open keeps what Back uncovered`() {
        val place = unfoldedOnTheList().personTapped()

        assertEquals(CardsPlace.Shown.Page, place.shown(listOf(CardsRoute.Card(PLAIN_CARD)), collection = OPEN))
        assertEquals(CardsPlace.Shown.Collection, place.shown(collection = OPEN))
    }

    @Test
    fun `Back to the list while closed shows the list`() {
        assertEquals(CardsPlace.Shown.List, CardsPlace().personTapped().shown(collection = null))
    }

    @Test
    fun `Deleting or archiving the open card or prayer keeps what it uncovered`() {
        val place = unfoldedOnTheList().personTapped()

        assertEquals(CardsPlace.Shown.Collection, place.shown(collection = OPEN))
        assertEquals(CardsPlace.Shown.Page, place.shown(listOf(CardsRoute.Card(PLAIN_CARD)), collection = OPEN))
    }

    @Test
    fun `A collection filled in after deleting the open one is not the person's place`() {
        val place = CardsPlace().personTapped().appSelectedCollection()

        assertEquals(CardsPlace.Shown.List, place.shown(collection = OTHER))
    }

    @Test
    fun `A deleted open card shows the list when nothing is under it`() {
        val shown = CardsPlace().shown(listOf(CardsRoute.Card(GONE)), collection = null)

        assertEquals(CardsPlace.Shown.List, shown)
    }

    @Test
    fun `A relocked or hidden open card shows the list, and an unlocked one stays`() {
        val page = listOf(CardsRoute.Card(LOCKED_CARD))

        assertEquals(CardsPlace.Shown.List, CardsPlace().shown(page, collection = null))
        assertEquals(CardsPlace.Shown.Page, CardsPlace().shown(page, collection = null, isSessionUnlocked = true))
    }

    @Test
    fun `A deleted, hidden or relocked open collection shows the list`() {
        for (gone in listOf(GONE, HIDDEN, LOCKED)) {
            assertEquals(CardsPlace.Shown.List, CardsPlace().shown(collection = gone))
        }
        val unlocked = CardsPlace().shown(collection = LOCKED, isSessionUnlocked = true)

        assertEquals(CardsPlace.Shown.Collection, unlocked)
    }
}
