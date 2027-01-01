package com.multithreadedllc.prayercards

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.cards.cardsEntry
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayers.prayersEntry
import com.multithreadedllc.prayercards.prayers.quickAddEntry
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val HOME = "Announce result test home"

/**
 * The wait and the repeat rule of [AnnounceResult] with states that a test names, and what Collections,
 * Prayers and the card picker post, over a database of the test's own whose rows carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AnnounceResultTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private var isNarrowed by mutableStateOf(false)
    private var search by mutableStateOf("")
    private var text by mutableStateOf<String?>(null)
    private var isOpen by mutableStateOf(true)
    private val messages = mutableListOf<String>()

    private val screen: @Composable () -> Unit = {
        if (isOpen) AnnounceResult(isNarrowed, search, text, announce = { messages += it })
    }

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore()).apply { collectionsBannerDismissed = true }
    private val snackbar = AppSnackbar()
    private var services: AppServices? = null
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("AnnounceResultTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    private fun pass(millis: Long) = compose.mainClock.advanceTimeBy(millis)

    /** Gives the screen a result, and the frames that start its wait. */
    private fun show(search: String, text: String?, isNarrowed: Boolean = true) {
        compose.runOnUiThread {
            this.isNarrowed = isNarrowed
            this.search = search
            this.text = text
        }
        pass(50)
    }

    private fun start() {
        compose.mainClock.autoAdvance = false
        compose.setContent(screen)
        pass(50)
    }

    private fun assertSaid(vararg said: String) = compose.runOnUiThread { assertEquals(said.toList(), messages) }

    @Test
    fun aResultIsSpokenOnceAfterOneSecond() {
        start()

        show("a", "5 cards")
        pass(900)
        assertSaid()

        pass(200)
        assertSaid("5 cards")

        pass(3_000)
        assertSaid("5 cards")
    }

    @Test
    fun aChangeInsideTheSecondReplacesTheWaitingMessage() {
        start()

        show("a", "5 cards")
        pass(600)
        show("ab", "1 card")
        pass(600)
        assertSaid()

        pass(500)
        assertSaid("1 card")
    }

    @Test
    fun theSameSearchAndMessageAreNotSpokenTwiceInARow() {
        start()
        show("a", "5 cards")
        pass(1_100)

        show("a", "4 cards")
        pass(500)
        show("a", "5 cards")
        pass(1_500)

        assertSaid("5 cards")
    }

    @Test
    fun aNewSearchOrANewResultIsSpokenWithTheSameWords() {
        start()
        show("a", "1 card")
        pass(1_100)

        show("b", "1 card")
        pass(1_100)
        show("b", "2 cards")
        pass(1_100)

        assertSaid("1 card", "1 card", "2 cards")
    }

    @Test
    fun aRestoredScreenSaysNothingAgain() {
        val restoration = StateRestorationTester(compose)
        compose.mainClock.autoAdvance = false
        restoration.setContent(screen)
        show("a", "5 cards")
        pass(1_100)
        // Restored while the list loads again, as after the system ended the process.
        show("a", null)

        // The tester needs the clock to run to take the screen down and build it again.
        compose.mainClock.autoAdvance = true
        restoration.emulateSavedInstanceStateRestore()
        compose.mainClock.autoAdvance = false
        show("a", "5 cards")
        pass(1_500)

        assertSaid("5 cards")
    }

    @Test
    fun aListThatIsNotNarrowedSaysNothingAndSpeaksAgainOnceNarrowed() {
        start()
        show("a", "1 card")
        pass(1_100)

        show("  ", null, isNarrowed = false)
        pass(1_500)
        assertSaid("1 card")

        show("a", "1 card")
        pass(1_100)
        assertSaid("1 card", "1 card")
    }

    @Test
    fun aLoadingListSaysNothingAndKeepsWhatWasSaid() {
        start()
        show("a", null)
        pass(1_500)
        assertSaid()

        show("a", "5 cards")
        pass(1_100)
        show("a", null)
        pass(1_500)
        show("a", "5 cards")
        pass(1_500)

        assertSaid("5 cards")
    }

    @Test
    fun aScreenLeftBeforeTheSecondEndsSaysNothing() {
        start()
        show("a", "5 cards")
        pass(500)

        compose.runOnUiThread { isOpen = false }
        pass(1_500)

        assertSaid()
    }

    @Test
    fun aScreenBelowResumedWaitsUntilItIsResumedAgain() {
        start()
        show("a", "5 cards")
        pass(500)

        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        pass(1_500)
        assertSaid()

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        pass(1_100)
        assertSaid("5 cards")
    }

    private fun named(name: String) = "$name ${testName.methodName.take(38)}"

    private fun openDatabase(): PrayerDatabase {
        directory.deleteRecursively()
        directory.mkdirs()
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
        return checkNotNull(opened.database)
    }

    /** One card with one prayer under one tag, all found by "zebra". */
    private fun seed(database: PrayerDatabase) {
        val now = LocalDateTime.of(2026, 3, 10, 9, 0)
        val cardId = CardMutations(database, preferences).create(CardDraft(named("Zebra"), 0), now).id
        val tagId = TagStore(database).createTag(named("Tag"), "#2E5A9A", now).id
        PrayerStore(database).create(PrayerDraft(cardId, named("Zebra healing"), tagIds = listOf(tagId)), now)
    }

    /** The app on Home, with the screens that post results. */
    private fun startApp() {
        val opened = checkNotNull(services)
        compose.setContent {
            CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                PracticingPrayerTheme {
                    AppShell(
                        phase = AppServices.Phase.Open,
                        databaseGeneration = 0,
                        onTryAgain = {},
                        entries = { current ->
                            navigator = current
                            entry(AppTab.Home) { ListScaffold(state = ListContentState.Empty(title = HOME)) {} }
                            cardsEntry(opened, current)
                            prayersEntry(opened, current)
                            quickAddEntry(opened, current)
                        },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun choose(destination: String) {
        compose.onNode(hasText(destination) and isSelectable()).performClick()
        compose.waitForIdle()
    }

    private fun searchField(placeholder: String) = compose.onNode(hasSetTextAction() and hasText(placeholder))

    private fun awaitSaid(message: String) =
        compose.waitUntilAtLeastOneExists(hasContentDescription(message), TIMEOUT_MILLIS)

    @Test
    fun collectionsSpeaksHowManyCardsASearchAndATagLeave() {
        seed(openDatabase())
        startApp()
        choose("Cards")

        searchField("Search Cards").performTextInput("zebra")
        awaitSaid("1 card")

        // Through the filter sheet, whose own window speaks while it is open.
        compose.onNodeWithContentDescription("Filter").performClick()
        compose.waitUntilAtLeastOneExists(hasText(named("Tag")) and hasClickAction(), TIMEOUT_MILLIS)
        compose.onNode(hasText(named("Tag")) and hasClickAction()).performClick()

        awaitSaid("1 card. Filtered by ${named("Tag")}")
    }

    @Test
    fun prayersSpeaksHowManyPrayersASearchLeavesInEachSegment() {
        seed(openDatabase())
        startApp()
        choose("Prayers")

        searchField("Search Prayers").performTextInput("zebra")
        awaitSaid("1 prayer")

        compose.onNode(hasText("Answered") and hasClickAction()).performClick()

        awaitSaid("No Results for “zebra”")
    }

    @Test
    fun theCardPickerFromQuickAddSpeaksHowManyCardsASearchLeaves() {
        seed(openDatabase())
        startApp()
        compose.runOnIdle { navigator.open(EditorRoute.QuickAdd) }
        compose.waitUntilAtLeastOneExists(hasText("Add To"), TIMEOUT_MILLIS)

        compose.onNodeWithContentDescription("Card, Quick Add").performClick()
        compose.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("Search Cards"), TIMEOUT_MILLIS)
        searchField("Search Cards").performTextInput("zebra")
        awaitSaid("1 card")

        // By its words, because a field with words in it no longer has its placeholder.
        searchField("zebra").performTextReplacement("qqq")

        awaitSaid("No Results for “qqq”")
    }
}
