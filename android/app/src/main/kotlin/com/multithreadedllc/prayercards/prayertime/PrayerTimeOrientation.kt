package com.multithreadedllc.prayercards.prayertime

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.multithreadedllc.prayercards.AppServices
import kotlinx.coroutines.launch

/** The only code that assigns the Activity's requested orientation. Called on the main thread. */
internal class PrayerTimeOrientation(
    private val activity: ComponentActivity,
    private val services: AppServices,
) {
    private var isResumed = false

    /** What was last asked of the system, which ignores it on a large display, so only this shows it. */
    var requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        private set

    private val sensor = object : OrientationEventListener(activity) {
        override fun onOrientationChanged(orientation: Int) = onReading(orientation)
    }

    /** Applies the orientation now, and again each time a session starts or ends. */
    fun start() {
        activity.lifecycleScope.launch { services.prayerSession.collect { apply() } }
    }

    fun resume() {
        isResumed = true
        apply()
    }

    fun pause(isChangingConfigurations: Boolean) {
        isResumed = false
        val session = services.prayerSession.value
        // Read on the way out, before a phone held upright turns the window back to portrait.
        if (!isChangingConfigurations &&
            session != null &&
            activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            OrientationPolicy.orientationAtSessionStart(
                displaySmallestWidthDp(activity),
                services.preferences.prayerTimeLandscape,
            ) != null
        ) {
            session.holdsLandscape = true
        }
        apply()
    }

    /** [degrees] is what the sensor reads, as [OrientationEventListener] gives it. */
    fun onReading(degrees: Int) {
        val session = services.prayerSession.value ?: return
        val autoRotates =
            Settings.System.getInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
        if (session.holdsLandscape != true || !OrientationPolicy.releasesLandscape(degrees, autoRotates)) return
        // A reading that arrives after an unfold releases nothing.
        if (!OrientationPolicy.isPhone(displaySmallestWidthDp(activity))) return
        session.holdsLandscape = false
        apply()
    }

    private fun apply() {
        val width = displaySmallestWidthDp(activity)
        val session = services.prayerSession.value
        // Read only in a session, so that the app's start reads no settings.
        val allowLandscape = session != null && services.preferences.prayerTimeLandscape
        // Decided once, so that a phone folded or rebuilt later is not turned again.
        if (session != null && session.holdsLandscape == null) {
            session.holdsLandscape = OrientationPolicy.orientationAtSessionStart(width, allowLandscape) != null
        }
        requestedOrientation =
            OrientationPolicy.requestedOrientation(width, allowLandscape, session?.holdsLandscape)
        activity.requestedOrientation = requestedOrientation
        if (isResumed && session?.holdsLandscape == true && OrientationPolicy.isPhone(width)) {
            sensor.enable()
        } else {
            sensor.disable()
        }
    }
}
