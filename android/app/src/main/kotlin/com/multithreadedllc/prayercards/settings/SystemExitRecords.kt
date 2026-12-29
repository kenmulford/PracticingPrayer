package com.multithreadedllc.prayercards.settings

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/** The versions of the installed app and of Android. */
fun installedVersions(context: Context): AppVersions {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        info.versionCode.toLong()
    }
    return AppVersions(info.versionName.orEmpty(), "$code", Build.VERSION.RELEASE.orEmpty())
}

/** What the system keeps about this app's exits, from Android 11. */
class SystemExitRecords(private val context: Context) {
    private val activityManager get() = context.getSystemService(ActivityManager::class.java)

    fun read(): List<ExitRecord> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return activityManager.getHistoricalProcessExitReasons(context.packageName, 0, 0).map { exit ->
            ExitRecord(exit.reason, exit.timestamp, exit.status, exit.processStateSummary) {
                exit.traceInputStream?.bufferedReader()?.use { it.readLines() }.orEmpty()
            }
        }
    }

    /** Kept with this process, so that an entry about its exit names the versions it ran. */
    fun setProcessSummary(versions: AppVersions) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        activityManager.setProcessStateSummary(versions.encoded())
    }
}

/** In a file of its own, so that the 1.7.2 settings file gains no key. */
class SharedPreferencesLastRecordedExit(
    private val context: Context,
    private val name: String = "diagnostic_exits",
) : LastRecordedExit {
    private val preferences by lazy { context.getSharedPreferences(name, Context.MODE_PRIVATE) }

    override var timestamp: Long
        get() = preferences.getLong("LastRecordedExit", 0)
        set(value) {
            // Committed, because the process can die before a later write reaches the disk.
            preferences.edit().putLong("LastRecordedExit", value).commit()
        }
}
