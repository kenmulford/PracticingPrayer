package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.cards.CardRowAction.Archive
import com.multithreadedllc.prayercards.cards.CardRowAction.Delete
import com.multithreadedllc.prayercards.cards.CardRowAction.Edit
import com.multithreadedllc.prayercards.cards.CardRowAction.Favorite
import com.multithreadedllc.prayercards.cards.CardRowAction.MoveTo
import com.multithreadedllc.prayercards.cards.CardRowAction.Unarchive
import com.multithreadedllc.prayercards.cards.CardRowAction.Unfavorite
import org.junit.Assert.assertEquals
import org.junit.Test

class CardRowActionModelTests {
    private fun actions(
        isFavorite: Boolean = false,
        isArchived: Boolean = false,
        isSystem: Boolean = false,
        isMasked: Boolean = false,
    ) = CardRowActionModel(isFavorite, isArchived, isSystem, isMasked).menuActions

    @Test
    fun aCardOffersEachActionInOrder() {
        assertEquals(listOf(Edit, Favorite, MoveTo, Archive, Delete), actions())
    }

    @Test
    fun aFavoriteCardOffersToUnfavorite() {
        assertEquals(listOf(Edit, Unfavorite, MoveTo, Archive, Delete), actions(isFavorite = true))
    }

    @Test
    fun anArchivedCardOffersToUnarchive() {
        assertEquals(listOf(Edit, Favorite, MoveTo, Unarchive, Delete), actions(isArchived = true))
    }

    @Test
    fun theQuickAddCardOffersOnlyMoveTo() {
        assertEquals(listOf(MoveTo), actions(isSystem = true))
        assertEquals(listOf(MoveTo), actions(isFavorite = true, isArchived = true, isSystem = true))
    }

    @Test
    fun aMaskedCardOffersNothing() {
        assertEquals(emptyList<CardRowAction>(), actions(isMasked = true))
        assertEquals(emptyList<CardRowAction>(), actions(isSystem = true, isMasked = true))
    }
}
