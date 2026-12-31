package com.multithreadedllc.prayercards.cards

import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.prayerkit.cards.CardMergePlan
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * What a run over several cards did. [error] is what stopped it, or null when nothing did, and it is
 * the exception because its message can be null and a failure must not read as success. [mergedId] is
 * the card that a merge made.
 */
internal data class CardBulkResult(val succeeded: Set<Long>, val error: Exception?, val mergedId: Long? = null)

/**
 * Changes several cards. A move, archive or delete goes one card at a time in ascending ID order, and
 * the first failure stops it, which leaves the cards already changed as they are. A merge is one write.
 * An action that changed a card asks for one rebuild of the reminders. Every function blocks.
 */
internal class CardBulkActions(
    private val moveCard: (id: Long, boxId: Long, ownerVerified: Boolean) -> Unit,
    private val archiveCard: (id: Long, ownerVerified: Boolean) -> Unit,
    private val deleteCard: (id: Long) -> Unit,
    private val mergeCards: (ids: List<Long>, title: String) -> Long,
    private val planMerge: (ids: List<Long>) -> CardMergePlan,
    private val reconcileReminders: () -> Unit,
    private val moveLowers: (id: Long, boxId: Long) -> Boolean,
    private val archiveLowers: (id: Long) -> Boolean,
) {
    /** One card that would lose protection asks for the whole selection. */
    fun moveRequiresOwnerVerification(ids: Set<Long>, boxId: Long): Boolean =
        ids.any { lowersOrFalse { moveLowers(it, boxId) } }

    fun archiveRequiresOwnerVerification(ids: Set<Long>): Boolean = ids.any { lowersOrFalse { archiveLowers(it) } }

    /** [boxId] 0 is Loose Cards. */
    fun move(ids: Set<Long>, boxId: Long, ownerVerified: Boolean = false): CardBulkResult =
        run(ids) { moveCard(it, boxId, ownerVerified) }

    fun archive(ids: Set<Long>, ownerVerified: Boolean = false): CardBulkResult =
        run(ids) { archiveCard(it, ownerVerified) }

    fun delete(ids: Set<Long>): CardBulkResult = run(ids, deleteCard)

    /** [ids] are in the order they were selected. */
    fun merge(ids: List<Long>, title: String): CardBulkResult = try {
        val mergedId = mergeCards(ids, title)
        reconcileReminders()
        CardBulkResult(ids.toSet(), error = null, mergedId = mergedId)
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
    return CardBulkActions(
        moveCard = { id, boxId, verified -> mutations().move(id, boxId, LocalDateTime.now(), verified) },
        archiveCard = { id, verified -> mutations().archive(id, LocalDateTime.now(), verified) },
        deleteCard = { mutations().delete(it) },
        mergeCards = { ids, title -> mutations().merge(ids, title, LocalDateTime.now()) },
        planMerge = { mutations().mergePlan(it) },
        reconcileReminders = reconcileReminders,
        moveLowers = { id, boxId -> mutations().moveLowersProtection(id, boxId) },
        archiveLowers = { mutations().archiveLowersProtection(it) },
    )
}

/** A change the write would refuse answers false, so that its error shows with no prompt. */
internal fun lowersOrFalse(query: () -> Boolean): Boolean = try {
    query()
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    false
}

/**
 * Asks for the owner when [lowers] says that the change would take protection from a card. The result is
 * what the write is told about the owner, and is null when nothing may be written. Call on the main thread.
 */
internal suspend fun ConfidentialSession.ownerCheck(
    dispatcher: CoroutineDispatcher,
    lowers: () -> Boolean,
): Boolean? {
    return ownerCheck(withContext(dispatcher) { lowersOrFalse(lowers) })
}

/** As the call above, for a caller that has asked already whether its change takes protection away. */
internal suspend fun ConfidentialSession.ownerCheck(lowering: Boolean): Boolean? {
    var ownerVerified: Boolean? = null
    changeCard(lowering) { ownerVerified = it }?.join()
    return ownerVerified
}
