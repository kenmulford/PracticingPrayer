package com.multithreadedllc.prayercards.prayerkit.notifications

import com.multithreadedllc.prayercards.prayerkit.cards.effectiveProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** What a tap on a reminder opens or offers to pray for. */
class NotificationTapHandler(private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) {
    data class State(
        val hasPendingTap: Boolean = false,
        /** An import shown while a taken tap is answered would come ahead of its unlock or its question. */
        val holdsImports: Boolean = false,
        /** The prayer of the waiting tap, null when there is none to open. */
        val tappedPrayerId: Long? = null,
    )

    sealed interface Answer {
        /** A protected prayer's page, in a session that is now unlocked. */
        data class Page(val prayerId: Long) : Answer

        /** The prayers to offer in Prayer Time, none when nothing is to show. */
        data class Offer(val prayers: List<PrayerListItem>) : Answer
    }

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    /** With no [prayerId] a waiting one stays, as when a tap that was already read has to wait again. */
    fun receiveTap(prayerId: Long? = null) = mutableState.update {
        it.copy(hasPendingTap = true, tappedPrayerId = prayerId ?: it.tappedPrayerId)
    }

    /** For a new tap that names no prayer. A waiting one goes, because the latest tap decides. */
    fun receiveTapWithNoPrayer() = mutableState.update { it.copy(hasPendingTap = true, tappedPrayerId = null) }

    /** Gives the tapped prayer's ID and forgets it, so that a later tap cannot change what this one opens. */
    fun takeTap(isImportOnScreen: Boolean): Long? =
        mutableState.getAndUpdate { State(holdsImports = !isImportOnScreen) }.tappedPrayerId

    /**
     * Rebuilds first, because the Recently Notified tag is only as current as the last rebuild. A protected
     * [prayerId] asks [unlock], and a passed one gives its page only while [mayOpen] still says so.
     * [openDatabase] is asked after each wait, and gives null when no database is open by then.
     */
    suspend fun answerTap(
        prayerId: Long?,
        rebuild: suspend () -> Unit,
        openDatabase: () -> PrayerDatabase?,
        unlock: suspend () -> Boolean,
        mayOpen: () -> Boolean,
    ): Answer = try {
        rebuild()
        val protectedId = prayerId?.takeIf { id ->
            withContext(ioDispatcher) { openDatabase()?.let { isProtected(it, id) } == true }
        }
        if (protectedId != null && unlock()) {
            if (mayOpen()) Answer.Page(protectedId) else Answer.Offer(emptyList())
        } else {
            Answer.Offer(withContext(ioDispatcher) { openDatabase()?.let(::recentlyNotifiedPrayers).orEmpty() })
        }
    } finally {
        mutableState.update { it.copy(holdsImports = false) }
    }

    // A prayer that is gone or cannot be read is not protected here, because an unlock would open nothing.
    private fun isProtected(database: PrayerDatabase, prayerId: Long): Boolean = try {
        PrayerStore(database)
            .prayers(PrayerSegment.All, isSessionUnlocked = true, includesArchived = true)
            .firstOrNull { it.record.id == prayerId }
            ?.let { database.effectiveProtectionMode(it.record.prayerCardId) != CardProtectionMode.Unprotected } == true
    } catch (_: Exception) {
        false
    }

    companion object {
        /** Never a protected prayer, because a tap can come while the person is away. It blocks. */
        fun recentlyNotifiedPrayers(database: PrayerDatabase): List<PrayerListItem> = try {
            // With no tag, an empty filter would list every prayer.
            TagStore(database).recentlyNotifiedTagId()?.let { tagId ->
                PrayerStore(database).prayers(
                    segment = PrayerSegment.Active,
                    tagIds = setOf(tagId),
                    isSessionUnlocked = false,
                    includesArchived = false,
                )
            }.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }
}
