package com.multithreadedllc.prayercards.prayerkit.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrayerIdsTests {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun everyPrayerIdIsReturnedAnsweredAndReminderOffRowsIncluded() {
        // Gradle runs the tests from the module's folder. Row 6 is answered and rows 1 to 6 have
        // reminders off.
        val copy = File("../../contracts/db/long-upgraded.db").copyTo(File(folder.root, "ids.db"))

        assertEquals((1L..7L).toList(), PrayerDatabase(copy.path).use { it.prayerIds() })
    }
}
