package com.multithreadedllc.prayercards.cards

import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.FoldLayout.Arrangement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val COLLECTION = CardsRoute.Collection(7)
private val CARD = CardsRoute.Card(3)
private val PRAYER = CardsRoute.Prayer(5)
private val TAG = CardsRoute.TagPrayers(2)

internal class CardsPanesTests {
    private fun sideBySide(vararg pages: NavKey) =
        cardsPanes(listOf<NavKey>(AppTab.Cards, *pages), Arrangement.TwoColumns)

    private fun aboveAndBelow(vararg pages: NavKey) =
        cardsPanes(listOf<NavKey>(AppTab.Cards, *pages), Arrangement.SplitAboveAndBelow)

    @Test
    fun onePaneHasNoPanes() {
        assertNull(cardsPanes(listOf(AppTab.Cards, COLLECTION, CARD), Arrangement.OneColumn))
    }

    @Test
    fun collectionsAloneStandsBesideOrBelowThePlaceholder() {
        assertEquals(CardsPanes(first = AppTab.Cards, second = null), sideBySide())
        assertEquals(CardsPanes(first = null, second = AppTab.Cards), aboveAndBelow())
    }

    @Test
    fun anOpenCollectionStandsBesideOrAboveCollections() {
        assertEquals(CardsPanes(first = AppTab.Cards, second = COLLECTION), sideBySide(COLLECTION))
        assertEquals(CardsPanes(first = COLLECTION, second = AppTab.Cards), aboveAndBelow(COLLECTION))
    }

    @Test
    fun aCardOverItsCollectionTakesCollectionsPlace() {
        assertEquals(CardsPanes(first = COLLECTION, second = CARD), sideBySide(COLLECTION, CARD))
        assertEquals(CardsPanes(first = COLLECTION, second = CARD), aboveAndBelow(COLLECTION, CARD))
    }

    @Test
    fun aCardWithNoCollectionStandsBesideOrBelowCollections() {
        assertEquals(CardsPanes(first = AppTab.Cards, second = CARD), sideBySide(CARD))
        assertEquals(CardsPanes(first = AppTab.Cards, second = CARD), aboveAndBelow(CARD))
    }

    @Test
    fun aPageOpenedFromACardTakesTheCardsPane() {
        assertEquals(CardsPanes(first = COLLECTION, second = PRAYER), sideBySide(COLLECTION, CARD, PRAYER))
        assertEquals(CardsPanes(first = COLLECTION, second = TAG), aboveAndBelow(COLLECTION, CARD, PRAYER, TAG))
        assertEquals(CardsPanes(first = AppTab.Cards, second = PRAYER), sideBySide(CARD, PRAYER))
        assertEquals(CardsPanes(first = AppTab.Cards, second = PRAYER), aboveAndBelow(CARD, PRAYER))
    }

    @Test
    fun anEditorOverThePagesTakesNoPane() {
        val editor = EditorRoute.PrayerEditor(prayerId = null, cardId = 3)

        assertEquals(CardsPanes(first = COLLECTION, second = CARD), sideBySide(COLLECTION, CARD, editor))
        assertEquals(CardsPanes(first = AppTab.Cards, second = null), sideBySide(editor))
    }
}
