package com.multithreadedllc.prayercards.prayertime

import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.cards.CollectionRootState
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.prayerkit.cards.CardListFilter
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardSection
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.items
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** The cards of one collection that a session can take. A [boxId] of 0 is Loose Cards, which has no [box]. */
internal data class PrayerTimeSection(val boxId: Long, val box: CardBoxRecord?, val cards: List<CardListItem>)

/**
 * A tag or a collection to pray over. A collection has no [color]. A locked entry is a collection whose
 * count is not known, and its [activeCount] is 0.
 */
internal data class PrayerTimeOption(
    val id: Long,
    val name: String,
    val color: String?,
    val activeCount: Int,
    val isLocked: Boolean = false,
)

/** Why a start failed where no read did. */
internal sealed class PrayerTimeLauncherError : Exception() {
    /** The owner check unlocked the session, and the choice then held no active prayer. */
    class NoActivePrayers : PrayerTimeLauncherError()
}

/** The prayers that a start may show, after the owner check: [PrayerTimeLauncher.items] with a session. */
internal typealias PrayerTimeRead =
    suspend (scope: PrayerTimeScope, session: ConfidentialSession, io: CoroutineDispatcher) -> List<PrayerListItem>

/**
 * Reads what a session is chosen from and its prayers. It blocks, so call it off the main thread, but for
 * [items] with a session, which is called on the main thread.
 */
internal class PrayerTimeLauncher(private val database: PrayerDatabase) {
    /** The tags with a prayer to pray, in the order and with the counts of the Tags tab. */
    fun tagOptions(isSessionUnlocked: Boolean = false): List<PrayerTimeOption> =
        TagStore(database).tags(isSessionUnlocked)
            .filter { it.prayerCount > 0 }
            .map {
                val color = it.tag.color ?: UserColorStore.defaultPaletteHexValues[0]
                PrayerTimeOption(it.tag.id, it.tag.name, color, it.prayerCount)
            }

    /**
     * The person's own collections with a prayer to pray, by name. While locked the Hidden ones are left
     * out, and one with no unprotected prayer that holds a Locked card is a locked entry.
     */
    fun collectionOptions(isSessionUnlocked: Boolean = false): List<PrayerTimeOption> =
        database.cardList(isSessionUnlocked = isSessionUnlocked).sections.mapNotNull { section ->
            val box = section.box
            if (box == null || box.isSystem || box.systemKey == "archived" ||
                CollectionProtection.rootState(box, isSessionUnlocked) == CollectionRootState.Hidden
            ) {
                return@mapNotNull null
            }
            val own = section.cards.filter { it.card.isSystem != true }
            // A masked card has no count.
            val count = own.sumOf { it.activePrayerCount ?: 0 }
            when {
                count > 0 -> PrayerTimeOption(box.id, box.name, color = null, activeCount = count)
                // Its prayers are never read here, so it is listed whether or not it has an active one.
                own.any { it.isMasked } ->
                    PrayerTimeOption(box.id, box.name, color = null, activeCount = 0, isLocked = true)
                else -> null
            }
        }

    /** The active prayers of [scope] by card name and then prayer title, or in the order of the chosen prayers. */
    fun items(scope: PrayerTimeScope, isSessionUnlocked: Boolean = false): List<PrayerListItem> {
        fun active(includesArchived: Boolean, tagIds: Set<Long> = emptySet()) = PrayerStore(database).prayers(
            segment = PrayerSegment.Active,
            tagIds = tagIds,
            isSessionUnlocked = isSessionUnlocked,
            includesArchived = includesArchived,
        )

        fun activeOn(cardIds: Set<Long>) = active(includesArchived = true).filter { it.record.prayerCardId in cardIds }

        return when (scope) {
            PrayerTimeScope.All -> active(includesArchived = false)
            is PrayerTimeScope.Tags -> active(includesArchived = false, tagIds = scope.ids)
            is PrayerTimeScope.Cards -> activeOn(scope.ids)
            is PrayerTimeScope.Prayers -> active(includesArchived = true).items(withIds = scope.ids)
            is PrayerTimeScope.Overdue -> active(includesArchived = true).items(withIds = scope.ids)
            is PrayerTimeScope.Collection -> activeOn(eligibleCardIds(scope.id, isSessionUnlocked))
        }
    }

    /**
     * The prayers of [scope] that a session may start with. A protected prayer joins only after the owner
     * check, on every start, also while [session] is unlocked, because Prayer Time shows it on a large
     * open screen. A lock that comes during the check or the reads after it takes that back. The reads run
     * on [io].
     */
    suspend fun items(
        scope: PrayerTimeScope,
        session: ConfidentialSession,
        io: CoroutineDispatcher,
    ): List<PrayerListItem> {
        val visible = withContext(io) { items(scope) }
        val reason = R.string.start_prayer_time_with_protected
        if (session.isUnlocked.value) {
            val locks = session.relockCount.value
            val unlocked = withContext(io) { items(scope, isSessionUnlocked = true) }
            val holdsProtected = unlocked.map { it.record.id }.toSet() != visible.map { it.record.id }.toSet()
            val passed = holdsProtected && session.verifyOwner(reason)
            return if (passed && session.relockCount.value == locks) unlocked else visible
        }
        // Decided from the masked cards and never from their prayers, so that a start tells nothing of them.
        if (!withContext(io) { holdsMaskedUserCard(scope) }) return visible
        val locks = session.relockCount.value
        if (!session.authenticate(reason)) return visible
        val revealed = withContext(io) { items(scope, isSessionUnlocked = true) }
        if (session.relockCount.value != locks) return visible
        if (revealed.isEmpty()) throw PrayerTimeLauncherError.NoActivePrayers()
        return revealed
    }

    /** True when the choice [reachedBy] takes from a card of the person's own that is masked while locked. */
    fun holdsMaskedUserCard(reachedBy: PrayerTimeScope): Boolean {
        val reaches: (CardSection, CardListItem) -> Boolean = when (reachedBy) {
            // Chosen from a list, which holds no protected prayer while locked.
            is PrayerTimeScope.Prayers, is PrayerTimeScope.Overdue -> return false
            PrayerTimeScope.All, is PrayerTimeScope.Tags -> { section, _ -> section.box?.systemKey != "archived" }
            is PrayerTimeScope.Collection -> { section, _ -> section.boxId == reachedBy.id }
            is PrayerTimeScope.Cards -> { _, item -> item.card.id in reachedBy.ids }
        }
        return database.cardList(isSessionUnlocked = false).sections.any { section ->
            section.cards.any { it.isMasked && it.card.isSystem != true && reaches(section, it) }
        }
    }

    /**
     * The cards a session can take whose names match [search], by collection in the order of Collections.
     * It leaves out system cards, Archived, protected cards and cards with no active prayer, and a
     * collection that keeps no card.
     */
    fun eligibleCards(search: String = "", isSessionUnlocked: Boolean = false): List<PrayerTimeSection> =
        database.cardList(CardListFilter(searchText = search), isSessionUnlocked).sections.mapNotNull { section ->
            val cards = section.cards.filter {
                !it.isMasked && it.card.isSystem != true && (it.activePrayerCount ?: 0) > 0
            }
            if (section.box?.systemKey == "archived" || cards.isEmpty()) {
                null
            } else {
                PrayerTimeSection(section.boxId, section.box, cards)
            }
        }

    private fun eligibleCardIds(boxId: Long, isSessionUnlocked: Boolean): Set<Long> =
        eligibleCards(isSessionUnlocked = isSessionUnlocked)
            .filter { it.boxId == boxId }
            .flatMap { it.cards }
            .mapTo(mutableSetOf()) { it.card.id }
}
