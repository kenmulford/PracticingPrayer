package com.multithreadedllc.prayercards.sharing

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareSheetTests {
    // A JVM test runs as API 0, which is below the 33 that added `ResolveInfoFlags`.
    @Test
    fun belowApi33TheOwnShareTargetsAreAskedForWithoutResolveInfoFlags() {
        assertEquals("int", fromApi33(since = { "ResolveInfoFlags" }, before = { "int" }))
    }
}
