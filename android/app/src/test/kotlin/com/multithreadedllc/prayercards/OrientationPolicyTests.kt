package com.multithreadedllc.prayercards

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class OrientationPolicyTests {
    @Test
    fun aWindowUnder600IsHeldInPortrait() {
        listOf(320, 411, 599).forEach { width ->
            assertEquals(
                "width $width",
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                OrientationPolicy.requestedOrientation(width),
            )
        }
    }

    @Test
    fun aWindowFrom600FollowsTheDevice() {
        listOf(600, 800).forEach { width ->
            assertEquals(
                "width $width",
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
                OrientationPolicy.requestedOrientation(width),
            )
        }
    }
}
