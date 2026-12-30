package com.multithreadedllc.prayercards

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 15_000L

/** The names Android ties home screen icons, links and permissions to, as 1.7.2 declared them. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ManifestIdentityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val packageName = context.packageName
    private val packageManager = context.packageManager

    private val alias = "crc6425c6d21f3599989c.MainActivity"
    private val target = "com.multithreadedllc.prayercards.MainActivity"

    private fun launcherIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    private fun linkIntent(url: String = "https://practicingprayerapp.com/share/card") =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)

    // No provider answers this authority, so the URI cannot be read.
    private fun fileIntent(type: String = "application/x-prayercard") = Intent(Intent.ACTION_VIEW)
        .setDataAndType(Uri.parse("content://ManifestIdentityTest.missing/card.prayercard"), type)

    private fun selectionIntent(text: String? = "Pray for the ManifestIdentityTest family") =
        Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
            .apply { if (text != null) putExtra(Intent.EXTRA_PROCESS_TEXT, text) }

    private fun shareIntent() = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, "Pray for the ManifestIdentityTest family")

    private fun incomingIntents() =
        listOf(linkIntent(), fileIntent(), selectionIntent(), selectionIntent(text = null), shareIntent())

    /** What a text intent puts on the screen, and null for every other intent. */
    private fun outcomeOf(intent: Intent) = when {
        intent.action != Intent.ACTION_PROCESS_TEXT && intent.action != Intent.ACTION_SEND -> null
        intent.hasExtra(Intent.EXTRA_PROCESS_TEXT) || intent.hasExtra(Intent.EXTRA_TEXT) -> R.string.confirm_import
        else -> R.string.no_text_to_save
    }

    private fun resolve(intent: Intent, flags: Int = PackageManager.MATCH_DEFAULT_ONLY): List<ResolveInfo> =
        packageManager.queryIntentActivities(intent.setPackage(packageName), flags)

    private fun assertResolvesToTheAlias(
        intent: Intent,
        flags: Int = PackageManager.MATCH_DEFAULT_ONLY,
        label: String = "Practicing Prayer",
    ) {
        val matches = resolve(intent, flags)
        assertEquals("$intent", listOf(alias), matches.map { it.activityInfo.name })
        val match = matches.single()
        assertEquals(target, match.activityInfo.targetActivity)
        assertTrue(match.activityInfo.exported)
        assertEquals(label, match.loadLabel(packageManager).toString())
    }

    private fun throughTheAlias(intent: Intent) = intent.setClassName(packageName, alias)

    // The file that cannot be read queues an error and each text an item, which would show over the next test.
    @After
    fun dropSharedItems() {
        val inboundShare = (context.applicationContext as PracticingPrayerApplication).services.inboundShare
        runBlocking { withTimeout(10_000) { inboundShare.pendingReads.first { it == 0 } } }
        while (inboundShare.queue.value.isNotEmpty()) inboundShare.dismissHead()
    }

    @Test
    fun theOnlyLauncherEntryIsTheAliasUnderThe172Name() {
        assertResolvesToTheAlias(launcherIntent(), flags = 0)
    }

    @Test
    fun theTargetActivityIsSingleTaskAndNotExported() {
        val info = packageManager.getActivityInfo(
            android.content.ComponentName(packageName, target),
            0,
        )
        assertFalse(info.exported)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode)
    }

    @Test
    fun theFourIncomingIntentsResolveToTheAlias() {
        assertResolvesToTheAlias(linkIntent())
        assertResolvesToTheAlias(fileIntent())
        assertResolvesToTheAlias(selectionIntent())
        assertResolvesToTheAlias(shareIntent(), label = "Save to Prayer")
    }

    @Test
    fun otherLinksFilesAndSharesDoNotResolve() {
        val refused = listOf(
            linkIntent("https://practicingprayerapp.com/privacy"),
            fileIntent(type = "application/pdf"),
            Intent(Intent.ACTION_SEND).setType("image/png"),
        )
        for (intent in refused) {
            assertEquals("$intent", emptyList<ResolveInfo>(), resolve(intent))
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun theLinkHostIsListedForVerification() {
        val output = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand("pm get-app-links $packageName"),
        ).bufferedReader().use { it.readText() }

        assertTrue(output, output.contains("practicingprayerapp.com"))
    }

    @Test
    fun backupIsOff() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun theInstalledAppRequestsThe172PermissionsItKeepsAndNoneItDrops() {
        val requested = packageManager
            .getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().toSet()

        val kept = listOf(
            "android.permission.POST_NOTIFICATIONS",
            Manifest.permission.RECEIVE_BOOT_COMPLETED,
            "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.USE_BIOMETRIC",
        )
        val dropped = listOf(
            Manifest.permission.INTERNET,
            Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.WAKE_LOCK,
            Manifest.permission.VIBRATE,
            "android.permission.USE_FINGERPRINT",
            "android.permission.USE_EXACT_ALARM",
        )
        assertEquals(emptyList<String>(), kept.filterNot { it in requested })
        assertEquals(emptyList<String>(), dropped.filter { it in requested })
    }

    @Test
    fun eachIntentOpensTheAppFromClosedAsALauncherStartDoes() {
        for (intent in listOf(launcherIntent()) + incomingIntents()) {
            ActivityScenario.launch<Activity>(throughTheAlias(intent)).use { scenario ->
                compose.onNodeWithTag("main-surface").assertIsDisplayed()
                outcomeOf(intent)?.let {
                    compose.waitUntilAtLeastOneExists(hasText(context.getString(it)), TIMEOUT_MILLIS)
                }
                // A permission dialog would pause the activity.
                assertEquals("$intent", Lifecycle.State.RESUMED, scenario.state)
            }
            // So that what one intent queued is not what the next one shows.
            dropSharedItems()
        }
    }

    @Test
    fun anIntentForTheRunningAppGoesToTheActivityOnTop() {
        val application = context.applicationContext as Application
        val created = CopyOnWriteArrayList<Activity>()
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                created.add(activity)
            }

            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        ActivityScenario.launch<ComponentActivity>(throughTheAlias(launcherIntent())).use { scenario ->
            val delivered = LinkedBlockingQueue<Intent>()
            var running: ComponentActivity? = null
            scenario.onActivity { activity ->
                running = activity
                activity.addOnNewIntentListener(Consumer { delivered.add(it) })
            }
            application.registerActivityLifecycleCallbacks(callbacks)
            try {
                for (intent in incomingIntents()) {
                    // Started by the activity itself, in its task, and by another task's caller.
                    val starts = listOf<() -> Unit>(
                        { scenario.onActivity { it.startActivity(throughTheAlias(intent)) } },
                        {
                            context.startActivity(
                                throughTheAlias(Intent(intent)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        },
                    )
                    for (start in starts) {
                        start()
                        assertNotNull("$intent", delivered.poll(10, TimeUnit.SECONDS))
                        compose.onNodeWithTag("main-surface").assertIsDisplayed()
                        scenario.onActivity { assertTrue(it === running) }
                    }
                }
                assertEquals(emptyList<Activity>(), created)
            } finally {
                application.unregisterActivityLifecycleCallbacks(callbacks)
            }
        }
    }
}
