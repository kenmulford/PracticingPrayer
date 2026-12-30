package com.multithreadedllc.prayercards.sharing

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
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
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TestPracticingPrayerApplication
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.notifications.openNotificationSettings
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareCodec
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareEncoding
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 15_000L
private const val SHARE = "https://practicingprayerapp.com/share"

/**
 * Share links and `.prayercard` files that reach the app's own activity as `VIEW` intents. Each test runs
 * the app over services and a database of its own, so that no queue, share link or card of one test reaches
 * another, and starts with the app closed.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class InboundShareTests {
    private val testName = TestName()
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(testName).around(DeviceSettingsRule()).around(compose)

    private val context = instrumentation.targetContext
    private val application = context.applicationContext as TestPracticingPrayerApplication
    private val scope = CoroutineScope(SupervisorJob())
    private val store = MemoryStore()
    private val made = mutableListOf<AppServices>()

    private val directory: File
        get() = context.cacheDir.resolve("InboundShareTests-${testName.methodName}")

    private val services: AppServices get() = application.services

    private fun string(id: Int) = context.getString(id)

    /** Puts new services over this test's database in the app's place, as a new process would have. */
    private fun useServices(suppressesOnboarding: Boolean = true) {
        val new = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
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

    @After
    fun closeTheAppAndGiveItsServicesBack() {
        val open = alive()
        instrumentation.runOnMainSync { open.forEach { it.finishAndRemoveTask() } }
        await("the app's end") { alive().isEmpty().takeIf { it } }
        application.replacement = null
        scope.cancel()
        made.forEach { it.database?.close() }
        directory.deleteRecursively()
    }

    private fun named(name: String) = "$name ${testName.methodName.take(38)}"

    private fun card(name: String) =
        SharePayload.Card(named(name), listOf(SharedPrayer(named("Prayer"), null)))

    private fun link(payload: SharePayload) = (ShareCodec.encode(payload) as ShareEncoding.Link).url

    // The body of a `.prayercard` file is what a link holds after "z.".
    private fun fileBytes(payload: SharePayload): ByteArray =
        Base64.decode(link(payload).substringAfter("d=z."), Base64.URL_SAFE)

    private fun linkIntent(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .setPackage(context.packageName)

    /** A file of the test APK's provider, which cannot be opened when [bytes] is null. */
    private fun fileIntent(name: String, bytes: ByteArray?): Intent {
        val uri = Uri.Builder()
            .scheme("content")
            .authority("${instrumentation.context.packageName}.shared")
            .appendPath("$name.prayercard")
        if (bytes != null) {
            uri.appendQueryParameter("d", Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP))
        }
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri.build(), "application/x-prayercard")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .setPackage(context.packageName)
    }

    /** As another app sends it. */
    private fun send(intent: Intent) = context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun <T : Any> await(what: String, read: () -> T?): T {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MILLIS
        while (SystemClock.elapsedRealtime() < deadline) {
            read()?.let { return it }
            Thread.sleep(100)
        }
        throw AssertionError("$what did not come")
    }

    private fun activities(vararg stages: Stage): List<MainActivity> {
        var found = emptyList<Activity>()
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            found = stages.flatMap { monitor.getActivitiesInStage(it) }
        }
        return found.filterIsInstance<MainActivity>()
    }

    private fun alive() = activities(
        Stage.PRE_ON_CREATE,
        Stage.CREATED,
        Stage.STARTED,
        Stage.RESUMED,
        Stage.PAUSED,
        Stage.STOPPED,
        Stage.RESTARTED,
    )

    private fun resumed() = await("the app") { activities(Stage.RESUMED).singleOrNull() }

    private fun recreate() {
        val old = resumed()
        instrumentation.runOnMainSync { old.recreate() }
        await("the next activity") { activities(Stage.RESUMED).singleOrNull()?.takeIf { it !== old } }
        compose.waitForIdle()
    }

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun launch(): MainActivity {
        context.startActivity(
            checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        return resumed()
    }

    private val confirmImport get() = hasText(string(R.string.confirm_import))
    private val errorTitle get() = hasText(string(R.string.unable_to_import))
    private val welcome get() = hasText(string(R.string.welcome))

    /** Confirm Import with [name] as its Card Title. */
    private fun awaitImport(name: String) {
        compose.waitUntilAtLeastOneExists(hasSetTextAction() and hasText(named(name)), TIMEOUT_MILLIS)
        compose.onNode(confirmImport).assertIsDisplayed()
    }

    private fun awaitError(message: Int) {
        compose.waitUntilAtLeastOneExists(hasText(string(message)), TIMEOUT_MILLIS)
        compose.onNode(errorTitle).assertIsDisplayed()
    }

    /** An unchanged Confirm Import closes at once. */
    private fun closeImport() {
        compose.onNode(hasContentDescription(string(R.string.close)) and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntilDoesNotExist(confirmImport, TIMEOUT_MILLIS)
    }

    private fun awaitEmptyQueue() {
        await("an empty queue") { services.inboundShare.isIdle.takeIf { it } }
        compose.waitForIdle()
    }

    /** One item is in the queue, and the screen has had its turn to show it. */
    private fun awaitWaitingItem() {
        await("the item") {
            services.inboundShare.let { it.pendingReads.value == 0 && it.queue.value.isNotEmpty() }.takeIf { it }
        }
        compose.waitForIdle()
    }

    @Test
    fun aLinkWithTheAppClosedOpensConfirmImport() {
        assertEquals(emptyList<MainActivity>(), alive())

        send(linkIntent(link(card("Linked"))))

        awaitImport("Linked")
    }

    @Test
    fun aLinkWithTheAppOpenReachesTheRunningScreen() {
        val app = launch()

        send(linkIntent(link(card("Linked"))))

        awaitImport("Linked")
        assertEquals(listOf(app), alive())
    }

    @Test
    fun aFileWithTheAppClosedOpensConfirmImport() {
        assertEquals(emptyList<MainActivity>(), alive())

        send(fileIntent("closed", fileBytes(card("Filed"))))

        awaitImport("Filed")
    }

    @Test
    fun aFileWithTheAppOpenReachesTheRunningScreen() {
        val app = launch()

        send(fileIntent("open", fileBytes(card("Filed"))))

        awaitImport("Filed")
        assertEquals(listOf(app), alive())
    }

    @Test
    fun aLinkClosesASystemPageOpenedOverTheApp() {
        val app = launch()
        instrumentation.runOnMainSync { openNotificationSettings(app) }
        await("Settings over the app") { activities(Stage.STOPPED).firstOrNull { it === app } }

        send(linkIntent(link(card("Linked"))))

        awaitImport("Linked")
        assertEquals(app, resumed())
        assertEquals(listOf(app), alive())
    }

    @Test
    fun rotationAndRecreationImportALinkOnce() {
        send(linkIntent(link(card("Once"))))
        awaitImport("Once")

        recreate()

        awaitImport("Once")
        assertEquals(1, services.inboundShare.queue.value.size)
        closeImport()
        awaitEmptyQueue()

        recreate()

        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        compose.onNode(confirmImport).assertDoesNotExist()
        assertTrue(services.inboundShare.isIdle)
    }

    @Test
    fun theErrorDialogSurvivesRecreationAndOkClosesIt() {
        send(linkIntent("$SHARE/r?v=2&d=z.AAAA"))
        awaitError(R.string.invalid_shared_prayer_link)
        compose.onNode(hasText(string(R.string.ok)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))

        recreate()

        awaitError(R.string.invalid_shared_prayer_link)
        compose.onNode(hasText(string(R.string.ok))).performClick()
        compose.waitUntilDoesNotExist(errorTitle, TIMEOUT_MILLIS)
        awaitEmptyQueue()

        recreate()

        compose.onNode(errorTitle).assertDoesNotExist()
    }

    @Test
    fun errorsShowOneAtATimeAndBackOrATapOutsideLetsTheNextShow() {
        launch()
        send(linkIntent("$SHARE/c?v=2&d=z.AAAA"))
        awaitError(R.string.invalid_shared_card_link)
        send(linkIntent("$SHARE/r?v=3&d=x"))
        send(fileIntent("unopenable", bytes = null))
        await("all three") { (services.inboundShare.queue.value.size == 3).takeIf { it } }
        compose.onNode(hasText(string(R.string.shared_from_newer_version))).assertDoesNotExist()

        compose.tapOutside()

        awaitError(R.string.shared_from_newer_version)
        compose.pressSystemBack()

        awaitError(R.string.invalid_shared_card_file)
        compose.onNode(hasText(string(R.string.ok))).performClick()
        compose.waitUntilDoesNotExist(errorTitle, TIMEOUT_MILLIS)
        awaitEmptyQueue()
        compose.onNode(destination(R.string.home)).assertIsDisplayed()
    }

    @Test
    @LargestSizes
    fun theErrorFitsAtTheLargestTextAndDisplaySize() {
        send(linkIntent("$SHARE/r?v=3&d=x"))
        awaitError(R.string.shared_from_newer_version)

        compose.onNode(hasText(string(R.string.shared_from_newer_version))).assertIsDisplayed()
        compose.assertOnScreen(compose.onNode(hasText(string(R.string.ok))))
    }

    @Test
    fun aShareLinkHoldsWelcomeBackAlsoInANewProcessAndKeepsTheStage() {
        useServices(suppressesOnboarding = false)

        send(linkIntent(link(card("First"))))

        awaitImport("First")
        compose.onNode(welcome).assertDoesNotExist()
        closeImport()
        awaitEmptyQueue()
        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        compose.onNode(welcome).assertDoesNotExist()
        assertEquals("Welcome", store.values["OnboardingStep"])
        assertNull(store.values["OnboardingComplete"])

        // What a process that the system ended comes back to: new services, and the saved instance state.
        val before = services
        useServices(suppressesOnboarding = false)
        assertNotEquals(before, services)
        recreate()

        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        compose.onNode(welcome).assertDoesNotExist()
        assertTrue(services.onboarding.isDeepLinkSession)
        assertEquals("Welcome", store.values["OnboardingStep"])
    }

    @Test
    fun aFileWaitsBehindWelcome() {
        useServices(suppressesOnboarding = false)

        send(fileIntent("first", fileBytes(card("Waiting"))))

        compose.waitUntilAtLeastOneExists(welcome, TIMEOUT_MILLIS)
        awaitWaitingItem()
        compose.onNode(confirmImport).assertDoesNotExist()

        compose.onNode(hasText(string(R.string.skip_tour))).performClick()

        awaitImport("Waiting")
    }

    @Test
    fun anItemWaitsForAnEditorAndKeepsTheTypedText() {
        launch()
        compose.onNode(destination(R.string.tags)).performClick()
        val newTag = hasContentDescription(string(R.string.new_tag))
        compose.waitUntilAtLeastOneExists(newTag, TIMEOUT_MILLIS)
        compose.onNode(newTag).performClick()
        val field = hasSetTextAction() and hasAnyAncestor(isDialog())
        compose.waitUntilAtLeastOneExists(field, TIMEOUT_MILLIS)
        compose.onNode(field).performTextInput(named("Typed"))

        send(linkIntent(link(card("Later"))))

        awaitWaitingItem()
        compose.onNode(field).assert(hasText(named("Typed")))
        compose.onNode(confirmImport).assertDoesNotExist()
        compose.onNode(hasContentDescription(string(R.string.close)) and hasAnyAncestor(isDialog())).performClick()
        compose.onNode(hasText(string(R.string.discard_changes))).performClick()

        awaitImport("Later")
    }

    @Test
    fun aWaitingReminderTapIsTakenAfterTheQueueIsEmpty() {
        launch()
        send(linkIntent("$SHARE/r?v=3&d=x"))
        awaitError(R.string.shared_from_newer_version)

        instrumentation.runOnMainSync { services.tapHandler.receiveTap() }
        compose.waitForIdle()

        assertNotNull(services.tapHandler.state.value.takeIf { it.hasPendingTap })
        compose.onNode(hasText(string(R.string.ok))).performClick()
        await("the tap's turn") { (!services.tapHandler.state.value.hasPendingTap).takeIf { it } }
    }
}
