package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.prayerkit.cards.CardMergePlan
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException

/**
 * What a run over several cards did. [error] is what stopped it, or null when nothing did, and it is
 * the exception because its message can be null and a failure must not read as success.
 */
internal data class CardBulkResult(val succeeded: Set<Long>, val error: Exception?)

/**
 * Changes several cards. A move, archive or delete goes one card at a time in ascending ID order, and
 * the first failure stops it, which leaves the cards already changed as they are. A merge is one write.
 * An action that changed a card asks for one rebuild of the reminders. Every function blocks.
 */
internal class CardBulkActions(
    private val moveCard: (id: Long, boxId: Long) -> Unit,
    private val archiveCard: (id: Long) -> Unit,
    private val deleteCard: (id: Long) -> Unit,
    private val mergeCards: (ids: List<Long>, title: String) -> Unit,
    private val planMerge: (ids: List<Long>) -> CardMergePlan,
    private val reconcileReminders: () -> Unit,
) {
    /** [boxId] 0 is Loose Cards. */
    fun move(ids: Set<Long>, boxId: Long): CardBulkResult = run(ids) { moveCard(it, boxId) }

    fun archive(ids: Set<Long>): CardBulkResult = run(ids, archiveCard)

    fun delete(ids: Set<Long>): CardBulkResult = run(ids, deleteCard)

    /** [ids] are in the order they were selected. */
    fun merge(ids: List<Long>, title: String): CardBulkResult = try {
        mergeCards(ids, title)
        reconcileReminders()
        CardBulkResult(ids.toSet(), error = null)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        CardBulkResult(emptySet(), error)
    }

    fun mergePlan(ids: List<Long>): CardMergePlan = planMerge(ids)

    private fun run(ids: Set<Long>, work: (Long) -> Unit): CardBulkResult {
        val succeeded = mutableSetOf<Long>()
        var failure: Exception? = null
        for (id in ids.sorted()) {
            try {
                work(id)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failure = error
                break
            }
            succeeded += id
        }
        if (succeeded.isNotEmpty()) reconcileReminders()
        return CardBulkResult(succeeded, failure)
    }
}

/** The writes into the store. [database] is asked on each, so that one that replaced the open one is used. */
internal fun storeCardBulkActions(
    database: () -> PrayerDatabase,
    preferences: AppPreferences,
    reconcileReminders: () -> Unit,
): CardBulkActions {
    fun mutations() = CardMutations(database(), preferences)
    // Nothing unlocks a session yet, so a change that would lower a card's protection is refused.
    return CardBulkActions(
        moveCard = { id, boxId -> mutations().move(id, boxId, LocalDateTime.now(), ownerVerified = false) },
        archiveCard = { mutations().archive(it, LocalDateTime.now(), ownerVerified = false) },
        deleteCard = { mutations().delete(it) },
        mergeCards = { ids, title -> mutations().merge(ids, title, LocalDateTime.now()) },
        planMerge = { mutations().mergePlan(it) },
        reconcileReminders = reconcileReminders,
    )
}
