package com.multithreadedllc.prayercards.cards

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.PinSheetHost
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.confidential.SystemSecItemStore
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.security.KeyStore
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val HOME = "Protected card change test home"
private const val SHOW = "Show confidential cards"
private const val HIDE = "Hide confidential cards"
private const val UP = "Navigate up"
private const val MORE = "More options"
private const val MOVE_TO = "Move To"
private const val MOVE_TO_ITEM = "Move To…"
private const val ARCHIVE = "Archive"
private const val LOOSE = "Loose Cards"
private const val SET_PIN = "Set PIN"
private const val CLOSE = "Close"
private const val TIMEOUT = 10_000L

/**
 * Changes that would lower a card's protection, from the card page and from a selection, with the stub in
 * place of the system's prompt and the app's own PIN screens for a device with no screen lock.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ProtectedCardChangeTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private var outcome = DeviceOwnerAuthOutcome.Success
    private val prompts = mutableListOf<Int>()
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("ProtectedCardChangeTests-${testName.methodName}")

    private val keyAlias: String
        get() = "ProtectedCardChangeTests-${testName.methodName}"

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

    @Before
    fun openDatabase() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            pinStore = SystemSecItemStore(
                folder = lazy { directory.resolve("pin").apply { mkdirs() } },
                oldRecord = { null },
                keyAlias = keyAlias,
            ),
            authenticator = { reason ->
                prompts += reason
                StubDeviceOwnerAuthenticator(outcome).authenticate(reason)
            },
            snackbar = snackbar,
        )
        runBlocking { withTimeout(TIMEOUT) { services.open().join() } }
    }

    @After
    fun closeDatabase() {
        compose.runOnUiThread { services.pinFlow.cancel() }
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(keyAlias)
    }

    @Test
    fun aCardPageMoveAndArchiveWriteOnlyAfterAPassedCheck() {
        val box = collection(named("Page box"))
        val card = card(named("Page card"), box)
        protect(box, CardProtectionMode.LockedVisible)
        openProtectedCard(named("Page box"), named("Page card"))

        outcome = DeviceOwnerAuthOutcome.Failed
        moveTo(LOOSE)
        awaitPrompts(1)
        assertNothingChanged(card, box)
        chooseFromMore(ARCHIVE)
        awaitPrompts(2)
        assertNothingChanged(card, box)
        compose.onNodeWithContentDescription(MORE).assertIsEnabled()

        outcome = DeviceOwnerAuthOutcome.Success
        moveTo(LOOSE)
        await(hasText("Moved 1 card to $LOOSE"))
        assertEquals(LOOSE_CARDS_ID, boxOf(card))
        assertEquals(List(3) { R.string.change_card_protection }, prompts)

        // Back into it adds protection and asks nothing, and the archive from it asks again.
        moveTo(named("Page box"))
        compose.waitUntil(TIMEOUT) { boxOf(card) == box }
        chooseFromMore(ARCHIVE)
        compose.waitUntil(TIMEOUT) { boxOf(card) == preferences.archivedFolderId.toLong() }
        assertEquals(4, prompts.size)
        compose.waitUntilDoesNotExist(
            hasContentDescription("${named("Page card")}, ${named("Page box")}", substring = true),
            TIMEOUT,
        )
    }

    @Test
    fun aCardPageWithNoScreenLockAsksForThePinAndClosingItChangesNothing() {
        val box = collection(named("Pin box"))
        val card = card(named("Pin card"), box)
        protect(box, CardProtectionMode.LockedVisible)
        openProtectedCard(named("Pin box"), named("Pin card"))
        outcome = DeviceOwnerAuthOutcome.PasscodeNotSet

        chooseFromMore(ARCHIVE)

        await(hasText(SET_PIN))
        closePinScreen()
        assertNothingChanged(card, box)
        compose.onNodeWithContentDescription(MORE).assertIsEnabled()
    }

    @Test
    fun aSelectionKeepsItsCardsUntilAPassedCheckChangesThemAll() {
        val box = collection(named("Picked box"))
        val first = card(named("First card"), box)
        val second = card(named("Second card"), box)
        protect(box, CardProtectionMode.LockedVisible)
        select(named("Picked box"), named("First card"), named("Second card"))

        outcome = DeviceOwnerAuthOutcome.Failed
        compose.onNodeWithContentDescription(MOVE_TO).performClick()
        await(hasText(LOOSE))
        compose.onNodeWithText(LOOSE).performClick()
        awaitPrompts(1)
        compose.onNodeWithText("2 Selected").assertIsDisplayed()
        compose.onNodeWithText(LOOSE).assertDoesNotExist()

        outcome = DeviceOwnerAuthOutcome.PasscodeNotSet
        compose.onNodeWithContentDescription(ARCHIVE).performClick()
        await(hasText(SET_PIN))
        closePinScreen()
        compose.onNodeWithText("2 Selected").assertIsDisplayed()
        assertEquals(listOf(box, box), listOf(boxOf(first), boxOf(second)))
        assertNull(snackbar.hostState.currentSnackbarData)

        outcome = DeviceOwnerAuthOutcome.Success
        compose.onNodeWithContentDescription(ARCHIVE).performClick()

        await(hasText("Archived 2 cards"))
        val archived = preferences.archivedFolderId.toLong()
        assertEquals(listOf(archived, archived), listOf(boxOf(first), boxOf(second)))
        assertEquals(List(3) { R.string.change_card_protection }, prompts)
    }

    @Test
    fun anOpenMoveToSheetDropsAHiddenCollectionWhenTheAppLocks() {
        val box = collection(named("Sheet box"))
        card(named("Sheet card"), box)
        protect(collection(named("Secret box")), CardProtectionMode.Hidden)
        showCollections()
        unlock()
        openCard(named("Sheet box"), named("Sheet card"))
        chooseFromMore(MOVE_TO_ITEM)
        await(hasText(named("Secret box")))

        relock()

        compose.waitUntilDoesNotExist(hasText(named("Secret box")), TIMEOUT)
        compose.onNodeWithText(LOOSE).assertIsDisplayed()
    }

    @Test
    fun theLockTakesDownAMessageThatNamesAHiddenCollection() {
        val box = collection(named("Named box"))
        val card = card(named("Named card"), box)
        val secret = collection(named("Secret box"))
        protect(secret, CardProtectionMode.Hidden)
        showCollections()
        unlock()
        openCard(named("Named box"), named("Named card"))
        moveTo(named("Secret box"))
        val message = "Moved 1 card to ${named("Secret box")}"
        await(hasText(message))
        assertEquals(secret, boxOf(card))

        relock()

        assertNull(snackbar.hostState.currentSnackbarData)
        compose.waitUntilDoesNotExist(hasText(message), TIMEOUT)
        assertEquals(emptyList<Int>(), prompts)
    }

    private fun named(prefix: String) = "$prefix ${testName.methodName.take(12)}"

    private fun showCollections() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                    WithoutKeyboard {
                        PracticingPrayerTheme {
                            AppShell(
                                phase = AppServices.Phase.Open,
                                databaseGeneration = 0,
                                onTryAgain = {},
                                entries = { current ->
                                    entry(AppTab.Home) {
                                        ListScaffold(state = ListContentState.Empty(title = HOME)) {}
                                    }
                                    cardsEntry(services, current)
                                    collectionCardsEntry(services, current)
                                    cardDetailEntries(services, current)
                                },
                            )
                            PinSheetHost(services.pinFlow)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasText("Cards") and isSelectable()).performClick()
        await(hasContentDescription(SHOW))
        compose.waitUntilDoesNotExist(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate), TIMEOUT)
    }

    /** Shows everything with the lock button, and forgets that prompt. */
    private fun unlock() {
        compose.onNodeWithContentDescription(SHOW).performClick()
        await(hasContentDescription(HIDE))
        prompts.clear()
    }

    private fun relock() {
        compose.runOnUiThread { services.confidential.relock() }
        compose.waitForIdle()
    }

    private fun openCard(box: String, title: String) {
        val inList = hasContentDescription("$title, No prayers yet")
        compose.onNode(hasText(box) and hasContentDescription("1 card")).performClick()
        await(inList)
        compose.onNode(inList).performClick()
        await(hasContentDescription(MORE))
        await(hasContentDescription("$title, $box", substring = true))
    }

    private fun openProtectedCard(box: String, title: String) {
        showCollections()
        unlock()
        openCard(box, title)
    }

    private fun select(box: String, first: String, second: String) {
        showCollections()
        unlock()
        compose.onNode(hasText(box) and hasContentDescription("2 cards")).performClick()
        val row = hasContentDescription("$first, No prayers yet")
        await(row)
        compose.onNode(row).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNode(hasContentDescription("$second, No prayers yet")).performClick()
        await(hasText("2 Selected"))
    }

    private fun chooseFromMore(item: String) {
        await(hasContentDescription(MORE))
        compose.onNodeWithContentDescription(MORE).performClick()
        await(hasText(item))
        compose.onNodeWithText(item).performClick()
        compose.waitForIdle()
    }

    private fun moveTo(destination: String) {
        chooseFromMore(MOVE_TO_ITEM)
        // The heading of the sheet, after which its rows are there.
        await(hasText(MOVE_TO))
        await(hasText(destination) and isSelectable())
        compose.onNode(hasText(destination) and isSelectable()).performClick()
        compose.waitForIdle()
    }

    private fun closePinScreen() {
        compose.onNode(hasContentDescription(CLOSE) and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntilDoesNotExist(hasText(SET_PIN), TIMEOUT)
    }

    private fun assertNothingChanged(card: Long, box: Long) {
        compose.waitForIdle()
        assertEquals(box, boxOf(card))
        assertNull(snackbar.hostState.currentSnackbarData)
        compose.onNodeWithText(LOOSE).assertDoesNotExist()
        compose.onNodeWithContentDescription(UP).assertIsDisplayed()
    }

    private fun awaitPrompts(count: Int) = compose.waitUntil(TIMEOUT) { prompts.size == count }

    private fun await(node: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(node, TIMEOUT)

    private fun boxOf(card: Long): Long? = database.read { PrayerCardRecord.fetch(it, card) }?.boxId

    private fun collection(name: String): Long = CollectionStore(database).create(name, now).id

    private fun protect(id: Long, mode: CardProtectionMode) =
        CollectionStore(database).setProtection(id, true, mode, now, ownerVerified = false)

    private fun card(title: String, boxId: Long): Long =
        CardMutations(database, preferences).create(CardDraft(title, boxId), now).id
}
