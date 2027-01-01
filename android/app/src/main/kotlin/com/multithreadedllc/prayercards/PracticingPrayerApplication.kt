package com.multithreadedllc.prayercards

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.multithreadedllc.prayercards.confidential.PinRecord
import com.multithreadedllc.prayercards.confidential.SystemDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.confidential.SystemSecItemStore
import com.multithreadedllc.prayercards.confidential.selectedAuthenticator
import com.multithreadedllc.prayercards.notifications.createReminderNotificationChannel
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.reminders.SystemReminderCenter
import com.multithreadedllc.prayercards.settings.AppVersions
import com.multithreadedllc.prayercards.settings.CrashHandler
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.settings.DiagnosticRecorder
import com.multithreadedllc.prayercards.settings.SharedPreferencesKeyValueStore
import com.multithreadedllc.prayercards.settings.SharedPreferencesLastRecordedExit
import com.multithreadedllc.prayercards.settings.SystemExitRecords
import com.multithreadedllc.prayercards.settings.installedVersions
import com.multithreadedllc.prayercards.sharing.SystemPasteboard
import com.multithreadedllc.prayercards.sharing.readSharedFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

open class PracticingPrayerApplication : Application() {
    /** Only the instrumented tests' application holds the tour back. */
    open val isOnboardingSuppressed = false

    private val scope = CoroutineScope(SupervisorJob())

    private val diagnosticLog by lazy { DiagnosticLog(filesDir) }

    /** Each `MainActivity` gives it what shows the prompts. */
    internal val systemAuthenticator by lazy {
        SystemDeviceOwnerAuthenticator(
            isDeviceSecure = { getSystemService(KeyguardManager::class.java).isDeviceSecure },
        )
    }

    /** Only the instrumented tests' application puts services of a test's own in the place of the app's. */
    open val services: AppServices get() = appServices

    private val appServices: AppServices by lazy {
        AppServices(
            databasePath = filesDir.resolve("prayer_app.db").path,
            scope = scope,
            preferences = AppPreferences(SharedPreferencesKeyValueStore.defaultFile(this)),
            diagnosticLog = diagnosticLog,
            reminderCenter = { prayerIds -> SystemReminderCenter(this, prayerIds) },
            isOnboardingSuppressed = isOnboardingSuppressed,
            pinStore = SystemSecItemStore(
                folder = lazy { noBackupFilesDir },
                oldRecord = PinRecord(this)::read,
            ),
            bootCount = { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT) },
            authenticator = selectedAuthenticator(systemAuthenticator),
            announce = { message -> defaultAppSnackbar.show(getString(message)) },
            words = { id, values -> getString(id, *values.toTypedArray()) },
            draftFolder = { noBackupFilesDir },
            readSharedFile = { link -> contentResolver.readSharedFile(link) },
            pasteboard = SystemPasteboard(this),
        )
    }

    // Not `ProcessLifecycleOwner`, whose stop is late, and which would add a startup provider.
    private val lockOnStop = object : ActivityLifecycleCallbacks {
        private var started = 0

        override fun onActivityStarted(activity: Activity) {
            if (started++ == 0) services.confidential.appStarted()
        }

        override fun onActivityStopped(activity: Activity) {
            // A rotation or a fold stops the activity and starts its successor.
            if (--started == 0 && !activity.isChangingConfigurations) services.confidential.appStopped()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private val lockOnScreenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            services.confidential.screenTurnedOff()
        }
    }

    override fun onCreate() {
        super.onCreate()
        // First, so that a crash in anything after it is recorded.
        val versions = installedVersions(this)
        Thread.setDefaultUncaughtExceptionHandler(
            CrashHandler(diagnosticLog, versions, Build.MODEL, Thread.getDefaultUncaughtExceptionHandler()),
        )
        createReminderNotificationChannel(this)
        registerActivityLifecycleCallbacks(lockOnStop)
        ContextCompat.registerReceiver(
            this,
            lockOnScreenOff,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        recordDiagnostics(versions)
    }

    // Apart from the database's open, so that one that fails to open stops none of this.
    private fun recordDiagnostics(versions: AppVersions) = scope.launch(Dispatchers.IO) {
        val exits = SystemExitRecords(this@PracticingPrayerApplication)
        try {
            exits.setProcessSummary(versions)
        } catch (_: RuntimeException) {
            // Only an entry about this process's exit goes without its versions.
        }
        DiagnosticRecorder(
            diagnosticLog,
            Build.MODEL,
            SharedPreferencesLastRecordedExit(this@PracticingPrayerApplication),
        ).record(exits::read)
        diagnosticLog.trim()
    }
}
