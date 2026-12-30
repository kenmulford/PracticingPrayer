package com.multithreadedllc.prayercards.home

import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerInteractionRecorder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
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
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private val PHONE = DpSize(400.dp, 800.dp)

/** Too low for the whole page, so that it scrolls. */
private val LOW = DpSize(400.dp, 360.dp)

private val READ_AT = LocalDateTime.of(2026, 12, 26, 9, 0)

private val COUNTS = HomeValues.Loaded(
    overdue = 5,
    unanswered = 24,
    activeCards = 7,
    answeredOnThisDay = 2,
    lastPrayed = READ_AT.minusDays(1),
)

private val NOTHING =
    HomeValues.Loaded(overdue = 0, unanswered = 0, activeCards = 0, answeredOnThisDay = 0, lastPrayed = null)

private fun loaded(values: HomeValues) = HomeUiState(READ_AT, values)

/** In memory, so that no test writes the app's settings. */
private class HomeMemoryStore : KeyValueStore {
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
private object HomeNoReminders : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

/**
 * The page with values that a test names, and its flows through the app over a database of the test's
 * own, whose cards and prayers carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class HomeViewTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val calls = mutableListOf<String>()
    private val opened = mutableListOf<HomeRoute>()
    private val actions = HomeActions(
        onRetry = { calls += "retry" },
        onOpen = { opened += it },
        onQuickAdd = { calls += "quickAdd" },
    )
    private var state by mutableStateOf(HomeUiState(READ_AT))
    private val snackbar = AppSnackbar()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(HomeMemoryStore())
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("HomeViewTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    // A queue of its own, so that no message of an earlier test is shown first.
    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val queue = remember { snackbar }
        PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides queue, content = content) }
    }

    @Composable
    private fun Page(size: DpSize, fontScale: Float) {
        DeviceConfigurationOverride(
            DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
        ) {
            Themed { HomeContent(state, actions) }
        }
    }

    private fun show(initial: HomeUiState, size: DpSize = PHONE, fontScale: Float = 1f) {
        state = initial
        compose.setContent { Page(size, fontScale) }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun prayers(count: Int) =
        compose.activity.resources.getQuantityString(R.plurals.prayer_count, count, count)

    private fun cards(count: Int) =
        compose.activity.resources.getQuantityString(R.plurals.card_count, count, count)

    private fun formatted(day: LocalDate, skeleton: String): String {
        val locale = compose.activity.resources.configuration.locales[0]
        return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(day)
    }

    private fun row(title: Int) = hasText(string(title)) and hasClickAction()

    private fun rowNode(title: Int) = compose.onNode(row(title))

    private fun quickAdd() = compose.onNodeWithContentDescription(string(R.string.quick_add))

    private fun list() = compose.onNode(hasScrollToIndexAction())

    private fun bounds(interaction: SemanticsNodeInteraction): Rect = interaction.fetchSemanticsNode().boundsInRoot

    private fun textBounds(text: String) = bounds(compose.onNodeWithText(text, useUnmergedTree = true))

    // The node's own density, because a forced size can lower the one the window has.
    private fun SemanticsNodeInteraction.px(dp: Int) = dp * fetchSemanticsNode().layoutInfo.density.density

    private fun assertQuickAddExpanded() {
        val width = bounds(quickAdd()).width
        assertTrue("$width", width >= quickAdd().px(80) - 1f)
    }

    private fun assertQuickAddShrunk() {
        assertEquals(quickAdd().px(56), bounds(quickAdd()).width, 1f)
    }

    private fun assertInFull(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertFalse(text, layout.didOverflowHeight)
        // A line is measured, because `didOverflowWidth` is true for a short text narrower than its column.
        (0 until layout.lineCount).forEach { line ->
            val width = layout.getLineRight(line) - layout.getLineLeft(line)
            assertTrue("$text: $width px in ${layout.size.width}", width <= layout.size.width + 1f)
        }
        (0 until layout.lineCount).forEach { assertFalse(text, layout.isLineEllipsized(it)) }
        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
    }

    private fun scrollToEnd() {
        repeat(4) {
            list().performTouchInput { swipeUp() }
            compose.waitForIdle()
        }
    }

    private val titles = listOf(
        R.string.been_a_while,
        R.string.unanswered,
        R.string.active_cards,
        R.string.answered_on_this_day,
    )

    @Test
    fun theLoadedPageHasItsTitleItsLineItsDateAndTheFourRowsInOrderWithTheirCounts() {
        show(loaded(COUNTS))

        compose.onNodeWithText(string(R.string.home)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.today))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        val date = formatted(READ_AT.toLocalDate(), "EEEEMMMMd")
        compose.onNodeWithText(date).assertIsDisplayed()
        val line = textBounds(string(R.string.last_prayed_yesterday))
        assertTrue(line.bottom <= textBounds(string(R.string.today)).top)
        assertTrue(textBounds(date).top >= textBounds(string(R.string.today)).bottom - 1f)

        val tops = titles.map { bounds(rowNode(it)).top }
        assertEquals(tops.sorted(), tops)
        rowNode(R.string.been_a_while).assert(hasContentDescription(prayers(5)))
        rowNode(R.string.unanswered).assert(hasContentDescription(prayers(24)))
        rowNode(R.string.active_cards).assert(hasContentDescription(cards(7)))
        rowNode(R.string.answered_on_this_day).assert(hasContentDescription(prayers(2)))
        titles.forEach {
            rowNode(it).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            assertTrue(bounds(rowNode(it)).height >= rowNode(it).px(48) - 1f)
        }
        val count = textBounds("24")
        assertTrue(count.left >= textBounds(string(R.string.unanswered)).right)
        assertTrue(count.right > bounds(rowNode(R.string.unanswered)).center.x)
    }

    @Test
    fun beforeTheFirstReadTheRowsHaveNoCountAndStillOpenTheirLists() {
        show(HomeUiState(READ_AT))

        compose.onNodeWithText(string(R.string.today)).assertIsDisplayed()
        compose.onNodeWithText(formatted(READ_AT.toLocalDate(), "EEEEMMMMd")).assertIsDisplayed()
        titles.take(3).forEach {
            rowNode(it).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        }
        rowNode(R.string.answered_on_this_day).assertDoesNotExist()
        compose.onNodeWithText("0", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.not_prayed_yet)).assertDoesNotExist()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertDoesNotExist()
        quickAdd().assertIsDisplayed()

        titles.take(3).forEach { rowNode(it).performClick() }

        assertEquals(listOf(HomeRoute.Overdue, HomeRoute.Unanswered, HomeRoute.ActiveCards), opened)
    }

    @Test
    fun withNoPrayersTheCountsReadZeroAndAnsweredOnThisDayDoesNotShow() {
        show(loaded(NOTHING))

        compose.onNodeWithText(string(R.string.not_prayed_yet)).assertIsDisplayed()
        rowNode(R.string.been_a_while).assert(hasContentDescription(prayers(0)))
        rowNode(R.string.unanswered).assert(hasContentDescription(prayers(0)))
        rowNode(R.string.active_cards).assert(hasContentDescription(cards(0)))
        rowNode(R.string.answered_on_this_day).assertDoesNotExist()
        quickAdd().assertIsDisplayed()
    }

    @Test
    fun theLineSaysTodayOrTheDayAndTheYearOfAnotherYear() {
        show(loaded(NOTHING.copy(lastPrayed = READ_AT)))
        compose.onNodeWithText(string(R.string.last_prayed_today)).assertIsDisplayed()

        listOf(
            LocalDateTime.of(2026, 12, 3, 9, 0) to "MMMMd",
            LocalDateTime.of(2025, 12, 3, 9, 0) to "yMMMMd",
        ).forEach { (day, skeleton) ->
            state = loaded(NOTHING.copy(lastPrayed = day))
            val words = compose.activity.getString(R.string.last_prayed_date, formatted(day.toLocalDate(), skeleton))
            compose.onNodeWithText(words).assertIsDisplayed()
        }
    }

    @Test
    fun aFailedReadShowsRetryInPlaceOfTheLineAndTheCard() {
        show(loaded(HomeValues.Failed))

        compose.onNodeWithText(string(R.string.unable_to_load_home)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.today)).assertDoesNotExist()
        titles.forEach { rowNode(it).assertDoesNotExist() }
        compose.onNodeWithText(string(R.string.not_prayed_yet)).assertDoesNotExist()
        quickAdd().assertIsDisplayed()

        compose.onNodeWithText(string(R.string.retry)).performClick()

        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun eachRowOpensTheListThatItCounts() {
        show(loaded(COUNTS))

        titles.forEach { rowNode(it).performClick() }

        assertEquals(
            listOf(HomeRoute.Overdue, HomeRoute.Unanswered, HomeRoute.ActiveCards, HomeRoute.AnsweredOnThisDay),
            opened,
        )
    }

    @Test
    fun quickAddIsOneExpandedButtonAtTheBottomEndAndATapOpensIt() {
        show(loaded(COUNTS))

        compose.onAllNodesWithContentDescription(string(R.string.quick_add)).assertCountEquals(1)
        quickAdd()
            .assert(hasClickAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        assertQuickAddExpanded()
        val button = bounds(quickAdd())
        assertTrue(button.center.x > bounds(list()).center.x)
        assertTrue(button.center.y > bounds(list()).center.y)

        quickAdd().performClick()

        assertEquals(listOf("quickAdd"), calls)
    }

    @Test
    fun atLargeTextQuickAddStaysAtItsIcon() {
        show(loaded(COUNTS), fontScale = 1.5f)

        compose.onAllNodesWithContentDescription(string(R.string.quick_add)).assertCountEquals(1)
        assertQuickAddShrunk()
    }

    @Test
    fun quickAddShrinksWhileThePageScrollsAndExpandsWhenItStops() {
        show(loaded(COUNTS), size = LOW)
        assertQuickAddExpanded()

        list().performTouchInput {
            down(center)
            moveBy(Offset(0f, -height / 3f))
        }
        compose.waitForIdle()
        assertQuickAddShrunk()

        list().performTouchInput { up() }
        compose.waitForIdle()
        assertQuickAddExpanded()
    }

    @Test
    fun atTheLargestTextEachCountStaysAtTheEndOfItsRowAndTheTitleWraps() {
        show(loaded(COUNTS), size = DpSize(320.dp, 1200.dp), fontScale = 2f)

        listOf(
            R.string.been_a_while to "5",
            R.string.unanswered to "24",
            R.string.active_cards to "7",
            R.string.answered_on_this_day to "2",
        ).forEach { (title, number) ->
            val words = textBounds(string(title))
            val count = textBounds(number)
            assertTrue(string(title), count.left >= words.right)
            assertTrue(string(title), count.center.y in words.top..words.bottom)
            assertInFull(string(title))
            assertInFull(number)
        }
        val answered = textBounds(string(R.string.answered_on_this_day))
        assertTrue(answered.height > textBounds("2").height * 1.5f)
    }

    @Test
    fun theLineAndTheCardAreAtMost600WideAndCenteredAnd16FromNarrowEdges() {
        show(loaded(COUNTS), size = DpSize(1000.dp, 800.dp))

        val wide = bounds(rowNode(R.string.unanswered))
        assertEquals(rowNode(R.string.unanswered).px(600), wide.width, 2f)
        assertEquals(bounds(list()).center.x, wide.center.x, 2f)
    }

    @Test
    fun onAPhoneTheCardIs16FromTheScreenEdges() {
        show(loaded(COUNTS))

        val card = bounds(rowNode(R.string.unanswered))
        val edge = rowNode(R.string.unanswered).px(16)
        assertEquals(edge, card.left - bounds(list()).left, 2f)
        assertEquals(edge, bounds(list()).right - card.right, 2f)
    }

    @Test
    fun aResultShowsInASnackbarThatMovesQuickAddUp() {
        show(loaded(COUNTS))
        val before = bounds(quickAdd()).top

        compose.runOnIdle { snackbar.show(string(R.string.prayer_saved)) }

        compose.waitUntilAtLeastOneExists(hasText(string(R.string.prayer_saved)), TIMEOUT_MILLIS)
        compose.waitForIdle()
        val message = textBounds(string(R.string.prayer_saved))
        assertTrue(bounds(quickAdd()).bottom <= message.top)
        assertTrue(bounds(quickAdd()).top < before)
    }

    @Test
    fun theScrollPositionSurvivesARestoreThatReadsAgain() {
        state = loaded(COUNTS)
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Page(LOW, fontScale = 1f) }
        scrollToEnd()
        val before = bounds(rowNode(R.string.answered_on_this_day)).top

        // As after process death, the page shows before its first read returns.
        state = HomeUiState(READ_AT)
        compose.waitForIdle()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        state = loaded(COUNTS)
        compose.waitForIdle()

        assertEquals(before, bounds(rowNode(R.string.answered_on_this_day)).top, 1f)
    }

    private fun openServices(): AppServices {
        directory.deleteRecursively()
        directory.mkdirs()
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { HomeNoReminders },
            isOnboardingSuppressed = true,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        services = opened
        return opened
    }

    private fun AppServices.addCard(
        title: String,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ) = CardMutations(checkNotNull(database), preferences)
        .create(CardDraft(title, protectionMode = protection), LocalDateTime.now())
        .id

    private fun AppServices.addPrayer(cardId: Long, title: String): Long =
        PrayerStore(checkNotNull(database)).create(PrayerDraft(cardId, title), LocalDateTime.now())

    private fun AppServices.prayed(prayerId: Long, at: LocalDateTime) =
        PrayerInteractionRecorder(checkNotNull(database)).recordPrayed(listOf(prayerId), at)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun choose(label: Int) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    private fun awaitCount(title: Int, description: String) =
        compose.waitUntilAtLeastOneExists(row(title) and hasContentDescription(description), TIMEOUT_MILLIS)

    private fun startOnHome(services: AppServices) {
        compose.setContent { Themed { AppShell(services) } }
        compose.onNode(destination(R.string.home)).assertIsSelected()
    }

    @Test
    fun theCountsAreReadAgainOnEachReturnToHome() {
        val services = openServices()
        val name = testName.methodName
        val card = services.addCard("Card $name")
        startOnHome(services)
        awaitCount(R.string.unanswered, prayers(0))
        compose.onNodeWithText(string(R.string.not_prayed_yet)).assertIsDisplayed()

        choose(R.string.tags)
        val prayer = services.addPrayer(card, "First $name")
        choose(R.string.home)
        awaitCount(R.string.unanswered, prayers(1))
        awaitCount(R.string.active_cards, cards(1))

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        services.addPrayer(card, "Second $name")
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitCount(R.string.unanswered, prayers(2))

        quickAdd().performClick()
        // A window over the page takes keys only once it has the focus.
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
        services.addPrayer(card, "Third $name")
        compose.pressSystemBack()
        awaitCount(R.string.unanswered, prayers(3))

        services.prayed(prayer, LocalDateTime.now().minusDays(2))
        rowNode(R.string.unanswered).performClick()
        compose.waitForIdle()
        compose.pressSystemBack()
        compose.waitUntilAtLeastOneExists(
            hasText(
                compose.activity.getString(
                    R.string.last_prayed_date,
                    formatted(LocalDate.now().minusDays(2), lineSkeleton(LocalDate.now().minusDays(2))),
                ),
            ),
            TIMEOUT_MILLIS,
        )
        awaitCount(R.string.been_a_while, prayers(0))

        choose(R.string.tags)
        preferences.overdueDayThreshold = 1
        choose(R.string.home)
        awaitCount(R.string.been_a_while, prayers(1))
    }

    private fun lineSkeleton(day: LocalDate) = if (day.year == LocalDate.now().year) "MMMMd" else "yMMMMd"

    @Test
    fun archivedAndProtectedPrayersAreNotCountedAndTheirPrayingStillIs() {
        val services = openServices()
        val name = testName.methodName
        services.addPrayer(services.addCard("Card $name"), "Shown $name")
        val archived = services.addCard("Archived $name")
        val archivedPrayer = services.addPrayer(archived, "Archived prayer $name")
        CardMutations(checkNotNull(services.database), preferences)
            .archive(archived, LocalDateTime.now(), ownerVerified = true)
        services.addPrayer(services.addCard("Locked $name", CardProtectionMode.LockedVisible), "Locked $name")
        val hidden = services.addPrayer(services.addCard("Hidden $name", CardProtectionMode.Hidden), "Secret $name")
        services.prayed(archivedPrayer, LocalDateTime.now().minusDays(1))
        startOnHome(services)

        awaitCount(R.string.unanswered, prayers(1))
        awaitCount(R.string.active_cards, cards(1))
        compose.onNodeWithText(string(R.string.last_prayed_yesterday)).assertIsDisplayed()
        compose.onNodeWithText(name, substring = true).assertDoesNotExist()

        choose(R.string.tags)
        services.prayed(hidden, LocalDateTime.now())
        choose(R.string.home)

        compose.waitUntilAtLeastOneExists(hasText(string(R.string.last_prayed_today)), TIMEOUT_MILLIS)
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesThePageScrollsClearOfQuickAddAndKeepsItsPlace() {
        val services = openServices()
        val name = testName.methodName
        val card = services.addCard("Card $name")
        services.addPrayer(card, "Praying $name")
        // Four years back, so that the day exists also when today is February 29.
        PrayerStore(checkNotNull(services.database)).markAnswered(
            services.addPrayer(card, "Thankful $name"),
            answeredDate = LocalDateTime.now().minusYears(4),
            now = LocalDateTime.now(),
        )
        startOnHome(services)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)
        compose.waitUntilAtLeastOneExists(row(R.string.answered_on_this_day), TIMEOUT_MILLIS)
        compose.assertOnScreen(quickAdd())
        assertQuickAddShrunk()

        scrollToEnd()
        compose.assertOnScreen(rowNode(R.string.answered_on_this_day))
        val end = bounds(rowNode(R.string.answered_on_this_day))
        assertTrue(end.bottom <= bounds(quickAdd()).top)

        choose(R.string.tags)
        choose(R.string.home)
        compose.waitUntilAtLeastOneExists(row(R.string.answered_on_this_day), TIMEOUT_MILLIS)
        assertEquals(end.top, bounds(rowNode(R.string.answered_on_this_day)).top, 1f)

        choose(R.string.home)
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.not_prayed_yet)))
    }
}
