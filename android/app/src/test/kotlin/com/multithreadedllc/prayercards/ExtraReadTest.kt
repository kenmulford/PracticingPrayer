package com.multithreadedllc.prayercards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExtraReadTest {
    // What a `BadParcelableException` is, which only a device can make.
    @Test
    fun aReadThatThrowsCountsAsAnAbsentExtra() {
        assertNull(readExtra<String> { throw RuntimeException("unreadable") })
    }

    @Test
    fun aReadThatReturnsGivesItsValue() {
        assertEquals("text", readExtra { "text" })
    }
}
