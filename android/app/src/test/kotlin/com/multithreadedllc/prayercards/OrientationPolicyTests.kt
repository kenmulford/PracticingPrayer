package com.multithreadedllc.prayercards

import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
import com.multithreadedllc.prayercards.prayertime.OrientationPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val PHONE_WIDTHS = listOf(320, 411, 440, 466, 599)
private val LARGE_WIDTHS = listOf(600, 669, 820)
private val BOTH = listOf(true, false)

class OrientationPolicyTests {
    @Test
    fun aLargeWindowIgnoresTheSetting() {
        for (width in LARGE_WIDTHS) for (allow in BOTH) for (inSession in BOTH) {
            assertEquals(
                "$width $allow $inSession",
                SCREEN_ORIENTATION_UNSPECIFIED,
                OrientationPolicy.supportedOrientations(width, allow, inSession),
            )
        }
    }

    @Test
    fun aPhoneStartsInLandscapeWithTheSetting() {
        for (width in PHONE_WIDTHS) {
            assertEquals(
                "width $width",
                SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                OrientationPolicy.orientationAtSessionStart(width, allowLandscape = true),
            )
            assertNull("width $width", OrientationPolicy.orientationAtSessionStart(width, allowLandscape = false))
        }
    }

    @Test
    fun aLargeWindowStartsWhereItIs() {
        for (width in LARGE_WIDTHS) for (allow in BOTH) {
            assertNull("$width $allow", OrientationPolicy.orientationAtSessionStart(width, allow))
        }
    }

    @Test
    fun aPhoneAllowsLandscapeOnlyInASessionWithTheSetting() {
        for (width in PHONE_WIDTHS) for (allow in BOTH) for (inSession in BOTH) {
            assertEquals(
                "$width $allow $inSession",
                if (allow && inSession) SCREEN_ORIENTATION_UNSPECIFIED else SCREEN_ORIENTATION_PORTRAIT,
                OrientationPolicy.supportedOrientations(width, allow, inSession),
            )
        }
    }

    @Test
    fun theRequestHoldsLandscapeOnlyWhileASessionDoesAndThePhoneIsSmall() {
        fun request(width: Int, allow: Boolean, holds: Boolean?) =
            OrientationPolicy.requestedOrientation(width, allow, holds)

        assertEquals(SCREEN_ORIENTATION_PORTRAIT, request(411, allow = true, holds = null))
        assertEquals(SCREEN_ORIENTATION_SENSOR_LANDSCAPE, request(411, allow = true, holds = true))
        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, request(411, allow = true, holds = false))
        assertEquals(SCREEN_ORIENTATION_PORTRAIT, request(411, allow = false, holds = false))
        assertEquals(SCREEN_ORIENTATION_PORTRAIT, request(411, allow = false, holds = true))
        // A foldable unfolded during a session that began folded.
        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, request(669, allow = true, holds = true))
        assertEquals(SCREEN_ORIENTATION_UNSPECIFIED, request(669, allow = true, holds = null))
    }

    @Test
    fun aReadingWithin30DegreesOfEitherLandscapeSideReleases() {
        listOf(60, 90, 120, 240, 270, 300).forEach {
            assertTrue("$it", OrientationPolicy.releasesLandscape(it, autoRotates = true))
        }
        listOf(0, 45, 59, 121, 180, 239, 301, 359).forEach {
            assertFalse("$it", OrientationPolicy.releasesLandscape(it, autoRotates = true))
        }
    }

    @Test
    fun withAutoRotateOffNoReadingReleases() {
        listOf(90, 270).forEach {
            assertFalse("$it", OrientationPolicy.releasesLandscape(it, autoRotates = false))
        }
    }

    @Test
    fun aFlatPhoneReleasesNothing() {
        // OrientationEventListener.ORIENTATION_UNKNOWN.
        assertFalse(OrientationPolicy.releasesLandscape(-1, autoRotates = true))
    }
}
