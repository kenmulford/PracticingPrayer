package com.multithreadedllc.prayercards.tags

import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.cards.CardsViewModel
import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayers.PrayersViewModel
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

private fun tag(id: Long, name: String) =
    PrayerTagRecord(id, name, color = null, isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)

@OptIn(ExperimentalCoroutinesApi::class)
class TagFilterMenuTests {
    private val main = StandardTestDispatcher()

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    @Test
    fun prunedDropsADeletedTag() {
        assertEquals(setOf(1L), pruned(setOf(1L, 9L), listOf(tag(1, "Work"))))
    }

    @Test
    fun selectedNamesFollowTheOrderOfTheTags() {
        val tags = listOf(tag(3, "Work"), tag(2, "Family"), tag(1, "Church"))

        assertEquals(listOf("Work", "Family"), selectedNames(setOf(2L, 3L), tags))
    }

    @Test
    fun eachScreenKeepsItsOwnChoices() = runTest(main) {
        val tags = listOf(tag(1, "Work"), tag(2, "Family"))
        val prayers = PrayersViewModel(
            savedState = SavedStateHandle(),
            session = ConfidentialSession({ DeviceOwnerAuthOutcome.Success }, CoroutineScope(main), announce = {}),
            hidesPrayer = { false },
            readPrayers = { _, _, _, _, _ -> emptyList() },
            readTags = { tags },
            markAnswered = { _, _ -> },
            markActive = { _, _ -> },
            delete = {},
            reconcileReminders = {},
            // The lists are empty, so no share is read.
            shareLauncher = ShareLauncher({ error("No database") }, File("unwritten")),
            dispatcher = main,
        )
        val cards = CardsViewModel(
            savedState = SavedStateHandle(),
            readCards = { _, _ -> CardList(emptyList(), totalMatchCount = 0) },
            readTags = { tags },
            preferences = AppPreferences(MemoryKeyValueStore()),
            session = ConfidentialSession({ DeviceOwnerAuthOutcome.Success }, CoroutineScope(main), announce = {}),
            ioDispatcher = main,
        )
        advanceUntilIdle()

        prayers.selectTags(setOf(1))
        advanceUntilIdle()

        assertEquals(setOf(1L), prayers.state.value.selectedTagIds)
        assertEquals(emptySet<Long>(), cards.state.value.selectedTagIds)

        cards.selectTags(setOf(2))
        advanceUntilIdle()

        assertEquals(setOf(1L), prayers.state.value.selectedTagIds)
        assertEquals(setOf(2L), cards.state.value.selectedTagIds)
    }
}
