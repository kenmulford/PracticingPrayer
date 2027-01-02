package com.multithreadedllc.prayercards

import android.content.ContentResolver
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import com.multithreadedllc.prayercards.confidential.ActivityPromptHost
import com.multithreadedllc.prayercards.confidential.setSecureContent
import com.multithreadedllc.prayercards.notifications.isReminderTap
import com.multithreadedllc.prayercards.notifications.tappedPrayerId
import com.multithreadedllc.prayercards.prayertime.PrayerTimeOrientation
import com.multithreadedllc.prayercards.sharing.displayName
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

private const val DEEP_LINK_SESSION = "deep_link_session"

// A `FragmentActivity`, which `BiometricPrompt` needs.
class MainActivity : FragmentActivity() {
    internal lateinit var prayerTimeOrientation: PrayerTimeOrientation
        private set

    private lateinit var promptHost: ActivityPromptHost

    private lateinit var services: AppServices

    // The two defaults would hand every intent extra to a `SavedStateHandle` as one of the app's own saved
    // values, and a value of a class that the app cannot load would end the app as the handle is made.
    override val defaultViewModelCreationExtras: CreationExtras
        get() = MutableCreationExtras(super.defaultViewModelCreationExtras).apply {
            set(DEFAULT_ARGS_KEY, Bundle())
        }

    override val defaultViewModelProviderFactory: ViewModelProvider.Factory by lazy {
        SavedStateViewModelFactory(application, this, null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val authenticator = (application as PracticingPrayerApplication).systemAuthenticator
        promptHost = ActivityPromptHost(this, authenticator).also(authenticator::attach)
        services = (application as PracticingPrayerApplication).services
        prayerTimeOrientation = PrayerTimeOrientation(this, services).also { it.start() }
        enableEdgeToEdge()
        // Otherwise three button navigation gets a scrim over the navigation bar.
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        services.openIfNeeded()
        // A recreation, and a reopening from Recents, bring again an intent that was handled once.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            receive(intent)
        }
        // The system can have ended the process since a share link opened the app.
        if (savedInstanceState?.getBoolean(DEEP_LINK_SESSION) == true) services.onboarding.markDeepLinkSession()
        setSecureContent(services.secureWindow) {
            PracticingPrayerTheme {
                AppShell(services, modifier = Modifier.testTag("main-surface"))
            }
        }
    }

    // Not `setIntent`, so that the activity keeps the intent it started with.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(DEEP_LINK_SESSION, services.onboarding.isDeepLinkSession)
    }

    private fun receive(intent: Intent) {
        if (readExtra { intent.isReminderTap } == true) {
            val prayerId = readExtra { intent.tappedPrayerId }
            if (prayerId == null) {
                services.tapHandler.receiveTapWithNoPrayer()
            } else {
                services.tapHandler.receiveTap(prayerId)
            }
        }
        receiveShare(intent)
        receiveText(intent)
    }

    private fun receiveText(intent: Intent) {
        val extra = when {
            intent.action == Intent.ACTION_PROCESS_TEXT -> Intent.EXTRA_PROCESS_TEXT
            intent.action == Intent.ACTION_SEND && intent.type == "text/plain" -> Intent.EXTRA_TEXT
            else -> return
        }
        // Not `getStringExtra`, which returns nothing for styled text.
        services.receiveSharedText(readExtra { intent.getCharSequenceExtra(extra) })
    }

    private fun receiveShare(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val data = intent.data ?: return
        if (data.scheme != "https" && data.scheme != ContentResolver.SCHEME_CONTENT) return
        // The application's, so that a read which outlives this activity still has one.
        val resolver = applicationContext.contentResolver
        services.receiveShare(data.toString(), intent.type) { resolver.displayName(data) }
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
