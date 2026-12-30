package com.multithreadedllc.prayercards.prayertime

import android.content.pm.ActivityInfo

/**
 * A phone stays in portrait except in Prayer Time with Landscape Mode on, and a display from 600 dp at
 * its smallest follows the device.
 */
internal object OrientationPolicy {
    private const val LARGE_WIDTH_DP = 600

    /** A phone's display alone is held in portrait and offered Landscape Mode. */
    fun isPhone(smallestWidthDp: Int): Boolean = smallestWidthDp < LARGE_WIDTH_DP

    fun supportedOrientations(smallestWidthDp: Int, allowLandscape: Boolean, inSession: Boolean): Int =
        if (smallestWidthDp >= LARGE_WIDTH_DP || (allowLandscape && inSession)) {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }

    /** Null leaves the screen as it is. */
    fun orientationAtSessionStart(smallestWidthDp: Int, allowLandscape: Boolean): Int? =
        // Either side, so that a phone already held wide is not turned upside down.
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE.takeIf { isPhone(smallestWidthDp) && allowLandscape }

    /** What the window asks for, where [holdsLandscape] is the session's flag and null with no session. */
    fun requestedOrientation(smallestWidthDp: Int, allowLandscape: Boolean, holdsLandscape: Boolean?): Int =
        orientationAtSessionStart(smallestWidthDp, allowLandscape).takeIf { holdsLandscape == true }
            ?: supportedOrientations(smallestWidthDp, allowLandscape, inSession = holdsLandscape != null)

    /**
     * Whether a sensor reading of [degrees] shows that the phone has been turned to landscape, after which
     * it may be turned back. A flat phone reads -1, and with auto-rotate off the system would not turn back.
     */
    fun releasesLandscape(degrees: Int, autoRotates: Boolean): Boolean =
        autoRotates && (degrees in 60..120 || degrees in 240..300)
}
