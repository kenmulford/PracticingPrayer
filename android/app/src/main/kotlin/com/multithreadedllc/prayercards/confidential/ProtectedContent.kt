package com.multithreadedllc.prayercards.confidential

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.cards.CollectionRootState
import com.multithreadedllc.prayercards.cards.LOOSE_CARDS_ID
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.effectiveProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        val state = lockedStateOf(id)
        return state == null || state == CollectionRootState.Hidden
    }

    /**
     * Whether the page at [route], saved by a process that has ended, may not come back to a locked
     * session. It also takes the page and the editors of a Locked collection, which a lock leaves to the
     * screen itself.
     */
    fun hidesSaved(route: NavKey): Boolean = when (route) {
        is CardsRoute.Collection -> shutsCollection(route.id)
        is EditorRoute.CardEditor ->
            route.cardId?.let(::hidesCard) ?: route.collectionId?.let(::shutsCollection) ?: false
        is EditorRoute.PrayerEditor ->
            route.prayerId?.let(::hidesPrayer) ?: route.cardId?.let(::hidesCard) ?: false
        is EditorRoute.CollectionEditor -> route.collectionId?.let(::shutsCollection) ?: false
        else -> hides(route)
    }

    /** Whether a locked session does not open the collection [id]. Loose Cards has no record to protect. */
    fun shutsCollection(id: Long): Boolean =
        id != LOOSE_CARDS_ID && lockedStateOf(id) != CollectionRootState.Normal

    /** What a locked session makes of the collection, or null when it is missing or can't be read. */
    private fun lockedStateOf(id: Long): CollectionRootState? = readOrNull { database ->
        CollectionStore(database).collections().firstOrNull { it.id == id }
            ?.let { CollectionProtection.rootState(it, isSessionUnlocked = false) }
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

/** The pages of every destination but Settings that [hides] names. [hides] blocks, so it runs on [ioDispatcher]. */
internal suspend fun Navigator.pagesHidden(
    hides: (NavKey) -> Boolean,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): Set<NavKey> {
    val asked = mutableSetOf<NavKey>()
    val hidden = mutableSetOf<NavKey>()
    // A destination's first screen is never one of them, so a fresh start reads nothing.
    fun unasked() = lockableKeys().filterNotTo(mutableSetOf()) { it is AppTab || it in asked }
    var next = unasked()
    // Again for a page that opened while the others were read.
    while (next.isNotEmpty()) {
        hidden += withContext(ioDispatcher) { next.filter(hides) }
        asked += next
        next = unasked()
    }
    return hidden
}

/**
 * Takes off each destination the pages that an ended process saved and that may not come back, with every
 * page over them. Runs before those pages are drawn.
 */
internal suspend fun Navigator.closeSavedPages(content: ProtectedContent) = remove(pagesHidden(content::hidesSaved))

/** Runs [onLock] after each lock from now on, also a lock of a session that is locked already. */
internal fun ViewModel.onEachLock(session: ConfidentialSession, onLock: suspend () -> Unit) {
    // Read here, so that a lock before the collection starts still counts.
    val opened = session.relockCount.value
    viewModelScope.launch { session.relockCount.dropWhile { it == opened }.collect { onLock() } }
}
