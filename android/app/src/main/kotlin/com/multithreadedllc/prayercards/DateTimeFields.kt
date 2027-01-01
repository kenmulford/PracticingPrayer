package com.multithreadedllc.prayercards

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.multithreadedllc.prayercards.confidential.ProtectedSavedState
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.TimeZone

/**
 * A day in the device's date format, chosen in a date picker. The picker refuses days before [firstDay]
 * and after [lastDay], and a [value] outside them stays until another day is chosen.
 */
@Composable
fun DateField(
    label: String,
    value: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    firstDay: LocalDate? = null,
    lastDay: LocalDate? = null,
    enabled: Boolean = true,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    PickerField(
        label = label,
        value = deviceFormatted(value) { context -> formatDay(context, value) },
        enabled = enabled,
        onClick = { picking = true },
        modifier = modifier,
    )
    if (picking) {
        DayPickerDialog(value, firstDay, lastDay, onPick = onDateChange, onDismiss = { picking = false })
    }
}

/**
 * A time in the device's 12 or 24 hour format, chosen on a clock or typed. A caller that shows its own
 * [TimeDialog] passes [onOpen], which a tap calls in place of [onTimeChange]'s dialog.
 */
@Composable
fun TimeField(
    label: String,
    value: LocalTime,
    onTimeChange: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onOpen: (() -> Unit)? = null,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    PickerField(
        label = label,
        value = deviceFormatted(value) { context -> formatTime(context, value) },
        enabled = enabled,
        onClick = onOpen ?: { picking = true },
        modifier = modifier,
    )
    if (picking) {
        TimeDialog(value, onPick = onTimeChange, onDismiss = { picking = false })
    }
}

/** An outlined field that is one button, so it takes no cursor and shows no keyboard. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickerField(
    label: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    val colors = editorFieldColors()
    // Half the small label sits above the outline, as `OutlinedTextField` leaves room for it.
    val labelOverhang = with(LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() / 2 }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = labelOverhang)
            .keepsFocus(label)
            .clickable(
                interactionSource = interactions,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .heightIn(min = OutlinedTextFieldDefaults.MinHeight),
        propagateMinConstraints = true,
    ) {
        OutlinedTextFieldDefaults.DecorationBox(
            value = value,
            innerTextField = {
                Text(
                    value,
                    color = if (enabled) colors.unfocusedTextColor else colors.disabledTextColor,
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            enabled = enabled,
            singleLine = false,
            visualTransformation = VisualTransformation.None,
            // Draws the focused outline and label while the button has the focus.
            interactionSource = interactions,
            label = { Text(label) },
            trailingIcon = trailingIcon,
            colors = colors,
        )
    }
}

/** The formatted text, read again on each resume, because the format can change in Settings. */
@Composable
internal fun deviceFormatted(value: Any, format: (Context) -> String): String {
    val context = LocalContext.current
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose {}
    }
    return remember(value, context, resumes) { format(context) }
}

/** [day] with the fields of [skeleton], in the order of the device's language. */
@Composable
internal fun formattedDay(day: LocalDate, skeleton: String): String = deviceFormatted(day to skeleton) { context ->
    val locale = context.resources.configuration.locales[0]
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(day)
}

private fun formatDay(context: Context, day: LocalDate): String {
    val format = DateFormat.getDateFormat(context)
    format.timeZone = TimeZone.getTimeZone("UTC")
    return format.format(Date(day.toPickerMillis()))
}

private fun formatTime(context: Context, time: LocalTime): String {
    val format = DateFormat.getTimeFormat(context)
    format.timeZone = TimeZone.getTimeZone("UTC")
    return format.format(Date(time.toSecondOfDay() * 1000L))
}

// A date picker counts a day as its midnight in UTC, so the device's zone must not come into it.
internal fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun pickerDay(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
private class DaysAllowed(private val first: LocalDate?, private val last: LocalDate?) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
        val day = pickerDay(utcTimeMillis)
        return (first == null || day >= first) && (last == null || day <= last)
    }

    override fun isSelectableYear(year: Int): Boolean =
        (first == null || year >= first.year) && (last == null || year <= last.year)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPickerDialog(
    day: LocalDate,
    firstDay: LocalDate?,
    lastDay: LocalDate?,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val region = overlayRegion()
    // The picker throws on a chosen day outside its years.
    val years = listOfNotNull(day, firstDay, lastDay).map { it.year }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = day.toPickerMillis(),
        yearRange = minOf(DatePickerDefaults.YearRange.first, years.min())..
            maxOf(DatePickerDefaults.YearRange.last, years.max()),
        selectableDates = DaysAllowed(firstDay, lastDay),
        initialDisplayMode = if (region != null && region.height < DatePickerHeight) {
            DisplayMode.Input
        } else {
            DisplayMode.Picker
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            BoundOverlayWindow()
            TextButton(
                modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin),
                onClick = {
                    state.selectedDateMillis?.let { onPick(pickerDay(it)) }
                    onDismiss()
                },
                enabled = state.selectedDateMillis != null,
                colors = accentTextButtonColors(),
            ) { Text(stringResource(R.string.ok)) }
        },
        // The dialog is 360 dp wide whatever the window is, so a narrower window would cut its sides off.
        modifier = Modifier.graphicsLayer {
            val scale = (size.width / DatePickerWidth.toPx()).coerceAtMost(1f)
            scaleX = scale
            scaleY = scale
        },
        dismissButton = {
            TextButton(onClick = onDismiss, colors = accentTextButtonColors(), modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
                Text(stringResource(R.string.cancel))
            }
        },
    ) {
        val accentText = PracticingPrayerTheme.colors.accentText
        val colors = DatePickerDefaults.colors(
            todayContentColor = accentText,
            currentYearContentColor = accentText,
            dateTextFieldColors = editorFieldColors(),
        )
        ProtectedSavedState { DatePicker(state, Modifier.verticalScroll(rememberScrollState()), colors = colors) }
    }
}

private val DatePickerWidth = 360.dp

// The height of the dialog with its calendar.
private val DatePickerHeight = 568.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeDialog(time: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(time.hour, time.minute, DateFormat.is24HourFormat(LocalContext.current))
    // Read out here, because inside the dialog the window is the dialog's own.
    val windowHeight = overlayRegion()?.height
        ?: with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    var typing by rememberSaveable { mutableStateOf(windowHeight < TimePickerDialogDefaults.MinHeightForTimePicker) }
    val mode = if (typing) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker
    TimePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            BoundOverlayWindow()
            TextButton(
                modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin),
                onClick = {
                    onPick(LocalTime.of(state.hour, state.minute))
                    onDismiss()
                },
                colors = accentTextButtonColors(),
            ) { Text(stringResource(R.string.ok)) }
        },
        title = { TimePickerDialogDefaults.Title(displayMode = mode) },
        modeToggleButton = {
            TimePickerDialogDefaults.DisplayModeToggle(onDisplayModeChange = { typing = !typing }, displayMode = mode)
        },
        dismissButton = {
            TextButton(onClick = onDismiss, colors = accentTextButtonColors(), modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
                Text(stringResource(R.string.cancel))
            }
        },
    ) {
        // Scrolls, so that large text in a short window never pushes the buttons out.
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            ProtectedSavedState { if (typing) TimeInput(state) else TimePicker(state) }
        }
    }
}

@FormFactorPreviews
@Composable
private fun DateTimeFieldsPreview() = PreviewPage {
    DateField("Date", LocalDate.of(2026, 3, 9), onDateChange = {})
    TimeField("Time", LocalTime.of(9, 0), onTimeChange = {})
    DateField("Date", LocalDate.of(2026, 3, 9), onDateChange = {}, enabled = false)
}
