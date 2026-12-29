package com.multithreadedllc.prayercards.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/** The receiver 1.7.2's alarms name, as the plugin declared it. */
private const val PLUGIN_RECEIVER = "plugin.LocalNotification.ScheduledAlarmReceiver"

/** Every notification ID in the lists of `plugin-preferences.xml`. */
private val FIXTURE_IDS = listOf(28, 29, 30, 32) + (1_003_101..1_003_111)

@RunWith(AndroidJUnit4::class)
class LegacyReminderCleanupTests {
    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val armed = mutableListOf<Int>()
    private val storeNames = mutableListOf<String>()

    private fun storeName(suffix: String = ""): String =
        "LegacyReminderCleanupTests.${testName.methodName}$suffix".also {
            context.deleteSharedPreferences(it)
            storeNames += it
        }

    private fun storeFile(name: String) = File(context.dataDir, "shared_prefs/$name.xml")

    private fun store(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun asset(name: String): ByteArray = instrumentation.context.assets.open(name).use { it.readBytes() }

    /** A copy of the plugin file 1.7.2 left, under a name of this test's own. */
    private fun fixtureStore(): String {
        val name = storeName()
        val file = storeFile(name)
        file.parentFile!!.mkdirs()
        file.writeBytes(asset("plugin-preferences.xml"))
        return name
    }

    private fun legacyIntent() = Intent().setClassName(context.packageName, PLUGIN_RECEIVER)

    /** As the plugin made its alarms, which set `FLAG_IMMUTABLE` only from API 31. */
    private fun arm(vararg ids: Int) {
        val immutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_IMMUTABLE else 0
        for (id in ids) {
            armed += id
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + 86_400_000,
                PendingIntent.getBroadcast(
                    context,
                    id,
                    legacyIntent().putExtra("ReturnRequestActionId", 0),
                    PendingIntent.FLAG_UPDATE_CURRENT or immutable,
                ),
            )
        }
        assertTrue("alarms were not armed", pendingAlarms(PLUGIN_RECEIVER).size >= ids.size)
    }

    private fun pending(id: Int): PendingIntent? =
        PendingIntent.getBroadcast(context, id, legacyIntent(), legacyAlarmFlags(Build.VERSION.SDK_INT))

    private fun cleanup(store: String, vararg prayerIds: Long, cancelUnknownAlarms: Boolean = false) =
        LegacyReminderCleanup(context, { prayerIds.toList() }, store, cancelUnknownAlarms)

    private fun assertListsAreRemoved(name: String) {
        assertFalse(store(name).contains("PendingList"))
        assertFalse(store(name).contains("DeliveredList"))
    }

    @After
    fun removeTheAlarmsAndTheStores() {
        for (id in armed) {
            pending(id)?.let {
                alarmManager.cancel(it)
                it.cancel()
            }
        }
        storeNames.forEach { context.deleteSharedPreferences(it) }
    }

    @Test
    fun theCleanupNamesTheReceiverTheAlarmFixtureRecords() {
        val receivers = Regex("""tag=\*walarm\*:(\S+)""")
            .findAll(asset("alarms.txt").decodeToString())
            .map { it.groupValues[1] }
            .toSet()

        assertEquals(setOf(ComponentName(context.packageName, LEGACY_ALARM_RECEIVER).flattenToShortString()), receivers)
    }

    // Without cancelAll(), which would hide an alarm that was matched wrongly.
    @Test
    fun byIdAloneTheAlarmsOfTheStoredListsAndTheDatabaseAreCancelled() {
        val name = fixtureStore()
        store(name).edit().putString("DeliveredList", """[{"NotificationId":920001}]""").commit()
        // The prayer's own ID and its twelve monthly IDs, the first and the last of them.
        val ofTheDatabase = intArrayOf(910_100, 92_010_000, 92_010_011)
        val stored = (FIXTURE_IDS + 920_001).toIntArray()
        val unknown = 930_001
        arm(*stored, *ofTheDatabase, unknown)

        cleanup(name, 910_100).run()

        assertEquals(emptyList<Int>(), (stored + ofTheDatabase).filter { pending(it) != null })
        assertEquals(1, pendingAlarms(PLUGIN_RECEIVER).size)
        assertListsAreRemoved(name)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun fromApi34AnAlarmWhoseIdIsInNeitherSourceIsRemovedToo() {
        val name = fixtureStore()
        arm(930_002, 28)

        cleanup(name, cancelUnknownAlarms = true).run()

        assertEquals(emptyList<PendingAlarm>(), pendingAlarms(PLUGIN_RECEIVER))
    }

    @Test
    fun anAbsentPluginFileStillCancelsTheDatabaseAlarmsAndIsNotCreated() {
        val name = storeName()
        arm(910_200, 92_020_011)

        cleanup(name, 910_200).run()

        assertEquals(emptyList<PendingAlarm>(), pendingAlarms(PLUGIN_RECEIVER))
        assertFalse(storeFile(name).exists())
    }

    @Test
    fun anEmptyOrUnreadableStoredListStillCancelsTheDatabaseAlarms() {
        val cases = listOf(
            "" to "not json",
            "[]" to """{"NotificationId":1}""",
            "[" to """[{"NotificationId":"x"},4,{}]""",
        )
        cases.forEachIndexed { index, (pendingList, deliveredList) ->
            val name = storeName("-$index")
            store(name).edit()
                .putString("PendingList", pendingList)
                .putString("DeliveredList", deliveredList)
                .commit()
            arm(910_300)

            cleanup(name, 910_300).run()

            assertEquals("case $index", emptyList<PendingAlarm>(), pendingAlarms(PLUGIN_RECEIVER))
            assertListsAreRemoved(name)
        }
    }

    @Test
    fun aFailedDatabaseReadThrowsAndKeepsTheStoredLists() {
        val name = fixtureStore()
        val cleanup = LegacyReminderCleanup(context, { error("The database read failed") }, name, false)

        assertThrows(IllegalStateException::class.java) { cleanup.run() }

        assertTrue(store(name).contains("PendingList"))
        assertTrue(store(name).contains("DeliveredList"))
    }
}
