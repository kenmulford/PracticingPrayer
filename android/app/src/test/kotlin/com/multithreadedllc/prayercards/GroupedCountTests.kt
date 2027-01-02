package com.multithreadedllc.prayercards

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupedCountTests {
    @Test
    fun aCountUnder1000HasNoSeparator() {
        assertEquals("999", groupedCount(999, Locale.US))
    }

    @Test
    fun aCountOver999TakesTheSeparatorOfTheLocale() {
        assertEquals("1,200", groupedCount(1200, Locale.US))
        assertEquals("1.200", groupedCount(1200, Locale.GERMANY))
    }
}
