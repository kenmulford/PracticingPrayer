package com.multithreadedllc.prayercards.cards

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val HOME = "Protected cards test home"
private const val SHOW = "Show confidential cards"
private const val HIDE = "Hide confidential cards"
private const val MASKED = "Protected, locked"
private const val UP = "Navigate up"
private const val TIMEOUT = 10_000L

/** Protected cards from Collections, opened from Home, with the stub in place of the system's prompt. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ProtectedCardsTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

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
        get() = instrumentation.targetContext.cacheDir.resolve("ProtectedCardsTests-${testName.methodName}")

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
            authenticator = { reason ->
                prompts += reason
                StubDeviceOwnerAuthenticator(outcome).authenticate(reason)
            },
        )
        runBlocking { withTimeout(TIMEOUT) { services.open().join() } }
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
    }

    @Test
    fun aLockedRowIsMaskedAndHiddenOnesAreAbsent() {
        val church = collection(named("Mask church"))
        card(named("Open card"), church)
        card(named("Locked card"), church, CardProtectionMode.LockedVisible)
        card(named("Hidden card"), church, CardProtectionMode.Hidden)
        protect(collection(named("Locked box")), CardProtectionMode.LockedVisible)
        protect(collection(named("Hidden box")), CardProtectionMode.Hidden)

        showCollections()

        compose.onNodeWithContentDescription(SHOW).assertIsDisplayed()
        compose.onNode(row(named("Mask church"), "2 cards")).assertIsDisplayed()
        compose.onNode(hasContentDescription("${named("Locked box")}, locked")).assertIsDisplayed()
        compose.onNodeWithText(named("Hidden box")).assertDoesNotExist()

        search(named("Locked card"))
        compose.waitUntilAtLeastOneExists(hasText("No Results for “${named("Locked card")}”"), TIMEOUT)
        search("")
        compose.waitUntilAtLeastOneExists(row(named("Mask church"), "2 cards"), TIMEOUT)

        compose.onNode(row(named("Mask church"), "2 cards")).performClick()
        await(hasContentDescription(MASKED))
        compose.onNode(hasContentDescription(MASKED))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
        compose.onNodeWithText(named("Locked card")).assertDoesNotExist()
        compose.onNodeWithText(named("Hidden card")).assertDoesNotExist()
    }

    @Test
    fun theLockShowsEverythingAndLocksAgain() {
        val church = collection(named("Shown church"))
        card(named("Locked card"), church, CardProtectionMode.LockedVisible)
        card(named("Hidden card"), church, CardProtectionMode.Hidden)
        val box = collection(named("Hidden box"))
        card(named("Boxed card"), box)
        protect(box, CardProtectionMode.Hidden)
        showCollections()

        compose.onNodeWithContentDescription(SHOW).performClick()

        await(row(named("Hidden box"), "1 card"))
        await(row(named("Shown church"), "2 cards"))
        assertEquals(listOf(R.string.show_confidential_cards), prompts)
        compose.onNode(row(named("Shown church"), "2 cards")).performClick()
        await(hasContentDescription("${named("Hidden card")}, Hidden, No prayers yet"))
        compose.onNode(hasContentDescription("${named("Locked card")}, No prayers yet")).assertIsDisplayed()

        compose.onNode(hasContentDescription("${named("Hidden card")}, Hidden, No prayers yet")).performClick()
        await(hasContentDescription("${named("Hidden card")}, Hidden, ${named("Shown church")}", substring = true))

        compose.onNodeWithContentDescription(UP).performClick()
        await(hasContentDescription("${named("Locked card")}, No prayers yet"))
        // Two panes have Collections beside the collection already, which then shows no Navigate up.
        if (compose.onAllNodes(hasContentDescription(UP)).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithContentDescription(UP).performClick()
        }
        await(hasContentDescription(HIDE))
        compose.onNodeWithContentDescription(HIDE).performClick()

        await(hasContentDescription(SHOW))
        compose.waitUntilDoesNotExist(hasText(named("Hidden box")), TIMEOUT)
        await(row(named("Shown church"), "1 card"))
    }

    @Test
    fun aCancelledUnlockLeavesTheScreenAsItWas() {
        // Two panes open the first collection beside the results, which must not be the one that holds the card.
        collection(named("Bare church"))
        card(named("Plain card"), collection(named("Plain church")))
        protect(collection(named("Locked box")), CardProtectionMode.LockedVisible)
        outcome = DeviceOwnerAuthOutcome.Failed
        showCollections()

        compose.onNode(hasContentDescription("${named("Locked box")}, locked")).performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("${named("Locked box")}, locked")).assertIsDisplayed()

        search("Plain")
        await(hasText(named("Plain card")))
        compose.onNodeWithContentDescription(SHOW).performClick()
        compose.waitForIdle()

        compose.onNodeWithContentDescription(SHOW).assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assert(hasText("Plain"))
        compose.onNodeWithText(named("Plain card")).assertIsDisplayed()
        assertEquals(listOf(R.string.open_protected_collection, R.string.show_confidential_cards), prompts)
    }

    @Test
    fun aMaskedCardOpensAfterTheUnlockWithItsName() {
        val church = collection(named("Asking church"))
        card(named("Locked card"), church, CardProtectionMode.LockedVisible)
        showCollections()
        compose.onNode(row(named("Asking church"), "1 card")).performClick()
        await(hasContentDescription(MASKED))

        compose.onNode(hasContentDescription(MASKED)).performClick()

        await(hasContentDescription("${named("Locked card")}, ${named("Asking church")}", substring = true))
        assertEquals(listOf(R.string.open_protected_card), prompts)
    }

    @Test
    fun aLockedCollectionOpensAfterTheUnlockAndClosesWhenTheAppLocks() {
        val box = collection(named("Locked box"))
        card(named("Boxed card"), box)
        protect(box, CardProtectionMode.LockedVisible)
        showCollections()

        compose.onNode(hasContentDescription("${named("Locked box")}, locked")).performClick()

        await(hasContentDescription("${named("Boxed card")}, No prayers yet"))
        // Two panes name it twice, on its row and over its cards.
        compose.onAllNodes(hasText(named("Locked box"))).onFirst().assertIsDisplayed()
        assertEquals(listOf(R.string.open_protected_collection), prompts)

        relock()

        await(hasContentDescription("${named("Locked box")}, locked"))
        await(hasContentDescription(SHOW))
        compose.onNodeWithText(named("Boxed card")).assertDoesNotExist()
    }

    @Test
    fun aLockDuringSelectCardsDropsTheMaskedSelection() {
        val church = collection(named("Picked church"))
        card(named("Open card"), church)
        card(named("Locked card"), church, CardProtectionMode.LockedVisible)
        showCollections()
        compose.onNodeWithContentDescription(SHOW).performClick()
        await(hasContentDescription(HIDE))
        compose.onNode(row(named("Picked church"), "2 cards")).performClick()
        val open = hasContentDescription("${named("Open card")}, No prayers yet")
        val locked = hasContentDescription("${named("Locked card")}, No prayers yet")
        await(open)
        compose.onNode(open).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNode(locked).performClick()
        await(hasText("2 Selected"))

        relock()

        await(hasText("1 Selected"))
        compose.onNode(hasContentDescription(MASKED)).assertIsDisplayed()
        compose.onNodeWithText(named("Locked card")).assertDoesNotExist()
    }

    private fun named(prefix: String) = "$prefix ${testName.methodName.take(12)}"

    private fun showCollections() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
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
                    }
                }
            }
        }
        compose.waitForIdle()
        choose("Cards")
        await(hasContentDescription(SHOW))
        compose.waitUntilDoesNotExist(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate), TIMEOUT)
    }

    private fun choose(destination: String) {
        compose.onNode(hasText(destination) and isSelectable()).performClick()
        compose.waitForIdle()
    }

    private fun await(node: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(node, TIMEOUT)

    private fun relock() {
        compose.runOnUiThread { services.confidential.relock() }
        compose.waitForIdle()
    }

    private fun row(name: String, count: String): SemanticsMatcher = hasText(name) and hasContentDescription(count)

    private fun search(text: String) {
        compose.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun collection(name: String): Long = CollectionStore(database).create(name, now).id

    private fun protect(id: Long, mode: CardProtectionMode) =
        CollectionStore(database).setProtection(id, true, mode, now, ownerVerified = false)

    private fun card(title: String, boxId: Long, mode: CardProtectionMode = CardProtectionMode.Unprotected): Long =
        CardMutations(database, preferences).create(CardDraft(title, boxId, mode), now).id
}
