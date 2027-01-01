package com.multithreadedllc.prayercards.home

import android.os.Build
import android.text.format.DateFormat
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.DarkMode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.then
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.DestinationSuite
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayertime.PrayerTimeButton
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
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private const val BAR_ITEM = "navigation-bar-item"

private val DESTINATIONS = listOf("Home", "Cards", "Prayers", "Tags", "Settings")

private val PHONE = DpSize(400.dp, 800.dp)

/** As narrow as the largest display size may make a screen. */
private val LARGEST_DISPLAY = DpSize(320.dp, 640.dp)

/** As narrow, and tall enough that nothing is scrolled out of sight. */
private val LARGEST_DISPLAY_UNSCROLLED = DpSize(320.dp, 1600.dp)

private val READ_AT = LocalDateTime.of(2026, 12, 26, 9, 0)

private val COUNTS = HomeValues.Loaded(
    overdue = 5,
    unanswered = 21,
    activeCards = 7,
    answeredOnThisDay = 2,
    lastPrayed = READ_AT.minusDays(1),
)

private val NOTHING =
    HomeValues.Loaded(overdue = 0, unanswered = 0, activeCards = 0, answeredOnThisDay = 0, lastPrayed = null)

/**
 * What Home and the navigation bar say to a screen reader, and how they hold the largest text. The page
 * is shown with values that a test names, and through the app over a database of the test's own.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class HomeAccessibilityTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val calls = mutableListOf<String>()
    private var state by mutableStateOf(HomeUiState(READ_AT))
    private var size by mutableStateOf(PHONE)
    private var fontScale by mutableFloatStateOf(1f)
    private var dark by mutableStateOf(false)
    private val snackbar = AppSnackbar()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("HomeAccessibilityTests-${testName.methodName}")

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
    private fun Page() {
        HomeContent(
            state = state,
            actions = HomeActions(onRetry = { calls += "retry" }),
            prayerTime = { PrayerTimeButton(onClick = { calls += "prayerTime" }) },
        )
    }

    private fun show(initial: HomeUiState, content: @Composable () -> Unit = { Page() }) {
        state = initial
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then
                    DeviceConfigurationOverride.FontScale(fontScale) then
                    DeviceConfigurationOverride.DarkMode(dark),
            ) {
                Themed(content)
            }
        }
    }

    private fun loaded(values: HomeValues) = HomeUiState(READ_AT, values)

    private fun formatted(day: LocalDate, skeleton: String): String {
        val locale = compose.activity.resources.configuration.locales[0]
        return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(day)
    }

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun quickAdd() = compose.onNodeWithContentDescription("Quick Add")

    private fun unmerged(text: String) = compose.onNodeWithText(text, useUnmergedTree = true)

    private fun bounds(interaction: SemanticsNodeInteraction) = interaction.fetchSemanticsNode().boundsInRoot

    // The node's own density, because a forced size can lower the one the window has.
    private fun SemanticsNodeInteraction.px(dp: Int) = dp * fetchSemanticsNode().layoutInfo.density.density

    private fun saysOnly(words: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(words))

    private fun showsOnly(words: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.Text, listOf(AnnotatedString(words)))

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun assertRow(title: String, speech: String) {
        compose.onNode(row(title))
            .assert(isButton)
            .assert(saysOnly(speech))
    }

    /** A text that its row's description already says. */
    private fun assertUnread(text: String) {
        unmerged(text)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
    }

    private fun layoutOf(interaction: SemanticsNodeInteraction): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        interaction.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        return layouts.single()
    }

    private fun assertInFull(text: String, interaction: SemanticsNodeInteraction = unmerged(text)) {
        val layout = layoutOf(interaction)
        assertFalse(text, layout.didOverflowHeight)
        // A line is measured, because `didOverflowWidth` is true for a short text narrower than its column.
        (0 until layout.lineCount).forEach { line ->
            val width = layout.getLineRight(line) - layout.getLineLeft(line)
            assertTrue("$text: $width px in ${layout.size.width}", width <= layout.size.width + 1f)
        }
        (0 until layout.lineCount).forEach { assertFalse(text, layout.isLineEllipsized(it)) }
        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
    }

    @Test
    fun eachRowIsOneButtonThatSaysItsTitleAndItsCountWithTheUnit() {
        show(loaded(COUNTS))

        assertRow("It’s Been a While", "It’s Been a While, 5 prayers")
        assertRow("Unanswered", "Unanswered, 21 prayers")
        assertRow("Active Cards", "Active Cards, 7 cards")
        assertRow("Answered on This Day", "Answered on This Day, 2 prayers")
        listOf("It’s Been a While", "Unanswered", "Active Cards", "Answered on This Day", "5", "21", "7", "2")
            .forEach(::assertUnread)

        state = loaded(COUNTS.copy(overdue = 1, unanswered = 1, activeCards = 1, answeredOnThisDay = 1))

        assertRow("It’s Been a While", "It’s Been a While, 1 prayer")
        assertRow("Unanswered", "Unanswered, 1 prayer")
        assertRow("Active Cards", "Active Cards, 1 card")
        assertRow("Answered on This Day", "Answered on This Day, 1 prayer")
    }

    @Test
    fun untilTheDataHasLoadedEachRowSaysItsTitleAlone() {
        show(HomeUiState(READ_AT))

        listOf("It’s Been a While", "Unanswered", "Active Cards").forEach { assertRow(it, it) }
        compose.onNodeWithText("Answered on This Day").assertDoesNotExist()
        compose.onNodeWithText("Not prayed yet").assertDoesNotExist()
    }

    @Test
    fun withNoPrayersTheRowsSayZeroAndThePageSaysNotPrayedYet() {
        show(loaded(NOTHING))

        assertRow("It’s Been a While", "It’s Been a While, 0 prayers")
        assertRow("Unanswered", "Unanswered, 0 prayers")
        assertRow("Active Cards", "Active Cards, 0 cards")
        compose.onNodeWithText("Answered on This Day", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Not prayed yet").assertIsDisplayed()
    }

    @Test
    fun aFailedReadShowsItsWordsAndRetryInFullAtTheLargestTextWithNoCount() {
        size = LARGEST_DISPLAY
        fontScale = 2f
        show(loaded(HomeValues.Failed))

        listOf(false, true).forEach { isDark ->
            dark = isDark
            compose.waitForIdle()

            compose.onNodeWithText("Unable to Load Home").performScrollTo().assertIsDisplayed()
            assertInFull("Unable to Load Home")
            compose.onNodeWithText("Retry").performScrollTo().assertIsDisplayed().assert(isButton)
            assertInFull("Retry")
            listOf("prayer", "card").forEach {
                compose.onNode(hasContentDescription(it, substring = true), useUnmergedTree = true)
                    .assertDoesNotExist()
            }
            compose.onNodeWithText("Today").assertDoesNotExist()
        }
        compose.onNodeWithText("Retry").performClick()

        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun withNothingToPrayPrayerTimeStaysEnabledAndItsHandsAreSilent() {
        show(loaded(NOTHING))

        compose.onNode(row("Prayer Time"))
            .assertIsEnabled()
            .assert(isButton)
            .assert(showsOnly("Prayer Time"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
            .performClick()

        assertEquals(listOf("prayerTime"), calls)
    }

    @Test
    fun todayIsAHeadingAndTheDateSitsUnderItAsItsOwnElementAtEveryTextSize() {
        size = LARGEST_DISPLAY_UNSCROLLED
        show(loaded(COUNTS))
        val date = formatted(READ_AT.toLocalDate(), "EEEEMMMMd")

        listOf(1f, 1.5f, 2f).forEach { scale ->
            fontScale = scale
            compose.waitForIdle()

            compose.onNodeWithText("Today")
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
                .assert(showsOnly("Today"))
            compose.onNodeWithText(date)
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Heading))
                .assert(showsOnly(date))
            assertTrue("$scale", bounds(unmerged(date)).top >= bounds(unmerged("Today")).bottom - 1f)
        }
    }

    @Test
    fun quickAddKeepsItsNameExpandedShrunkByAScrollAndShrunkByLargeText() {
        // Too low for the whole page, so that it scrolls.
        size = DpSize(400.dp, 360.dp)
        show(loaded(COUNTS))
        quickAdd().assert(isButton).assert(saysOnly("Quick Add"))
        assertTrue(bounds(quickAdd()).width >= quickAdd().px(80) - 1f)

        val list = compose.onNode(hasScrollToIndexAction())
        list.performTouchInput {
            down(center)
            moveBy(Offset(0f, -height / 3f))
        }
        compose.waitForIdle()
        quickAdd().assert(saysOnly("Quick Add"))
        assertEquals(quickAdd().px(56), bounds(quickAdd()).width, 1f)
        list.performTouchInput { up() }

        size = PHONE
        fontScale = 2f
        compose.waitForIdle()
        quickAdd().assert(saysOnly("Quick Add"))
        assertEquals(quickAdd().px(56), bounds(quickAdd()).width, 1f)
    }

    @Test
    fun atTheLargestSizesNothingOnHomeOrInTheBarIsCutOffInLightAndDark() {
        size = LARGEST_DISPLAY_UNSCROLLED
        fontScale = 2f
        val values = COUNTS.copy(overdue = 105, unanswered = 240, activeCards = 117, answeredOnThisDay = 32)
        show(loaded(values)) { DestinationSuite(selected = AppTab.Home, onSelect = {}) { Page() } }
        val inBar = hasAnyAncestor(hasTestTag(BAR_ITEM))

        listOf(false, true).forEach { isDark ->
            dark = isDark
            compose.waitForIdle()

            // The top bar composes a second title, out of sight, which the unmerged tree also holds.
            val titles = compose.onAllNodes(hasText("Home") and !inBar, useUnmergedTree = true)
            val titleCount = titles.fetchSemanticsNodes().size
            assertTrue(titleCount > 0)
            (0 until titleCount).forEach { assertInFull("Home", titles[it]) }
            listOf(
                "Prayer Time",
                "Last prayed yesterday",
                "Today",
                formatted(READ_AT.toLocalDate(), "EEEEMMMMd"),
            ).forEach { assertInFull(it) }
            listOf(
                "It’s Been a While" to "105",
                "Unanswered" to "240",
                "Active Cards" to "117",
                "Answered on This Day" to "32",
            ).forEach { (title, number) ->
                assertInFull(title)
                assertInFull(number)
                val words = bounds(unmerged(title))
                val count = bounds(unmerged(number))
                val line = compose.onNode(row(title))
                assertTrue(title, count.left >= words.right)
                assertTrue(title, count.center.y in words.top..words.bottom)
                // The card's side padding at this text size.
                assertEquals(title, bounds(line).right - line.px(10), count.right, 2f)
            }
            DESTINATIONS.forEach { label ->
                val words = compose.onNode(hasText(label) and inBar, useUnmergedTree = true)
                assertInFull(label, words)
                val layout = layoutOf(words)
                assertEquals(label, 1, layout.lineCount)
                assertEquals(label, 1.3f, layout.layoutInput.density.fontScale, 0.001f)
            }
        }
    }

    private fun startOnHome() {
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
        val database = checkNotNull(opened.database)
        val card = CardMutations(database, preferences)
            .create(CardDraft("Card ${testName.methodName}"), LocalDateTime.now())
        PrayerStore(database).create(PrayerDraft(card.id, "Prayer ${testName.methodName}"), LocalDateTime.now())

        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.WindowSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                Themed { AppShell(opened) }
            }
        }
        compose.waitUntilAtLeastOneExists(hasContentDescription("Unanswered, 1 prayer"), TIMEOUT_MILLIS)
    }

    private fun destination(label: String) = compose.onNode(hasText(label) and isSelectable())

    private fun assertDestinations(selected: String) {
        DESTINATIONS.forEach { label ->
            destination(label)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, label == selected))
                .assert(showsOnly(label))
                // Its icon is silent, so the name is the words shown.
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        }
    }

    @Test
    fun eachNavigationItemIsATabThatSaysItsNameAndWhetherItIsSelected() {
        startOnHome()
        assertDestinations(selected = "Home")

        destination("Tags").performClick()
        compose.waitForIdle()

        assertDestinations(selected = "Tags")
    }

    /**
     * What a screen reader says in the activity's window, in the order that it moves through it. Compose
     * gives that order by naming on each node the one that comes after it.
     */
    private fun spokenInOrder(): List<String> {
        val automation = instrumentation.uiAutomation
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val root = automation.rootInActiveWindow ?: return emptyList()
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        fun collect(node: AccessibilityNodeInfo) {
            nodes += node
            (0 until node.childCount).forEach { index -> node.getChild(index)?.let(::collect) }
        }
        collect(root)
        val following = nodes.mapNotNull { it.traversalBefore }.toSet()
        var node = nodes.firstOrNull { it.traversalBefore != null && it !in following }
        val seen = mutableSetOf<AccessibilityNodeInfo>()
        val spoken = mutableListOf<String>()
        while (node != null && seen.add(node)) {
            val words = (node.contentDescription ?: node.text)?.toString().orEmpty()
            // A node and the stand-in that Compose adds for its description say the same words once.
            if (words.isNotEmpty() && words != spoken.lastOrNull()) spoken += words
            node = node.traversalBefore
        }
        return spoken
    }

    /** What was last read when [isRead] holds, or when the wait for it ran out. */
    private fun awaitSpoken(isRead: (List<String>) -> Boolean): List<String> {
        var spoken = emptyList<String>()
        try {
            compose.waitUntil(TIMEOUT_MILLIS) {
                spoken = spokenInOrder()
                isRead(spoken)
            }
        } catch (_: ComposeTimeoutException) {
            // The caller's assertion says what was read instead.
        }
        return spoken
    }

    @Test
    fun aScreenReaderMovesThroughTheTopBarThePageQuickAddAndTheNavigationBarInThatOrder() {
        startOnHome()
        val order = listOf(
            "Home",
            "Prayer Time",
            "Not prayed yet",
            "Today",
            formatted(LocalDate.now(), "EEEEMMMMd"),
            "It’s Been a While, 0 prayers",
            "Unanswered, 1 prayer",
            "Active Cards, 1 card",
            "Quick Add",
        ) + DESTINATIONS

        assertEquals(order, awaitSpoken { it == order })

        size = LARGEST_DISPLAY
        fontScale = 2f
        compose.waitForIdle()

        // What is scrolled out of sight is not read, and the rest keeps its place.
        val controls = listOf("Prayer Time", "Quick Add") + DESTINATIONS
        fun isInOrder(spoken: List<String>) =
            spoken.containsAll(controls) &&
                spoken.count { it == "Home" } == 2 &&
                spoken == order.filter { it in spoken }
        val spoken = awaitSpoken(::isInOrder)
        assertTrue("$spoken", isInOrder(spoken))
    }
}
