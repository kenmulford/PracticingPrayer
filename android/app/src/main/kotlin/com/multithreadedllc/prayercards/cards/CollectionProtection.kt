package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.TextOrder
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy

/** A collection a list may name in the current session state. */
data class ListedCollection(val box: CardBoxRecord, val isLocked: Boolean) {
    val id: Long get() = box.id
    val name: String get() = box.name
}

/** How the root list of collections treats one of them. */
enum class CollectionRootState { Normal, Locked, Hidden }

/** The two groups of the root list: Loose Cards and the person's collections, then System and Archived. */
data class CollectionRootSections(
    val user: List<CardSection> = emptyList(),
    val system: List<CardSection> = emptyList(),
)

/**
 * The one place a collection list reads a box's protection. It never reads cards or prayers, so a
 * locked list reveals neither a count nor a masked prayer.
 */
object CollectionProtection {
    /** [boxes] in their order, without the Hidden ones and with the Locked ones marked, while locked. */
    fun listed(boxes: List<CardBoxRecord>, isSessionUnlocked: Boolean): List<ListedCollection> =
        boxes.mapNotNull { box ->
            when (rootState(box, isSessionUnlocked)) {
                CollectionRootState.Normal -> ListedCollection(box, isLocked = false)
                CollectionRootState.Locked -> ListedCollection(box, isLocked = true)
                CollectionRootState.Hidden -> null
            }
        }

    /** [box] is null for Loose Cards. */
    fun rootState(box: CardBoxRecord?, isSessionUnlocked: Boolean): CollectionRootState {
        if (isSessionUnlocked || box == null) return CollectionRootState.Normal
        return when (ProtectionPolicy.collectionMode(box)) {
            CardProtectionMode.Unprotected -> CollectionRootState.Normal
            CardProtectionMode.LockedVisible -> CollectionRootState.Locked
            CardProtectionMode.Hidden -> CollectionRootState.Hidden
        }
    }

    /** [sections] in their order, without the Hidden collections while locked. */
    fun rootSections(sections: List<CardSection>, isSessionUnlocked: Boolean): CollectionRootSections {
        val (system, user) = sections
            .filter { rootState(it.box, isSessionUnlocked) != CollectionRootState.Hidden }
            .partition { it.box?.isSystem == true }
        return CollectionRootSections(user = user, system = system)
    }

    /**
     * The collection that two panes show of [among], the listed rows in their order: [current] while it opens
     * without a lock, else the first that does after its former place in [shownBefore], else the first that does.
     */
    fun selection(among: List<CardSection>, shownBefore: List<Long>, current: Long?, isSessionUnlocked: Boolean): Long? {
        val open = among.filter { rootState(it.box, isSessionUnlocked) == CollectionRootState.Normal }.map { it.boxId }
        if (current == null) return open.firstOrNull()
        if (current in open) return current
        return shownBefore.dropWhile { it != current }.firstOrNull { it in open } ?: open.firstOrNull()
    }

    /** The person's own collections that a card can move to, by name. Loose Cards is offered apart. */
    fun moveTargets(boxes: List<CardBoxRecord>, isSessionUnlocked: Boolean): List<ListedCollection> {
        val byName = TextOrder.localizedCaseInsensitive()
        val own = boxes.filterNot { it.isSystem }
            .sortedWith(compareBy<CardBoxRecord, String>(byName) { it.name }.thenBy { it.id })
        return listed(own, isSessionUnlocked)
    }

    /**
     * What a move to [boxId] calls its destination: null for Loose Cards, and empty for a collection
     * that [targets] lacks, so that a name Move To never offered is never said.
     */
    fun moveTargetName(targets: List<ListedCollection>, boxId: Long): String? =
        if (boxId == LOOSE_CARDS_ID) null else targets.firstOrNull { it.id == boxId }?.name.orEmpty()

    /** Whether saying [name] for [box] says a name that the lock withholds. */
    fun namesHidden(box: CardBoxRecord?, name: String?): Boolean =
        !name.isNullOrEmpty() && rootState(box, isSessionUnlocked = false) == CollectionRootState.Hidden
}
