package com.multithreadedllc.prayercards.prayerkit.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RowCountsTests {
    @get:Rule
    val folder = TemporaryFolder()

    private fun counts(name: String): RowCounts {
        // Gradle runs the tests from the module's folder.
        val copy = File("../../contracts/db/$name").copyTo(File(folder.root, name))
        return PrayerDatabase(copy.path).use { it.rowCounts() }
    }

    @Test
    fun longUpgradedFixtureCounts() {
        assertEquals(RowCounts(cards = 4, prayers = 7, tags = 6, collections = 2), counts("long-upgraded.db"))
    }

    @Test
    fun freshInstallFixtureCounts() {
        assertEquals(RowCounts(cards = 1, prayers = 0, tags = 1, collections = 2), counts("fresh-install.db"))
    }
}
