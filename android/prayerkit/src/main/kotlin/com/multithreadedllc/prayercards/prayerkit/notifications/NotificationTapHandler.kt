package com.multithreadedllc.prayercards.prayerkit.notifications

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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** What a tap on a reminder offers to pray for. */
class NotificationTapHandler(private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) {
    data class State(
        val hasPendingTap: Boolean = false,
        /** An import shown while a taken tap rebuilds would come ahead of the tap's question. */
        val holdsImports: Boolean = false,
    )

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    fun receiveTap() = mutableState.update { it.copy(hasPendingTap = true) }

    fun takeTap(isImportOnScreen: Boolean) {
        mutableState.value = State(hasPendingTap = false, holdsImports = !isImportOnScreen)
    }

    /**
     * Rebuilds first, because the Recently Notified tag is only as current as the last rebuild.
     * [openDatabase] is asked after it, and gives null when no database is open by then.
     */
    suspend fun prayersToOffer(
        rebuild: suspend () -> Unit,
        openDatabase: () -> PrayerDatabase?,
    ): List<PrayerListItem> = try {
        rebuild()
        withContext(ioDispatcher) { openDatabase()?.let(::recentlyNotifiedPrayers).orEmpty() }
    } finally {
        mutableState.update { it.copy(holdsImports = false) }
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
