package com.multithreadedllc.prayercards.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue

/** The receiver 1.7.2's alarms name, as the plugin declared it. */
const val PLUGIN_RECEIVER = "plugin.LocalNotification.ScheduledAlarmReceiver"

/** Every notification ID in the lists of `plugin-preferences.xml` and of its older copy. */
val FIXTURE_IDS = listOf(28, 29, 30, 32) + (1_003_101..1_003_111)

private val targetContext: Context
    get() = InstrumentationRegistry.getInstrumentation().targetContext

private fun legacyIntent() = Intent().setClassName(targetContext.packageName, PLUGIN_RECEIVER)

/** As the plugin made its alarms, which set `FLAG_IMMUTABLE` only from API 31. */
fun armLegacyAlarms(ids: List<Int>) {
    val alarmManager = targetContext.getSystemService(AlarmManager::class.java)
    val immutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_IMMUTABLE else 0
    for (id in ids) {
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + 86_400_000,
            PendingIntent.getBroadcast(
                targetContext,
                id,
                legacyIntent().putExtra("ReturnRequestActionId", 0),
                PendingIntent.FLAG_UPDATE_CURRENT or immutable,
            ),
        )
    }
    assertTrue("alarms were not armed", pendingAlarms(PLUGIN_RECEIVER).size >= ids.size)
}

/** The alarm of [id] as the cleanup looks for it, or null when none is left. */
fun pendingLegacyAlarm(id: Int): PendingIntent? =
    PendingIntent.getBroadcast(targetContext, id, legacyIntent(), legacyAlarmFlags(Build.VERSION.SDK_INT))

fun cancelLegacyAlarms(ids: List<Int>) {
    val alarmManager = targetContext.getSystemService(AlarmManager::class.java)
    for (id in ids) {
        pendingLegacyAlarm(id)?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
    }
}

fun testAsset(name: String): ByteArray =
    InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { it.readBytes() }

fun preferencesFile(storeName: String) = File(targetContext.dataDir, "shared_prefs/$storeName.xml")

/** Writes a plugin file of the test assets as the preferences file [storeName], not yet opened. */
fun copyPluginStore(fixture: String, storeName: String) {
    val file = preferencesFile(storeName)
    file.parentFile!!.mkdirs()
    file.writeBytes(testAsset(fixture))
}
