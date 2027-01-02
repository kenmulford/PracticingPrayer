package com.multithreadedllc.prayercards.sharing

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TestPracticingPrayerApplication
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.rules.TestName

/**
 * A test of what reaches the app's own activity as an intent. Each test runs the app over services and a
 * database of its own, so that no queue, share link or card of one test reaches another, and starts with
 * the app closed.
 */
@OptIn(ExperimentalTestApi::class)
abstract class InboundIntentTest {
    private val testName = TestName()
    protected val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(testName).around(DeviceSettingsRule()).around(compose)

    protected val context = instrumentation.targetContext
    private val application = context.applicationContext as TestPracticingPrayerApplication
    private val scope = CoroutineScope(SupervisorJob())
    internal val store = MemoryStore()
    private val made = mutableListOf<AppServices>()

    private val directory: File
        get() = context.cacheDir.resolve("${javaClass.simpleName}-${testName.methodName}")

    protected val services: AppServices get() = application.services

    protected val databasePath: String get() = directory.resolve("prayer_app.db").path

    protected fun string(id: Int) = context.getString(id)

    /** Puts new services over this test's database in the app's place, as a new process would have. */
    protected fun useServices(suppressesOnboarding: Boolean = true) {
        val new = AppServices(
            databasePath = databasePath,
            scope = scope,
            preferences = AppPreferences(store),
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = suppressesOnboarding,
            readSharedFile = { context.contentResolver.readSharedFile(it) },
        )
        new.notificationAuthorization = FakeNotificationAuthorization()
        made += new
        application.replacement = new
    }

    @Before
    fun replaceTheServices() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        useServices()
    }

    protected fun closeTheApp() {
        val open = alive()
        instrumentation.runOnMainSync { open.forEach { it.finishAndRemoveTask() } }
        await("the app's end") { alive().isEmpty().takeIf { it } }
    }

    @After
    fun closeTheAppAndGiveItsServicesBack() {
        closeTheApp()
        application.replacement = null
        scope.cancel()
        made.forEach { it.database?.close() }
        directory.deleteRecursively()
    }

    protected fun named(name: String) = "$name ${testName.methodName.take(38)}"

    /** A file of the test APK's provider, which cannot be opened when [bytes] is null. */
    protected fun fileUri(name: String, bytes: ByteArray?): Uri {
        val uri = Uri.Builder()
            .scheme("content")
            .authority("${instrumentation.context.packageName}.shared")
            .appendPath("$name.prayercard")
        if (bytes != null) {
            uri.appendQueryParameter("d", Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP))
        }
        return uri.build()
    }

    /** As another app sends it. */
    protected fun send(intent: Intent) =
        context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    protected fun <T : Any> await(what: String, read: () -> T?): T {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MILLIS
        while (SystemClock.elapsedRealtime() < deadline) {
            read()?.let { return it }
            Thread.sleep(100)
        }
        throw AssertionError("$what did not come")
    }

    protected fun activities(vararg stages: Stage): List<MainActivity> {
        var found = emptyList<Activity>()
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            found = stages.flatMap { monitor.getActivitiesInStage(it) }
        }
        return found.filterIsInstance<MainActivity>()
    }

    protected fun alive() = activities(
        Stage.PRE_ON_CREATE,
        Stage.CREATED,
        Stage.STARTED,
        Stage.RESUMED,
        Stage.PAUSED,
        Stage.STOPPED,
        Stage.RESTARTED,
    )

    protected fun resumed() = await("the app") { activities(Stage.RESUMED).singleOrNull() }

    protected fun recreate() {
        val old = resumed()
        instrumentation.runOnMainSync { old.recreate() }
        await("the next activity") { activities(Stage.RESUMED).singleOrNull()?.takeIf { it !== old } }
        compose.waitForIdle()
    }

    protected fun destination(label: Int) = hasText(string(label)) and isSelectable()

    protected fun awaitHome() = compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)

    protected fun launch(): MainActivity {
        context.startActivity(
            checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        awaitHome()
        return resumed()
    }

    protected val confirmImport get() = hasText(string(R.string.confirm_import))
    protected val errorTitle get() = hasText(string(R.string.unable_to_import))
    protected val welcome get() = hasText(string(R.string.welcome))

    /** Confirm Import with a field that holds [text]. */
    protected fun awaitImportWith(text: String) {
        compose.waitUntilAtLeastOneExists(hasSetTextAction() and hasText(text), TIMEOUT_MILLIS)
        compose.onNode(confirmImport).assertIsDisplayed()
    }

    protected fun awaitError(message: Int) {
        compose.waitUntilAtLeastOneExists(hasText(string(message)), TIMEOUT_MILLIS)
        compose.onNode(errorTitle).assertIsDisplayed()
    }

    protected fun closeError() {
        compose.onNode(hasText(string(R.string.ok))).performClick()
        compose.waitUntilDoesNotExist(errorTitle, TIMEOUT_MILLIS)
    }

    /** An unchanged Confirm Import closes at once. */
    protected fun closeImport() {
        compose.onNode(hasContentDescription(string(R.string.close)) and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntilDoesNotExist(confirmImport, TIMEOUT_MILLIS)
    }

    protected fun awaitEmptyQueue() {
        await("an empty queue") { services.inboundShare.isIdle.takeIf { it } }
        compose.waitForIdle()
    }

    /** One item is in the queue, and the screen has had its turn to show it. */
    protected fun awaitWaitingItem() {
        await("the item") {
            services.inboundShare.let { it.pendingReads.value == 0 && it.queue.value.isNotEmpty() }.takeIf { it }
        }
        compose.waitForIdle()
    }

    /** Opens the New Tag editor from Home and types [text] in it, and returns its field. */
    protected fun typeInANewTag(text: String): SemanticsMatcher {
        compose.onNode(destination(R.string.tags)).performClick()
        val newTag = hasContentDescription(string(R.string.new_tag))
        compose.waitUntilAtLeastOneExists(newTag, TIMEOUT_MILLIS)
        compose.onNode(newTag).performClick()
        val field = hasSetTextAction() and hasAnyAncestor(isDialog())
        compose.waitUntilAtLeastOneExists(field, TIMEOUT_MILLIS)
        compose.onNode(field).performTextInput(text)
        return field
    }

    protected fun discardTheTag() {
        compose.onNode(hasContentDescription(string(R.string.close)) and hasAnyAncestor(isDialog())).performClick()
        compose.onNode(hasText(string(R.string.discard_changes))).performClick()
    }

    protected companion object {
        const val TIMEOUT_MILLIS = 15_000L
    }
}
