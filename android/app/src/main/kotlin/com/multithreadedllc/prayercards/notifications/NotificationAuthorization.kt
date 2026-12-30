package com.multithreadedllc.prayercards.notifications

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus

private const val ASKED = "asked"

/** Android's answer to whether notifications may show, and the record of the app's own requests. */
interface NotificationAuthorization {
    fun status(activity: Activity): NotificationPermissionStatus

    fun showsRationale(activity: Activity): Boolean

    /** Called as a request is launched, because Android reports no undecided state to read back. */
    fun recordRequest(context: Context)
}

/** Records its requests in a file of its own, apart from the settings that 1.7.2 wrote. */
class SystemNotificationAuthorization(
    private val recordName: String = "notification_permission",
) : NotificationAuthorization {
    // Android 12L and earlier have no permission to ask for.
    private val canRequest get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    override fun status(activity: Activity): NotificationPermissionStatus = notificationStatus(
        sdk = Build.VERSION.SDK_INT,
        isEnabled = NotificationManagerCompat.from(activity).areNotificationsEnabled(),
        isGranted = canRequest &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED,
        showsRationale = showsRationale(activity),
        hasAsked = record(activity).getBoolean(ASKED, false),
    )

    override fun showsRationale(activity: Activity): Boolean = canRequest &&
        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)

    override fun recordRequest(context: Context) {
        record(context).edit().putBoolean(ASKED, true).apply()
    }

    private fun record(context: Context) = context.getSharedPreferences(recordName, Context.MODE_PRIVATE)
}

internal fun notificationStatus(
    sdk: Int,
    isEnabled: Boolean,
    isGranted: Boolean,
    showsRationale: Boolean,
    hasAsked: Boolean,
): NotificationPermissionStatus = when {
    isEnabled -> NotificationPermissionStatus.Authorized

    sdk >= Build.VERSION_CODES.TIRAMISU && !isGranted && !showsRationale && !hasAsked ->
        NotificationPermissionStatus.NotDetermined

    else -> NotificationPermissionStatus.Denied
}

/** The status that a page shows. */
@Stable
internal class NotificationStatusState(private val read: () -> NotificationPermissionStatus) {
    var current by mutableStateOf(read())
        private set

    fun refresh(): NotificationPermissionStatus = read().also { current = it }
}

/** Read as the page opens and again on each resume, as after a visit to Settings. */
@Composable
internal fun rememberNotificationStatus(notifications: NotificationAuthorization): NotificationStatusState {
    val activity = LocalActivity.current
    val state = remember(notifications, activity) {
        NotificationStatusState {
            activity?.let(notifications::status) ?: NotificationPermissionStatus.Authorized
        }
    }
    LifecycleResumeEffect(state) {
        state.refresh()
        onPauseOrDispose {}
    }
    return state
}

/**
 * Returns what launches the system's dialog, whose answer goes to [onAnswer]. Launch it only while the
 * status is undecided, which it never is where Android has no such permission.
 */
@Composable
internal fun rememberNotificationRequest(
    notifications: NotificationAuthorization,
    onAnswer: (Boolean) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onAnswer)
    return {
        notifications.recordRequest(context)
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** The app's own notification settings, or its details page where Android has no such screen. */
internal fun openNotificationSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // A device with no such screen stays on the page, whose note says where the setting is.
    }
}

/** Whether nothing covers the screen, so that the system's dialog can take it. */
internal fun isClearForLaunchAsk(
    isResumed: Boolean,
    phase: AppServices.Phase,
    isPrayerTimeOpenOrWaiting: Boolean,
    showsStartFailure: Boolean,
    showsWelcome: Boolean,
    showsRestoreResult: Boolean,
    /** A tapped reminder that waits, is being read or is being asked about. Its own wait passes false. */
    holdsReminderTap: Boolean,
): Boolean = isResumed &&
    phase == AppServices.Phase.Open &&
    !isPrayerTimeOpenOrWaiting &&
    !showsStartFailure &&
    !showsWelcome &&
    !showsRestoreResult &&
    !holdsReminderTap

/** [showedRationale] was read before the request and [showsRationale] with its answer. */
internal fun answerLaunchAsk(
    granted: Boolean,
    showedRationale: Boolean,
    showsRationale: Boolean,
    preferences: AppPreferences,
    rebuild: () -> Unit,
) {
    if (granted) {
        rebuild()
    } else if (showedRationale || showsRationale) {
        // Only a "Don't allow" leaves a rationale, or clears the one that an earlier one left. A request
        // that showed no dialog, or one closed without a choice, reads false both times.
        preferences.allowNotifications = false
    }
}
