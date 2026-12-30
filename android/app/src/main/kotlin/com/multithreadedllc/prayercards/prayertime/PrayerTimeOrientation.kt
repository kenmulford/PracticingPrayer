package com.multithreadedllc.prayercards.prayertime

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
        val configuration = activity.resources.configuration
        // Read on the way out, before a phone held upright turns the window back to portrait.
        if (!isChangingConfigurations &&
            session != null &&
            configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            OrientationPolicy.orientationAtSessionStart(
                configuration.smallestScreenWidthDp,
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
        session.holdsLandscape = false
        apply()
    }

    private fun apply() {
        val width = activity.resources.configuration.smallestScreenWidthDp
        val session = services.prayerSession.value
        // Read only in a session, so that the app's start reads no settings.
        val allowLandscape = session != null && services.preferences.prayerTimeLandscape
        // Decided once, so that a phone folded or rebuilt later is not turned again.
        if (session != null && session.holdsLandscape == null) {
            session.holdsLandscape = OrientationPolicy.orientationAtSessionStart(width, allowLandscape) != null
        }
        activity.requestedOrientation =
            OrientationPolicy.requestedOrientation(width, allowLandscape, session?.holdsLandscape)
        if (isResumed && session?.holdsLandscape == true) sensor.enable() else sensor.disable()
    }
}
