package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.BoundOverlayWindow
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.editorFieldColors
import com.multithreadedllc.prayercards.fieldKeys
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

internal val CustomColorSaver = listSaver<CustomColor, Any>(
    save = { listOf(it.hex, it.hue, it.saturation, it.brightness) },
    restore = { CustomColor(it[0] as String, it[1] as Float, it[2] as Float, it[3] as Float) },
)

/**
 * Mixes a color, starting at [startHex]. "OK" gives [onConfirm] the color as `#RRGGBB`. While
 * [isSaving], both buttons are off and the dialog stays. The caller decides whether it shows.
 */
@Composable
internal fun CustomColorDialog(
    startHex: String?,
    isSaving: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var color by rememberSaveable(stateSaver = CustomColorSaver) { mutableStateOf(CustomColor.opening(startHex)) }
    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        confirmButton = {
            BoundOverlayWindow()
            TextButton(
                modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin),
                onClick = { onConfirm(color.shownHex) },
                enabled = color.isValid && !isSaving,
                colors = accentTextButtonColors(),
            ) {
                Text(stringResource(R.string.ok))
            }
        },
        modifier = modifier,
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving, colors = accentTextButtonColors(), modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
                Text(stringResource(R.string.cancel))
            }
        },
        title = { Text(stringResource(R.string.custom)) },
        text = { CustomColorFields(color, onColorChange = { color = it }) },
    )
}

@Composable
private fun CustomColorFields(color: CustomColor, onColorChange: (CustomColor) -> Unit) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ColorPreview(color.shownHex)
        ColorSlider(stringResource(R.string.hue), color.hue, 0f..360f) { onColorChange(color.slid(hue = it)) }
        Text(
            text = stringResource(R.string.shade),
            modifier = Modifier.semantics { heading() },
            color = PracticingPrayerTheme.colors.accentText,
            style = MaterialTheme.typography.titleSmall,
        )
        ColorSlider(stringResource(R.string.saturation), color.saturation, 0f..1f) {
            onColorChange(color.slid(saturation = it))
        }
        ColorSlider(stringResource(R.string.brightness), color.brightness, 0f..1f) {
            onColorChange(color.slid(brightness = it))
        }
        val focusManager = LocalFocusManager.current
        OutlinedTextField(
            value = color.hex,
            onValueChange = { onColorChange(color.typed(it)) },
            modifier = Modifier.fillMaxWidth().keepsFocus(stringResource(R.string.hex)).fieldKeys(onEnter = { focusManager.clearFocus() }),
            label = { Text(stringResource(R.string.hex)) },
            prefix = { Text("#") },
            isError = !color.isValid,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            singleLine = true,
            colors = editorFieldColors(),
        )
    }
}

/** The color as a box, which TalkBack reads by the color's name and announces when the name changes. */
@Composable
private fun ColorPreview(hex: String) {
    val name = spokenName(SwatchLabel(TagEditorModel.colorName(hex)))
    val shape = MaterialTheme.shapes.medium
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(tagColor(hex), shape)
            .border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, shape)
            .semantics {
                contentDescription = name
                liveRegion = LiveRegionMode.Polite
            },
    )
}

@Composable
private fun ColorSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        // The slider carries the name, so TalkBack does not read it twice.
        Text(label, Modifier.clearAndSetSemantics {})
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.semantics { contentDescription = label },
            valueRange = valueRange,
        )
    }
}

@FormFactorPreviews
@Composable
private fun CustomColorDialogPreview() = PracticingPrayerTheme {
    // The page is drawn too, because a preview of a dialog alone has no size to render.
    Surface(Modifier.fillMaxSize()) {
        CustomColorDialog(startHex = "#1F6E8C", isSaving = false, onConfirm = {}, onDismiss = {})
    }
}
