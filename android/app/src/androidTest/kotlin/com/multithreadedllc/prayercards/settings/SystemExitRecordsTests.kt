package com.multithreadedllc.prayercards.settings

import android.app.ApplicationExitInfo
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.BuildConfig
import com.multithreadedllc.prayercards.PracticingPrayerApplication
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SystemExitRecordsTests {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    // Its own folder and preferences file, so the app's log and last recorded exit are left alone.
    private val name = "SystemExitRecordsTests"
    private val folder = context.cacheDir.resolve(name)

    @After
    fun removeItsFiles() {
        folder.deleteRecursively()
        context.deleteSharedPreferences(name)
    }

    @Test
    fun theAppsLogIsDiagnosticsLogInFilesDir() {
        val services = (context.applicationContext as PracticingPrayerApplication).services

        assertEquals(File(context.filesDir, "diagnostics.log"), services.diagnosticLog.file)
    }

    @Test
    fun theRealExitRecordsAreReadAndRecorded() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        folder.mkdirs()
        val log = DiagnosticLog(folder)
        val last = SharedPreferencesLastRecordedExit(context, name)
        val records = SystemExitRecords(context).read()

        DiagnosticRecorder(log, Build.MODEL, last).record { records }

        val recorded = records.filter {
            it.reason == ApplicationExitInfo.REASON_ANR || it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE
        }
        assertEquals(recorded.isNotEmpty(), log.hasEntries())
        assertEquals(recorded.maxOfOrNull { it.timestamp } ?: 0L, last.timestamp)
    }

    @Test
    fun theLastRecordedExitIsKept() {
        SharedPreferencesLastRecordedExit(context, name).timestamp = 1_700_000_000_000

        assertEquals(1_700_000_000_000, SharedPreferencesLastRecordedExit(context, name).timestamp)
    }

    @Test
    fun theSystemTakesTheProcessSummary() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        val versions = installedVersions(context)

        assertEquals(BuildConfig.VERSION_NAME, versions.appVersion)
        assertEquals(BuildConfig.VERSION_CODE.toString(), versions.build)
        assertEquals(Build.VERSION.RELEASE, versions.osVersion)
        assertTrue(versions.encoded().size <= 128)

        SystemExitRecords(context).setProcessSummary(versions)
    }
}
