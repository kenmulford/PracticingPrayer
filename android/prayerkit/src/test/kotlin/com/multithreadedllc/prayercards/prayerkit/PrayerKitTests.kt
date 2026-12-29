package com.multithreadedllc.prayercards.prayerkit

import org.junit.Assert.assertEquals
import org.junit.Test

class PrayerKitTests {
    @Test
    fun moduleNameIsPrayerKit() {
        assertEquals("PrayerKit", PrayerKitInfo.moduleName)
    }
}
