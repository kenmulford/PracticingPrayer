package com.multithreadedllc.prayercards.prayers

import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Date
import java.util.TimeZone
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
private val ANSWERED_ON = LocalDate.of(2026, 12, 3)

private val ACTIVE = samplePrayer(1, "Peace for Eli", "Sarah Mitchell")
private val IMPORTED = samplePrayer(2, "Safe travel", "Small Group", isImported = true)
private val ANSWERED = samplePrayer(3, "Knee surgery", "Sarah Mitchell", answeredOn = ANSWERED_ON)

/** In memory, so that no test writes the app's settings. */
private class MemoryStore : KeyValueStore {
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

private fun loaded(
    vararg items: PrayerListItem,
    segment: PrayerSegment = PrayerSegment.Active,
    searchText: String = "",
) = PrayersUiState(segment = segment, rows = PrayerRows.Loaded(items.toList(), segment, searchText))

/**
 * The list with states that a test names, and its flows through the app over a database of the test's
 * own, whose card and prayers carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayersScreenTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val calls = mutableListOf<String>()
    private val actions = PrayersActions(
        // Held as the screen holds it, because a field whose text never comes back reports it emptied.
        onSearchTextChange = {
            calls += "search $it"
            searchText = it
        },
        onSelectSegment = { calls += "segment $it" },
        onRetry = { calls += "retry" },
        onNewPrayer = { calls += "new" },
        onOpen = { calls += "open $it" },
        onEdit = { calls += "edit $it" },
        onSetAnswered = { id, answered -> calls += "answered $id $answered" },
        onRequestDelete = { calls += "askDelete $it" },
        onConfirmDelete = { calls += "delete" },
        onDismissDelete = { calls += "dismiss" },
        onResultShown = { calls += "resultShown" },
        onFailureShown = { calls += "failureShown" },
        onPrayerTime = { calls += "prayerTime" },
        onPray = { calls += "pray $it" },
    )
    private var state by mutableStateOf(PrayersUiState())
    private var searchText by mutableStateOf("")

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PrayersScreenTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    private fun setContent(
        size: DpSize = PHONE,
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ) = compose.setContent {
        DeviceConfigurationOverride(
            DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
        ) {
            Themed(content)
        }
    }

    // A queue of its own, so that no message of an earlier test is shown first.
    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val snackbar = remember { AppSnackbar() }
        PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content) }
    }

    private fun show(initial: PrayersUiState, size: DpSize = PHONE, fontScale: Float = 1f) {
        state = initial
        setContent(size, fontScale) { PrayersContent(state, searchText, actions) }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun mediumDate(day: LocalDate): String {
        val format = DateFormat.getMediumDateFormat(compose.activity)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()))
    }

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun rowNode(title: String) = compose.onNode(row(title))

    private fun newPrayer() = compose.onNodeWithContentDescription(string(R.string.new_prayer))

    private fun searchField() = compose.onNode(hasSetTextAction())

    private fun choice(id: Int) = compose.onNode(hasText(string(id)) and hasClickAction())

    private fun customActions(title: String) =
        rowNode(title).fetchSemanticsNode().config[SemanticsActions.CustomActions]

    private fun runAction(title: String, label: Int) {
        val action = customActions(title).first { it.label == string(label) }
        compose.runOnIdle { action.action() }
    }

    private fun longPress(title: String) {
        rowNode(title).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun menuItem(id: Int) = compose.onNode(hasText(string(id)) and hasClickAction())

    private fun left(title: String) = rowNode(title).fetchSemanticsNode().positionInRoot.x

    private fun bounds(text: String) =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun assertWrapsInFull(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue("$text is on one line", layout.lineCount > 1)
        assertFalse(text, layout.didOverflowHeight)
        (0 until layout.lineCount).forEach { assertFalse(text, layout.isLineEllipsized(it)) }
        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
    }

    private fun assertHeaderAndButtonShow() {
        searchField().assertIsDisplayed()
        choice(R.string.active).assertIsDisplayed()
        newPrayer().assertIsDisplayed()
    }

    private fun awaitDialogFocus() = compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }

    @Test
    fun theSearchAndTheChoicesStandAboveTheRowsWithActiveChosen() {
        show(loaded(ACTIVE))

        compose.onAllNodes(hasText(string(R.string.prayers))).onFirst().assertIsDisplayed()
        compose.onNodeWithText(string(R.string.search_prayers), useUnmergedTree = true).assertExists()
        choice(R.string.active).assertIsSelected()
        val field = searchField().fetchSemanticsNode().boundsInRoot
        val active = choice(R.string.active).fetchSemanticsNode().boundsInRoot
        val answered = choice(R.string.answered).fetchSemanticsNode().boundsInRoot
        val all = choice(R.string.all).fetchSemanticsNode().boundsInRoot
        assertTrue(field.bottom <= active.top + 1f)
        assertTrue(active.left < answered.left && answered.left < all.left)
        assertTrue(active.bottom <= rowNode(ACTIVE.record.title).fetchSemanticsNode().boundsInRoot.top + 1f)
        listOf("Pray", "Share", "Show confidential cards").forEach {
            compose.onNode(hasText(it) or hasContentDescription(it)).assertDoesNotExist()
        }
    }

    @Test
    fun theChoicesTheTypingAndTheClearButtonAreReported() {
        show(loaded(ACTIVE))

        choice(R.string.answered).performClick()
        searchField().performTextInput("eli")
        compose.onNodeWithContentDescription(string(R.string.clear_text)).performClick()

        compose.runOnIdle { assertEquals(listOf("segment Answered", "search eli", "search "), calls) }
    }

    @Test
    fun anEmptyActiveListOffersToAddAPrayer() {
        show(loaded())

        compose.onNodeWithText(string(R.string.no_active_prayers)).assertIsDisplayed()
        assertHeaderAndButtonShow()
        compose.onNodeWithText(string(R.string.add_prayer)).performClick()
        newPrayer().performClick()

        assertEquals(listOf("new", "new"), calls)
    }

    @Test
    fun theOtherEmptyListsHaveNoButton() {
        show(loaded(segment = PrayerSegment.Answered))

        compose.onNodeWithText(string(R.string.no_answered_prayers)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.add_prayer)).assertDoesNotExist()
        newPrayer().assertIsDisplayed()

        compose.runOnIdle { state = loaded(segment = PrayerSegment.All) }

        compose.onNodeWithText(string(R.string.no_prayers)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.add_prayer)).assertDoesNotExist()
        newPrayer().assertIsDisplayed()
    }

    @Test
    fun aSearchWithNoMatchNamesTheTextInEverySegment() {
        show(loaded())

        PrayerSegment.entries.forEach { segment ->
            compose.runOnIdle { state = loaded(segment = segment, searchText = "zz") }

            compose.onNodeWithText(compose.activity.getString(R.string.no_results_for, "zz")).assertIsDisplayed()
            compose.onNodeWithText(string(R.string.check_spelling)).assertIsDisplayed()
            compose.onNodeWithText(string(R.string.add_prayer)).assertDoesNotExist()
        }
    }

    @Test
    fun searchTextOfSpacesShowsTheSegmentsOwnEmptyState() {
        show(loaded(searchText = "   "))

        compose.onNodeWithText(string(R.string.no_active_prayers)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.check_spelling)).assertDoesNotExist()
    }

    @Test
    fun theFirstReadShowsAnIndicatorUnderTheSearchAndChoices() {
        show(PrayersUiState())

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        assertHeaderAndButtonShow()
    }

    @Test
    fun aFailedReadOffersToRetry() {
        show(PrayersUiState(rows = PrayerRows.Failed))

        compose.onNodeWithText(string(R.string.cant_load_prayers)).assertIsDisplayed()
        assertHeaderAndButtonShow()
        compose.onNodeWithText(string(R.string.retry)).performClick()

        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun aRowReadsAsOneItemWithItsMarksAndActions() {
        show(loaded(ACTIVE, IMPORTED, ANSWERED, segment = PrayerSegment.All))
        val date = mediumDate(ANSWERED_ON)
        val answeredWords = compose.activity.getString(R.string.answered_date, date)

        listOf(
            ACTIVE to "Peace for Eli, Sarah Mitchell",
            IMPORTED to "Safe travel, Small Group, ${string(R.string.imported)}",
            ANSWERED to "Knee surgery, Sarah Mitchell, $answeredWords",
        ).forEach { (item, description) ->
            rowNode(item.record.title)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(description)))
                .assertHeightIsAtLeast(64.dp)
        }
        compose.onNodeWithTag("imported-mark", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("answered-mark", useUnmergedTree = true).assertExists()
        // The mark and its date are at the end of the row.
        val row = rowNode(ANSWERED.record.title).fetchSemanticsNode().boundsInRoot
        val title = bounds(ANSWERED.record.title)
        assertTrue(bounds(date).left > title.right)
        assertTrue(bounds(date).right > row.center.x)

        val labels = { item: PrayerListItem -> customActions(item.record.title).map { it.label } }
        assertEquals(
            listOf(R.string.pray, R.string.mark_answered, R.string.edit, R.string.delete).map(::string),
            labels(ACTIVE),
        )
        assertEquals(
            listOf(R.string.mark_active, R.string.edit, R.string.delete).map(::string),
            labels(ANSWERED),
        )
        runAction(ACTIVE.record.title, R.string.mark_answered)
        runAction(ANSWERED.record.title, R.string.mark_active)
        runAction(ACTIVE.record.title, R.string.edit)
        runAction(ACTIVE.record.title, R.string.delete)

        assertEquals(listOf("answered 1 true", "answered 3 false", "edit 1", "askDelete 1"), calls)
    }

    @Test
    fun aLongTitleAndCardNameWrapInFull() {
        val title = "New members to feel welcome, and time to get to know each other over many meals"
        val card = "The small group that meets on the second and fourth Thursday of every month"
        show(loaded(samplePrayer(1, title, card)), size = DpSize(320.dp, 800.dp))

        assertWrapsInFull(title)
        assertWrapsInFull(card)
    }

    @Test
    fun aTapOnARowOpensItsPrayer() {
        show(loaded(ACTIVE))

        rowNode(ACTIVE.record.title).performClick()

        assertEquals(listOf("open 1"), calls)
    }

    @Test
    fun aSwipeTowardTheEndMarksOnceAndTheRowSettlesBack() {
        show(loaded(ACTIVE, ANSWERED, segment = PrayerSegment.All))
        val start = left(ACTIVE.record.title)

        rowNode(ACTIVE.record.title).performTouchInput { swipeRight() }
        compose.waitForIdle()
        rowNode(ANSWERED.record.title).performTouchInput { swipeRight() }
        compose.waitForIdle()

        assertEquals(listOf("answered 1 true", "answered 3 false"), calls)
        assertEquals(start, left(ACTIVE.record.title), 1f)
        assertEquals(start, left(ANSWERED.record.title), 1f)
    }

    @Test
    fun aSwipeTowardTheStartAsksToDeleteAndTheRowSettlesBack() {
        show(loaded(ACTIVE))
        val start = left(ACTIVE.record.title)

        rowNode(ACTIVE.record.title).performTouchInput { swipeLeft() }
        compose.waitForIdle()

        assertEquals(listOf("askDelete 1"), calls)
        assertEquals(start, left(ACTIVE.record.title), 1f)
    }

    @Test
    fun aSwipeShowsWhatItWillDo() {
        show(loaded(ACTIVE, ANSWERED, segment = PrayerSegment.All))

        rowNode(ACTIVE.record.title).performTouchInput {
            down(center)
            moveBy(Offset(width / 3f, 0f))
        }
        compose.onNodeWithText(string(R.string.mark_answered)).assertIsDisplayed()
        rowNode(ACTIVE.record.title).performTouchInput { cancel() }
        compose.waitForIdle()

        rowNode(ANSWERED.record.title).performTouchInput {
            down(center)
            moveBy(Offset(width / 3f, 0f))
        }
        compose.onNodeWithText(string(R.string.mark_active)).assertIsDisplayed()
        rowNode(ANSWERED.record.title).performTouchInput { cancel() }
        compose.waitForIdle()

        rowNode(ACTIVE.record.title).performTouchInput {
            down(center)
            moveBy(Offset(-width / 3f, 0f))
        }
        compose.onNodeWithText(string(R.string.delete)).assertIsDisplayed()
        rowNode(ACTIVE.record.title).performTouchInput { cancel() }
    }

    @Test
    fun aLongPressOpensTheMenuOfActions() {
        show(loaded(ACTIVE))
        val title = ACTIVE.record.title

        longPress(title)
        menuItem(R.string.mark_answered).assertIsDisplayed()
        menuItem(R.string.delete).assertIsDisplayed()
        menuItem(R.string.edit).performClick()
        compose.waitForIdle()
        menuItem(R.string.edit).assertDoesNotExist()

        longPress(title)
        menuItem(R.string.mark_answered).performClick()
        compose.waitForIdle()
        longPress(title)
        menuItem(R.string.delete).performClick()
        compose.waitForIdle()
        longPress(title)
        menuItem(R.string.pray).performClick()
        compose.waitForIdle()

        assertEquals(listOf("edit 1", "answered 1 true", "askDelete 1", "pray 1"), calls)
    }

    @Test
    fun anAnsweredRowsMenuOffersToMarkItActiveAndNotToPrayIt() {
        show(loaded(ANSWERED, segment = PrayerSegment.Answered))

        longPress(ANSWERED.record.title)
        menuItem(R.string.pray).assertIsNotEnabled()
        menuItem(R.string.mark_active).performClick()

        assertEquals(listOf("answered 3 false"), calls)
    }

    @Test
    fun prayerTimeStandsInTheBarAndIsOffWhenNoActivePrayerIsListed() {
        show(loaded(ACTIVE))
        val button = compose.onNodeWithContentDescription(string(R.string.prayer_time))

        button.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("prayerTime"), calls) }

        listOf(
            loaded(ANSWERED, segment = PrayerSegment.Answered),
            loaded(),
            loaded(searchText = "zz"),
            PrayersUiState(),
            PrayersUiState(rows = PrayerRows.Failed),
        ).forEach {
            state = it
            compose.waitForIdle()
            button.assertIsNotEnabled()
        }
    }

    @Test
    fun aRowWithNoEditLeavesEditOut() {
        setContent { PrayerRow(ACTIVE, onOpen = {}, onSetAnswered = {}, onDelete = {}) }
        val title = ACTIVE.record.title

        assertEquals(
            listOf(R.string.mark_answered, R.string.delete).map(::string),
            customActions(title).map { it.label },
        )
        longPress(title)
        menuItem(R.string.delete).assertIsDisplayed()
        menuItem(R.string.edit).assertDoesNotExist()
    }

    @Test
    fun theDeleteQuestionAnswersWithItsButtonsBackAndATapOutside() {
        show(loaded(ACTIVE).copy(deletingId = 1))
        awaitDialogFocus()

        compose.onNodeWithText(compose.activity.getString(R.string.delete_named, ACTIVE.record.title))
            .assertIsDisplayed()
        compose.onNodeWithText(string(R.string.delete_prayer)).performClick()
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.pressSystemBack()
        compose.tapOutside()

        compose.waitUntil(TIMEOUT_MILLIS) { calls.size == 4 }
        assertEquals(listOf("delete", "dismiss", "dismiss", "dismiss"), calls)
    }

    @Test
    fun aFailedChangeShowsItsMessageUntilOk() {
        show(loaded(ACTIVE).copy(failure = ChangeFailure("The disk is full")))

        compose.onNodeWithText(string(R.string.couldnt_update_prayer)).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.ok)).performClick()
        assertEquals(listOf("failureShown"), calls)

        compose.runOnIdle { state = loaded(ACTIVE).copy(failure = ChangeFailure(null)) }

        compose.onNodeWithText(string(R.string.couldnt_update_prayer)).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertDoesNotExist()
    }

    @Test
    fun aResultShowsInASnackbar() {
        show(loaded(ACTIVE).copy(result = R.string.prayer_deleted))

        compose.waitUntilAtLeastOneExists(hasText(string(R.string.prayer_deleted)), TIMEOUT_MILLIS)

        assertEquals(listOf("resultShown"), calls)
    }

    @Test
    fun atTheLargestTextTheChoicesAreOneMenuAndTheMarkSitsUnderTheCardName() {
        show(loaded(ANSWERED, segment = PrayerSegment.Answered), fontScale = 2f)

        choice(R.string.answered)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList))
            .assertIsDisplayed()
        compose.onNodeWithText(string(R.string.active)).assertDoesNotExist()
        val mark = compose.onNodeWithTag("answered-mark", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(mark.boundsInRoot.top >= bounds("Sarah Mitchell").bottom - 1f)
        assertTrue(bounds(mediumDate(ANSWERED_ON)).top >= bounds("Sarah Mitchell").bottom - 1f)

        choice(R.string.answered).performClick()
        compose.onNodeWithText(string(R.string.all)).performClick()

        assertEquals(listOf("segment All"), calls)
    }

    @Test
    fun theLastRowScrollsClearOfTheNewPrayerButton() {
        val items = (1L..30L).map { samplePrayer(it, "Prayer number $it", "A card") }
        show(loaded(*items.toTypedArray()))

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(29)
        compose.onNode(hasScrollToIndexAction())
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()

        val last = rowNode("Prayer number 30").fetchSemanticsNode().boundsInRoot
        assertTrue(last.bottom <= newPrayer().fetchSemanticsNode().boundsInRoot.top + 1f)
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

    private fun AppServices.addPrayer(cardId: Long, title: String) =
        PrayerStore(checkNotNull(database)).create(PrayerDraft(cardId, title), LocalDateTime.now())

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun choose(label: Int) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    private fun await(title: String) = compose.waitUntilAtLeastOneExists(row(title), TIMEOUT_MILLIS)

    private fun awaitGone(title: String) = compose.waitUntilDoesNotExist(row(title), TIMEOUT_MILLIS)

    private fun openPrayersFromHome() {
        compose.onNode(destination(R.string.home)).assertIsSelected()
        choose(R.string.prayers)
    }

    private fun search(text: String) {
        searchField().performTextInput(text)
        searchField().performImeAction()
        compose.waitForIdle()
    }

    @Test
    fun aPrayerIsFoundMarkedAndDeletedThroughTheApp() {
        val services = openServices()
        val name = testName.methodName
        val card = services.addCard("Card $name")
        services.addPrayer(card, "Praying $name")
        val answered = services.addPrayer(card, "Thankful $name")
        PrayerStore(checkNotNull(services.database)).markAnswered(answered, now = LocalDateTime.now())
        val archived = services.addCard("Archived card $name")
        services.addPrayer(archived, "Archived $name")
        CardMutations(checkNotNull(services.database), preferences)
            .archive(archived, LocalDateTime.now(), ownerVerified = true)
        services.addPrayer(services.addCard("Locked $name", CardProtectionMode.LockedVisible), "Locked $name")
        services.addPrayer(services.addCard("Hidden $name", CardProtectionMode.Hidden), "Hidden $name")
        val leftOut = listOf("Archived $name", "Locked $name", "Hidden $name")
        compose.setContent { Themed { AppShell(services) } }
        openPrayersFromHome()
        search(name)

        await("Praying $name")
        rowNode("Thankful $name").assertDoesNotExist()
        leftOut.forEach { rowNode(it).assertDoesNotExist() }

        rowNode("Praying $name").performTouchInput { swipeRight() }
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.prayer_marked_answered)), TIMEOUT_MILLIS)
        awaitGone("Praying $name")

        choice(R.string.answered).performClick()
        await("Praying $name")
        rowNode("Thankful $name").assertIsDisplayed()
        leftOut.forEach { rowNode(it).assertDoesNotExist() }

        choice(R.string.all).performClick()
        await("Thankful $name")
        leftOut.forEach { rowNode(it).assertDoesNotExist() }
        longPress("Thankful $name")
        menuItem(R.string.delete).performClick()
        compose.onNodeWithText(string(R.string.delete_prayer)).performClick()

        compose.waitUntilAtLeastOneExists(hasText(string(R.string.prayer_deleted)), TIMEOUT_MILLIS)
        awaitGone("Thankful $name")
        rowNode("Praying $name").assertIsDisplayed()
    }

    @Test
    fun theListIsReadAgainOnEachReturnAndKeepsItsChoices() {
        val services = openServices()
        val name = testName.methodName
        val card = services.addCard("Card $name")
        services.addPrayer(card, "First $name")
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { AppShell(services) } }
        openPrayersFromHome()
        search(name)
        await("First $name")

        choice(R.string.all).performClick()
        await("First $name")
        longPress("First $name")
        menuItem(R.string.delete).performClick()
        val question = compose.activity.getString(R.string.delete_named, "First $name")
        compose.onNodeWithText(question).assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntilAtLeastOneExists(hasText(question), TIMEOUT_MILLIS)
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        choice(R.string.all).assertIsSelected()
        searchField().assert(hasText(name))

        choose(R.string.home)
        services.addPrayer(card, "Second $name")
        choose(R.string.prayers)
        await("Second $name")
        choice(R.string.all).assertIsSelected()

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        services.addPrayer(card, "Third $name")
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        await("Third $name")

        // An editor is a window over the list, which only resumes, and does not leave composition.
        newPrayer().performClick()
        awaitDialogFocus()
        services.addPrayer(card, "Fourth $name")
        // Not the system back, which the first time can only hide the editor's keyboard.
        compose.onNodeWithContentDescription(string(R.string.close)).performClick()
        await("Fourth $name")
    }

    @Test
    fun theScrollIsKeptAcrossDestinationsAndATapOnPrayersReturnsToTheTop() {
        val services = openServices()
        val name = testName.methodName
        val card = services.addCard("Card $name")
        (10..49).forEach { services.addPrayer(card, "$it $name") }
        compose.setContent { Themed { AppShell(services) } }
        openPrayersFromHome()
        await("10 $name")

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(39)
        rowNode("49 $name").assertIsDisplayed()
        choose(R.string.home)
        choose(R.string.prayers)
        await("49 $name")
        rowNode("49 $name").assertIsDisplayed()

        choose(R.string.prayers)

        await("10 $name")
        rowNode("10 $name").assertIsDisplayed()
    }
}
