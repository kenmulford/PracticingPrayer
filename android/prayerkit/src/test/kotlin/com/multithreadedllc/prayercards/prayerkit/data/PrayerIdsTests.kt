package com.multithreadedllc.prayercards.prayerkit.data

import com.multithreadedllc.prayercards.prayerkit.contractDb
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
        // Row 6 is answered and rows 1 to 6 have reminders off.
        val copy = contractDb("long-upgraded.db").copyTo(File(folder.root, "ids.db"))

        assertEquals((1L..7L).toList(), PrayerDatabase(copy.path).use { it.prayerIds() })
    }
}
