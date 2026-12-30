package com.multithreadedllc.prayercards

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.fragment.app.FragmentActivity
import com.multithreadedllc.prayercards.confidential.ActivityPromptHost
import com.multithreadedllc.prayercards.confidential.setSecureContent
import com.multithreadedllc.prayercards.notifications.isReminderTap
import com.multithreadedllc.prayercards.prayertime.PrayerTimeOrientation
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

// A `FragmentActivity`, which `BiometricPrompt` needs.
class MainActivity : FragmentActivity() {
    internal lateinit var prayerTimeOrientation: PrayerTimeOrientation
        private set

    private lateinit var promptHost: ActivityPromptHost

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val authenticator = (application as PracticingPrayerApplication).systemAuthenticator
        promptHost = ActivityPromptHost(this, authenticator).also(authenticator::attach)
        val services = (application as PracticingPrayerApplication).services
        prayerTimeOrientation = PrayerTimeOrientation(this, services).also { it.start() }
        enableEdgeToEdge()
        // Otherwise three button navigation gets a scrim over the navigation bar.
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        services.openIfNeeded()
        // A recreation, and a reopening from Recents, bring again an intent that was asked about once.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            receiveReminderTap(intent)
        }
        setSecureContent(services.secureWindow) {
            PracticingPrayerTheme {
                AppShell(services, modifier = Modifier.testTag("main-surface"))
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveReminderTap(intent)
    }

    private fun receiveReminderTap(intent: Intent) {
        if (intent.isReminderTap) (application as PracticingPrayerApplication).services.tapHandler.receiveTap()
    }

    override fun onResume() {
        super.onResume()
        prayerTimeOrientation.resume()
    }

    override fun onPause() {
        prayerTimeOrientation.pause(isChangingConfigurations)
        super.onPause()
    }

    override fun onDestroy() {
        (application as PracticingPrayerApplication).systemAuthenticator
            .detach(promptHost, isFinishing, isChangingConfigurations)
        super.onDestroy()
    }
}
