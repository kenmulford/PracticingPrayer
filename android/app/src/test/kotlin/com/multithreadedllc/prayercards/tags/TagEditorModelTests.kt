package com.multithreadedllc.prayercards.tags

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.MainDispatcherRule
import com.multithreadedllc.prayercards.collections.endedProcess
import com.multithreadedllc.prayercards.confidential.CloseMarker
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
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val RED = UserColorStore.defaultPaletteHexValues[0]
private val BLUE = UserColorStore.defaultPaletteHexValues[4]
private const val CUSTOM = "#112233"

private fun stored(id: Long, name: String, color: String?, isSystem: Boolean = false) =
    PrayerTagRecord(id, name, color, isSystem, createdAtTicks = 0, updatedAtTicks = 0)

private val defaultColors = UserColorStore.defaultPaletteHexValues.mapIndexed { index, hex ->
    UserColorRecord(index + 1L, hex, isDefault = true, createdAtTicks = 0)
}

private val customColor = UserColorRecord(9, CUSTOM, isDefault = false, createdAtTicks = 0)

/** Records the writes. Only the color writes change what is read back. */
private class FakeTagCalls(vararg var tags: PrayerTagRecord) : TagCalls {
    val writes = mutableListOf<String>()
    var readFailure: Exception? = null
    var writeFailure: Exception? = null
    var tagReadFailure: Exception? = null
    var colors = defaultColors

    override fun tags(): List<TagSummary> {
        (tagReadFailure ?: readFailure)?.let { throw it }
        return tags.map { TagSummary(it, 0) }
    }

    override fun colors(): List<UserColorRecord> {
        readFailure?.let { throw it }
        return colors
    }

    override fun create(name: String, color: String, now: LocalDateTime) = write("create '$name' $color")

    override fun rename(id: Long, name: String, now: LocalDateTime) = write("rename $id '$name'")

    override fun recolor(id: Long, color: String, now: LocalDateTime) = write("recolor $id $color")

    override fun delete(id: Long) = write("delete $id")

    override fun saveColor(hex: String, now: LocalDateTime): UserColorRecord {
        colors.firstOrNull { it.hexValue.equals(hex, ignoreCase = true) }?.let { return it }
        write("save color $hex")
        val saved = UserColorRecord(colors.maxOf { it.id } + 1, hex.uppercase(), isDefault = false, createdAtTicks = 0)
        colors = colors + saved
        return saved
    }

    override fun deleteColor(id: Long, replacementHex: String, now: LocalDateTime) {
        write("delete color $id $replacementHex")
        val deleted = colors.first { it.id == id }
        colors = colors - deleted
        tags = tags
            .map { if (it.color.equals(deleted.hexValue, ignoreCase = true)) it.copy(color = replacementHex) else it }
            .toTypedArray()
    }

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
        val model = opened(7, FakeTagCalls(stored(7, "Family", BLUE))).apply {
            changeName("Kin")
            select(RED)
        }
        val calls = FakeTagCalls(stored(7, "Read later", RED))

        val restored = editor(7, calls, endedProcess(model.savedValues()))
        assertEquals("Kin", restored.nameField.text.toString())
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
        val saved = opened(7, FakeTagCalls(stored(7, "Family", null))).savedValues()

        val restored = opened(7, FakeTagCalls(stored(7, "Family", BLUE)), endedProcess(saved))

        assertNull(restored.state.value.selectedHex)
        assertFalse(restored.state.value.isChanged)
    }

    @Test
    fun aRestoredNewEditorKeepsItsNameAndColor() {
        val model = opened(null, FakeTagCalls()).apply {
            changeName("Ministry")
            select(BLUE)
        }

        val restored = opened(null, FakeTagCalls(), endedProcess(model.savedValues()))

        assertEquals("Ministry", restored.state.value.name)
        assertEquals("Ministry", restored.nameField.text.toString())
        assertEquals(BLUE, restored.state.value.selectedHex)
        assertTrue(restored.state.value.isChanged)
    }

    @Test
    fun aSaveInFlightSavesOnlyTheCloseMarkerAndSoDoesTheSavedEditor() {
        val model = opened(null, FakeTagCalls())
        model.changeName("Ministry")

        model.save()
        assertEquals(CloseMarker, model.savedValues())
        main.idle()

        assertEquals(CloseMarker, model.savedValues())
    }

    @Test
    fun anEditorRestoredFromTheCloseMarkerCloses() {
        val restored = editor(7, FakeTagCalls(stored(7, "Family", BLUE)), endedProcess(CloseMarker))

        assertTrue(restored.state.value.isClosed)
        assertEquals("", restored.state.value.name)
    }

    private fun withCustomColor(vararg tags: PrayerTagRecord) =
        FakeTagCalls(*tags).apply { colors = defaultColors + customColor }

    private val TagEditorModel.custom: TagEditorModel.Swatch
        get() = state.value.swatches.single { !it.isDefault }

    private fun TagEditorModel.askAndIdle() {
        askToDeleteColor(custom)
        main.idle()
    }

    private fun TagEditorModel.deleteColorAndIdle(replacementHex: String) {
        deleteColor(replacementHex)
        main.idle()
    }

    private fun TagEditorModel.addColorAndIdle(hex: String) {
        openColorDialog()
        addCustomColor(hex)
        main.idle()
    }

    /** A loaded editor whose reads and writes run only when [io] is advanced. */
    private fun heldEditor(id: Long?, calls: TagCalls, io: TestDispatcher) = editor(id, calls, io = io).also {
        it.load()
        main.runCurrent()
        io.scheduler.advanceUntilIdle()
        main.idle()
    }

    @Test
    fun onlyAColorThatCanBeReadAndHasNoSwatchIsOffTheChoices() {
        val expected = mapOf("#0000FF" to "#0000FF", BLUE.lowercase() to null, "blue" to null, "" to null, null to null)

        expected.forEach { (stored, offChoice) ->
            val model = opened(7, FakeTagCalls(stored(7, "Family", stored)))

            assertEquals("$stored", offChoice, model.state.value.offChoiceHex)
        }
    }

    @Test
    fun aNewColorIsSavedOnceAsTheLastSwatchAndChosen() {
        val calls = FakeTagCalls()
        val model = opened(null, calls)
        model.openColorDialog()
        assertTrue(model.state.value.isColorDialogOpen)

        model.addCustomColor(CUSTOM)
        assertTrue(model.state.value.isSavingColor)
        assertFalse(model.state.value.canSave)
        model.addCustomColor("#445566")
        model.dismissColorDialog()
        assertTrue(model.state.value.isColorDialogOpen)
        main.idle()

        val state = model.state.value
        assertEquals(listOf("save color $CUSTOM"), calls.writes)
        assertEquals(CUSTOM, state.swatches.last().hex)
        assertEquals(CUSTOM, state.selectedHex)
        assertFalse(state.isColorDialogOpen)
        assertFalse(state.isSavingColor)
        assertTrue(state.isChanged)
    }

    @Test
    fun anExistingColorIsChosenAndNoneIsAdded() {
        val calls = FakeTagCalls()
        val model = opened(null, calls)

        model.addColorAndIdle(BLUE.lowercase())

        val state = model.state.value
        assertEquals(emptyList<String>(), calls.writes)
        assertEquals(8, state.swatches.size)
        assertEquals(BLUE, state.selectedHex)
        assertFalse(state.isColorDialogOpen)
    }

    @Test
    fun aDismissedColorDialogWritesNothing() {
        val calls = FakeTagCalls(stored(7, "Family", BLUE))
        val model = opened(7, calls)

        model.openColorDialog()
        model.dismissColorDialog()
        model.addCustomColor(CUSTOM)
        main.idle()

        assertFalse(model.state.value.isColorDialogOpen)
        assertEquals(BLUE, model.state.value.selectedHex)
        assertEquals(emptyList<String>(), calls.writes)
    }

    @Test
    fun aFailedColorSaveKeepsTheDialogAndTheChoice() {
        val calls = FakeTagCalls(stored(7, "Family", BLUE))
        val model = opened(7, calls)
        calls.writeFailure = IllegalStateException("The disk is full")

        model.addColorAndIdle(CUSTOM)

        val state = model.state.value
        assertEquals(TagEditorError.SaveFailed("The disk is full"), state.error)
        assertEquals(8, state.swatches.size)
        assertEquals(BLUE, state.selectedHex)
        assertTrue(state.isColorDialogOpen)
        assertFalse(state.isBusy)

        model.dismissError()
        assertTrue(model.state.value.isColorDialogOpen)
    }

    @Test
    fun aColorSaveThatStartedFinishesWhenTheEditorClosesWhileItRuns() {
        val calls = FakeTagCalls()
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val model = heldEditor(null, calls, io)
        model.openColorDialog()
        model.addCustomColor(CUSTOM)
        main.runCurrent()

        model.viewModelScope.cancel()
        io.scheduler.advanceUntilIdle()
        main.idle()

        assertEquals(listOf("save color $CUSTOM"), calls.writes)
    }

    @Test
    fun anUnusedColorAsksAndThenIsDeletedWithTheFirstDefault() {
        val calls = withCustomColor(stored(7, "Family", BLUE))
        val model = opened(7, calls)

        model.askAndIdle()
        assertEquals(ColorDelete(model.custom, isUsed = false), model.state.value.colorDelete)
        assertEquals(emptyList<String>(), calls.writes)
        model.deleteColorAndIdle(RED)

        val state = model.state.value
        assertEquals(listOf("delete color 9 $RED"), calls.writes)
        assertNull(state.colorDelete)
        assertEquals(8, state.swatches.size)
        assertEquals(BLUE, state.selectedHex)
        assertFalse(state.isChanged)
    }

    @Test
    fun aUsedColorAsksForAReplacementWhichItsTagsGet() {
        val calls = withCustomColor(stored(7, "Family", CUSTOM.lowercase()), stored(8, "Church", CUSTOM))
        val model = opened(7, calls)

        model.askAndIdle()
        assertEquals(true, model.state.value.colorDelete?.isUsed)
        model.deleteColorAndIdle(BLUE)

        assertEquals(listOf(BLUE, BLUE), calls.tags.map { it.color })
        assertEquals(BLUE, model.state.value.selectedHex)
        assertTrue(model.state.value.isChanged)
    }

    @Test
    fun deletingTheChosenColorThatNoStoredTagUsesChoosesTheFirstDefault() {
        val calls = withCustomColor(stored(7, "Family", BLUE))
        val model = opened(7, calls)
        model.select(CUSTOM)

        model.askAndIdle()
        model.deleteColorAndIdle(RED)

        assertEquals(RED, model.state.value.selectedHex)
    }

    @Test
    fun theOpenedColorAddedAgainAfterADeleteMovedTheTagIsWritten() {
        val calls = withCustomColor(stored(7, "Family", CUSTOM))
        val model = opened(7, calls)
        model.askAndIdle()
        model.deleteColorAndIdle(BLUE)

        model.addColorAndIdle(CUSTOM)
        assertFalse(model.state.value.isChanged)
        model.saveAndIdle()

        assertEquals(listOf("delete color 9 $BLUE", "save color $CUSTOM", "recolor 7 $CUSTOM"), calls.writes)
    }

    @Test
    fun aDismissedQuestionDeletesNothing() {
        val calls = withCustomColor(stored(7, "Family", CUSTOM))
        val model = opened(7, calls)
        model.askAndIdle()

        model.dismissColorDelete()
        model.deleteColorAndIdle(BLUE)

        assertNull(model.state.value.colorDelete)
        assertEquals(emptyList<String>(), calls.writes)
    }

    @Test
    fun aDefaultColorIsNeverAskedAbout() {
        val model = opened(null, FakeTagCalls())

        model.askToDeleteColor(model.state.value.swatches.first())
        main.idle()

        assertNull(model.state.value.colorDelete)
    }

    @Test
    fun aFailedColorDeleteKeepsTheColorTheChoiceAndTheTags() {
        val calls = withCustomColor(stored(7, "Family", CUSTOM))
        val model = opened(7, calls)
        model.askAndIdle()
        calls.writeFailure = IllegalStateException("The disk is full")

        model.deleteColorAndIdle(BLUE)

        val state = model.state.value
        assertEquals(TagEditorError.SaveFailed("The disk is full"), state.error)
        assertEquals(9, state.swatches.size)
        assertEquals(CUSTOM, state.selectedHex)
        assertEquals(listOf(CUSTOM), calls.tags.map { it.color })
        assertFalse(state.isBusy)
        assertFalse(state.isChanged)
    }

    @Test
    fun aFailedTagReadNeverCountsTheColorAsUnused() {
        val calls = withCustomColor(stored(7, "Family", CUSTOM))
        val model = opened(7, calls)
        calls.tagReadFailure = IllegalStateException("No such table")

        model.askAndIdle()
        model.deleteColorAndIdle(RED)

        val state = model.state.value
        assertEquals(TagEditorError.SaveFailed("No such table"), state.error)
        assertNull(state.colorDelete)
        assertEquals(9, state.swatches.size)
        assertEquals(emptyList<String>(), calls.writes)
    }

    @Test
    fun saveAndDeleteAreOffWhileAColorDeleteRunsAndASecondOneCannotStart() {
        val calls = withCustomColor(stored(7, "Family", BLUE))
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val model = heldEditor(7, calls, io)
        val custom = model.custom
        model.askToDeleteColor(custom)
        main.runCurrent()
        io.scheduler.advanceUntilIdle()
        main.idle()

        model.deleteColor(RED)
        main.runCurrent()
        assertTrue(model.state.value.isBusy)
        assertFalse(model.state.value.canSave)
        model.delete()
        model.save()
        model.askToDeleteColor(custom)
        model.deleteColor(RED)
        model.viewModelScope.cancel()
        io.scheduler.advanceUntilIdle()
        main.idle()

        assertEquals(listOf("delete color 9 $RED"), calls.writes)
        assertNull(model.state.value.colorDelete)
    }

    @Test
    fun aRestoredEditorKeepsAnOpenColorDialog() {
        val model = opened(7, FakeTagCalls(stored(7, "Family", BLUE)))
        model.openColorDialog()

        val restored = opened(7, FakeTagCalls(stored(7, "Family", BLUE)), endedProcess(model.savedValues()))

        assertTrue(restored.state.value.isColorDialogOpen)
    }

    @Test
    fun aRestoredEditorAsksTheOpenQuestionAgain() {
        for (color in listOf(BLUE, CUSTOM)) {
            val model = opened(7, withCustomColor(stored(7, "Family", color)))
            model.askAndIdle()

            val restored = opened(7, withCustomColor(stored(7, "Family", color)), endedProcess(model.savedValues()))

            assertEquals(color, color == CUSTOM, restored.state.value.colorDelete?.isUsed)
        }
    }
}
