package com.multithreadedllc.prayercards.notifications

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.pm.PackageManager
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayers.prayerEditorEntry
import com.multithreadedllc.prayercards.shell
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val RECORD = "NotificationPermissionDialogTests"
private const val DENY_BUTTON = "com.android.permissioncontroller:id/permission_deny_button"

private object UnsetSettings : KeyValueStore {
    override fun get(key: String): Any? = null

    override fun putBoolean(key: String, value: Boolean) = Unit

    override fun putInt(key: String, value: Int) = Unit

    override fun putString(key: String, value: String) = Unit
}

/**
 * The editor's Remind Me against Android's own dialog. It skips once the install has answered for the
 * permission, which only a fresh install undoes without stopping the app.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class NotificationPermissionDialogTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = instrumentation.targetContext
    private val folder = context.cacheDir.resolve(RECORD)
    private var database: PrayerDatabase? = null

    @Before
    fun requireAnUndecidedPermission() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        assumeFalse(
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
        assumeFalse(
            compose.activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS),
        )
        context.deleteSharedPreferences(RECORD)
        folder.deleteRecursively()
        database = PrayerDatabase.openOrCreate(folder.resolve("prayer_app.db").path)
            .also(SchemaUpkeep::runAtLaunch)
    }

    @After
    fun removeWhatTheTestMade() {
        database?.close()
        folder.deleteRecursively()
        context.deleteSharedPreferences(RECORD)
        // Undoes the refusal without stopping the app, so that no later test finds notifications refused.
        if (database != null) {
            shell("pm clear-permission-flags ${context.packageName} ${Manifest.permission.POST_NOTIFICATIONS} user-set")
        }
    }

    private fun denyButton(): AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow
        ?.findAccessibilityNodeInfosByViewId(DENY_BUTTON)
        ?.firstOrNull()

    @Test
    fun refusingTheSystemDialogTurnsRemindMeBackOff() {
        // Without this flag no node can be found by its view ID.
        instrumentation.uiAutomation.serviceInfo = instrumentation.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }
        lateinit var navigator: Navigator
        compose.setContent {
            WithoutKeyboard {
                PracticingPrayerTheme {
                    AppShell(
                        phase = AppServices.Phase.Open,
                        databaseGeneration = 0,
                        onTryAgain = {},
                        entries = { current ->
                            navigator = current
                            prayerEditorEntry(
                                current,
                                reconcile = {},
                                removeShownReminder = {},
                                ConfidentialSession(
                                    { DeviceOwnerAuthOutcome.Success },
                                    CoroutineScope(Dispatchers.Main),
                                    announce = {},
                                ),
                                AppPreferences(UnsetSettings),
                                SystemNotificationAuthorization(RECORD),
                            ) { checkNotNull(database) }
                        },
                    )
                }
            }
        }
        compose.runOnIdle { navigator.open(EditorRoute.PrayerEditor(null, null)) }
        val remindMe = hasText(compose.activity.getString(R.string.remind_me)) and isToggleable()
        compose.waitUntilAtLeastOneExists(remindMe, TIMEOUT_MILLIS)

        compose.onNode(remindMe).performScrollTo().performClick()
        compose.waitUntil(TIMEOUT_MILLIS) {
            denyButton()?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }

        compose.waitUntilAtLeastOneExists(remindMe and isOff(), TIMEOUT_MILLIS)
        compose.onNodeWithText(compose.activity.getString(R.string.notifications_turned_off))
            .performScrollTo()
            .assertIsDisplayed()
    }
}
