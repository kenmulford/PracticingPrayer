package com.multithreadedllc.prayercards.tags

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.CloseMarker
import com.multithreadedllc.prayercards.confidential.SavedValuesKey
import com.multithreadedllc.prayercards.confidential.provideSavedValues
import com.multithreadedllc.prayercards.confidential.savedValues
import com.multithreadedllc.prayercards.fill
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.UserColorRecord
import com.multithreadedllc.prayercards.prayerkit.tags.TagError
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import com.multithreadedllc.prayercards.trimmed
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TYPED_NAME = "typedName"
private const val OPENED_NAME = "openedName"
private const val CHOSEN_HEX = "chosenHex"
private const val OPENED_HEX = "openedHex"
private const val IS_COLOR_DIALOG_OPEN = "isColorDialogOpen"
private const val DELETING_COLOR_ID = "deletingColorId"
private const val IS_TAG_MOVED = "isTagMoved"

/** The calls of [TagStore] and [UserColorStore] that the editor makes. Each one blocks. */
internal interface TagCalls {
    fun tags(): List<TagSummary>

    fun colors(): List<UserColorRecord>

    fun create(name: String, color: String, now: LocalDateTime)

    fun rename(id: Long, name: String, now: LocalDateTime)

    fun recolor(id: Long, color: String, now: LocalDateTime)

    fun delete(id: Long)

    fun saveColor(hex: String, now: LocalDateTime): UserColorRecord

    fun deleteColor(id: Long, replacementHex: String, now: LocalDateTime)
}

/** [database] is asked for on each call, so that it is first read off the main thread. */
internal class StoreTagCalls(private val database: () -> PrayerDatabase) : TagCalls {
    private val tagStore get() = TagStore(database())

    override fun tags() = tagStore.tags(isSessionUnlocked = false)

    private val colorStore get() = UserColorStore(database())

    override fun colors() = colorStore.colors()

    override fun create(name: String, color: String, now: LocalDateTime) {
        tagStore.createTag(name, color, now)
    }

    override fun rename(id: Long, name: String, now: LocalDateTime) = tagStore.renameTag(id, name, now)

    override fun recolor(id: Long, color: String, now: LocalDateTime) = tagStore.recolorTag(id, color, now)

    override fun delete(id: Long) = tagStore.deleteTag(id)

    override fun saveColor(hex: String, now: LocalDateTime) = colorStore.saveColor(hex, now)

    override fun deleteColor(id: Long, replacementHex: String, now: LocalDateTime) =
        colorStore.deleteColor(id, replacementHex, now)
}

/** A color's spoken name: [base], put into [shade], such as "Dark %1$s", when there is one. */
internal data class ColorName(@StringRes val base: Int, @StringRes val shade: Int? = null)

/** A swatch's spoken name, with its [place] among the [count] swatches that share the name. */
internal data class SwatchLabel(val name: ColorName, val place: Int = 1, val count: Int = 1)

internal sealed interface TagEditorError {
    data class DuplicateName(val name: String) : TagEditorError

    /** A failed read or save. [message] is the error's own, when it has one. */
    data class SaveFailed(val message: String?) : TagEditorError

    data class DeleteFailed(val message: String?) : TagEditorError
}



internal data class TagEditorState(
    val isNew: Boolean,
    val name: String = "",
    /** The stored name when the editor opened, and null until it is read. */
    val openedName: String? = null,
    /** The chosen color, which may be one that no swatch has, or null for none. */
    val selectedHex: String? = null,
    val openedHex: String? = null,
    val swatches: List<TagEditorModel.Swatch> = emptyList(),
    val isSystem: Boolean = false,
    val isRead: Boolean = false,
    val hasReadFailed: Boolean = false,
    val isSaving: Boolean = false,
    val isDeleting: Boolean = false,
    val isColorDialogOpen: Boolean = false,
    /** The color delete that awaits an answer. */
    val colorDelete: ColorDelete? = null,
    val isSavingColor: Boolean = false,
    val isDeletingColor: Boolean = false,
    val isClosed: Boolean = false,
    val error: TagEditorError? = null,
) {
    /** The chosen color while no swatch has it, which only the Custom control can show. */
    val offChoiceHex: String?
        get() = selectedHex?.takeIf { hex ->
            hsvOf(hex) != null && swatches.none { it.hex.equals(hex, ignoreCase = true) }
        }

    val isLoading: Boolean get() = !isRead && !hasReadFailed

    /** A new tag needs nothing stored, so its fields stay usable when the read fails. */
    val hasFields: Boolean get() = isRead || (isNew && hasReadFailed)

    val isBusy: Boolean get() = isSaving || isDeleting || isSavingColor || isDeletingColor

    val isChanged: Boolean get() = openedName != null && (name != openedName || selectedHex != openedHex)

    val canDelete: Boolean get() = !isNew && !isSystem && isRead

    val canSave: Boolean
        get() = when {
            !hasFields || isBusy -> false
            isSystem -> true
            else -> name.trimmed().isNotEmpty() && (!isNew || selectedHex != null)
        }
}

/** A custom color that "Delete Color" was chosen on. [isUsed] when a stored tag has its color. */
internal data class ColorDelete(val swatch: TagEditorModel.Swatch, val isUsed: Boolean)

/** The editor of one tag, or of a new one when [tagId] is null. */
internal class TagEditorModel(
    private val tagId: Long?,
    private val savedState: SavedStateHandle,
    private val calls: TagCalls,
    private val ioDispatcher: CoroutineDispatcher,
    private val announce: (messageId: Int) -> Unit,
) : ViewModel() {
    data class Swatch(val id: Long, val hex: String, val isDefault: Boolean)

    private val saved = savedState.savedValues()

    /** The ended process saved only that this editor closes. */
    private val wasClosed = saved == CloseMarker

    private var deletingColorId = saved?.get(DELETING_COLOR_ID) as Long?

    /** A color delete moved the stored tag, so a save writes its color even when it is the opened one. */
    private var isTagMoved = saved?.get(IS_TAG_MOVED) == true

    private val mutableState = MutableStateFlow(entry())
    val state: StateFlow<TagEditorState> = mutableState.asStateFlow()

    /** What the name field shows, which reports to [changeName]. */
    val nameField = TextFieldState(mutableState.value.name)

    private var isReadStarted = false

    init {
        if (wasClosed) savedState.remove<Any>(SavedValuesKey)
        savedState.provideSavedValues(::savedValues)
    }

    /** Reads the swatches and the stored tag, once. */
    fun load() {
        if (isReadStarted || wasClosed) return
        isReadStarted = true
        viewModelScope.launch {
            try {
                val (colors, tag) = withContext(ioDispatcher) {
                    calls.colors() to tagId?.let { id -> calls.tags().firstOrNull { it.tag.id == id }?.tag }
                }
                if (tagId != null && tag == null) {
                    mutableState.update { it.copy(isClosed = true) }
                } else {
                    open(tag, colors.map(::swatch))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val failure = TagEditorError.SaveFailed(error.localizedMessage)
                mutableState.update { it.copy(hasReadFailed = true, error = failure) }
            }
        }
    }

    // What an ended process saved wins, so that a restored editor does not load over its edits.
    private fun open(tag: PrayerTagRecord?, swatches: List<Swatch>) {
        if (tag != null && mutableState.value.openedName == null) {
            val chosen = swatches.firstOrNull { it.hex.equals(tag.color, ignoreCase = true) }?.hex ?: tag.color
            nameField.fill(tag.name)
            mutableState.update {
                it.copy(name = tag.name, openedName = tag.name, selectedHex = chosen, openedHex = chosen)
            }
        }
        mutableState.update { it.copy(swatches = swatches, isSystem = tag?.isSystem == true, isRead = true) }
        // A question that was open when the process ended is asked again.
        deletingColorId?.let { id ->
            val swatch = swatches.firstOrNull { it.id == id }
            if (swatch == null) dismissColorDelete() else readColorUse(swatch)
        }
    }

    private fun entry(): TagEditorState {
        val isNew = tagId == null
        val firstColor = UserColorStore.defaultPaletteHexValues[0]
        return TagEditorState(
            isNew = isNew,
            name = saved?.get(TYPED_NAME) as String? ?: "",
            openedName = if (isNew) "" else saved?.get(OPENED_NAME) as String?,
            // A saved null is a choice of no color, which the default must not replace.
            selectedHex = if (saved?.containsKey(CHOSEN_HEX) == true) {
                saved[CHOSEN_HEX] as String?
            } else {
                firstColor.takeIf { isNew }
            },
            openedHex = if (isNew) firstColor else saved?.get(OPENED_HEX) as String?,
            isColorDialogOpen = saved?.get(IS_COLOR_DIALOG_OPEN) == true,
            isClosed = wasClosed,
        )
    }

    /** What the saved state holds when the system asks for it. No tag is protected. */
    internal fun savedValues(): Map<String, Any?> {
        val current = mutableState.value
        if (current.isSaving || current.isDeleting || current.isClosed) return CloseMarker
        return mapOf(
            TYPED_NAME to current.name,
            OPENED_NAME to current.openedName,
            CHOSEN_HEX to current.selectedHex,
            OPENED_HEX to current.openedHex,
            IS_COLOR_DIALOG_OPEN to current.isColorDialogOpen,
            DELETING_COLOR_ID to deletingColorId,
            IS_TAG_MOVED to isTagMoved,
        )
    }

    fun changeName(name: String) = mutableState.update { it.copy(name = name) }

    fun select(hex: String) = mutableState.update { it.copy(selectedHex = hex) }

    fun save() {
        val current = mutableState.value
        if (!current.canSave) return
        mutableState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            // A save that has started finishes when the editor closes while it runs.
            withContext(NonCancellable) {
                try {
                    withContext(ioDispatcher) { write(current) }
                    announce(R.string.tag_saved)
                    // `isSaving` stays on, so that nothing is written again before the editor goes.
                    mutableState.update { it.copy(isClosed = true) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: TagError.DuplicateName) {
                    fail(TagEditorError.DuplicateName(current.name.trimmed()))
                } catch (error: Exception) {
                    fail(TagEditorError.SaveFailed(error.localizedMessage))
                }
            }
        }
    }

    fun delete() {
        val id = tagId ?: return
        val current = mutableState.value
        if (!current.canDelete || current.isBusy) return
        mutableState.update { it.copy(isDeleting = true) }
        viewModelScope.launch {
            withContext(NonCancellable) {
                try {
                    withContext(ioDispatcher) { calls.delete(id) }
                    announce(R.string.tag_deleted)
                    mutableState.update { it.copy(isClosed = true) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    fail(TagEditorError.DeleteFailed(error.localizedMessage))
                }
            }
        }
    }

    fun openColorDialog() {
        val current = mutableState.value
        if (current.isRead && !current.isBusy) showColorDialog(true)
    }

    fun dismissColorDialog() {
        if (!mutableState.value.isSavingColor) showColorDialog(false)
    }

    /** Saves [hex] as a swatch, unless one has that color, and chooses the swatch. */
    fun addCustomColor(hex: String) {
        val current = mutableState.value
        if (!current.isColorDialogOpen || current.isBusy) return
        mutableState.update { it.copy(isSavingColor = true) }
        writeColor {
            val (saved, swatches) = withContext(ioDispatcher) {
                val saved = swatch(calls.saveColor(hex, LocalDateTime.now()))
                saved to swatchesAfterWrite(current.swatches.filterNot { it.id == saved.id } + saved)
            }
            select(saved.hex)
            showColorDialog(false)
            mutableState.update { it.copy(swatches = swatches, isSavingColor = false) }
        }
    }

    /** "Delete Color" on [swatch]. The stored tags are read first, which tells which question to ask. */
    fun askToDeleteColor(swatch: Swatch) {
        if (swatch.isDefault || mutableState.value.isBusy || deletingColorId != null) return
        deletingColorId = swatch.id
        readColorUse(swatch)
    }

    fun dismissColorDelete() {
        deletingColorId = null
        mutableState.update { it.copy(colorDelete = null) }
    }

    /** Deletes the color of the open question and gives each tag that had it [replacementHex]. */
    fun deleteColor(replacementHex: String) {
        val current = mutableState.value
        val deleted = current.colorDelete?.swatch ?: return
        if (current.isBusy) return
        dismissColorDelete()
        mutableState.update { it.copy(isDeletingColor = true) }
        writeColor {
            val swatches = withContext(ioDispatcher) {
                calls.deleteColor(deleted.id, replacementHex, LocalDateTime.now())
                swatchesAfterWrite(current.swatches - deleted)
            }
            // The stored tag moved too, so a later save writes its color even when it is the opened one.
            if (deleted.hex.equals(mutableState.value.openedHex, ignoreCase = true)) isTagMoved = true
            if (deleted.hex.equals(mutableState.value.selectedHex, ignoreCase = true)) {
                val replacement = swatches.firstOrNull { it.hex.equals(replacementHex, ignoreCase = true) }
                select(replacement?.hex ?: replacementHex)
            }
            mutableState.update { it.copy(swatches = swatches, isDeletingColor = false) }
        }
    }

    fun dismissError() {
        mutableState.update { it.copy(error = null) }
    }

    private fun write(edited: TagEditorState) {
        val now = LocalDateTime.now()
        val name = edited.name.trimmed()
        val color = edited.selectedHex
        if (tagId == null) {
            calls.create(name, checkNotNull(color), now)
            return
        }
        if (!edited.isSystem && name != edited.openedName) calls.rename(tagId, name, now)
        if (color != null && (color != edited.openedHex || isTagMoved)) calls.recolor(tagId, color, now)
    }

    private fun showColorDialog(isOpen: Boolean) = mutableState.update { it.copy(isColorDialogOpen = isOpen) }

    private fun readColorUse(swatch: Swatch) {
        viewModelScope.launch {
            try {
                val isUsed = withContext(ioDispatcher) { tagsUsing(swatch) > 0 }
                mutableState.update { it.copy(colorDelete = ColorDelete(swatch, isUsed)) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // An unread color is never taken for an unused one.
                dismissColorDelete()
                mutableState.update { it.copy(error = TagEditorError.SaveFailed(error.localizedMessage)) }
            }
        }
    }

    private fun tagsUsing(swatch: Swatch): Int =
        calls.tags().count { it.tag.color.equals(swatch.hex, ignoreCase = true) }

    // A color write that has started finishes when the editor closes while it runs.
    private fun writeColor(write: suspend () -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                try {
                    write()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    fail(TagEditorError.SaveFailed(error.localizedMessage))
                }
            }
        }
    }

    // A failed read after a write that worked must not report the write as failed.
    private fun swatchesAfterWrite(expected: List<Swatch>): List<Swatch> =
        runCatching { calls.colors().map(::swatch) }.getOrDefault(expected)

    private fun swatch(color: UserColorRecord) = Swatch(color.id, color.hexValue, color.isDefault)

    private fun fail(error: TagEditorError) {
        mutableState.update {
            it.copy(
                isSaving = false,
                isDeleting = false,
                isSavingColor = false,
                isDeletingColor = false,
                error = error,
            )
        }
    }

    companion object {
        // In the order of `UserColorStore.defaultPaletteHexValues`.
        private val defaultNames = listOf(
            R.string.red, R.string.orange, R.string.brown, R.string.teal,
            R.string.blue, R.string.purple, R.string.pink, R.string.gray,
        )

        fun colorName(hex: String): ColorName {
            val index = UserColorStore.defaultPaletteHexValues.indexOfFirst { it.equals(hex, ignoreCase = true) }
            return if (index >= 0) ColorName(defaultNames[index]) else approximateName(hex)
        }

        fun label(swatch: Swatch, swatches: List<Swatch>): SwatchLabel {
            val name = colorName(swatch.hex)
            val shared = swatches.filter { colorName(it.hex) == name }
            val index = shared.indexOf(swatch)
            return if (shared.size > 1 && index >= 0) SwatchLabel(name, index + 1, shared.size) else SwatchLabel(name)
        }

        // The thresholds of the iOS app, so that both speak a custom color by the same name.
        private fun approximateName(hex: String): ColorName {
            val (hue, saturation, value) = hsvOf(hex) ?: return ColorName(R.string.custom)
            if (value < 0.15) return ColorName(R.string.black)
            if (saturation < 0.10) {
                return ColorName(
                    when {
                        value > 0.85 -> R.string.white
                        value > 0.5 -> R.string.light_gray
                        else -> R.string.dark_gray
                    },
                )
            }
            val base = when {
                hue < 15 -> R.string.red
                hue < 40 -> R.string.orange
                hue < 70 -> R.string.yellow
                hue < 160 -> R.string.green
                hue < 195 -> R.string.teal
                hue < 250 -> R.string.blue
                hue < 290 -> R.string.purple
                hue < 330 -> R.string.pink
                else -> R.string.red
            }
            val shade = when {
                value < 0.4 -> R.string.color_dark
                saturation < 0.25 && value > 0.8 -> R.string.color_pastel
                saturation < 0.5 -> R.string.color_light
                else -> null
            }
            return ColorName(base, shade)
        }
    }
}
