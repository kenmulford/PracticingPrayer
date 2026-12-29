package com.multithreadedllc.prayercards.reminders

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/** An alarm no stored list names, so that a cleanup cancelling too much shows. */
private const val UNLISTED_ID = 940_001

@RunWith(AndroidJUnit4::class)
class OlderVersionCleanupTests {
    @get:Rule
    val testName = TestName()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val storeNames = mutableListOf<String>()

    private data class Outcome(val cancelled: List<Int>, val listsLeft: List<String>)

    private fun store(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    /** A copy of a plugin file, under a name of this test's own. */
    private fun copyOf(fixture: String): String {
        val name = "OlderVersionCleanupTests.${testName.methodName}.${fixture.removeSuffix(".xml")}"
        context.deleteSharedPreferences(name)
        storeNames += name
        copyPluginStore(fixture, name)
        return name
    }

    /** What the cleanup does with a plugin file when only its stored list names the alarms. */
    private fun cleanUp(fixture: String): Outcome {
        val name = copyOf(fixture)
        val armed = FIXTURE_IDS + UNLISTED_ID
        armLegacyAlarms(armed)

        LegacyReminderCleanup(context, { emptyList() }, name, cancelUnknownAlarms = false).run()

        return Outcome(
            cancelled = armed.filter { pendingLegacyAlarm(it) == null },
            listsLeft = listOf("PendingList", "DeliveredList").filter { store(name).contains(it) },
        )
    }

    private fun allowedDelays(fixture: String): List<String> {
        val pendingList = store(copyOf(fixture)).getString("PendingList", null)!!
        return Regex(""""AllowedDelay":"([^"]+)"""").findAll(pendingList).map { it.groupValues[1] }.toList()
    }

    @After
    fun removeTheAlarmsAndTheStores() {
        cancelLegacyAlarms(FIXTURE_IDS + UNLISTED_ID)
        storeNames.forEach { context.deleteSharedPreferences(it) }
    }

    @Test
    fun theDataOfAVersionBefore172IsCleanedAs172sDataIs() {
        val older = "plugin-preferences-before-1.7.2.xml"
        assertEquals(List(FIXTURE_IDS.size) { "00:01:00" }, allowedDelays(older))

        val expected = Outcome(cancelled = FIXTURE_IDS, listsLeft = emptyList())
        assertEquals(expected, cleanUp("plugin-preferences.xml"))
        assertEquals(expected, cleanUp(older))
    }
}
