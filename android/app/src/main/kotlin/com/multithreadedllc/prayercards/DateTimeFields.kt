package com.multithreadedllc.prayercards

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.TimePickerLayoutType
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.compose.ui.window.DialogProperties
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
    role: Role = Role.Button,
) {
    val interactions = remember { MutableInteractionSource() }
    val colors = editorFieldColors()
    // `DecorationBox` takes no label position, so a label above the field is drawn here, as Material draws it.
    val isLabelAbove = fieldLabelPosition() is TextFieldLabelPosition.Above
    // Half the small label sits above the outline, as `OutlinedTextField` leaves room for it.
    val labelOverhang = if (isLabelAbove) {
        0.dp
    } else {
        with(LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() / 2 }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = labelOverhang)
            .keepsFocus(label)
            .clickable(
                interactionSource = interactions,
                indication = LocalIndication.current,
                enabled = enabled,
                role = role,
                onClick = onClick,
            ),
    ) {
        if (isLabelAbove) {
            val isFocused by interactions.collectIsFocusedAsState()
            Text(
                label,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
                color = when {
                    !enabled -> colors.disabledLabelColor
                    isFocused -> colors.focusedLabelColor
                    else -> colors.unfocusedLabelColor
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Box(
            modifier = Modifier.fillMaxWidth().heightIn(min = OutlinedTextFieldDefaults.MinHeight),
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
                label = if (isLabelAbove) null else { { Text(label) } },
                trailingIcon = trailingIcon,
                colors = colors,
            )
        }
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

/**
 * The window a picker's dialog opens in, less the system bars, and beside a separating fold less the margin that
 * [BoundOverlayWindow] keeps. Read outside the dialog, because inside it the window is the dialog's own.
 */
@Composable
private fun pickerWindow(): DpSize {
    overlayRegion()?.let { return DpSize(it.width - DialogMargin * 2, it.height - DialogMargin * 2) }
    val size = LocalWindowInfo.current.containerSize
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val direction = LocalLayoutDirection.current
    return with(LocalDensity.current) {
        DpSize(
            (size.width - bars.getLeft(this, direction) - bars.getRight(this, direction)).toDp(),
            (size.height - bars.getTop(this) - bars.getBottom(this)).toDp(),
        )
    }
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
    val window = pickerWindow()
    // The calendar neither scrolls sideways nor shrinks, so where it does not fit the day is typed.
    val showsCalendar = window.width >= DatePickerWidth && window.height >= DatePickerHeight && !isLargeText()
    // The picker throws on a chosen day outside its years.
    val years = listOfNotNull(day, firstDay, lastDay).map { it.year }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = day.toPickerMillis(),
        yearRange = minOf(DatePickerDefaults.YearRange.first, years.min())..
            maxOf(DatePickerDefaults.YearRange.last, years.max()),
        selectableDates = DaysAllowed(firstDay, lastDay),
        initialDisplayMode = if (showsCalendar) DisplayMode.Picker else DisplayMode.Input,
    )
    // A rotation, a fold or a resize can take the room from an open calendar. The chosen day stays.
    SideEffect { if (!showsCalendar) state.displayMode = DisplayMode.Input }
    val accentText = PracticingPrayerTheme.colors.accentText
    val colors = DatePickerDefaults.colors(
        todayContentColor = accentText,
        currentYearContentColor = accentText,
        dateTextFieldColors = editorFieldColors(),
    )
    val confirmButton: @Composable () -> Unit = {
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
    }
    val dismissButton: @Composable () -> Unit = {
        TextButton(onClick = onDismiss, colors = accentTextButtonColors(), modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
            Text(stringResource(R.string.cancel))
        }
    }
    val picker: @Composable () -> Unit = {
        ProtectedSavedState {
            DatePicker(
                state = state,
                modifier = Modifier.verticalScroll(rememberScrollState()),
                colors = colors,
                showModeToggle = showsCalendar,
            )
        }
    }
    if (window.width >= DatePickerWidth) {
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
        ) { picker() }
    } else {
        // `DatePickerDialog` is 360 dp wide whatever the window is, so a narrower one would cut its sides off.
        BasicAlertDialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.padding(horizontal = 8.dp).fillMaxWidth(),
                shape = DatePickerDefaults.shape,
                color = colors.containerColor,
            ) {
                Column {
                    // The weight keeps the buttons in the window while the picker scrolls.
                    Box(Modifier.weight(1f, fill = false)) { picker() }
                    FlowRow(
                        modifier = Modifier.align(Alignment.End).padding(end = 6.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        dismissButton()
                        confirmButton()
                    }
                }
            }
        }
    }
}

private val DatePickerWidth = 360.dp

// The height of the dialog with its calendar.
private val DatePickerHeight = 568.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeDialog(time: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(time.hour, time.minute, DateFormat.is24HourFormat(LocalContext.current))
    val window = pickerWindow()
    val layout = if (window.width > window.height) TimePickerLayoutType.Horizontal else TimePickerLayoutType.Vertical
    val showsClock = clockFits(window, layout)
    var chosenTyping by rememberSaveable { mutableStateOf(false) }
    val typing = chosenTyping || !showsClock
    val mode = if (typing) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker
    val modeToggleButton: @Composable () -> Unit = {
        TimePickerDialogDefaults.DisplayModeToggle(
            onDisplayModeChange = { chosenTyping = !chosenTyping },
            displayMode = mode,
        )
    }
    val colorScheme = MaterialTheme.colorScheme
    val dialogColor = colorScheme.surfaceContainerHigh
    // Material draws both in `surfaceContainerHighest`, which this palette sets to the dialog's color.
    val pickerColors = TimePickerDefaults.colors(
        clockDialColor = colorScheme.surface,
        timeSelectorUnselectedContainerColor = colorScheme.surface,
    )
    // Material's dialog takes the whole window height when its content is wider than tall, as the clock across is.
    val size = if (!typing && layout == TimePickerLayoutType.Horizontal) {
        Modifier.heightIn(max = clockAcrossHeight())
    } else {
        Modifier
    }
    // Material paints this dialog in `surface` with a tint, over whatever container color it is given.
    MaterialTheme(colorScheme = colorScheme.copy(surface = dialogColor, surfaceTint = dialogColor)) {
        TimePickerDialog(
            onDismissRequest = onDismiss,
            modifier = size,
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
            modeToggleButton = modeToggleButton.takeIf { showsClock },
            dismissButton = {
                TextButton(onClick = onDismiss, colors = accentTextButtonColors(), modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) {
            // Scrolls, so that large text in a short window never pushes the buttons out.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                ProtectedSavedState {
                    if (typing) {
                        TimeInput(state, colors = pickerColors)
                    } else {
                        TimePicker(state, colors = pickerColors, layoutType = layout)
                    }
                }
            }
        }
    }
}

/**
 * Whether the clock in [layout], its title and the dialog's buttons all show in [window]. Material draws the
 * clock at fixed sizes and cuts off what does not fit, and gives no way to ask, so these are its sizes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun clockFits(window: DpSize, layout: TimePickerLayoutType): Boolean {
    // The title has 20 dp under it.
    val title = with(LocalDensity.current) { MaterialTheme.typography.labelMedium.lineHeight.toDp() } + 20.dp
    return if (layout == TimePickerLayoutType.Horizontal) {
        // Across, the hour and minute, a gap and the dial.
        window.width >= 216.dp + 36.dp + ClockDial && window.height >= clockAcrossHeight()
    } else {
        // Across, the hour, minute and AM or PM. Down, the dialog's 48 dp of padding, and the hour and minute,
        // the dial and the gaps around it, which are 140 dp more than the dial.
        window.width >= 280.dp && window.height >= 48.dp + title + 140.dp + ClockDial + dialogButtonHeight()
    }
}

/** The height of the dialog with the clock across: 28 dp of padding around the dial and the buttons. */
@Composable
private fun clockAcrossHeight(): Dp = 28.dp + ClockDial + dialogButtonHeight()

/** A button is its label with 8 dp above and below. */
@Composable
private fun dialogButtonHeight(): Dp {
    val label = MaterialTheme.typography.labelLarge.lineHeight
    return maxOf(48.dp, with(LocalDensity.current) { label.toDp() } + 16.dp)
}

private val ClockDial = 256.dp

@FormFactorPreviews
@Composable
private fun DateTimeFieldsPreview() = PreviewPage {
    DateField("Date", LocalDate.of(2026, 3, 9), onDateChange = {})
    TimeField("Time", LocalTime.of(9, 0), onTimeChange = {})
    DateField("Date", LocalDate.of(2026, 3, 9), onDateChange = {}, enabled = false)
}
