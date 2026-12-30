package com.multithreadedllc.prayercards.settings

import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class AppSettingsTests {
    private val values = mutableMapOf<String, Any>()
    private val preferences = AppPreferences(
        object : KeyValueStore {
            override fun get(key: String): Any? = values[key]

            override fun putBoolean(key: String, value: Boolean) {
                values[key] = value
            }

            override fun putInt(key: String, value: Int) {
                values[key] = value
            }

            override fun putString(key: String, value: String) {
                values[key] = value
            }
        },
    )

    @Test
    fun reminderTimeWritesHourAndMinute() {
        preferences.defaultReminderTime = LocalTime.of(7, 30)

        assertEquals(mapOf("DefaultNotifyHour" to 7, "DefaultNotifyMinute" to 30), values)
    }

    @Test
    fun reminderTimeReadsStoredHourAndMinute() {
        preferences.defaultNotifyHour = 21
        preferences.defaultNotifyMinute = 45

        assertEquals(LocalTime.of(21, 45), preferences.defaultReminderTime)
    }

    @Test
    fun aStoredTimeOutsideTheClockReadsAsTheNearestInIt() {
        values["DefaultNotifyHour"] = 30
        values["DefaultNotifyMinute"] = -1

        assertEquals(LocalTime.of(23, 0), preferences.defaultReminderTime)
    }

    @Test
    fun aStepChangesTheCountByOneWithinItsLimits() {
        assertEquals(29, steppedDays(30, -1))
        assertEquals(31, steppedDays(30, 1))
        assertEquals(1, steppedDays(1, -1))
        assertEquals(365, steppedDays(365, 1))
    }

    @Test
    fun aStepBringsACountStoredPastTheLimitsBackIntoThem() {
        assertEquals(365, steppedDays(400, -1))
        assertEquals(1, steppedDays(0, 1))
    }

    @Test
    fun readingTheSettingsStoresNothingAndKeepsACountPastTheLimit() {
        assertEquals(AppSettings(true, LocalTime.of(9, 0), 30, true), preferences.appSettings())
        assertEquals(emptyMap<String, Any>(), values)

        values["OverdueDayThreshold"] = 400

        assertEquals(400, preferences.appSettings().overdueDays)
        assertEquals(mapOf("OverdueDayThreshold" to 400), values)
    }
}
