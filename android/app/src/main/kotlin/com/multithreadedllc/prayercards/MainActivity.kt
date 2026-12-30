package com.multithreadedllc.prayercards

import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** A phone-sized window stays in portrait, and a larger one follows the device. */
internal object OrientationPolicy {
    fun requestedOrientation(smallestScreenWidthDp: Int): Int =
        if (smallestScreenWidthDp < 600) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation =
            OrientationPolicy.requestedOrientation(resources.configuration.smallestScreenWidthDp)
        enableEdgeToEdge()
        // Otherwise three button navigation gets a scrim over the navigation bar.
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        val services = (application as PracticingPrayerApplication).services
        services.openIfNeeded()
        setContent {
            PracticingPrayerTheme {
                AppShell(services, modifier = Modifier.testTag("main-surface"))
            }
        }
    }
}
