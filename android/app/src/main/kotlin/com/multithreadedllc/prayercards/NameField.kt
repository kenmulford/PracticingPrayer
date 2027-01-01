package com.multithreadedllc.prayercards

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import java.text.Normalizer
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A field for a name, which wraps onto more lines but stays one line of text. Pass [ImeAction.Done] as
 * [imeAction] when no field follows. A stored name is left as it is until the person edits it.
 * [supportingText] stands under the field, which TalkBack speaks it with.
 */
@Composable
fun NameField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    imeAction: ImeAction = ImeAction.Next,
    labelPosition: TextFieldLabelPosition = TextFieldLabelPosition.Attached(),
    focusName: String = label,
    supportingText: String? = null,
) {
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val runAction: () -> Unit = {
        if (imeAction == ImeAction.Done) focus.clearFocus() else focus.moveFocus(FocusDirection.Next)
    }
    OutlinedTextField(
        state = state,
        modifier = modifier
            .fillMaxWidth()
            .keepsFocus(focusName)
            .boxAboveKeyboard()
            // A field of more than one line takes Enter and Tab as text.
            // Enter acts on release, so that the next control never sees the other half of the press.
            .fieldKeys(onEnter = runAction),
        enabled = enabled,
        labelPosition = labelPosition,
        label = { Text(label) },
        supportingText = supportingText?.let { { Text(it) } },
        inputTransformation = InputTransformation {
            val edit = lineBreakEdit(originalText, asCharSequence()) ?: return@InputTransformation
            if (edit.replacement == null) revertAllChanges() else replace(edit.start, edit.end, edit.replacement)
            // Focus moves after the edit is applied, not in the middle of it.
            if (edit.runsAction) scope.launch { runAction() }
        },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = imeAction),
        onKeyboardAction = { runAction() },
        lineLimits = TextFieldLineLimits.MultiLine(),
        // A disabled field's note is still there to be read, and the disabled color is too faint for that.
        colors = editorFieldColors().copy(disabledSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant),
    )
}

/**
 * Keeps all of a focused text field's box above the keyboard. The field alone keeps only its text there, which
 * leaves the lower edge of its box under the keyboard. The box must be no taller than the space above the
 * keyboard, because bringing a taller one into view can push the cursor out of it. A caller whose space can be
 * that low gives its height as [room], in pixels.
 */
internal fun Modifier.boxAboveKeyboard(room: () -> Int = { Int.MAX_VALUE }): Modifier = composed {
    val inView = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var height by remember { mutableIntStateOf(0) }
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        snapshotFlow { Triple(keyboard.getBottom(density), height, room()) }.collectLatest {
            // The new size is not laid out until the next frame.
            withFrameNanos {}
            if (height <= room()) inView.bringIntoView()
        }
    }
    Modifier
        .bringIntoViewRequester(inView)
        .onSizeChanged { height = it.height }
        .onFocusChanged { focused = it.hasFocus }
}

/** The title, which takes the cursor of a new item when it opens and after each of [clearings]. */
@Composable
internal fun TitleField(
    title: TextFieldState,
    takesCursor: Boolean,
    clearings: Int,
    imeAction: ImeAction = ImeAction.Next,
    labelPosition: TextFieldLabelPosition = TextFieldLabelPosition.Attached(),
) {
    val focus = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    // Saved, so that a rotation does not pull the cursor back from another field.
    var focusedAt by rememberSaveable { mutableIntStateOf(-1) }
    if (takesCursor) {
        LaunchedEffect(clearings) {
            if (focusedAt == clearings) return@LaunchedEffect
            // A dialog that just opened has no focus, and a keyboard asked for before it has one never shows.
            snapshotFlow { window.isWindowFocused }.first { it }
            focus.requestFocus()
            focusedAt = clearings
        }
    }
    NameField(
        state = title,
        label = stringResource(R.string.title),
        modifier = Modifier.focusRequester(focus),
        imeAction = imeAction,
        labelPosition = labelPosition,
    )
}

/** Puts [text] in the field with no undo history, because undo must not bring back what was there before. */
@OptIn(ExperimentalFoundationApi::class)
internal fun TextFieldState.fill(text: String) {
    setTextAndPlaceCursorAtEnd(text)
    undoState.clearHistory()
}

/** As [fill], with no text. */
@OptIn(ExperimentalFoundationApi::class)
internal fun TextFieldState.empty() {
    clearText()
    undoState.clearHistory()
}

/** Without the Unicode white space at either end. */
internal fun String.trimmed(): String = trim { it.isUnicodeWhitespace() }

/** In one Unicode form, so that an accented letter typed and stored in different forms still match. */
internal fun composed(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)

/** The outlined field's own colors, with a focused label in the "Accent as text" color. */
@Composable
internal fun editorFieldColors(): TextFieldColors =
    OutlinedTextFieldDefaults.colors(focusedLabelColor = PracticingPrayerTheme.colors.accentText)

/**
 * How to keep an edit one line: [replacement] goes over [start] until [end] of the new text, and a null
 * one undoes the whole edit, which brings back any text the break replaced.
 */
internal data class LineBreakEdit(
    val start: Int,
    val end: Int,
    val replacement: String?,
    val runsAction: Boolean,
)

// What Swift's `isNewline` counts, so both apps keep the same names.
private const val LINE_BREAKS = "\n\u000B\u000C\r\u0085\u2028\u2029"

private val lineBreakRuns = Regex("[$LINE_BREAKS]+")

/**
 * Looks only at what changed from [old] to [new], so a stored line break is never touched. Null when no
 * line break was added. A break that is the last character added is a Return, which a keyboard can send
 * with the correction it applied.
 */
internal fun lineBreakEdit(old: CharSequence, new: CharSequence): LineBreakEdit? {
    val start = old.commonPrefixWith(new).length
    var kept = 0
    while (kept < minOf(old.length, new.length) - start && old[old.length - 1 - kept] == new[new.length - 1 - kept]) {
        kept++
    }
    val end = new.length - kept
    val added = new.substring(start, end)
    val first = added.indexOfFirst { it in LINE_BREAKS }
    if (first < 0) return null

    val fromBreak = added.substring(first)
    val isReturn = fromBreak.length == 1 || fromBreak == "\r\n"
    return when {
        !isReturn -> LineBreakEdit(start, end, added.replace(lineBreakRuns, " "), runsAction = false)
        first == 0 -> LineBreakEdit(start, end, replacement = null, runsAction = true)
        else -> LineBreakEdit(start, end, added.substring(0, first), runsAction = true)
    }
}

@FormFactorPreviews
@Composable
private fun NameFieldPreview() = PreviewPage {
    NameField(rememberTextFieldState(), "Name")
    NameField(
        state = rememberTextFieldState("Unreached people groups of the world and the teams that serve among them"),
        label = "Name",
        imeAction = ImeAction.Done,
    )
}
