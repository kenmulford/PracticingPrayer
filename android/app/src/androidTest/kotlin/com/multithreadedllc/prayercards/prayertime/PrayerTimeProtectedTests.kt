package com.multithreadedllc.prayercards.prayertime

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthenticating
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/**
 * The owner check of a Prayer Time start, from Home over a database of the test's own, with the stub in
 * place of the system's prompt.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeProtectedTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private var services: AppServices? = null

    private var outcome = DeviceOwnerAuthOutcome.Success
    private val reasons = mutableListOf<Int>()

    private val authenticator = DeviceOwnerAuthenticating { reason ->
        reasons += reason
        StubDeviceOwnerAuthenticator(outcome).authenticate(reason)
    }

    private val name: String
        get() = testName.methodName

    private val collectionName: String
        get() = "Collection $name".take(CollectionStore.maxNameLength)

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PrayerTimeProtectedTests-$name")

    @After
    fun closeDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    // A queue of its own, so that no message of an earlier test is shown first.
    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val snackbar = remember { AppSnackbar() }
        PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content) }
    }

    private fun openServices(): AppServices {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
            authenticator = authenticator,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        services = opened
        return opened
    }

    private fun AppServices.addCard(
        title: String,
        boxId: Long = 0,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ): Long = CardMutations(checkNotNull(database), preferences)
        .create(CardDraft(title, boxId, protection), LocalDateTime.now())
        .id

    private fun AppServices.addPrayer(cardId: Long, title: String): Long =
        PrayerStore(checkNotNull(database)).create(PrayerDraft(cardId, title), LocalDateTime.now())

    /** A loose card that is open and one that is Locked, with a prayer each. */
    private fun AppServices.seedCards() {
        addPrayer(addCard("Open card $name"), "Open $name")
        addPrayer(addCard("Locked card $name", protection = CardProtectionMode.LockedVisible), "Secret $name")
    }

    /** A Locked collection, whose one card holds one prayer, beside an open loose card. */
    private fun AppServices.seedLockedCollection(isAnswered: Boolean = false) {
        addPrayer(addCard("Open card $name"), "Open $name")
        val collections = CollectionStore(checkNotNull(database))
        val box = collections.create(collectionName, LocalDateTime.now()).id
        val prayer = addPrayer(addCard("Filed card $name", box), "Secret $name")
        if (isAnswered) {
            PrayerStore(checkNotNull(database)).markAnswered(prayer, now = LocalDateTime.now())
        }
        collections.setProtection(
            box,
            protectAllCards = true,
            mode = CardProtectionMode.LockedVisible,
            now = LocalDateTime.now(),
            ownerVerified = true,
        )
    }

    private fun startOnHome(services: AppServices) {
        compose.setContent { Themed { AppShell(services) } }
        compose.onNode(hasText(string(R.string.home)) and isSelectable()).assertIsSelected()
    }

    private fun unlock(services: AppServices) {
        runBlocking {
            withContext(Dispatchers.Main) { services.confidential.authenticate(R.string.show_confidential_cards) }
        }
        assertTrue(services.confidential.isUnlocked.value)
        reasons.clear()
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun row(text: String) = hasText(text) and hasClickAction()

    private fun await(matcher: SemanticsMatcher) =
        compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun tap(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
    }

    private fun openChoice(label: Int) {
        tap(row(string(R.string.prayer_time)))
        tap(row(string(label)))
    }

    private fun prayedTitles(services: AppServices): Set<String> {
        await(hasContentDescription(string(R.string.close_prayer_time)))
        return services.prayerSession.value?.items.orEmpty().map { it.record.title }.toSet()
    }

    private fun assertAsked() =
        assertEquals(listOf(R.string.start_prayer_time_with_protected), reasons)

    private val lockedRow
        get() = hasContentDescription(compose.activity.getString(R.string.name_locked, collectionName)) and
            isSelectable()

    @Test
    fun whileLockedASuccessfulCheckStartsWithEveryPrayerAndUnlocks() {
        val services = openServices()
        services.seedCards()
        startOnHome(services)

        openChoice(R.string.all_prayers)

        assertEquals(setOf("Open $name", "Secret $name"), prayedTitles(services))
        assertAsked()
        assertTrue(services.confidential.isUnlocked.value)
    }

    @Test
    fun whileLockedACancelledCheckStartsTheUnprotectedPrayersAndStaysLocked() {
        val services = openServices()
        services.seedCards()
        startOnHome(services)
        outcome = DeviceOwnerAuthOutcome.Failed

        openChoice(R.string.all_prayers)

        assertEquals(setOf("Open $name"), prayedTitles(services))
        assertAsked()
        assertFalse(services.confidential.isUnlocked.value)
    }

    @Test
    fun whileUnlockedASuccessfulCheckStartsWithEveryPrayer() {
        val services = openServices()
        services.seedCards()
        startOnHome(services)
        unlock(services)

        openChoice(R.string.all_prayers)

        assertEquals(setOf("Open $name", "Secret $name"), prayedTitles(services))
        assertAsked()
    }

    @Test
    fun whileUnlockedACancelledCheckStartsTheUnprotectedPrayersAndStaysUnlocked() {
        val services = openServices()
        services.seedCards()
        startOnHome(services)
        unlock(services)
        outcome = DeviceOwnerAuthOutcome.Failed

        openChoice(R.string.all_prayers)

        assertEquals(setOf("Open $name"), prayedTitles(services))
        assertAsked()
        assertTrue(services.confidential.isUnlocked.value)
    }

    @Test
    fun aLockAfterTheProtectedPrayersWereReadStartsNothing() {
        val services = openServices()
        services.seedCards()
        unlock(services)
        val items = PrayerTimeLauncher(checkNotNull(services.database))
            .items(PrayerTimeScope.All, isSessionUnlocked = true)
        runBlocking { withContext(Dispatchers.Main) { services.confidential.relock() } }

        assertFalse(services.showPrayerTime(items))
        assertNull(services.prayerSession.value)
    }

    @Test
    fun aLockedCollectionRowIsOneItemWithItsNameLockAndSelectedState() {
        val services = openServices()
        services.seedLockedCollection()
        startOnHome(services)

        openChoice(R.string.by_collection_ellipsis)
        await(lockedRow)

        val count = compose.activity.resources.getQuantityString(R.plurals.prayer_count, 0, 0)
        compose.onNode(lockedRow)
            .assertIsDisplayed()
            .assert(hasText(collectionName))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assert(!hasContentDescription(count))
            .assertIsNotSelected()
            .performClick()
            .assertIsSelected()
        tap(row(string(R.string.start)))

        assertEquals(setOf("Secret $name"), prayedTitles(services))
        assertAsked()
    }

    @Test
    fun aCancelledCheckWithNoUnprotectedPrayerLeavesThePersonOnHome() {
        val services = openServices()
        services.seedLockedCollection()
        startOnHome(services)
        outcome = DeviceOwnerAuthOutcome.Failed

        openChoice(R.string.by_collection_ellipsis)
        tap(lockedRow)
        tap(row(string(R.string.start)))

        compose.waitUntil(TIMEOUT_MILLIS) { reasons.isNotEmpty() }
        compose.waitUntilDoesNotExist(hasText(string(R.string.by_collection)), TIMEOUT_MILLIS)
        compose.waitForIdle()
        assertNull(services.prayerSession.value)
        compose.onNode(hasText(string(R.string.couldnt_start_prayer_time))).assertDoesNotExist()
        compose.onNode(row(string(R.string.prayer_time))).assertIsDisplayed()
        assertFalse(services.confidential.isUnlocked.value)
    }

    @Test
    fun aSuccessfulCheckThatRevealsNoActivePrayerSaysThereIsNothingToPray() {
        val services = openServices()
        services.seedLockedCollection(isAnswered = true)
        startOnHome(services)

        openChoice(R.string.by_collection_ellipsis)
        tap(lockedRow)
        tap(row(string(R.string.start)))

        await(hasText(string(R.string.couldnt_start_prayer_time)))
        compose.onNode(hasText(string(R.string.no_active_prayers_to_pray))).assertIsDisplayed()
        tap(row(string(R.string.ok)))
        assertNull(services.prayerSession.value)
    }
}
