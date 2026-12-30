package com.multithreadedllc.prayercards.confidential

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.cards.CollectionRootState
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.effectiveProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.launch

/**
 * What a lock may not leave on screen. Read from [database] on each call, because the copy a screen
 * holds can predate the card turning protected. A record that is missing or can't be read counts as
 * protected, and so does everything while there is no database. Every function blocks.
 */
internal class ProtectedContent(private val database: PrayerDatabase?) {
    constructor(services: AppServices) : this(
        services.database.takeIf { services.phase.value == AppServices.Phase.Open },
    )

    fun hidesCard(id: Long): Boolean =
        readOrNull { it.effectiveProtectionMode(id) } != CardProtectionMode.Unprotected

    fun hidesPrayer(id: Long): Boolean = hidesAnyPrayer(listOf(id))

    fun hidesAnyPrayer(ids: List<Long>): Boolean {
        // Archived cards' prayers are listed too, so that they never count as missing.
        val shown = readOrNull { database ->
            PrayerStore(database)
                .prayers(PrayerSegment.All, isSessionUnlocked = false, includesArchived = true)
                .mapTo(HashSet()) { it.record.id }
        }.orEmpty()
        return ids.any { it !in shown }
    }

    /** A Locked collection keeps its name, so only a Hidden one is taken away. */
    fun hidesCollection(id: Long): Boolean {
        val box = readOrNull { database -> CollectionStore(database).collections().firstOrNull { it.id == id } }
        return box == null ||
            CollectionProtection.rootState(box, isSessionUnlocked = false) == CollectionRootState.Hidden
    }

    /** Whether [route] is the page of a card or a prayer that is hidden. */
    fun hides(route: NavKey): Boolean = when (route) {
        is HomeRoute.Card -> hidesCard(route.id)
        is HomeRoute.Prayer -> hidesPrayer(route.id)
        is CardsRoute.Card -> hidesCard(route.id)
        is CardsRoute.Prayer -> hidesPrayer(route.id)
        is PrayersRoute.Card -> hidesCard(route.id)
        is PrayersRoute.Prayer -> hidesPrayer(route.id)
        is TagsRoute.Card -> hidesCard(route.id)
        is TagsRoute.Prayer -> hidesPrayer(route.id)
        else -> false
    }

    private fun <T> readOrNull(read: (PrayerDatabase) -> T): T? = try {
        database?.let(read)
    } catch (_: Exception) {
        null
    }
}

/** Runs [onLock] after each lock from now on, also a lock of a session that is locked already. */
internal fun ViewModel.onEachLock(session: ConfidentialSession, onLock: suspend () -> Unit) {
    // Read here, so that a lock before the collection starts still counts.
    val opened = session.relockCount.value
    viewModelScope.launch { session.relockCount.dropWhile { it == opened }.collect { onLock() } }
}
