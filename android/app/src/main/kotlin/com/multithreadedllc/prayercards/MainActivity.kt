package com.multithreadedllc.prayercards

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.multithreadedllc.prayercards.prayertime.PrayerTimeOrientation
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

class MainActivity : ComponentActivity() {
    internal lateinit var prayerTimeOrientation: PrayerTimeOrientation
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val services = (application as PracticingPrayerApplication).services
        prayerTimeOrientation = PrayerTimeOrientation(this, services).also { it.start() }
        enableEdgeToEdge()
        // Otherwise three button navigation gets a scrim over the navigation bar.
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        services.openIfNeeded()
        setContent {
            PracticingPrayerTheme {
                AppShell(services, modifier = Modifier.testTag("main-surface"))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        prayerTimeOrientation.resume()
    }

    override fun onPause() {
        prayerTimeOrientation.pause(isChangingConfigurations)
        super.onPause()
    }
}
