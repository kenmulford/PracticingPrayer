package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import kotlinx.serialization.Serializable

/** Where the person is on Cards, which decides what one pane shows after two. */
@Serializable
internal data class CardsPlace(
    /** True while the open collection is one the app filled in, with no tap since. */
    val isCollectionAutomatic: Boolean = false,
) {
    enum class Shown { List, Collection, Page }

    fun appSelectedCollection() = copy(isCollectionAutomatic = true)

    fun personTapped() = copy(isCollectionAutomatic = false)

    /**
     * [pages] starts with the open card. [rows] is the collections list, which decides what is still there to
     * show. [protectionMode] is null for a card that is gone.
     */
    fun shownOnFolding(
        pages: List<CardsRoute>,
        collection: Long?,
        rows: List<CardSection>,
        protectionMode: (cardId: Long) -> CardProtectionMode?,
        isSessionUnlocked: Boolean,
    ): Shown {
        val card = pages.firstOrNull() as? CardsRoute.Card
        if (card != null) {
            val mode = protectionMode(card.id)
            if (mode != null && (isSessionUnlocked || mode == CardProtectionMode.Unprotected)) return Shown.Page
        }
        val isKept = !isCollectionAutomatic && collection != null &&
            CollectionProtection.selection(rows, emptyList(), collection, isSessionUnlocked) == collection
        return if (isKept) Shown.Collection else Shown.List
    }
}
