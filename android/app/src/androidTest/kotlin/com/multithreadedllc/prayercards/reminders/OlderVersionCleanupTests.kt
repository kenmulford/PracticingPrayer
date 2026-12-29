package com.multithreadedllc.prayercards.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/** The notification IDs in the pending list of 1.7.2's fixture and of the older one. */
private val STORED_IDS = listOf(28, 29, 30, 32) + (1_003_101..1_003_111)

/** An alarm no stored list names, so that a cleanup cancelling too much shows. */
private const val UNLISTED_ID = 940_001

@RunWith(AndroidJUnit4::class)
class OlderVersionCleanupTests {
    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val storeNames = mutableListOf<String>()

    private data class Outcome(val cancelled: List<Int>, val listsLeft: List<String>)

    private fun store(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    /** A copy of a plugin file, under a name of this test's own. */
    private fun copyOf(fixture: String): String {
        val name = "OlderVersionCleanupTests.${testName.methodName}.${fixture.removeSuffix(".xml")}"
        context.deleteSharedPreferences(name)
        storeNames += name
        val file = File(context.dataDir, "shared_prefs/$name.xml")
        file.parentFile!!.mkdirs()
        file.writeBytes(instrumentation.context.assets.open(fixture).use { it.readBytes() })
        return name
    }

    private fun legacyIntent() = Intent().setClassName(context.packageName, LEGACY_ALARM_RECEIVER)

    private fun arm(ids: List<Int>) {
        val immutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_IMMUTABLE else 0
        for (id in ids) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + 86_400_000,
                PendingIntent.getBroadcast(context, id, legacyIntent(), PendingIntent.FLAG_UPDATE_CURRENT or immutable),
            )
        }
        assertTrue("alarms were not armed", pendingAlarms(LEGACY_ALARM_RECEIVER).size >= ids.size)
    }

    private fun pending(id: Int): PendingIntent? =
        PendingIntent.getBroadcast(context, id, legacyIntent(), legacyAlarmFlags(Build.VERSION.SDK_INT))

    /** What the cleanup does with a plugin file when only its stored list names the alarms. */
    private fun cleanUp(fixture: String): Outcome {
        val name = copyOf(fixture)
        val armed = STORED_IDS + UNLISTED_ID
        arm(armed)

        LegacyReminderCleanup(context, { emptyList() }, name, cancelUnknownAlarms = false).run()

        return Outcome(
            cancelled = armed.filter { pending(it) == null },
            listsLeft = listOf("PendingList", "DeliveredList").filter { store(name).contains(it) },
        )
    }

    private fun allowedDelays(fixture: String): List<String> {
        val pendingList = store(copyOf(fixture)).getString("PendingList", null)!!
        return Regex(""""AllowedDelay":"([^"]+)"""").findAll(pendingList).map { it.groupValues[1] }.toList()
    }

    @After
    fun removeTheAlarmsAndTheStores() {
        for (id in STORED_IDS + UNLISTED_ID) {
            pending(id)?.let {
                alarmManager.cancel(it)
                it.cancel()
            }
        }
        storeNames.forEach { context.deleteSharedPreferences(it) }
    }

    @Test
    fun theDataOfAVersionBefore172IsCleanedAs172sDataIs() {
        val older = "plugin-preferences-before-1.7.2.xml"
        assertEquals(List(STORED_IDS.size) { "00:01:00" }, allowedDelays(older))

        val expected = Outcome(cancelled = STORED_IDS, listsLeft = emptyList())
        assertEquals(expected, cleanUp("plugin-preferences.xml"))
        assertEquals(expected, cleanUp(older))
    }
}
