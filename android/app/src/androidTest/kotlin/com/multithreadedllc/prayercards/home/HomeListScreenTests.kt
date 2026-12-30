package com.multithreadedllc.prayercards.home

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerInteractionRecorder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.homeMetrics
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private val PHONE = DpSize(400.dp, 800.dp)

private val ACTIVE = samplePrayer(1, "Peace for Eli", "Sarah Mitchell")
private val ANSWERED = samplePrayer(2, "Knee surgery", "Sarah Mitchell", answeredOn = LocalDate.of(2025, 12, 29))

private val EMPTY_WORDS = mapOf(
    HomeListScope.Overdue to R.string.all_prayed_for,
    HomeListScope.Unanswered to R.string.no_unanswered_prayers,
    HomeListScope.ActiveCards to R.string.no_active_cards,
    HomeListScope.AnsweredOnThisDay to R.string.no_answered_prayers,
)

private val TITLES = mapOf(
    HomeListScope.Overdue to R.string.been_a_while,
    HomeListScope.Unanswered to R.string.unanswered,
    HomeListScope.ActiveCards to R.string.active_cards,
    HomeListScope.AnsweredOnThisDay to R.string.answered_on_this_day,
)

private val IS_HEADING = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

/** In memory, so that no test writes the app's settings. */
private class HomeListStore : KeyValueStore {
    private val values = mutableMapOf<String, Any>()

    override fun get(key: String): Any? = values[key]

    override fun putBoolean(key: String, value: Boolean) {
        values[key] = value
    }

    override fun putInt(key: String, value: Int) {
        values[key] = value
    }

    override fun putString(key: String, value: String) {
        values[key] = value
    }
}

/** So that no test sets an alarm. */
private object NoReminders : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

private fun flat(vararg items: PrayerListItem) =
    HomeListUiState(HomeListRows.Loaded(listOf(HomeListSection(0, null, items.toList()))))

private fun empty() = HomeListUiState(HomeListRows.Loaded(emptyList()))

/**
 * The lists with states that a test names, and their flows through the app over a database of the
 * test's own, whose collection, cards and prayers carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class HomeListScreenTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val calls = mutableListOf<String>()
    private val actions = HomeListActions(
        onNavigateUp = { calls += "up" },
        onRetry = { calls += "retry" },
        onOpen = { calls += "open $it" },
        onSetAnswered = { id, answered -> calls += "answered $id $answered" },
        onRequestDelete = { calls += "askDelete $it" },
        onConfirmDelete = { calls += "delete" },
        onDismissDelete = { calls += "dismiss" },
        onResultShown = { calls += "resultShown" },
        onFailureShown = { calls += "failureShown" },
        onPray = { calls += "pray" },
    )
    private var scopeShown by mutableStateOf(HomeListScope.Unanswered)
    private var state by mutableStateOf(HomeListUiState())

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(HomeListStore())
    private var services: AppServices? = null
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("HomeListScreenTests-${testName.methodName}")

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

    private fun show(
        list: HomeListScope,
        initial: HomeListUiState,
        size: DpSize = PHONE,
        fontScale: Float = 1f,
    ) {
        scopeShown = list
        state = initial
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                Themed { HomeListContent(scopeShown, state, actions) }
            }
        }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun rowNode(title: String) = compose.onNode(row(title))

    private fun heading(text: String) = compose.onNode(hasText(text) and IS_HEADING)

    private fun headings(text: String) = compose.onAllNodes(hasText(text) and IS_HEADING)

    private fun navigateUp() = compose.onNodeWithContentDescription(string(R.string.navigate_up))

    private fun menuItem(id: Int) = compose.onNode(hasText(string(id)) and hasClickAction())

    private fun question(name: String) = compose.activity.getString(R.string.delete_named, name)

    private fun top(text: String) =
        compose.onNode(hasText(text) and IS_HEADING).fetchSemanticsNode().boundsInRoot.top

    private fun rowTop(title: String) = rowNode(title).fetchSemanticsNode().boundsInRoot.top

    private fun longPress(title: String) {
        rowNode(title).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun awaitDialogFocus() = compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }

    private fun assertNoSearchChoicesOrFloatingButton() {
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        listOf(R.string.active, R.string.answered, R.string.all).forEach {
            compose.onNode(hasText(string(it)) and hasClickAction()).assertDoesNotExist()
        }
        listOf("Prayer Time", "Pray", "Share", string(R.string.new_prayer)).forEach {
            compose.onNode(hasText(it) or hasContentDescription(it)).assertDoesNotExist()
        }
    }

    @Test
    fun eachListHasItsTitleAndNavigateUp() {
        show(HomeListScope.Overdue, flat(ACTIVE))

        TITLES.forEach { (list, title) ->
            compose.runOnIdle { scopeShown = list }

            compose.onNodeWithText(string(title)).assertIsDisplayed()
            assertNoSearchChoicesOrFloatingButton()
            navigateUp().performClick()
        }
        assertEquals(List(TITLES.size) { "up" }, calls)
    }

    @Test
    fun eachEmptyListHasItsOwnWordsAndNoButton() {
        show(HomeListScope.Overdue, empty())

        EMPTY_WORDS.forEach { (list, words) ->
            compose.runOnIdle { scopeShown = list }

            compose.onNodeWithText(string(words)).assertIsDisplayed()
            compose.onNodeWithText(string(R.string.retry)).assertDoesNotExist()
            compose.onNodeWithText(string(R.string.add_prayer)).assertDoesNotExist()
            assertNoSearchChoicesOrFloatingButton()
        }
    }

    @Test
    fun theFirstReadShowsAnIndicatorAndNoRows() {
        show(HomeListScope.Unanswered, HomeListUiState())

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.unanswered)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.no_unanswered_prayers)).assertDoesNotExist()
    }

    @Test
    fun aFailedReadOffersToRetry() {
        show(HomeListScope.ActiveCards, HomeListUiState(HomeListRows.Failed))

        compose.onNodeWithText(string(R.string.cant_load_prayers)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.retry)).performClick()

        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun activeCardsHeadsEachCardAndKeepsTwoOfOneNameApart() {
        val other = samplePrayer(3, "Rest this month", "Sarah Mitchell")
        show(
            HomeListScope.ActiveCards,
            HomeListUiState(
                HomeListRows.Loaded(
                    listOf(
                        HomeListSection(1, "Sarah Mitchell", listOf(ACTIVE)),
                        HomeListSection(2, "Sarah Mitchell", listOf(other)),
                    ),
                ),
            ),
        )

        headings("Sarah Mitchell").assertCountEquals(2)
        val tops = headings("Sarah Mitchell").fetchSemanticsNodes().map { it.boundsInRoot.top }
        assertTrue(tops[0] < rowTop(ACTIVE.record.title))
        assertTrue(rowTop(ACTIVE.record.title) < tops[1])
        assertTrue(tops[1] < rowTop(other.record.title))
        // The row still names its card under the title.
        rowNode(ACTIVE.record.title).assert(hasText("Sarah Mitchell"))
    }

    @Test
    fun beenAWhileShowsTheDaysTheHeadingsAndWhenEachWasLastPrayed() {
        val today = LocalDate.of(2026, 12, 29)
        val items = listOf("Today", "Yesterday", "This year", "Another year")
            .mapIndexed { index, title -> samplePrayer(index + 1L, title, "Small Group") }
        val prayed = listOf(today, today.minusDays(1), LocalDate.of(2026, 11, 3), LocalDate.of(2025, 12, 3))
        val loaded = HomeListRows.Loaded(
            listOf(HomeListSection(1, "Small Group", items, HomeListCollection.Listed(5, "Church"))),
            OverdueDetails(
                days = 1,
                readAt = today.atTime(9, 30),
                lastPrayed = items.zip(prayed).associate { (item, day) -> item.record.id to day.atTime(9, 0) },
            ),
        )
        show(HomeListScope.Overdue, HomeListUiState(loaded))

        compose.onNodeWithText(compose.activity.resources.getQuantityString(R.plurals.not_prayed_in_days, 1, 1))
            .assertIsDisplayed()
        heading("Church").assertIsDisplayed()
        heading("Small Group").assertIsDisplayed()
        compose.onNode(hasText(string(R.string.pray)) and hasClickAction()).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("pray"), calls) }
        assertTrue(top("Church") < top("Small Group"))
        rowNode("Today").assert(hasText(string(R.string.last_prayed_today)))
        rowNode("Yesterday").assert(hasText(string(R.string.last_prayed_yesterday)))
        rowNode("This year")
            .assert(hasText(compose.activity.getString(R.string.last_prayed_date, "November 3")))
        rowNode("Another year")
            .assert(hasText(compose.activity.getString(R.string.last_prayed_date, "December 3, 2025")))
        rowNode("Today").assert(!hasText("Small Group"))

        compose.runOnIdle {
            state = HomeListUiState(
                loaded.copy(
                    sections = listOf(loaded.sections.single().copy(collection = HomeListCollection.LooseCards)),
                    overdue = loaded.overdue?.copy(days = 30),
                ),
            )
        }

        heading(string(R.string.loose_cards)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.resources.getQuantityString(R.plurals.not_prayed_in_days, 30, 30))
            .assertIsDisplayed()
    }

    @Test
    fun aSwipeEachWayMarksOrAsksToDelete() {
        show(HomeListScope.Unanswered, flat(ACTIVE))

        listOf(HomeListScope.Overdue, HomeListScope.Unanswered, HomeListScope.ActiveCards).forEach { list ->
            compose.runOnIdle {
                scopeShown = list
                calls.clear()
            }

            rowNode(ACTIVE.record.title).performTouchInput { swipeRight() }
            compose.waitForIdle()
            rowNode(ACTIVE.record.title).performTouchInput { swipeLeft() }
            compose.waitForIdle()

            assertEquals(listOf("answered 1 true", "askDelete 1"), calls)
        }

        compose.runOnIdle {
            scopeShown = HomeListScope.AnsweredOnThisDay
            state = flat(ANSWERED)
            calls.clear()
        }
        rowNode(ANSWERED.record.title).performTouchInput { swipeRight() }
        compose.waitForIdle()
        rowNode(ANSWERED.record.title).performTouchInput { swipeLeft() }
        compose.waitForIdle()

        assertEquals(listOf("answered 2 false", "askDelete 2"), calls)
    }

    @Test
    fun aLongPressOffersMarkAndDeleteAndSoDoesAScreenReader() {
        show(HomeListScope.Unanswered, flat(ACTIVE))
        val title = ACTIVE.record.title

        assertEquals(
            listOf(R.string.mark_answered, R.string.delete).map(::string),
            rowNode(title).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label },
        )
        longPress(title)
        compose.onNodeWithText(string(R.string.edit)).assertDoesNotExist()
        compose.onNodeWithText("Pray").assertDoesNotExist()
        compose.onNodeWithText("Share").assertDoesNotExist()
        menuItem(R.string.mark_answered).performClick()
        compose.waitForIdle()
        longPress(title)
        menuItem(R.string.delete).performClick()
        rowNode(title).performClick()

        assertEquals(listOf("answered 1 true", "askDelete 1", "open 1"), calls)
    }

    @Test
    fun theDeleteQuestionAnswersWithItsButtonsBackAndATapOutside() {
        show(HomeListScope.Unanswered, flat(ACTIVE).copy(deletingId = 1))
        awaitDialogFocus()

        compose.onNodeWithText(question(ACTIVE.record.title)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.delete_prayer)).performClick()
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.pressSystemBack()
        compose.tapOutside()

        compose.waitUntil(TIMEOUT_MILLIS) { calls.size == 4 }
        assertEquals(listOf("delete", "dismiss", "dismiss", "dismiss"), calls)
    }

    @Test
    fun aFailedChangeShowsItsDialogUntilOk() {
        show(HomeListScope.Unanswered, flat(ACTIVE).copy(failure = ChangeFailure("The disk is full")))

        compose.onNodeWithText(string(R.string.couldnt_update_prayer)).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.ok)).performClick()

        assertEquals(listOf("failureShown"), calls)
        compose.onNodeWithText(string(R.string.prayer_deleted)).assertDoesNotExist()
    }

    @Test
    fun aResultShowsOverAnEmptyList() {
        show(HomeListScope.Unanswered, empty().copy(result = R.string.prayer_deleted))

        compose.waitUntilAtLeastOneExists(hasText(string(R.string.prayer_deleted)), TIMEOUT_MILLIS)
        compose.onNodeWithText(string(R.string.no_unanswered_prayers)).assertIsDisplayed()
        assertEquals(listOf("resultShown"), calls)
    }

    @Test
    fun atTheLargestTextTheTitleShowsInFull() {
        show(HomeListScope.AnsweredOnThisDay, empty(), size = DpSize(320.dp, 640.dp), fontScale = 2f)

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(string(R.string.answered_on_this_day), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()

        assertTrue(layout.lineCount <= 2)
        assertFalse(layout.hasVisualOverflow)
    }

    private fun openServices(): AppServices {
        directory.deleteRecursively()
        directory.mkdirs()
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        services = opened
        return opened
    }

    private val AppServices.db get() = checkNotNull(database)

    private fun AppServices.addCollection(name: String) =
        CollectionStore(db).create(name, LocalDateTime.now()).id

    private fun AppServices.addCard(
        title: String,
        boxId: Long = 0,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ) = CardMutations(db, preferences)
        .create(CardDraft(title, boxId = boxId, protectionMode = protection), LocalDateTime.now())
        .id

    /** A prayer last prayed [daysAgo], or never prayed. */
    private fun AppServices.addPrayer(cardId: Long, title: String, daysAgo: Long? = null): Long {
        val id = PrayerStore(db).create(PrayerDraft(cardId, title), LocalDateTime.now())
        if (daysAgo != null) {
            PrayerInteractionRecorder(db).recordPrayed(listOf(id), LocalDateTime.now().minusDays(daysAgo))
        }
        return id
    }

    /** Answered on today's month and day, four years back so that February 29 has one too. */
    private fun AppServices.answerAYearBack(id: Long) {
        val now = LocalDateTime.now()
        PrayerStore(db).markAnswered(id, answeredDate = now.minusYears(4), now = now)
    }

    @Composable
    private fun Shell(services: AppServices) {
        Themed {
            AppShell(
                phase = AppServices.Phase.Open,
                databaseGeneration = 0,
                onTryAgain = {},
                entries = { current ->
                    navigator = current
                    homeListEntries(services, current)
                },
            )
        }
    }

    /** Opens a list from Home, where every test starts. */
    private fun open(key: NavKey) {
        compose.waitForIdle()
        assertEquals(AppTab.Home, compose.runOnIdle { navigator.tab })
        compose.runOnIdle { navigator.open(key) }
        compose.waitForIdle()
    }

    private fun topKey() = compose.runOnIdle { navigator.stack(AppTab.Home).last() }

    private fun backHome() {
        navigateUp().performClick()
        compose.waitForIdle()
        assertEquals(AppTab.Home, topKey())
    }

    private fun await(title: String) = compose.waitUntilAtLeastOneExists(row(title), TIMEOUT_MILLIS)

    private fun awaitGone(title: String) = compose.waitUntilDoesNotExist(row(title), TIMEOUT_MILLIS)

    private fun awaitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    @Test
    fun homeCounts() {
        val services = openServices()
        val name = testName.methodName
        val church = services.addCollection("Church $name")
        val card = services.addCard("Card $name", boxId = church)
        services.addPrayer(card, "Forty $name", daysAgo = 40)
        services.addPrayer(card, "Ninety $name", daysAgo = 90)
        services.addPrayer(services.addCard("Twin $name"), "Sixty $name", daysAgo = 60)
        val twin = services.addCard("Twin $name")
        services.addPrayer(twin, "Never $name")
        services.addPrayer(twin, "Recent $name", daysAgo = 2)
        val thankful = services.addPrayer(card, "Thankful $name")
        services.answerAYearBack(thankful)
        val archived = services.addCard("Archived card $name")
        services.addPrayer(archived, "Archived $name", daysAgo = 100)
        CardMutations(services.db, preferences).archive(archived, LocalDateTime.now(), ownerVerified = true)
        listOf("Locked" to CardProtectionMode.LockedVisible, "Hidden" to CardProtectionMode.Hidden)
            .forEach { (words, mode) ->
                val protected = services.addCard("$words card $name", protection = mode)
                services.addPrayer(protected, "$words $name", daysAgo = 100)
            }
        val metrics = services.db.homeMetrics(LocalDateTime.now(), 30, isSessionUnlocked = false)
        fun assertLeftOut() = listOf("Archived", "Locked", "Hidden").forEach {
            rowNode("$it $name").assertDoesNotExist()
            compose.onNodeWithText("$it card $name").assertDoesNotExist()
        }
        compose.setContent { Shell(services) }

        open(HomeRoute.Overdue)
        await("Forty $name")
        assertEquals(3, metrics.overdue.size)
        rowNode("Never $name").assertDoesNotExist()
        rowNode("Recent $name").assertDoesNotExist()
        assertLeftOut()
        // The collection that holds the longest wait comes first, and its prayers stay together.
        val order = listOf(
            top("Church $name"),
            top("Card $name"),
            rowTop("Ninety $name"),
            rowTop("Forty $name"),
            top(string(R.string.loose_cards)),
            top("Twin $name"),
            rowTop("Sixty $name"),
        )
        assertEquals(order.sorted(), order)
        rowNode("Forty $name").performClick()
        assertEquals(HomeRoute.Prayer(metrics.overdue.last().id), topKey())
        compose.runOnIdle { navigator.goBack() }
        compose.waitForIdle()
        backHome()

        open(HomeRoute.Unanswered)
        await("Never $name")
        assertEquals(5, metrics.unanswered)
        val rows = listOf("Forty", "Ninety", "Never", "Recent", "Sixty").map { rowTop("$it $name") }
        assertEquals(rows.sorted(), rows)
        assertLeftOut()
        backHome()

        open(HomeRoute.ActiveCards)
        await("Never $name")
        assertEquals(3, metrics.activeCards)
        headings("Card $name").assertCountEquals(1)
        headings("Twin $name").assertCountEquals(2)
        assertLeftOut()
        backHome()

        open(HomeRoute.AnsweredOnThisDay)
        await("Thankful $name")
        assertEquals(listOf(thankful), metrics.answeredOnThisDay.map { it.id })
        rowNode("Forty $name").assertDoesNotExist()
        assertLeftOut()
        backHome()
    }

    @Test
    fun changes() {
        val services = openServices()
        val name = testName.methodName
        val church = services.addCollection("Church $name")
        services.addPrayer(services.addCard("Card $name", boxId = church), "First $name", daysAgo = 90)
        services.addPrayer(services.addCard("Loose $name"), "Second $name", daysAgo = 60)
        compose.setContent { Shell(services) }

        open(HomeRoute.Overdue)
        await("First $name")
        longPress("First $name")
        menuItem(R.string.delete).performClick()
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.waitForIdle()
        rowNode("First $name").assertIsDisplayed()

        rowNode("First $name").performTouchInput { swipeRight() }
        awaitText(string(R.string.prayer_marked_answered))
        awaitGone("First $name")
        compose.onNodeWithText("Church $name").assertDoesNotExist()
        compose.onNodeWithText("Card $name").assertDoesNotExist()
        heading("Loose $name").assertIsDisplayed()
        backHome()

        open(HomeRoute.ActiveCards)
        await("Second $name")
        longPress("Second $name")
        menuItem(R.string.delete).performClick()
        compose.onNodeWithText(string(R.string.delete_prayer)).performClick()
        awaitText(string(R.string.prayer_deleted))
        awaitText(string(R.string.no_active_cards))
        compose.onNodeWithText("Loose $name").assertDoesNotExist()
        backHome()

        services.answerAYearBack(
            services.addPrayer(services.addCard("Thanks $name"), "Thankful $name"),
        )
        open(HomeRoute.AnsweredOnThisDay)
        await("Thankful $name")
        rowNode("Thankful $name").performTouchInput { swipeRight() }
        awaitText(string(R.string.prayer_marked_active))
        awaitText(string(R.string.no_answered_prayers))
    }

    @Test
    fun restored() {
        val services = openServices()
        val name = testName.methodName
        val card = services.addCard("Card $name")
        repeat(30) { services.addPrayer(card, "Prayer %02d $name".format(it)) }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Shell(services) }
        val wanted = "Prayer 25 $name"
        open(HomeRoute.Unanswered)
        await("Prayer 00 $name")

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(25)
        longPress(wanted)
        menuItem(R.string.delete).performClick()
        compose.onNodeWithText(question(wanted)).assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()

        awaitText(question(wanted))
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        await(wanted)
        rowNode(wanted).assertIsDisplayed()

        compose.runOnIdle { navigator.select(AppTab.Prayers) }
        compose.waitForIdle()
        compose.runOnIdle { navigator.select(AppTab.Home) }
        await(wanted)
        rowNode(wanted).assertIsDisplayed()
        rowNode("Prayer 00 $name").assertDoesNotExist()
    }
}
