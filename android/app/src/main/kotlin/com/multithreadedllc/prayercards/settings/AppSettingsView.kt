package com.multithreadedllc.prayercards.settings

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PageScaffold
import com.multithreadedllc.prayercards.NamesPane
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.TimeDialog
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.backup.GroupHeading
import com.multithreadedllc.prayercards.backup.GroupNote
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.detailPaneMetadata
import com.multithreadedllc.prayercards.deviceFormatted
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.formatTime
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.notifications.NotificationAuthorization
import com.multithreadedllc.prayercards.notifications.NotificationsRefusedNote
import com.multithreadedllc.prayercards.notifications.openNotificationSettings
import com.multithreadedllc.prayercards.notifications.rememberNotificationRequest
import com.multithreadedllc.prayercards.notifications.rememberNotificationStatus
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import com.multithreadedllc.prayercards.prayertime.OrientationPolicy
import com.multithreadedllc.prayercards.prayertime.displaySmallestWidthDp
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Registers App Settings apart from the other screens, so that a UI test can show it over its own settings. */
internal fun EntryProviderScope<NavKey>.appSettingsEntry(
    preferences: AppPreferences,
    navigator: Navigator,
    notifications: NotificationAuthorization,
    rebuildReminders: () -> Unit,
    turnNotificationsOff: (clearShown: () -> Unit) -> Unit,
    displayWidthDp: (Activity) -> Int = ::displaySmallestWidthDp,
    held: AppSettingsHeld? = null,
) {
    entry<SettingsRoute.AppSettings>(metadata = detailPaneMetadata(AppTab.Settings)) { key ->
        AppSettingsView(
            preferences,
            notifications,
            onNavigateUp = { navigator.goBack(key) },
            rebuildReminders = rebuildReminders,
            turnNotificationsOff = turnNotificationsOff,
            displayWidthDp = displayWidthDp,
            held = held,
            showsNavigateUp = !isInTwoPanes(),
        )
    }
}

/**
 * What App Settings keeps above its page, so that the page beside the list and the one a row opened are the
 * same to the person: its scroll position, an open time picker and the notification request.
 */
@Stable
internal class AppSettingsHeld(
    val scroll: ScrollState,
    private val scope: CoroutineScope,
    pickingTime: MutableState<Boolean>,
    asking: MutableState<Boolean>,
) {
    var isPickingTime by pickingTime
    var isAsking by asking

    /** Rises as the time picker or the permission request writes, so that the page reads what is stored. */
    var writes by mutableIntStateOf(0)
        private set

    /** Launches the permission request, which [AppSettingsPresentation] sets. */
    var request: () -> Unit = {}

    /** Sends a message as the page on screen does, so that it shows in that page's pane. The page sets it. */
    var announce: ((Int) -> Unit)? = null

    fun wrote() {
        writes++
    }

    fun showFromTop() {
        scope.launch { scroll.scrollTo(0) }
    }
}

@Composable
internal fun rememberAppSettingsHeld(): AppSettingsHeld {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val pickingTime = rememberSaveable { mutableStateOf(false) }
    // Saved, because the dialog's answer can reach an app built again.
    val asking = rememberSaveable { mutableStateOf(false) }
    return remember(scroll, scope, pickingTime, asking) { AppSettingsHeld(scroll, scope, pickingTime, asking) }
}

/** The permission request and the time picker of App Settings, for a caller to place where its pages change. */
@Composable
internal fun AppSettingsPresentation(
    held: AppSettingsHeld,
    preferences: AppPreferences,
    notifications: NotificationAuthorization,
    rebuildReminders: () -> Unit,
) {
    val status = rememberNotificationStatus(notifications)
    val announce = rememberRefusalAnnouncer()
    val request = rememberNotificationRequest(notifications) { granted ->
        val say = held.announce ?: announce
        notificationsAnswered(granted, status.refresh(), held.isAsking, preferences, rebuildReminders, say)
        held.isAsking = false
        held.wrote()
    }
    SideEffect { held.request = request }
    if (held.isPickingTime) {
        TimeDialog(
            preferences.defaultReminderTime,
            onPick = {
                preferences.defaultReminderTime = it
                held.wrote()
            },
            onDismiss = { held.isPickingTime = false },
        )
    }
}

/**
 * Says a message at once and shows it in a snackbar. The snackbar's words are hidden from TalkBack, which
 * would read them a second time.
 */
@Composable
private fun rememberRefusalAnnouncer(): (Int) -> Unit {
    val context = LocalContext.current.applicationContext
    val snackbar = LocalAppSnackbar.current
    return remember(context, snackbar) {
        { message ->
            snackbar.showAndSpeak(context.getString(message))
        }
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
    val onPickReminderTime: () -> Unit = {},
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
 * calls what it is given to take down the shown notifications. A test passes its own [displayWidthDp], so
 * that it has a phone's display on any device. A caller that passes [held] shows its
 * [AppSettingsPresentation] too.
 */
@Composable
internal fun AppSettingsView(
    preferences: AppPreferences,
    notifications: NotificationAuthorization,
    onNavigateUp: () -> Unit,
    rebuildReminders: () -> Unit,
    turnNotificationsOff: (clearShown: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    displayWidthDp: (Activity) -> Int = ::displaySmallestWidthDp,
    held: AppSettingsHeld? = null,
    showsNavigateUp: Boolean = true,
) {
    val page = held ?: rememberAppSettingsHeld()
    if (held == null) AppSettingsPresentation(page, preferences, notifications, rebuildReminders)
    // Not saved, so that a page built again shows what is stored by then.
    var settings by remember(preferences, page.writes) { mutableStateOf(preferences.appSettings()) }
    val status = rememberNotificationStatus(notifications)
    val announce = rememberRefusalAnnouncer()
    SideEffect { page.announce = announce }
    val context = LocalContext.current
    val activity = checkNotNull(LocalActivity.current)
    LaunchedEffect(status, page.writes) { status.refresh() }

    // One key for each change, so that no tap rewrites a value that the person did not touch.
    fun store(write: AppPreferences.() -> Unit) {
        preferences.write()
        settings = preferences.appSettings()
    }

    AppSettingsContent(
        settings = if (page.isAsking) settings.copy(allowNotifications = true) else settings,
        actions = AppSettingsActions(
            onNavigateUp = onNavigateUp,
            onAllowNotifications = { isOn ->
                if (!isOn) {
                    page.isAsking = false
                    // The application's, because the removal can outlive the activity.
                    val app = context.applicationContext
                    turnNotificationsOff { NotificationManagerCompat.from(app).cancelAll() }
                } else if (notificationsTurnedOn(status.refresh(), preferences, rebuildReminders, announce)) {
                    page.isAsking = true
                    page.request()
                }
                settings = preferences.appSettings()
            },
            onPickReminderTime = { page.isPickingTime = true },
            onStepDays = { step -> store { overdueDayThreshold = steppedDays(overdueDayThreshold, step) } },
            onLandscapeMode = { isOn -> store { prayerTimeLandscape = isOn } },
            onOpenSettings = { openNotificationSettings(context) },
        ),
        showPrayerTime = OrientationPolicy.isPhone(displayWidthDp(activity)),
        isRefused = !page.isAsking && status.current == NotificationPermissionStatus.Denied,
        modifier = modifier,
        scroll = page.scroll,
        showsNavigateUp = showsNavigateUp,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSettingsContent(
    settings: AppSettings,
    actions: AppSettingsActions,
    showPrayerTime: Boolean,
    modifier: Modifier = Modifier,
    isRefused: Boolean = false,
    scroll: ScrollState = rememberScrollState(),
    showsNavigateUp: Boolean = true,
) {
    NamesPane(stringResource(R.string.app_settings))
    PageScaffold(
        modifier = modifier,
        snackbarHost = { AppSnackbarHost() },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_settings)) },
                navigationIcon = {
                    if (showsNavigateUp) {
                        IconButton(onClick = actions.onNavigateUp, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                            Icon(
                                painterResource(R.drawable.ic_arrow_back),
                                contentDescription = stringResource(R.string.navigate_up),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding)
                .verticalScroll(scroll)
                .padding(innerPadding)
                .indexCardWidth(),
        ) {
            GroupHeading(R.string.notifications)
            SwitchRow(R.string.allow_notifications, settings.allowNotifications, actions.onAllowNotifications)
            if (settings.allowNotifications) {
                ReminderTimeRow(settings.reminderTime, actions.onPickReminderTime)
            }
            if (isRefused) {
                NotificationsRefusedNote(
                    onOpenSettings = actions.onOpenSettings,
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 8.dp),
                )
            } else if (settings.allowNotifications) {
                GroupNote(R.string.default_reminder_time_note)
            }
            GroupHeading(R.string.been_a_while)
            DaysStepper(settings.overdueDays, actions.onStepDays)
            GroupNote(R.string.been_a_while_days_note)
            if (showPrayerTime) {
                GroupHeading(R.string.prayer_time)
                SwitchRow(R.string.landscape_mode, settings.landscapeMode, actions.onLandscapeMode)
                GroupNote(R.string.landscape_mode_description)
            }
        }
    }
}

@Composable
private fun ReminderTimeRow(time: LocalTime, onClick: () -> Unit) {
    val shown = deviceFormatted(time) { context -> formatTime(context, time) }
    ListItem(
        headlineContent = { Text(stringResource(R.string.default_reminder_time)) },
        modifier = Modifier
            .keepsFocus("reminder-time")
            .focusRing(RectangleShape)
            .clickable(role = Role.Button, onClick = onClick),
        trailingContent = {
            Text(
                text = shown,
                color = PracticingPrayerTheme.colors.accentText,
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyLarge,
            )
        },
    )
}

@Composable
private fun SwitchRow(@StringRes label: Int, isOn: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        modifier = Modifier.focusRing(RectangleShape).toggleable(value = isOn, role = Role.Switch, onValueChange = onChange),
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
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp).focusRing(CircleShape), enabled = enabled) {
        Icon(painterResource(icon), contentDescription = stringResource(description))
    }
}

@Composable
private fun AppSettingsPreview(
    allowNotifications: Boolean,
    overdueDays: Int,
    isRefused: Boolean = false,
    showPrayerTime: Boolean = true,
) {
    PracticingPrayerTheme {
        AppSettingsContent(
            settings = AppSettings(allowNotifications, LocalTime.of(9, 0), overdueDays, landscapeMode = true),
            actions = AppSettingsActions(),
            showPrayerTime = showPrayerTime,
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
private fun AppSettingsLargeDisplayPreview() =
    AppSettingsPreview(allowNotifications = true, overdueDays = 30, showPrayerTime = false)

@FormFactorPreviews
@Composable
private fun AppSettingsOneDayPreview() = AppSettingsPreview(allowNotifications = true, overdueDays = 1)

@FormFactorPreviews
@Composable
private fun AppSettingsNotificationsOffPreview() = AppSettingsPreview(allowNotifications = false, overdueDays = 365)
