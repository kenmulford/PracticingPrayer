package com.multithreadedllc.prayercards

import android.app.Application
import android.os.Build
import android.provider.Settings
import com.multithreadedllc.prayercards.confidential.PinRecord
import com.multithreadedllc.prayercards.confidential.SystemSecItemStore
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

open class PracticingPrayerApplication : Application() {
    /** Only the instrumented tests' application holds the tour back. */
    open val isOnboardingSuppressed = false

    private val scope = CoroutineScope(SupervisorJob())

    private val diagnosticLog by lazy { DiagnosticLog(filesDir) }

    val services: AppServices by lazy {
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
        )
    }

    override fun onCreate() {
        super.onCreate()
        // First, so that a crash in anything after it is recorded.
        val versions = installedVersions(this)
        Thread.setDefaultUncaughtExceptionHandler(
            CrashHandler(diagnosticLog, versions, Build.MODEL, Thread.getDefaultUncaughtExceptionHandler()),
        )
        createReminderNotificationChannel(this)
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
