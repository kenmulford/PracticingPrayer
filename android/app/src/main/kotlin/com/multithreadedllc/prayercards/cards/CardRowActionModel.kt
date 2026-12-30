package com.multithreadedllc.prayercards.cards

internal enum class CardRowAction { Favorite, Unfavorite, Edit, MoveTo, Archive, Unarchive, Delete }

/**
 * Which actions a card offers, in menu order. A masked card offers none, and the app's own cards
 * cannot be edited, favorited, archived or deleted.
 */
internal data class CardRowActionModel(
    val isFavorite: Boolean,
    val isArchived: Boolean,
    val isSystem: Boolean,
    val isMasked: Boolean,
) {
    val menuActions: List<CardRowAction>
        get() = when {
            isMasked -> emptyList()
            isSystem -> listOf(CardRowAction.MoveTo)
            else -> listOf(
                CardRowAction.Edit,
                if (isFavorite) CardRowAction.Unfavorite else CardRowAction.Favorite,
                CardRowAction.MoveTo,
                if (isArchived) CardRowAction.Unarchive else CardRowAction.Archive,
                CardRowAction.Delete,
            )
        }
}
