package com.multithreadedllc.prayercards.cards

import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.FoldLayout

/**
 * The page in each of the two panes of Cards: [first] is the first one side by side and the upper one above a
 * level fold, and [second] is the other one. A null page is the placeholder that says no collection is open.
 */
internal data class CardsPanes(val first: NavKey?, val second: NavKey?)

/**
 * What two panes show of [stack], Cards' back stack, or null with one pane. Side by side the open collection
 * moves to the first pane for its open card. Above and below it stays on top, with Collections under it until a
 * card is open. A card with no collection open, which is one of the results, is beside or under Collections.
 */
internal fun cardsPanes(stack: List<NavKey>, arrangement: FoldLayout.Arrangement): CardsPanes? {
    val pages = stack.filterIsInstance<CardsRoute>()
    val collection = pages.firstOrNull() as? CardsRoute.Collection
    // The open card's own page, or the last page that was opened from it.
    val fromCard = if (pages.any { it is CardsRoute.Card }) pages.last() else null
    return when (arrangement) {
        FoldLayout.Arrangement.OneColumn -> null
        FoldLayout.Arrangement.TwoColumns -> if (collection != null && fromCard != null) {
            CardsPanes(collection, fromCard)
        } else {
            CardsPanes(AppTab.Cards, fromCard ?: collection)
        }
        FoldLayout.Arrangement.SplitAboveAndBelow -> if (collection == null && fromCard != null) {
            CardsPanes(AppTab.Cards, fromCard)
        } else {
            CardsPanes(collection, fromCard ?: AppTab.Cards)
        }
    }
}
