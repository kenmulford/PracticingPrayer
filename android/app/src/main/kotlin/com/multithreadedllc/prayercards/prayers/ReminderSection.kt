package com.multithreadedllc.prayercards.prayers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.DateField
import com.multithreadedllc.prayercards.PickerField
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TimeField
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.notifications.NotificationsRefusedNote
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle

/**
 * The reminder of the prayer editor: a switch, and while it is on the fields that the repeat uses.
 * [firstDay] is the first day the date picker of a Never reminder offers. It sits in the editor's side
 * padding, which its switch row reaches over. The switch calls [onRemindMeChange], which asks for the
 * permission where one is needed.
 */
@Composable
fun ReminderSection(
    reminder: ReminderValues,
    firstDay: LocalDate,
    enabled: Boolean,
    onChange: (ReminderValues) -> Unit,
    modifier: Modifier = Modifier,
    onRemindMeChange: (Boolean) -> Unit = { onChange(reminder.copy(isOn = it)) },
    areNotificationsRefused: Boolean = false,
    onOpenSettings: () -> Unit = {},
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        RemindMeRow(reminder.isOn, enabled, onChange = onRemindMeChange)
        if (reminder.isOn) {
            ChoiceField(
                label = stringResource(R.string.repeat),
                choices = PrayerFrequency.entries,
                selected = reminder.frequency,
                name = { stringResource(frequencyName(it)) },
                onSelect = { onChange(reminder.copy(frequency = it)) },
                enabled = enabled,
                trailingIcon = { Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null) },
            )
            DayAndTime(reminder, firstDay, enabled, onChange)
        }
        if (areNotificationsRefused) NotificationsRefusedNote(onOpenSettings)
    }
}

@FormFactorPreviews
@Composable
private fun ReminderSectionRefusedPreview() = PreviewPage {
    ReminderSection(
        reminder = ReminderValues(minuteOfDay = 9 * 60),
        firstDay = LocalDate.of(2026, 3, 9),
        enabled = true,
        onChange = {},
        areNotificationsRefused = true,
    )
}

@Composable
private fun RemindMeRow(isOn: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.remind_me)) },
        modifier = Modifier
            .overSidePadding(EditorSidePadding)
            .focusRing(RectangleShape)
            .toggleable(value = isOn, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        leadingContent = { Icon(painterResource(R.drawable.ic_notifications), contentDescription = null) },
        trailingContent = { Switch(checked = isOn, onCheckedChange = null, enabled = enabled) },
    )
}

/** The day or date beside the time, and at large text above it. */
@Composable
private fun DayAndTime(
    reminder: ReminderValues,
    firstDay: LocalDate,
    enabled: Boolean,
    onChange: (ReminderValues) -> Unit,
) {
    val time: @Composable (Modifier) -> Unit = { modifier ->
        TimeField(
            label = stringResource(R.string.time),
            value = reminder.time,
            onTimeChange = { onChange(reminder.copy(minuteOfDay = it.hour * 60 + it.minute)) },
            modifier = modifier,
            enabled = enabled,
        )
    }
    when {
        reminder.frequency == PrayerFrequency.Daily -> time(Modifier)

        isLargeText() -> {
            DayOrDateField(reminder, firstDay, enabled, onChange)
            time(Modifier)
        }

        else -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DayOrDateField(reminder, firstDay, enabled, onChange, Modifier.weight(1f))
            time(Modifier.weight(1f))
        }
    }
}

@Composable
private fun DayOrDateField(
    reminder: ReminderValues,
    firstDay: LocalDate,
    enabled: Boolean,
    onChange: (ReminderValues) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (reminder.frequency) {
        PrayerFrequency.OneTime, PrayerFrequency.Yearly -> DateField(
            label = stringResource(R.string.date),
            value = reminder.date,
            onDateChange = { onChange(reminder.copy(epochDay = it.toEpochDay())) },
            modifier = modifier,
            // A Yearly reminder keeps only the month and the day, so any year will do.
            firstDay = firstDay.takeIf { reminder.frequency == PrayerFrequency.OneTime },
            enabled = enabled,
        )

        PrayerFrequency.Weekly -> {
            val locale = LocalConfiguration.current.locales[0]
            ChoiceField(
                label = stringResource(R.string.day),
                choices = (0..6).toList(),
                selected = reminder.weekday,
                name = { DayOfWeek.SUNDAY.plus(it.toLong()).getDisplayName(TextStyle.FULL_STANDALONE, locale) },
                onSelect = { onChange(reminder.copy(weekday = it)) },
                enabled = enabled,
                modifier = modifier,
            )
        }

        PrayerFrequency.Monthly -> ChoiceField(
            label = stringResource(R.string.day_of_month),
            choices = (1..31).toList(),
            selected = reminder.dayOfMonth,
            name = { "%d".format(it) },
            onSelect = { onChange(reminder.copy(dayOfMonth = it)) },
            enabled = enabled,
            modifier = modifier,
        )

        PrayerFrequency.Daily -> Unit
    }
}

/** One drop-down button that shows [selected] under its label and opens a menu of [choices]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceField(
    label: String,
    choices: List<T>,
    selected: T,
    name: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        // A read-only text field is read as an edit box, so a button shows the value. The anchor is off,
        // because its own click beside the button's would open and close the menu at once.
        PickerField(
            label = label,
            value = name(selected),
            enabled = enabled,
            onClick = { expanded = !expanded },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = false),
            trailingIcon = trailingIcon,
            role = Role.DropdownList,
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            SecureMenuWindow()
            choices.forEach { choice ->
                DropdownMenuItem(
                    modifier = Modifier.focusRing(RectangleShape),
                    text = { Text(name(choice)) },
                    onClick = {
                        expanded = false
                        onSelect(choice)
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

private fun frequencyName(frequency: PrayerFrequency): Int = when (frequency) {
    PrayerFrequency.OneTime -> R.string.never
    PrayerFrequency.Daily -> R.string.daily
    PrayerFrequency.Weekly -> R.string.weekly
    PrayerFrequency.Monthly -> R.string.monthly
    PrayerFrequency.Yearly -> R.string.yearly
}
