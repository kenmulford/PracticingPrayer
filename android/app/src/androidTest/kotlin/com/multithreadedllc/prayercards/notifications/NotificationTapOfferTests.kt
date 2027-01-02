package com.multithreadedllc.prayercards.notifications

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.backup.RestoreCompletion
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthenticating
import com.multithreadedllc.prayercards.confidential.InMemoryPinStore
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.notifications.NotificationTapHandler
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.reminders.ShownReminder
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** Sets no alarm, and holds or fails a rebuild as a test asks. */
private class GatedReminderCenter : ReminderCenter {
    /** One permit for each rebuild that reached the removal. */
    val removals = Semaphore(0)

    /** While set, a removal waits for it. */
    @Volatile
    var hold: CountDownLatch? = null

    @Volatile
    var failure: Exception? = null

    override fun shownReminders(): List<ShownReminder> = emptyList()

    override fun removeShown(prayerId: Long) = Unit

    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() {
        removals.release()
        hold?.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        failure?.let { throw it }
    }

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

/**
 * A tapped reminder's answer through [AppServices], and the screen's rules for when it is given, over a
 * database of each test's own and a stub in place of the system's prompt.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class NotificationTapOfferTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val center = GatedReminderCenter()
    private val requests = PermissionRequests()
    private var opened: PrayerDatabase? = null

    private var outcome = DeviceOwnerAuthOutcome.Success
    private val reasons = mutableListOf<Int>()

    /** One permit for each prompt that was asked for. */
    private val prompts = Semaphore(0)

    /** While set, a prompt stays open until this completes. */
    private var prompt: CompletableDeferred<DeviceOwnerAuthOutcome>? = null

    private val authenticator = DeviceOwnerAuthenticating { reason ->
        reasons += reason
        prompts.release()
        prompt?.await() ?: outcome
    }

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("NotificationTapOfferTests-${testName.methodName}")

    private val file: File
        get() = directory.resolve("prayer_app.db")

    private fun services() = AppServices(
        databasePath = file.path,
        scope = scope,
        preferences = preferences,
        diagnosticLog = DiagnosticLog(directory),
        reminderCenter = { center },
        openDatabase = { path -> PrayerDatabase.openOrCreate(path).also { opened = it } },
        isOnboardingSuppressed = true,
        authenticator = authenticator,
        pinStore = InMemoryPinStore(),
    ).also { it.notificationAuthorization = FakeNotificationAuthorization() }

    private fun openServices() = services().also { services ->
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
    }

    /** A daily reminder two months old, so that it came due in the last 24 hours at any time of day. */
    private fun PrayerDatabase.addDuePrayer(
        title: String,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ): Long {
        val now = LocalDateTime.now()
        val card = CardMutations(this, preferences)
            .create(CardDraft("Card $title", protectionMode = protection), now)
            .id
        val reminder = PrayerReminder(canNotify = true, frequency = PrayerFrequency.Daily, hour = 9, minute = 0)
        return PrayerStore(this)
            .create(PrayerDraft(prayerCardId = card, title = title, reminder = reminder), now.minusMonths(2))
    }

    private fun AppServices.addDuePrayer(
        title: String = testName.methodName,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ) = checkNotNull(database).addDuePrayer(title, protection)

    private val secretTitle get() = "Secret ${testName.methodName}"

    private fun AppServices.addProtectedPrayer(title: String = secretTitle) =
        addDuePrayer(title, CardProtectionMode.LockedVisible)

    /** A database that is there before the app opens it, as at a launch. */
    private fun createDatabaseWithADuePrayer(
        title: String = testName.methodName,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ): Long = PrayerDatabase.openOrCreate(file.path).use {
        SchemaUpkeep.runAtLaunch(it)
        it.addDuePrayer(title, protection)
    }

    private fun AppServices.awaitTap(): AppServices.ReminderTap = runBlocking {
        withTimeout(TIMEOUT_MILLIS) {
            reminderTap.first {
                it != AppServices.ReminderTap.Reading && it != AppServices.ReminderTap.Starting
            }
        }
    }

    private fun AppServices.takeAndRead(): AppServices.ReminderTap {
        advanceReminderTap(isScreenClear = true)
        return awaitTap()
    }

    private fun AppServices.tapAndRead(prayerId: Long? = null): AppServices.ReminderTap {
        tapHandler.receiveTap(prayerId)
        return takeAndRead()
    }

    /** What opening a waiting page gives, none when it may no longer open. */
    private fun AppServices.openedPages(): List<Long> {
        val pages = mutableListOf<Long>()
        instrumentation.runOnMainSync { openTappedPage { pages += it } }
        return pages
    }

    private fun AppServices.ask() {
        tapAndRead()
        advanceReminderTap(isScreenClear = true)
    }

    private fun offered(tap: AppServices.ReminderTap) =
        (tap as AppServices.ReminderTap.Offered).prayers.map { it.record.id }

    private fun show(services: AppServices) = compose.setContent {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides requests) {
            WithoutKeyboard { PracticingPrayerTheme { AppShell(services) } }
        }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private val question get() = hasText(string(R.string.pray_notified_prayers))

    private fun inDialog(label: Int) = hasText(string(label)) and hasAnyAncestor(isDialog())

    private fun awaitQuestion() = compose.waitUntilAtLeastOneExists(question, TIMEOUT_MILLIS)

    private fun awaitNoQuestion() = compose.waitUntilDoesNotExist(question, TIMEOUT_MILLIS)

    private fun tapReminder(services: AppServices, prayerId: Long? = null) =
        compose.runOnIdle { services.tapHandler.receiveTap(prayerId) }

    private val home get() = hasText(string(R.string.home)) and isSelectable()

    private fun awaitPage(title: String = secretTitle) =
        compose.waitUntilAtLeastOneExists(hasText(title), TIMEOUT_MILLIS)

    private fun awaitNoPage() = compose.waitUntilDoesNotExist(hasText(secretTitle), TIMEOUT_MILLIS)

    private fun awaitPrompt() = assertTrue(prompts.tryAcquire(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))

    @Before
    fun createDirectory() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
    }

    @After
    fun removeWhatTheTestMade() {
        prompt?.complete(DeviceOwnerAuthOutcome.Failed)
        center.hold?.countDown()
        scope.cancel()
        opened?.close()
        directory.deleteRecursively()
    }

    @Test
    fun aTapThatLaunchesTheAppOffersAPrayerDueInTheLast24Hours() {
        val due = createDatabaseWithADuePrayer()
        val services = services()
        services.tapHandler.receiveTap()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }

        assertTrue(due in offered(services.takeAndRead()))
    }

    @Test
    fun aReturnFromTheBackgroundOffersAPrayerThatCameDueAfterTheLastRebuild() {
        val services = openServices()
        val due = services.addDuePrayer()
        val before = NotificationTapHandler.recentlyNotifiedPrayers(checkNotNull(services.database))
        assertFalse(due in before.map { it.record.id })

        assertTrue(due in offered(services.tapAndRead()))
    }

    @Test
    fun nothingIsOfferedWhenTheDatabaseStopsBeingOpenDuringTheRebuild() {
        val services = openServices()
        services.addDuePrayer()
        center.removals.drainPermits()
        val release = CountDownLatch(1)
        center.hold = release
        services.tapHandler.receiveTap()
        services.advanceReminderTap(isScreenClear = true)
        assertTrue(center.removals.tryAcquire(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
        assertEquals(AppServices.ReminderTap.Reading, services.reminderTap.value)

        services.beginRestore()
        release.countDown()

        assertEquals(AppServices.ReminderTap.None, services.awaitTap())
        assertFalse(services.tapHandler.state.value.hasPendingTap)
    }

    @Test
    fun aQuestionStillOpenWhenARestoreStartsWaitsToBeAskedAgain() {
        val services = openServices()
        services.addDuePrayer()
        services.ask()

        services.beginRestore()

        assertEquals(AppServices.ReminderTap.None, services.reminderTap.value)
        assertTrue(services.tapHandler.state.value.hasPendingTap)
    }

    @Test
    fun aTapAndThePermissionDialogWaitForARestoreResultToClose() {
        createDatabaseWithADuePrayer()
        val services = openServices()
        services.notificationAuthorization = FakeNotificationAuthorization(NotificationPermissionStatus.NotDetermined)
        services.showRestoreResult(RestoreCompletion.Everything)
        services.tapHandler.receiveTap()
        show(services)
        compose.waitUntilAtLeastOneExists(inDialog(R.string.everything_restored), TIMEOUT_MILLIS)
        compose.waitForIdle()
        compose.onNode(question).assertDoesNotExist()
        assertEquals(emptyList<String>(), requests.launched)
        assertTrue(services.tapHandler.state.value.hasPendingTap)

        compose.onNode(inDialog(R.string.ok)).performClick()

        awaitQuestion()
    }

    @Test
    fun aTapWaitsWhileTheScreenIsNotClear() {
        val services = openServices()
        services.addDuePrayer()
        services.tapHandler.receiveTap()

        services.advanceReminderTap(isScreenClear = false)

        assertEquals(AppServices.ReminderTap.None, services.reminderTap.value)
        assertTrue(services.tapHandler.state.value.hasPendingTap)
    }

    @Test
    fun anOfferReadUnderSomethingThatOpenedIsDroppedAndReadAgain() {
        val services = openServices()
        val first = services.addDuePrayer()
        assertTrue(first in offered(services.tapAndRead()))
        val second = services.addDuePrayer("${testName.methodName} second")

        services.advanceReminderTap(isScreenClear = false)

        assertEquals(AppServices.ReminderTap.None, services.reminderTap.value)
        assertTrue(services.tapHandler.state.value.hasPendingTap)
        assertTrue(offered(services.takeAndRead()).containsAll(listOf(first, second)))
    }

    @Test
    fun aSecondTapWaitsForTheQuestionAndAsksOnlyWhileAPrayerIsStillTagged() {
        val services = openServices()
        services.addDuePrayer()
        services.ask()
        services.tapHandler.receiveTap()
        services.advanceReminderTap(isScreenClear = false)
        assertTrue(services.reminderTap.value is AppServices.ReminderTap.Asking)
        assertTrue(services.tapHandler.state.value.hasPendingTap)

        checkNotNull(services.database).write { it.execSQL("UPDATE PrayerRequest SET CanNotify = 0") }
        services.closeReminderTap()

        assertEquals(AppServices.ReminderTap.None, services.takeAndRead())
    }

    @Test
    fun prayNowStartsPrayerTimeWithTheOfferedPrayers() {
        val services = openServices()
        val due = services.addDuePrayer()
        services.ask()
        val asked = (services.reminderTap.value as AppServices.ReminderTap.Asking).prayers

        services.prayForTappedReminder()

        assertEquals(AppServices.ReminderTap.None, services.awaitTap())
        val items = checkNotNull(services.prayerSession.value).items.map { it.record.id }
        assertTrue(due in items)
        assertEquals(asked.map { it.record.id }, items)
    }

    @Test
    fun aPrayNowThatCannotReadTheDatabaseSaysSo() {
        val services = openServices()
        services.addDuePrayer()
        services.ask()
        checkNotNull(opened).close()

        services.prayForTappedReminder()

        assertTrue(services.awaitTap() is AppServices.ReminderTap.StartFailed)
        assertNull(services.prayerSession.value)
        services.closeReminderTap()
        assertEquals(AppServices.ReminderTap.None, services.reminderTap.value)
    }

    @Test
    fun aLockedCardsPrayerAndAMissingTagAskNothing() {
        val services = openServices()
        services.addDuePrayer(protection = CardProtectionMode.LockedVisible)
        assertEquals(AppServices.ReminderTap.None, services.tapAndRead())

        services.addDuePrayer("${testName.methodName} open")
        checkNotNull(services.database).write {
            it.execSQL("DELETE FROM PrayerTag WHERE Name = 'Recently Notified'")
        }

        assertEquals(AppServices.ReminderTap.None, services.tapAndRead())
    }

    @Test
    fun afterARebuildThatFailsTheQuestionOffersWhatTheTagHolds() {
        val services = openServices()
        val due = services.addDuePrayer()
        assertTrue(due in offered(services.tapAndRead()))
        services.advanceReminderTap(isScreenClear = true)
        services.closeReminderTap()
        center.failure = IllegalStateException("Heal")

        assertTrue(due in offered(services.tapAndRead()))
    }

    @Test
    fun theDialogsButtonsAreNamedAndCancelBackAndATapOutsideStartNothing() {
        val services = openServices()
        services.addDuePrayer()
        show(services)
        val dismissals = listOf<() -> Unit>(
            { compose.onNode(inDialog(R.string.cancel)).performClick() },
            { compose.pressSystemBack() },
            { compose.tapOutside() },
        )

        dismissals.forEach { dismiss ->
            tapReminder(services)
            awaitQuestion()
            compose.onNode(inDialog(R.string.prayer_time)).assertIsDisplayed()
            listOf(R.string.cancel, R.string.pray_now).forEach {
                compose.onNode(inDialog(it)).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            }

            dismiss()

            awaitNoQuestion()
            assertNull(services.prayerSession.value)
        }
    }

    @Test
    fun anEditorOpenedWhileTheTapIsReadHoldsTheQuestion() {
        val services = openServices()
        services.addDuePrayer()
        show(services)
        center.removals.drainPermits()
        val release = CountDownLatch(1)
        center.hold = release
        tapReminder(services)
        // Waited for through the rule, because what reads the tap runs only while the test pumps frames.
        compose.waitUntil(TIMEOUT_MILLIS) { center.removals.tryAcquire() }

        compose.onNode(hasText(string(R.string.tags)) and isSelectable()).performClick()
        val newTag = hasContentDescription(string(R.string.new_tag))
        compose.waitUntilAtLeastOneExists(newTag, TIMEOUT_MILLIS)
        compose.onNode(newTag).performClick()
        val close = hasContentDescription(string(R.string.close)) and hasAnyAncestor(isDialog())
        compose.waitUntilAtLeastOneExists(close, TIMEOUT_MILLIS)
        release.countDown()

        compose.waitUntil(TIMEOUT_MILLIS) { services.tapHandler.state.value.hasPendingTap }
        compose.onNode(question).assertDoesNotExist()
        compose.onNode(close).performClick()
        awaitQuestion()
    }

    @Test
    fun aDatabaseThatDidNotOpenHoldsTheTapUntilTryingAgainOpensIt() {
        file.writeBytes(ByteArray(4096) { 0x41 })
        val services = openServices()
        services.tapHandler.receiveTap()
        show(services)
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.cant_open_title)), TIMEOUT_MILLIS)
        compose.onNode(question).assertDoesNotExist()
        assertTrue(services.tapHandler.state.value.hasPendingTap)
        assertTrue(file.delete())
        createDatabaseWithADuePrayer()

        compose.onNode(hasText(string(R.string.try_again))).performClick()

        awaitQuestion()
    }

    @Test
    fun thePermissionDialogIsNotAskedForWhileATapIsInHand() {
        createDatabaseWithADuePrayer()
        val services = openServices()
        services.notificationAuthorization = FakeNotificationAuthorization(NotificationPermissionStatus.NotDetermined)
        services.tapHandler.receiveTap()
        show(services)

        awaitQuestion()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), requests.launched)
        compose.onNode(inDialog(R.string.cancel)).performClick()

        compose.waitUntil(TIMEOUT_MILLIS) { requests.launched == listOf(Manifest.permission.POST_NOTIFICATIONS) }
    }

    @Test
    fun aTapOnAProtectedPrayersReminderUnlocksOpensItsPageAndBackGoesHome() {
        val services = openServices()
        val secret = services.addProtectedPrayer()
        show(services)
        compose.onNode(hasText(secretTitle)).assertDoesNotExist()

        tapReminder(services, secret)

        awaitPage()
        compose.onNode(question).assertDoesNotExist()
        assertEquals(listOf(R.string.open_protected_prayer), reasons)
        assertTrue(services.confidential.isUnlocked.value)
        compose.pressSystemBack()
        awaitNoPage()
        compose.onNode(home).assertIsSelected()
    }

    @Test
    fun aLaterLockClosesTheOpenedPage() {
        val services = openServices()
        val secret = services.addProtectedPrayer()
        show(services)
        tapReminder(services, secret)
        awaitPage()

        compose.runOnIdle { services.confidential.relock() }

        awaitNoPage()
    }

    @Test
    fun aTapWhileUnlockedOpensThePageOnHomeWithNoPrompt() {
        val services = openServices()
        val secret = services.addProtectedPrayer()
        runBlocking(Dispatchers.Main) {
            assertTrue(services.confidential.authenticate(R.string.show_confidential_cards))
        }
        reasons.clear()
        show(services)
        compose.onNode(hasText(string(R.string.tags)) and isSelectable()).performClick()

        tapReminder(services, secret)

        awaitPage()
        compose.onNode(home).assertIsSelected()
        assertEquals(emptyList<Int>(), reasons)
    }

    @Test
    fun aTapThatStartsTheAppUnlocksAndThePageStays() {
        val secret = createDatabaseWithADuePrayer(secretTitle, CardProtectionMode.LockedVisible)
        val services = services()
        services.tapHandler.receiveTap(secret)
        show(services)

        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }

        awaitPage()
        compose.waitForIdle()
        compose.waitUntil(TIMEOUT_MILLIS) { services.areSavedPagesChecked.value }
        awaitPage()
        assertEquals(listOf(R.string.open_protected_prayer), reasons)
    }

    @Test
    fun aDatabaseThatDidNotOpenHoldsAProtectedTapUntilTryingAgain() {
        file.writeBytes(ByteArray(4096) { 0x41 })
        val services = openServices()
        services.tapHandler.receiveTap(1)
        show(services)
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.cant_open_title)), TIMEOUT_MILLIS)
        assertEquals(emptyList<Int>(), reasons)
        assertTrue(file.delete())
        assertEquals(1L, createDatabaseWithADuePrayer(secretTitle, CardProtectionMode.LockedVisible))

        compose.onNode(hasText(string(R.string.try_again))).performClick()

        awaitPage()
    }

    @Test
    fun aProtectedTapWaitsForARestoreResultToClose() {
        val services = openServices()
        val secret = services.addProtectedPrayer()
        services.showRestoreResult(RestoreCompletion.Everything)
        services.tapHandler.receiveTap(secret)
        show(services)
        compose.waitUntilAtLeastOneExists(inDialog(R.string.everything_restored), TIMEOUT_MILLIS)
        compose.waitForIdle()
        assertEquals(emptyList<Int>(), reasons)

        compose.onNode(inDialog(R.string.ok)).performClick()

        awaitPage()
    }

    @Test
    fun aRecreationDuringTheUnlockStillOpensThePage() {
        val services = openServices()
        val secret = services.addProtectedPrayer()
        val open = CompletableDeferred<DeviceOwnerAuthOutcome>()
        prompt = open
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides requests) {
                WithoutKeyboard { PracticingPrayerTheme { AppShell(services) } }
            }
        }
        tapReminder(services, secret)
        compose.waitUntil(TIMEOUT_MILLIS) { prompts.tryAcquire() }

        restoration.emulateSavedInstanceStateRestore()
        open.complete(DeviceOwnerAuthOutcome.Success)

        awaitPage()
    }

    @Test
    fun aDeviceWithNoScreenLockAsksThroughTheAppsPinScreen() {
        outcome = DeviceOwnerAuthOutcome.PasscodeNotSet
        val services = openServices()
        val secret = services.addProtectedPrayer()
        show(services)

        tapReminder(services, secret)

        compose.waitUntilAtLeastOneExists(hasText(string(R.string.set_pin)), TIMEOUT_MILLIS)
        compose.onNode(hasText(secretTitle)).assertDoesNotExist()
    }

    @Test
    fun aCancelledUnlockOpensNoPageAndAsksTheUsualQuestion() {
        outcome = DeviceOwnerAuthOutcome.Failed
        val services = openServices()
        val secret = services.addProtectedPrayer()
        services.addDuePrayer()
        show(services)

        tapReminder(services, secret)

        awaitQuestion()
        compose.onNode(hasText(secretTitle)).assertDoesNotExist()
        assertFalse(services.confidential.isUnlocked.value)
    }

    @Test
    fun aCancelledUnlockIsNotAskedAgainWhenTheScreenIsCovered() {
        outcome = DeviceOwnerAuthOutcome.Failed
        val services = openServices()
        val secret = services.addProtectedPrayer()
        val open = services.addDuePrayer()
        val first = offered(services.tapAndRead(secret))
        assertTrue(open in first)
        assertFalse(secret in first)

        services.advanceReminderTap(isScreenClear = false)

        assertTrue(open in offered(services.takeAndRead()))
        assertEquals(1, reasons.size)
    }

    @Test
    fun aTapForAPrayerThatIsNotProtectedOrIsGoneAsksNoUnlock() {
        val services = openServices()
        val open = services.addDuePrayer()
        assertTrue(open in offered(services.tapAndRead(open)))
        services.advanceReminderTap(isScreenClear = true)
        services.closeReminderTap()

        assertTrue(open in offered(services.tapAndRead(open + 1_000)))
        assertEquals(emptyList<Int>(), reasons)
    }

    @Test
    fun aLockBeforeThePageOpensDropsIt() {
        val services = openServices()
        val secret = services.addProtectedPrayer()
        assertEquals(AppServices.ReminderTap.Page(secret), services.tapAndRead(secret))

        instrumentation.runOnMainSync { services.confidential.relock() }

        assertEquals(emptyList<Long>(), services.openedPages())
        assertEquals(AppServices.ReminderTap.None, services.reminderTap.value)
        assertFalse(services.tapHandler.state.value.hasPendingTap)
    }

    @Test
    fun aRestoreResultBeforeThePageOpensDropsIt() {
        val services = openServices()
        val secret = services.addProtectedPrayer()
        assertEquals(AppServices.ReminderTap.Page(secret), services.tapAndRead(secret))

        services.showRestoreResult(RestoreCompletion.Everything)

        assertEquals(emptyList<Long>(), services.openedPages())
        assertEquals(AppServices.ReminderTap.None, services.reminderTap.value)
    }

    @Test
    fun aRestoreThatStartsDropsAWaitingPage() {
        val services = openServices()
        val secret = services.addProtectedPrayer()
        assertEquals(AppServices.ReminderTap.Page(secret), services.tapAndRead(secret))

        services.beginRestore()

        assertEquals(AppServices.ReminderTap.None, services.reminderTap.value)
        assertFalse(services.tapHandler.state.value.hasPendingTap)
    }

    @Test
    fun aLaterTapDoesNotChangeWhichPrayerAnEarlierOneOpensAndIsAnsweredAfterIt() {
        val services = openServices()
        val first = services.addProtectedPrayer()
        val second = services.addProtectedPrayer("Later ${testName.methodName}")
        val open = CompletableDeferred<DeviceOwnerAuthOutcome>()
        prompt = open
        services.tapHandler.receiveTap(first)
        services.advanceReminderTap(isScreenClear = true)
        awaitPrompt()

        services.tapHandler.receiveTap(second)
        open.complete(DeviceOwnerAuthOutcome.Success)

        assertEquals(AppServices.ReminderTap.Page(first), services.awaitTap())
        assertEquals(listOf(first), services.openedPages())
        assertEquals(AppServices.ReminderTap.Page(second), services.takeAndRead())
        assertEquals(1, reasons.size)
    }
}
