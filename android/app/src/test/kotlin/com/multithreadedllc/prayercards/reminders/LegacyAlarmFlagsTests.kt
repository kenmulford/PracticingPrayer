package com.multithreadedllc.prayercards.reminders

import android.app.PendingIntent
import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyAlarmFlagsTests {
    @Test
    fun belowApi31A172AlarmIsMatchedWithoutTheImmutableFlag() {
        for (sdk in listOf(24, 30)) {
            assertEquals("API $sdk", PendingIntent.FLAG_NO_CREATE, legacyAlarmFlags(sdk))
        }
    }

    @Test
    fun fromApi31A172AlarmIsMatchedWithTheImmutableFlag() {
        for (sdk in listOf(31, 36)) {
            assertEquals(
                "API $sdk",
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                legacyAlarmFlags(sdk),
            )
        }
    }
}
