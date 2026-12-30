package com.multithreadedllc.prayercards.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.TimeField
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.collections.rememberAnnouncer
import com.multithreadedllc.prayercards.notifications.NotificationAuthorization
import com.multithreadedllc.prayercards.notifications.NotificationsRefusedNote
import com.multithreadedllc.prayercards.notifications.openNotificationSettings
import com.multithreadedllc.prayercards.notifications.rememberNotificationRequest
import com.multithreadedllc.prayercards.notifications.rememberNotificationStatus
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalTime

/** Registers App Settings apart from the other screens, so that a UI test can show it over its own settings. */
internal fun EntryProviderScope<NavKey>.appSettingsEntry(
    preferences: AppPreferences,
    navigator: Navigator,
    notifications: NotificationAuthorization,
    rebuildReminders: () -> Unit,
    turnNotificationsOff: (clearShown: () -> Unit) -> Unit,
) {
    entry<SettingsRoute.AppSettings> { key ->
        AppSettingsView(
            preferences,
            notifications,
            onNavigateUp = { navigator.goBack(key) },
            rebuildReminders = rebuildReminders,
            turnNotificationsOff = turnNotificationsOff,
        )
    }
}

/** The counts that minus and plus store. 1.7.2 set no upper limit, so a stored count can exceed it. */
private val OverdueDayCounts = 1..365

internal fun steppedDays(days: Int, step: Int): Int = (days + step).coerceIn(OverdueDayCounts)

/** The stored hour and minute as one time. A number that no clock has reads as the nearest one it has. */
internal var AppPreferences.defaultReminderTime: LocalTime
    get() = LocalTime.of(defaultNotifyHour.coerceIn(0, 23), defaultNotifyMinute.coerceIn(0, 59))
    set(value) {
        defaultNotifyHour = value.hour
        defaultNotifyMinute = value.minute
    }

internal data class AppSettings(
    val allowNotifications: Boolean,
    val reminderTime: LocalTime,
    val overdueDays: Int,
    val landscapeMode: Boolean,
)

internal fun AppPreferences.appSettings() =
    AppSettings(allowNotifications, defaultReminderTime, overdueDayThreshold, prayerTimeLandscape)

internal data class AppSettingsActions(
    val onNavigateUp: () -> Unit = {},
    val onAllowNotifications: (Boolean) -> Unit = {},
    val onReminderTime: (LocalTime) -> Unit = {},
    val onStepDays: (Int) -> Unit = {},
    val onLandscapeMode: (Boolean) -> Unit = {},
    val onOpenSettings: () -> Unit = {},
)

/**
 * Turns Allow Notifications on. It is true when the system's dialog has to answer first, and then nothing
 * is stored yet.
 */
internal fun notificationsTurnedOn(
    status: NotificationPermissionStatus,
    preferences: AppPreferences,
    rebuild: () -> Unit,
    announce: (Int) -> Unit,
): Boolean {
    if (status == NotificationPermissionStatus.NotDetermined) return true
    val granted = status == NotificationPermissionStatus.Authorized
    notificationsAnswered(granted, status, isOn = true, preferences, rebuild, announce)
    return false
}

/** Android's answer to the switch, which counts only while the switch is still on. */
internal fun notificationsAnswered(
    granted: Boolean,
    status: NotificationPermissionStatus,
    isOn: Boolean,
    preferences: AppPreferences,
    rebuild: () -> Unit,
    announce: (Int) -> Unit,
) {
    if (!isOn) return
    preferences.allowNotifications = granted
    if (granted) {
        rebuild()
    } else if (status == NotificationPermissionStatus.Denied) {
        announce(R.string.notifications_turned_off)
    }
}

/**
 * [rebuildReminders] runs once Allow Notifications is stored on. [turnNotificationsOff] stores it off and
 * calls what it is given to take down the shown notifications.
 */
@Composable
internal fun AppSettingsView(
    preferences: AppPreferences,
    notifications: NotificationAuthorization,
    onNavigateUp: () -> Unit,
    rebuildReminders: () -> Unit,
    turnNotificationsOff: (clearShown: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Not saved, so that a page built again shows what is stored by then.
    var settings by remember(preferences) { mutableStateOf(preferences.appSettings()) }
    // Saved, because the dialog's answer can reach a page built again.
    var isAsking by rememberSaveable { mutableStateOf(false) }
    val status = rememberNotificationStatus(notifications)
    val announce = rememberAnnouncer()
    val context = LocalContext.current
    val request = rememberNotificationRequest(notifications) { granted ->
        notificationsAnswered(granted, status.refresh(), isAsking, preferences, rebuildReminders, announce)
        isAsking = false
        settings = preferences.appSettings()
    }

    // One key for each change, so that no tap rewrites a value that the person did not touch.
    fun store(write: AppPreferences.() -> Unit) {
        preferences.write()
        settings = preferences.appSettings()
    }

    AppSettingsContent(
        settings = if (isAsking) settings.copy(allowNotifications = true) else settings,
        actions = AppSettingsActions(
            onNavigateUp = onNavigateUp,
            onAllowNotifications = { isOn ->
                if (!isOn) {
                    isAsking = false
                    // The application's, because the removal can outlive the activity.
                    val app = context.applicationContext
                    turnNotificationsOff { NotificationManagerCompat.from(app).cancelAll() }
                } else if (notificationsTurnedOn(status.refresh(), preferences, rebuildReminders, announce)) {
                    isAsking = true
                    request()
                }
                settings = preferences.appSettings()
            },
            onReminderTime = { time -> store { defaultReminderTime = time } },
            onStepDays = { step -> store { overdueDayThreshold = steppedDays(overdueDayThreshold, step) } },
            onLandscapeMode = { isOn -> store { prayerTimeLandscape = isOn } },
            onOpenSettings = { openNotificationSettings(context) },
        ),
        showPrayerTime = isPhoneSized(),
        isRefused = !isAsking && status.current == NotificationPermissionStatus.Denied,
        modifier = modifier,
    )
}

// Landscape Mode is offered to the windows that the app otherwise holds in portrait.
@Composable
private fun isPhoneSized(): Boolean = LocalConfiguration.current.smallestScreenWidthDp < 600

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSettingsContent(
    settings: AppSettings,
    actions: AppSettingsActions,
    showPrayerTime: Boolean,
    modifier: Modifier = Modifier,
    isRefused: Boolean = false,
) {
    Scaffold(
        modifier = modifier,
        snackbarHost = { AppSnackbarHost() },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_settings)) },
                navigationIcon = {
                    IconButton(onClick = actions.onNavigateUp) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.navigate_up),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .indexCardWidth(),
        ) {
            GroupHeading(R.string.notifications)
            SwitchRow(R.string.allow_notifications, settings.allowNotifications, actions.onAllowNotifications)
            if (settings.allowNotifications) {
                TimeField(
                    label = stringResource(R.string.default_reminder_time),
                    value = settings.reminderTime,
                    onTimeChange = actions.onReminderTime,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (isRefused) {
                NotificationsRefusedNote(
                    onOpenSettings = actions.onOpenSettings,
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 8.dp),
                )
            } else if (settings.allowNotifications) {
                Note(R.string.default_reminder_time_note)
            }
            GroupHeading(R.string.been_a_while)
            DaysStepper(settings.overdueDays, actions.onStepDays)
            Note(R.string.been_a_while_days_note)
            if (showPrayerTime) {
                GroupHeading(R.string.prayer_time)
                SwitchRow(R.string.landscape_mode, settings.landscapeMode, actions.onLandscapeMode)
                Note(R.string.landscape_mode_description)
            }
        }
    }
}

@Composable
private fun GroupHeading(@StringRes title: Int) {
    Text(
        text = stringResource(title),
        modifier = Modifier
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp)
            .semantics { heading() },
        color = PracticingPrayerTheme.colors.accentText,
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun Note(@StringRes text: Int) {
    Text(
        text = stringResource(text),
        modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun SwitchRow(@StringRes label: Int, isOn: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        modifier = Modifier.toggleable(value = isOn, role = Role.Switch, onValueChange = onChange),
        trailingContent = { Switch(checked = isOn, onCheckedChange = null) },
    )
}

/** The days after which a prayer is listed as not prayed for a while, changed one at a time. */
@Composable
private fun DaysStepper(days: Int, onStep: (Int) -> Unit) {
    ListItem(
        headlineContent = {
            Text(
                text = pluralStringResource(R.plurals.been_a_while_after_days, days, days),
                // Spoken after each tap, which leaves TalkBack's focus on the button.
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        },
        trailingContent = {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepButton(
                        icon = R.drawable.ic_remove,
                        description = R.string.fewer_days,
                        enabled = days > OverdueDayCounts.first,
                        onClick = { onStep(-1) },
                    )
                    VerticalDivider(
                        modifier = Modifier.height(24.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                    )
                    StepButton(
                        icon = R.drawable.ic_add,
                        description = R.string.more_days,
                        enabled = days < OverdueDayCounts.last,
                        onClick = { onStep(1) },
                    )
                }
            }
        },
    )
}

@Composable
private fun StepButton(
    @DrawableRes icon: Int,
    @StringRes description: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp), enabled = enabled) {
        Icon(painterResource(icon), contentDescription = stringResource(description))
    }
}

@Composable
private fun AppSettingsPreview(allowNotifications: Boolean, overdueDays: Int, isRefused: Boolean = false) {
    PracticingPrayerTheme {
        AppSettingsContent(
            settings = AppSettings(allowNotifications, LocalTime.of(9, 0), overdueDays, landscapeMode = true),
            actions = AppSettingsActions(),
            showPrayerTime = isPhoneSized(),
            isRefused = isRefused,
        )
    }
}

@FormFactorPreviews
@Composable
private fun AppSettingsRefusedPreview() =
    AppSettingsPreview(allowNotifications = false, overdueDays = 30, isRefused = true)

@FormFactorPreviews
@Composable
private fun AppSettingsDefaultPreview() = AppSettingsPreview(allowNotifications = true, overdueDays = 30)

@FormFactorPreviews
@Composable
private fun AppSettingsOneDayPreview() = AppSettingsPreview(allowNotifications = true, overdueDays = 1)

@FormFactorPreviews
@Composable
private fun AppSettingsNotificationsOffPreview() = AppSettingsPreview(allowNotifications = false, overdueDays = 365)
