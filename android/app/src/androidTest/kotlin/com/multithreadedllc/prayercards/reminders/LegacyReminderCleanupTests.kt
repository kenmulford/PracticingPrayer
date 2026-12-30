package com.multithreadedllc.prayercards.reminders

import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegacyReminderCleanupTests {
    @get:Rule
    val testName = TestName()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val armed = mutableListOf<Int>()
    private val storeNames = mutableListOf<String>()

    private fun storeName(suffix: String = ""): String =
        "LegacyReminderCleanupTests.${testName.methodName}$suffix".also {
            context.deleteSharedPreferences(it)
            storeNames += it
        }

    private fun store(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    /** A copy of the plugin file 1.7.2 left, under a name of this test's own. */
    private fun fixtureStore(): String = storeName().also { copyPluginStore("plugin-preferences.xml", it) }

    private fun arm(vararg ids: Int) {
        armed += ids.toList()
        armLegacyAlarms(ids.toList())
    }

    private fun cleanup(store: String, vararg prayerIds: Long, cancelUnknownAlarms: Boolean = false) =
        LegacyReminderCleanup(context, { prayerIds.toList() }, store, cancelUnknownAlarms)

    private fun assertListsAreRemoved(name: String) {
        assertFalse(store(name).contains("PendingList"))
        assertFalse(store(name).contains("DeliveredList"))
    }

    @After
    fun removeTheAlarmsAndTheStores() {
        cancelLegacyAlarms(armed)
        storeNames.forEach { context.deleteSharedPreferences(it) }
    }

    @Test
    fun theCleanupNamesTheReceiverTheAlarmFixtureRecords() {
        val receivers = Regex("""tag=\*walarm\*:(\S+)""")
            .findAll(testAsset("alarms.txt").decodeToString())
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

        assertEquals(emptyList<Int>(), (stored + ofTheDatabase).filter { pendingLegacyAlarm(it) != null })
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
        assertFalse(preferencesFile(name).exists())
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

    private fun failingCleanup(store: String, cancelUnknownAlarms: Boolean = false) =
        LegacyReminderCleanup(context, { error("The database read failed") }, store, cancelUnknownAlarms)

    private fun assertListsAreKept(name: String) {
        assertTrue(store(name).contains("PendingList"))
        assertTrue(store(name).contains("DeliveredList"))
    }

    @Test
    fun aFailedDatabaseReadCancelsTheStoredListsAlarmsAndKeepsTheLists() {
        val name = fixtureStore()
        // Only the database names it, so it waits for a run that can read the IDs.
        val ofTheDatabase = 910_400
        arm(*FIXTURE_IDS.toIntArray(), ofTheDatabase)

        assertThrows(IllegalStateException::class.java) { failingCleanup(name).run() }

        assertEquals(emptyList<Int>(), FIXTURE_IDS.filter { pendingLegacyAlarm(it) != null })
        assertNotNull(pendingLegacyAlarm(ofTheDatabase))
        assertListsAreKept(name)

        cleanup(name, ofTheDatabase.toLong()).run()

        assertNull(pendingLegacyAlarm(ofTheDatabase))
        assertListsAreRemoved(name)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun fromApi34AFailedDatabaseReadStillRemovesEveryAlarm() {
        val name = fixtureStore()
        arm(930_003, 28)

        assertThrows(IllegalStateException::class.java) { failingCleanup(name, cancelUnknownAlarms = true).run() }

        assertEquals(emptyList<PendingAlarm>(), pendingAlarms(PLUGIN_RECEIVER))
        assertListsAreKept(name)
    }
}
