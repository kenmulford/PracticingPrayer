package com.multithreadedllc.prayercards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildIdentityTest {
    @Test
    fun applicationIdHasNoDebugSuffix() {
        assertEquals("com.multithreadedllc.prayercards", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun versionNameIsTwoZeroZero() {
        assertEquals("2.0.0", BuildConfig.VERSION_NAME)
    }

    @Test
    fun versionCodeIsAboveTheOffset() {
        assertTrue("${BuildConfig.VERSION_CODE}", BuildConfig.VERSION_CODE > 2_000_000)
    }
}
