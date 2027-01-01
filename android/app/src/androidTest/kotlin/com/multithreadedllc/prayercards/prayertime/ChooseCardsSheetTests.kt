package com.multithreadedllc.prayercards.prayertime

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.EditorHost
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.assertUncut
import com.multithreadedllc.prayercards.imeHeight
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** A card with [prayers] active prayers. */
private fun chooseCard(id: Long, title: String, prayers: Int = 1) = CardListItem(
    card = PrayerCardRecord(
        id = id,
        title = title,
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        isFavorite = false,
        isSystem = false,
        isImported = false,
        protectionMode = null,
        boxId = null,
        preArchiveBoxId = null,
        systemKey = null,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    activePrayerCount = prayers,
    previewTitles = emptyList(),
    hasAnsweredPrayers = false,
    isMasked = false,
)

private fun loose(cards: List<CardListItem>) =
    if (cards.isEmpty()) emptyList() else listOf(PrayerTimeSection(boxId = 0, box = null, cards = cards))

/** Stands for the read of the cards, and records the search text of each call. */
private class FakeCards(var cards: List<CardListItem>) {
    val searches = CopyOnWriteArrayList<String>()

    @Volatile
    var failure: Exception? = null

    /** A read of one of these search texts waits for its latch. */
    val held = mutableMapOf<String, CountDownLatch>()

    fun read(search: String): List<PrayerTimeSection> {
        searches += search
        held[search]?.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        failure?.let { throw it }
        return loose(cards.filter { it.card.title.contains(search.trim(), ignoreCase = true) })
    }
}

/**
 * "Choose Cards" over reads that a test names, and the way from Home into a session over a database of
 * the test's own, whose cards and prayers carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ChooseCardsSheetTests {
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

    private var isOpen by mutableStateOf(true)
    private val started = mutableListOf<Set<Long>>()
    private var dismissals = 0

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("ChooseCardsSheetTests-${testName.methodName}")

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

    @Composable
    private fun TestSheet(cards: FakeCards) {
        if (isOpen) {
            ChooseCardsSheet(
                eligibleCards = cards::read,
                onStart = { started += it },
                onDismiss = {
                    dismissals++
                    isOpen = false
                },
            )
        }
    }

    private fun show(cards: FakeCards) = compose.setContent { Themed { WithoutKeyboard { TestSheet(cards) } } }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun prayers(count: Int) = compose.activity.resources.getQuantityString(R.plurals.prayer_count, count, count)

    private val screenTitle
        get() = hasText(string(R.string.choose_cards)) and !hasClickAction()

    private fun start() = compose.onNode(hasText(string(R.string.start)) and hasClickAction())

    private fun close() = compose.onNodeWithContentDescription(string(R.string.close))

    private fun field() = compose.onNode(hasSetTextAction())

    private fun row(name: String) = compose.onNode(hasText(name) and isToggleable())

    private fun search(text: String) = field().performTextReplacement(text)

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun awaitGone(text: String) = compose.waitUntilDoesNotExist(hasText(text), TIMEOUT_MILLIS)

    private fun bounds(interaction: SemanticsNodeInteraction): Rect = interaction.fetchSemanticsNode().boundsInRoot

    private fun SemanticsNodeInteraction.px(dp: Int) = dp * fetchSemanticsNode().layoutInfo.density.density

    private fun assertTouchTarget(interaction: SemanticsNodeInteraction) {
        val touch = interaction.fetchSemanticsNode().touchBoundsInRoot
        assertTrue(touch.width >= interaction.px(48) - 1 && touch.height >= interaction.px(48) - 1)
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        return layouts.single()
    }

    private val two = listOf(chooseCard(1, "Alpha card", prayers = 3), chooseCard(2, "Bravo card"))

    @Test
    fun theSpinnerShowsUntilTheFirstReadReturns() {
        val cards = FakeCards(two)
        val gate = CountDownLatch(1)
        cards.held[""] = gate
        show(cards)
        val indicator = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

        compose.onNode(indicator).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.no_cards)).assertDoesNotExist()
        start().assertIsNotEnabled()

        gate.countDown()
        await("Alpha card")
        compose.onNode(indicator).assertDoesNotExist()
    }

    @Test
    fun aRowIsOneCheckboxUnderAHeadingAndTheBarNamesItsControls() {
        show(FakeCards(two))
        await("Alpha card")

        compose.onNode(screenTitle).assertIsDisplayed()
        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        compose.onNode(hasText(string(R.string.loose_cards)) and heading).assertIsDisplayed()
        row("Alpha card").assertIsOff().assertHeightIsAtLeast(56.dp)
            .assert(hasContentDescription(prayers(3)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        row("Bravo card").assert(hasContentDescription(prayers(1)))
        assertTouchTarget(close())
        assertTouchTarget(start())
    }

    @Test
    fun startIsOffUntilACardIsCheckedAndAgainWhenTheLastCheckIsCleared() {
        show(FakeCards(two))
        await("Alpha card")
        start().assertIsNotEnabled()

        row("Alpha card").performClick().assertIsOn()
        start().assertIsEnabled()
        row("Alpha card").performClick().assertIsOff()
        start().assertIsNotEnabled()
    }

    @Test
    fun checksStayWhileTheSearchHidesTheirRowsAndStartTakesThemAll() {
        val cards = FakeCards(two)
        show(cards)
        await("Alpha card")
        row("Alpha card").performClick()
        row("Bravo card").performClick()

        search("  bravo ")
        awaitGone("Alpha card")
        row("Bravo card").assertIsOn()
        start().performClick()

        compose.runOnIdle { assertEquals(listOf(setOf(1L, 2L)), started) }
        compose.onNodeWithContentDescription(string(R.string.clear_text)).performClick()
        await("Alpha card")
        row("Alpha card").assertIsOn()
    }

    @Test
    fun noCardToListSaysNoCardsAndASearchSaysNoResults() {
        show(FakeCards(emptyList()))
        await(string(R.string.no_cards))

        search("peace")

        await(compose.activity.getString(R.string.no_results_for, "peace"))
        compose.onNodeWithText(string(R.string.check_spelling)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.no_cards)).assertDoesNotExist()
        start().assertIsNotEnabled()
    }

    @Test
    fun aReadThatFailsGivesItsMessageAndRetryReadsWithTheSearchText() {
        val cards = FakeCards(two)
        cards.failure = IllegalStateException("The disk is full")
        show(cards)
        await(string(R.string.unable_to_load))
        compose.onNodeWithText("The disk is full").assertIsDisplayed()

        // A message of its own, which shows that the read for the typed text has ended.
        cards.failure = IllegalStateException("The disk is still full")
        search("alpha")
        await("The disk is still full")
        cards.failure = null
        compose.onNodeWithText(string(R.string.retry)).performClick()

        await("Alpha card")
        compose.onNodeWithText("Bravo card").assertDoesNotExist()
        assertEquals("alpha", cards.searches.last())
    }

    @Test
    fun aNewSearchKeepsTheRowsAndAnOlderResultNeverReplacesANewerOne() {
        val cards = FakeCards(two)
        val gate = CountDownLatch(1)
        cards.held["alpha"] = gate
        show(cards)
        await("Alpha card")

        search("alpha")
        compose.waitUntil(TIMEOUT_MILLIS) { "alpha" in cards.searches }
        // The held read has not returned, so the rows of the read before it still show.
        row("Bravo card").assertIsDisplayed()
        search("bravo")
        awaitGone("Alpha card")
        gate.countDown()
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.waitForIdle()

        row("Bravo card").assertIsDisplayed()
        compose.onNodeWithText("Alpha card").assertDoesNotExist()
    }

    @Test
    fun closeAndSystemBackStartNothingAndTheNextOpeningIsEmpty() {
        val cards = FakeCards(two)
        show(cards)
        await("Alpha card")
        row("Alpha card").performClick()
        search("alpha")

        close().performClick()

        compose.runOnIdle {
            assertEquals(1, dismissals)
            isOpen = true
        }
        await("Bravo card")
        row("Alpha card").assertIsOff()
        start().assertIsNotEnabled()

        row("Alpha card").performClick()
        // A window that just opened takes keys only once it has settled.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
        compose.waitUntil(TIMEOUT_MILLIS) { dismissals == 2 }
        compose.onNode(screenTitle).assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<Set<Long>>(), started) }
    }

    @Test
    fun aRestoreKeepsTheSearchTheChecksAndThePlaceInTheList() {
        // The search leaves Apple out, which shows that its result has arrived.
        val cards = FakeCards(listOf(chooseCard(41, "Apple")) + (1L..40L).map { chooseCard(it, "Card number $it") })
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { WithoutKeyboard { TestSheet(cards) } } }
        await("Apple")
        search("card")
        awaitGone("Apple")
        row("Card number 1").performClick()
        // The heading is item 0, so card n is item n.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(40)
        row("Card number 40").assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        await("Card number 40")
        row("Card number 40").assertIsDisplayed()
        field().assertTextContains("card")
        start().assertIsEnabled()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        row("Card number 1").assertIsOn()
    }

    @Test
    fun aCheckedCardThatIsNoLongerListedIsNeitherCountedNorStarted() {
        val cards = FakeCards(two)
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { WithoutKeyboard { TestSheet(cards) } } }
        await("Alpha card")
        row("Alpha card").performClick()
        row("Bravo card").performClick()

        cards.cards = two.take(1)
        restoration.emulateSavedInstanceStateRestore()
        await("Alpha card")
        awaitGone("Bravo card")

        start().performClick()
        compose.runOnIdle { assertEquals(listOf(setOf(1L)), started) }
        row("Alpha card").performClick()
        start().assertIsNotEnabled()
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesTheBarStaysWholeNamesWrapAndEveryRowClearsTheKeyboard() {
        val long = "Healing for a neighbor who is waiting on the results of a long test"
        val sections = loose(
            listOf(chooseCard(1, long, prayers = 3)) + (2L..12L).map { chooseCard(it, "Card number $it") },
        )
        lateinit var dialogView: View
        compose.setContent {
            Themed {
                EditorHost(open = true, dark = false, onDismiss = {}) {
                    val view = LocalView.current
                    SideEffect { dialogView = view }
                    ChooseCardsContent(
                        load = ScopeLoad.Loaded(ChooseCards(sections)),
                        searchText = "",
                        checkedIds = setOf(1),
                        onSearchTextChange = {},
                        onCheckedChange = { _, _ -> },
                        onStart = {},
                        onRetry = {},
                        onClose = {},
                    )
                }
            }
        }
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        val title = layoutOf(string(R.string.choose_cards))
        assertTrue(title.lineCount <= 2)
        assertUncut(string(R.string.choose_cards), title)
        compose.assertOnScreen(close())
        compose.assertOnScreen(start())
        assertUncut(string(R.string.start), layoutOf(string(R.string.start)))
        assertUncut(long, layoutOf(long))
        val name = bounds(compose.onNodeWithText(long, useUnmergedTree = true))
        val count = bounds(compose.onNodeWithText(prayers(3), useUnmergedTree = true))
        assertTrue("the count is under the name", count.top >= name.bottom - 1)

        field().performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(dialogView) > 0 }
        val screen = compose.activity.windowManager.maximumWindowMetrics.bounds
        compose.waitUntil(TIMEOUT_MILLIS) {
            // Scrolled on each look, because a scroll made while the keyboard still rises stops short.
            // The heading is item 0.
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(sections.single().cards.size)
            // A list that the keyboard is still resizing can have no such row yet.
            val last = compose.onAllNodes(hasText("Card number 12") and isToggleable())
                .fetchSemanticsNodes()
                .singleOrNull()
            last != null && last.positionInRoot.y + last.size.height <= screen.height() - imeHeight(dialogView)
        }

        // A keyboard left up would take the next test's Back.
        field().performImeAction()
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(dialogView) == 0 }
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
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        services = opened
        return opened
    }

    private fun AppServices.addCard(
        title: String,
        boxId: Long = 0,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ) = CardMutations(checkNotNull(database), preferences)
        .create(CardDraft(title, boxId, protection), LocalDateTime.now())
        .id

    private fun AppServices.addPrayer(cardId: Long, title: String): Long =
        PrayerStore(checkNotNull(database)).create(PrayerDraft(cardId, title), LocalDateTime.now())

    private fun openChooseCards() {
        compose.onNode(hasText(string(R.string.prayer_time)) and hasClickAction()).performClick()
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.choose_cards_ellipsis)), TIMEOUT_MILLIS)
        compose.onNodeWithText(string(R.string.choose_cards_ellipsis)).performClick()
        compose.waitUntilAtLeastOneExists(screenTitle, TIMEOUT_MILLIS)
    }

    @Test
    fun startFromHomePraysTheCheckedCardsByCollectionAndChooseCardsStaysClosed() {
        val services = openServices()
        val name = testName.methodName
        val box = CollectionStore(checkNotNull(services.database))
            .create("Box $name".take(CollectionStore.maxNameLength), LocalDateTime.now())
            .id
        services.addPrayer(services.addCard("Mike $name", box), "Praying Mike")
        services.addPrayer(services.addCard("Zulu $name"), "Praying Zulu")
        services.addPrayer(services.addCard("Skipped $name"), "Praying skipped")
        services.addPrayer(
            services.addCard("Locked $name", protection = CardProtectionMode.LockedVisible),
            "Praying locked",
        )
        services.addCard("Empty $name")
        compose.setContent { Themed { WithoutKeyboard { AppShell(services) } } }
        compose.onNode(hasText(string(R.string.home)) and isSelectable()).assertExists()

        openChooseCards()
        await("Mike $name")
        compose.onNodeWithText("Locked $name").assertDoesNotExist()
        compose.onNodeWithText("Empty $name").assertDoesNotExist()
        row("Mike $name").performClick()
        row("Zulu $name").performClick()
        search("Mike")
        awaitGone("Zulu $name")
        start().performClick()

        val closePrayerTime = hasContentDescription(string(R.string.close_prayer_time))
        compose.waitUntilAtLeastOneExists(closePrayerTime, TIMEOUT_MILLIS)
        // Loose Cards runs before the collection, though "Mike" sorts before "Zulu".
        assertEquals(
            listOf("Praying Zulu", "Praying Mike"),
            services.prayerSession.value?.items?.map { it.record.title },
        )
        compose.onNode(closePrayerTime).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { services.prayerSession.value == null }
        compose.waitForIdle()
        compose.onNode(screenTitle).assertDoesNotExist()

        openChooseCards()
        await("Zulu $name")
        row("Mike $name").assertIsOff()
        start().assertIsNotEnabled()
        close().performClick()
        compose.waitUntilDoesNotExist(screenTitle, TIMEOUT_MILLIS)
        assertEquals(null, services.prayerSession.value)
    }
}
