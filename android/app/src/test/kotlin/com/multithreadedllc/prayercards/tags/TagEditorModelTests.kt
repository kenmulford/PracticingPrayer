package com.multithreadedllc.prayercards.tags

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.MainDispatcherRule
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.UserColorRecord
import com.multithreadedllc.prayercards.prayerkit.tags.TagError
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val RED = UserColorStore.defaultPaletteHexValues[0]
private val BLUE = UserColorStore.defaultPaletteHexValues[4]

private fun stored(id: Long, name: String, color: String?, isSystem: Boolean = false) =
    PrayerTagRecord(id, name, color, isSystem, createdAtTicks = 0, updatedAtTicks = 0)

private val defaultColors = UserColorStore.defaultPaletteHexValues.mapIndexed { index, hex ->
    UserColorRecord(index + 1L, hex, isDefault = true, createdAtTicks = 0)
}

/** Records the writes and leaves the tags as they are. */
private class FakeTagCalls(vararg var tags: PrayerTagRecord) : TagCalls {
    val writes = mutableListOf<String>()
    var readFailure: Exception? = null
    var writeFailure: Exception? = null

    override fun tags(): List<TagSummary> {
        readFailure?.let { throw it }
        return tags.map { TagSummary(it, 0) }
    }

    override fun colors(): List<UserColorRecord> {
        readFailure?.let { throw it }
        return defaultColors
    }

    override fun create(name: String, color: String, now: LocalDateTime) = write("create '$name' $color")

    override fun rename(id: Long, name: String, now: LocalDateTime) = write("rename $id '$name'")

    override fun recolor(id: Long, color: String, now: LocalDateTime) = write("recolor $id $color")

    override fun delete(id: Long) = write("delete $id")

    private fun write(call: String) {
        writeFailure?.let { throw it }
        writes += call
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TagEditorModelTests {
    @get:Rule
    internal val main = MainDispatcherRule()

    private val announced = mutableListOf<Int>()

    private fun editor(
        id: Long?,
        calls: TagCalls,
        savedState: SavedStateHandle = SavedStateHandle(),
        io: CoroutineDispatcher = main.dispatcher,
    ) = TagEditorModel(id, savedState, calls, io) { announced += it }

    private fun opened(id: Long?, calls: TagCalls, savedState: SavedStateHandle = SavedStateHandle()) =
        editor(id, calls, savedState).also {
            it.load()
            main.idle()
        }

    private fun TagEditorModel.saveAndIdle() {
        save()
        main.idle()
    }

    @Test
    fun theDefaultColorsAreSpokenByName() {
        val names = listOf(
            R.string.red, R.string.orange, R.string.brown, R.string.teal,
            R.string.blue, R.string.purple, R.string.pink, R.string.gray,
        )

        assertEquals(
            names.map { ColorName(it) },
            UserColorStore.defaultPaletteHexValues.map { TagEditorModel.colorName(it.lowercase()) },
        )
    }

    @Test
    fun customColorsAreSpokenByTheApproximateName() {
        val names = mapOf(
            "#FF0000" to ColorName(R.string.red),
            "#112233" to ColorName(R.string.blue, R.string.color_dark),
            "#C87878" to ColorName(R.string.red, R.string.color_light),
            "#E6C8C8" to ColorName(R.string.red, R.string.color_pastel),
            "#FF8800" to ColorName(R.string.orange),
            "#CCCC00" to ColorName(R.string.yellow),
            "#00AA00" to ColorName(R.string.green),
            "#00AAAA" to ColorName(R.string.teal),
            "#AA00FF" to ColorName(R.string.purple),
            "#FF00AA" to ColorName(R.string.pink),
            "#FF0030" to ColorName(R.string.red),
            "#101010" to ColorName(R.string.black),
            "#FAFAFA" to ColorName(R.string.white),
            "#C0C0C0" to ColorName(R.string.light_gray),
            "#404040" to ColorName(R.string.dark_gray),
            "not a color" to ColorName(R.string.custom),
            "#12345" to ColorName(R.string.custom),
        )

        names.forEach { (hex, name) -> assertEquals(hex, name, TagEditorModel.colorName(hex)) }
    }

    @Test
    fun swatchesThatShareANameAddTheirPlace() {
        val red = TagEditorModel.Swatch(1, RED, isDefault = true)
        val blue = TagEditorModel.Swatch(2, BLUE, isDefault = true)
        val customRed = TagEditorModel.Swatch(3, "#FF0000", isDefault = false)
        val swatches = listOf(red, blue, customRed)

        assertEquals(SwatchLabel(ColorName(R.string.red), 1, 2), TagEditorModel.label(red, swatches))
        assertEquals(SwatchLabel(ColorName(R.string.red), 2, 2), TagEditorModel.label(customRed, swatches))
        assertEquals(SwatchLabel(ColorName(R.string.blue)), TagEditorModel.label(blue, swatches))
    }

    @Test
    fun aNewTagOpensEmptyWithTheFirstColorUnchangedAndSaveOff() {
        val model = editor(null, FakeTagCalls())
        model.load()

        assertTrue(model.state.value.isLoading)
        assertFalse(model.state.value.canSave)

        main.idle()
        val state = model.state.value
        assertTrue(state.isNew)
        assertEquals("", state.name)
        assertEquals(RED, state.selectedHex)
        assertEquals(8, state.swatches.size)
        assertFalse(state.isChanged)
        assertFalse(state.canSave)
        assertFalse(state.canDelete)
    }

    @Test
    fun anExistingTagOpensWithItsColorChosenInAnyCaseAndIsUnchanged() {
        val model = editor(7, FakeTagCalls(stored(7, "Family", BLUE.lowercase())))
        model.load()

        assertTrue(model.state.value.isLoading)
        assertFalse(model.state.value.canSave)

        main.idle()
        val state = model.state.value
        assertEquals("Family", state.name)
        assertEquals(BLUE, state.selectedHex)
        assertFalse(state.isChanged)
        assertTrue(state.canSave)
        assertTrue(state.canDelete)

        model.changeName("Family ")
        assertTrue(model.state.value.isChanged)
        model.changeName("Family")
        model.select(RED)
        assertTrue(model.state.value.isChanged)
        model.select(BLUE)
        assertFalse(model.state.value.isChanged)
    }

    @Test
    fun saveNeedsATrimmedNameForANewAndAnExistingTag() {
        for (model in listOf(opened(null, FakeTagCalls()), opened(7, FakeTagCalls(stored(7, "Family", null))))) {
            for (name in listOf("", "   ", "\u00A0\t\n")) {
                model.changeName(name)
                assertFalse(name, model.state.value.canSave)
            }
            model.changeName(" Family ")
            assertTrue(model.state.value.canSave)
        }
    }

    @Test
    fun savingANewTagCreatesItWithTheTrimmedNameAndChosenColor() {
        val calls = FakeTagCalls()
        val model = opened(null, calls)
        model.changeName("  Ministry  ")
        model.select(BLUE)

        model.saveAndIdle()

        assertEquals(listOf("create 'Ministry' $BLUE"), calls.writes)
        assertEquals(listOf(R.string.tag_saved), announced)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun aColorThatIsNoSwatchLeavesNoneChosenAndIsKept() {
        for (color in listOf(null, "", "blue", "#0000FF")) {
            val calls = FakeTagCalls(stored(7, "Family", color))
            val model = opened(7, calls)

            val state = model.state.value
            assertTrue("$color", state.swatches.none { it.hex.equals(state.selectedHex, ignoreCase = true) })
            assertFalse("$color", state.isChanged)

            model.changeName("Kin")
            model.saveAndIdle()

            assertEquals("$color", listOf("rename 7 'Kin'"), calls.writes)
        }
    }

    @Test
    fun aRenameWritesOnlyTheTrimmedName() {
        val calls = FakeTagCalls(stored(7, "Family", BLUE))
        val model = opened(7, calls)
        model.changeName(" Kin ")

        model.saveAndIdle()

        assertEquals(listOf("rename 7 'Kin'"), calls.writes)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun aRecolorWritesOnlyTheColor() {
        val calls = FakeTagCalls(stored(7, "Family", BLUE))
        val model = opened(7, calls)
        model.select(RED)

        model.saveAndIdle()

        assertEquals(listOf("recolor 7 $RED"), calls.writes)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun anUnchangedSaveWritesNothingButStillAnnouncesAndCloses() {
        val calls = FakeTagCalls(stored(7, "Family", BLUE.lowercase()))
        val model = opened(7, calls)
        model.changeName("Family ")

        model.saveAndIdle()

        assertEquals(emptyList<String>(), calls.writes)
        assertEquals(listOf(R.string.tag_saved), announced)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun theSystemTagCanAlwaysBeSavedAndIsNeverRenamedOrDeleted() {
        val calls = FakeTagCalls(stored(1, "Recently Notified", "#505050", isSystem = true))
        val model = opened(1, calls)
        assertFalse(model.state.value.canDelete)

        model.changeName("")
        assertTrue(model.state.value.canSave)
        model.delete()
        model.select(RED)
        model.saveAndIdle()

        assertEquals(listOf("recolor 1 $RED"), calls.writes)
    }

    @Test
    fun aSecondSaveWritesNothing() {
        val calls = FakeTagCalls()
        val model = opened(null, calls)
        model.changeName("Ministry")

        model.save()
        assertTrue(model.state.value.isSaving)
        assertFalse(model.state.value.canSave)
        model.save()
        main.idle()
        model.saveAndIdle()

        assertEquals(1, calls.writes.size)
    }

    @Test
    fun aSaveThatStartedFinishesWhenTheEditorClosesWhileItRuns() {
        val calls = FakeTagCalls()
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val model = editor(null, calls, io = io)
        model.load()
        main.runCurrent()
        io.scheduler.advanceUntilIdle()
        main.idle()
        model.changeName("Ministry")
        model.save()
        main.runCurrent()

        model.viewModelScope.cancel()
        io.scheduler.advanceUntilIdle()
        main.idle()

        assertEquals(1, calls.writes.size)
        assertEquals(listOf(R.string.tag_saved), announced)
    }

    @Test
    fun aDeleteThatStartedFinishesWhenTheEditorClosesWhileItRuns() {
        val calls = FakeTagCalls(stored(7, "Family", BLUE))
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val model = editor(7, calls, io = io)
        model.load()
        main.runCurrent()
        io.scheduler.advanceUntilIdle()
        main.idle()
        model.delete()
        main.runCurrent()

        model.viewModelScope.cancel()
        io.scheduler.advanceUntilIdle()
        main.idle()

        assertEquals(listOf("delete 7"), calls.writes)
        assertEquals(listOf(R.string.tag_deleted), announced)
    }

    @Test
    fun aDuplicateNameKeepsTheEntryAndNamesTheTrimmedOne() {
        val calls = FakeTagCalls().apply { writeFailure = TagError.DuplicateName() }
        val model = opened(null, calls)
        model.changeName("  Family  ")
        model.select(BLUE)

        model.saveAndIdle()

        val state = model.state.value
        assertEquals(TagEditorError.DuplicateName("Family"), state.error)
        assertEquals("  Family  ", state.name)
        assertEquals(BLUE, state.selectedHex)
        assertFalse(state.isClosed)
        assertTrue(state.canSave)
        assertEquals(emptyList<Int>(), announced)

        model.dismissError()
        assertNull(model.state.value.error)
    }

    @Test
    fun aFailedSaveShowsTheErrorsMessageAndKeepsEveryValue() {
        val calls = FakeTagCalls(stored(7, "Family", BLUE))
        val model = opened(7, calls)
        model.changeName("Kin")
        model.select(RED)
        calls.writeFailure = IllegalStateException("The disk is full")

        model.saveAndIdle()

        val state = model.state.value
        assertEquals(TagEditorError.SaveFailed("The disk is full"), state.error)
        assertEquals("Kin", state.name)
        assertEquals(RED, state.selectedHex)
        assertFalse(state.isClosed)
        assertTrue(state.canSave)
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun aDeleteDeletesOnceAnnouncesAndCloses() {
        val calls = FakeTagCalls(stored(7, "Family", BLUE))
        val model = opened(7, calls)

        model.delete()
        assertTrue(model.state.value.isBusy)
        assertFalse(model.state.value.canSave)
        model.delete()
        model.save()
        main.idle()

        assertEquals(listOf("delete 7"), calls.writes)
        assertEquals(listOf(R.string.tag_deleted), announced)
        assertTrue(model.state.value.isClosed)
    }

    @Test
    fun aFailedDeleteShowsItsMessageAndKeepsTheEditorOpen() {
        val calls = FakeTagCalls(stored(7, "Family", BLUE))
        val model = opened(7, calls)
        calls.writeFailure = IllegalStateException("The disk is full")

        model.delete()
        main.idle()

        val state = model.state.value
        assertEquals(TagEditorError.DeleteFailed("The disk is full"), state.error)
        assertFalse(state.isBusy)
        assertFalse(state.isClosed)
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun aMissingTagClosesTheEditorWithNothingWritten() {
        val calls = FakeTagCalls(stored(7, "Family", BLUE))

        val model = opened(99, calls)
        model.saveAndIdle()
        model.delete()
        main.idle()

        assertTrue(model.state.value.isClosed)
        assertEquals(emptyList<String>(), calls.writes)
        assertEquals(emptyList<Int>(), announced)
    }

    @Test
    fun aFailedReadLeavesAnExistingTagWithSaveAndDeleteOff() {
        val calls = FakeTagCalls().apply { readFailure = IllegalStateException("No such table") }

        val model = opened(7, calls)
        model.saveAndIdle()
        model.delete()
        main.idle()

        val state = model.state.value
        assertEquals(TagEditorError.SaveFailed("No such table"), state.error)
        assertFalse(state.isLoading)
        assertFalse(state.hasFields)
        assertFalse(state.canSave)
        assertFalse(state.canDelete)
        assertEquals(emptyList<String>(), calls.writes)
    }

    @Test
    fun aFailedReadLetsANewTagBeSavedWithTheFirstColor() {
        val calls = FakeTagCalls().apply { readFailure = IllegalStateException("No such table") }

        val model = opened(null, calls)

        val state = model.state.value
        assertEquals(TagEditorError.SaveFailed("No such table"), state.error)
        assertTrue(state.hasFields)
        assertTrue(state.swatches.isEmpty())

        model.changeName("Ministry")
        model.saveAndIdle()

        assertEquals(listOf("create 'Ministry' $RED"), calls.writes)
    }

    @Test
    fun aRestoredEditorKeepsItsEditsAndWhatItOpenedWith() {
        val savedState = SavedStateHandle()
        opened(7, FakeTagCalls(stored(7, "Family", BLUE)), savedState).apply {
            changeName("Kin")
            select(RED)
        }
        val calls = FakeTagCalls(stored(7, "Read later", RED))

        val restored = editor(7, calls, savedState)
        // Before the read returns, so that leaving already asks.
        assertTrue(restored.state.value.isChanged)
        restored.load()
        main.idle()

        val state = restored.state.value
        assertEquals("Kin", state.name)
        assertEquals(RED, state.selectedHex)
        assertEquals("Family", state.openedName)
        assertEquals(BLUE, state.openedHex)
        assertTrue(state.isChanged)
    }

    @Test
    fun aRestoredEditorWithNoColorChosenStaysSo() {
        val savedState = SavedStateHandle()
        opened(7, FakeTagCalls(stored(7, "Family", null)), savedState)

        val restored = opened(7, FakeTagCalls(stored(7, "Family", BLUE)), savedState)

        assertNull(restored.state.value.selectedHex)
        assertFalse(restored.state.value.isChanged)
    }

    @Test
    fun aRestoredNewEditorKeepsItsNameAndColor() {
        val savedState = SavedStateHandle()
        opened(null, FakeTagCalls(), savedState).apply {
            changeName("Ministry")
            select(BLUE)
        }

        val restored = opened(null, FakeTagCalls(), savedState)

        assertEquals("Ministry", restored.state.value.name)
        assertEquals(BLUE, restored.state.value.selectedHex)
        assertTrue(restored.state.value.isChanged)
    }
}
