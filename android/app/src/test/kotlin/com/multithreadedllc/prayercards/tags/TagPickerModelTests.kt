package com.multithreadedllc.prayercards.tags

import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.tags.TagError
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import java.io.IOException
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

private fun tag(id: Long, name: String, isSystem: Boolean = false) =
    PrayerTagRecord(id, name, "#505050", isSystem, createdAtTicks = 0, updatedAtTicks = 0)

/** The store's two calls, in place of a database. [tags] is in the order the store returns. */
private class FakeTagStore(vararg stored: PrayerTagRecord) {
    val tags = stored.toMutableList()
    var reads = 0
    var readFailure: Exception? = null
    var createFailure: Exception? = null
    val creates = mutableListOf<Pair<String, String>>()

    fun read(): List<TagSummary> {
        reads++
        readFailure?.let { throw it }
        return tags.map { TagSummary(it, 0) }
    }

    fun create(name: String, color: String, now: LocalDateTime): PrayerTagRecord {
        creates += name to color
        createFailure?.let { throw it }
        return tag(100L + creates.size, name).copy(color = color).also { tags += it }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TagPickerModelTests {
    private val dispatcher = StandardTestDispatcher()

    private val store = FakeTagStore(
        tag(1, "Recently Notified", isSystem = true),
        tag(2, "Family"),
        tag(3, "Week 2"),
        tag(4, "Week 10"),
    )

    @Before
    fun replaceTheMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun restoreTheMainDispatcher() = Dispatchers.resetMain()

    private fun model() = TagPickerModel(store::read, store::create, dispatcher)

    private val TagPickerModel.names get() = state.value.tags.map { it.name }

    private fun TagPickerModel.visible(searchText: String) = state.value.visibleTags(searchText).map { it.name }

    private fun TagPickerModel.candidate(searchText: String) = state.value.createCandidate(searchText)

    private fun loadedModel() = model().also {
        it.load()
        dispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun aModelIsLoadingUntilTheFirstReadReturns() = runTest(dispatcher) {
        val model = model()
        model.load()
        assertEquals(TagLoadState.Loading, model.state.value.loadState)

        advanceUntilIdle()

        assertEquals(TagLoadState.Loaded, model.state.value.loadState)
    }

    @Test
    fun loadDropsTheSystemTagAndKeepsTheStoresOrder() = runTest(dispatcher) {
        assertEquals(listOf("Family", "Week 2", "Week 10"), loadedModel().names)
    }

    @Test
    fun aFailedReadIsReportedAndRetryReadsAgain() = runTest(dispatcher) {
        store.readFailure = IOException("Tag picker test")
        val model = loadedModel()
        assertEquals(TagLoadState.Failed, model.state.value.loadState)

        store.readFailure = null
        model.load()
        assertEquals(TagLoadState.Loading, model.state.value.loadState)
        advanceUntilIdle()

        assertEquals(TagLoadState.Loaded, model.state.value.loadState)
        assertEquals(listOf("Family", "Week 2", "Week 10"), model.names)
    }

    @Test
    fun theFilterIgnoresCaseSurroundingSpaceAndComposition() = runTest(dispatcher) {
        // An "e" and a combining accent, where the typed text has the one composed letter.
        store.tags += tag(5, "Cafe\u0301 group")
        val model = loadedModel()

        assertEquals(listOf("Week 2", "Week 10"), model.visible("  wEEk\u00A0"))
        assertEquals(listOf("Cafe\u0301 group"), model.visible("CAF\u00C9"))
        assertEquals(listOf("Family", "Week 2", "Week 10", "Cafe\u0301 group"), model.visible(""))
    }

    @Test
    fun spacesAloneListNothingAndOfferNoCreateRow() = runTest(dispatcher) {
        val model = loadedModel()

        assertEquals(emptyList<String>(), model.visible(" \u00A0 "))
        assertNull(model.candidate(" \u00A0 "))
        assertNull(model.candidate(""))
    }

    @Test
    fun theCreateRowOffersTheTrimmedTextThatNoListedTagHasAsItsName() = runTest(dispatcher) {
        val model = loadedModel()

        assertNull(model.candidate(" family "))
        assertEquals("Fam", model.candidate(" Fam "))
        assertEquals("Grief", model.candidate("\u00A0Grief "))
        // The list leaves the system tag out, so its name is offered.
        assertEquals("Recently Notified", model.candidate("Recently Notified"))
    }

    @Test
    fun createAddsTheTagInOrderWithTheFirstDefaultColor() = runTest(dispatcher) {
        val model = loadedModel()

        model.create("Week 3")
        advanceUntilIdle()

        assertEquals(listOf("Week 3" to "#B84040"), store.creates)
        assertEquals(listOf("Family", "Week 2", "Week 3", "Week 10"), model.names)
        assertEquals("Week 3", model.state.value.createdTag?.name)
        assertFalse(model.state.value.isCreating)
        assertNull(model.state.value.failedCreate)

        model.onCreatedTagChecked(101)
        assertNull(model.state.value.createdTag)
    }

    @Test
    fun aSecondCreateWhileOneRunsCreatesNothing() = runTest(dispatcher) {
        val model = loadedModel()

        model.create("Grief")
        assertEquals(true, model.state.value.isCreating)
        model.create("Grief")
        advanceUntilIdle()

        assertEquals(1, store.creates.size)
        assertFalse(model.state.value.isCreating)
    }

    @Test
    fun aTakenNameReadsTheListAgain() = runTest(dispatcher) {
        val model = loadedModel()
        store.tags += tag(5, "Race")
        store.createFailure = TagError.DuplicateName()

        model.create("Race")
        advanceUntilIdle()

        assertEquals(2, store.reads)
        assertEquals(listOf("Family", "Week 2", "Week 10", "Race"), model.names)
        assertNull(model.candidate("Race"))
        assertNull(model.state.value.createdTag)
        assertFalse(model.state.value.isCreating)
    }

    @Test
    fun eachFailedCreateIsANewErrorUntilItIsCleared() = runTest(dispatcher) {
        val model = loadedModel()
        store.createFailure = IOException("Tag picker test")

        model.create("Grief")
        advanceUntilIdle()
        assertEquals(1, model.state.value.failedCreate)
        assertNull(model.state.value.createdTag)
        assertEquals(1, store.reads)

        model.create("Grief")
        assertNull(model.state.value.failedCreate)
        advanceUntilIdle()
        assertEquals(2, model.state.value.failedCreate)

        model.clearCreateError()
        assertNull(model.state.value.failedCreate)
    }

    @Test
    fun eachOpeningReadsAgainAndDropsTheError() = runTest(dispatcher) {
        val model = model()
        model.onOpenChange(true)
        advanceUntilIdle()
        store.createFailure = IOException("Tag picker test")
        model.create("Grief")
        advanceUntilIdle()

        // A recreated screen reports the same opening again.
        model.onOpenChange(true)
        advanceUntilIdle()
        assertEquals(1, store.reads)
        assertEquals(1, model.state.value.failedCreate)

        model.onOpenChange(false)
        store.tags += tag(5, "Later")
        model.onOpenChange(true)
        assertEquals(TagLoadState.Loaded, model.state.value.loadState)
        assertNull(model.state.value.failedCreate)
        advanceUntilIdle()

        assertEquals(2, store.reads)
        assertEquals(listOf("Family", "Week 2", "Week 10", "Later"), model.names)
    }
}
