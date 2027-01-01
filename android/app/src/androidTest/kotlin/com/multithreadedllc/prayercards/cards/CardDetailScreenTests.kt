package com.multithreadedllc.prayercards.cards

import android.os.SystemClock
import android.text.format.DateFormat
import android.view.InputDevice
import android.view.MotionEvent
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
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.prayersEntry
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.sharing.ShareButton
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
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val NAME = "Sarah Mitchell"

private val PHONE = DpSize(400.dp, 800.dp)

private val PEACE = samplePrayer(1, "Peace for Eli", NAME)
private val WISDOM = samplePrayer(2, "Wisdom for her mother", NAME)
private val KNEE = samplePrayer(3, "Knee surgery", NAME, answeredOn = LocalDate.of(2026, 12, 3))
private val JOB = samplePrayer(4, "A new job", NAME, answeredOn = LocalDate.of(2026, 11, 28), isImported = true)

private fun card(title: String = NAME, isFavorite: Boolean = false, isSystem: Boolean = false, boxId: Long = 0) =
    PrayerCardRecord(
        id = 1,
        title = title,
        canNotify = false,
        prayerFrequency = PrayerFrequency.Weekly,
        isAnswered = false,
        isFavorite = isFavorite,
        isSystem = isSystem,
        isImported = false,
        protectionMode = CardProtectionMode.Unprotected,
        boxId = boxId,
        preArchiveBoxId = null,
        systemKey = null,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    )

private fun choice(id: Long, name: String, isLocked: Boolean = false) = ListedCollection(
    CardBoxRecord(
        id = id,
        name = name,
        isSystem = false,
        systemKey = null,
        sortOrder = 0,
        protectAllCards = isLocked,
        cardProtectionMode = if (isLocked) CardProtectionMode.LockedVisible else CardProtectionMode.Unprotected,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    isLocked = isLocked,
)

private fun detail(
    vararg prayers: PrayerListItem,
    record: PrayerCardRecord = card(),
    collectionName: String? = null,
    isArchived: Boolean = false,
    lastPrayed: LocalDateTime? = null,
) = CardDetail(record, collectionName, isArchived, lastPrayed, prayers.toList())

private fun loaded(detail: CardDetail = detail(PEACE)) = CardDetailState(CardContent.Loaded(detail))

/**
 * The card page with states that a test names, and its flows through the app over a database of the
 * test's own, whose card, prayers and collections carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CardDetailScreenTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val calls = mutableListOf<String>()
    private val actions = CardDetailActions(
        onNavigateUp = { calls += "up" },
        onNewPrayer = { calls += "new" },
        onEditCard = { calls += "editCard" },
        onShare = { calls += "share" },
        onToggleFavorite = { calls += "favorite" },
        onOpenMoveTo = { calls += "moveTo" },
        onMove = { calls += "move $it" },
        onDismissMoveTo = { calls += "dismissMove" },
        onArchive = { calls += "archive" },
        onUnarchive = { calls += "unarchive" },
        onRequestDelete = { calls += "askDelete" },
        onConfirmDelete = { calls += "delete" },
        onDismissDelete = { calls += "dismissDelete" },
        onOpenSearch = {
            calls += "search"
            state = state.copy(isSearchOpen = true)
        },
        onSearchTextChange = { calls += "searchText $it" },
        onCloseSearch = { calls += "closeSearch" },
        onToggleAnswered = { calls += "toggleAnswered" },
        onOpenPrayer = { calls += "open $it" },
        onEditPrayer = { calls += "edit $it" },
        onSetAnswered = { id, answered -> calls += "answered $id $answered" },
        onRequestDeletePrayer = { calls += "askDeletePrayer $it" },
        onConfirmDeletePrayer = { calls += "deletePrayer" },
        onDismissDeletePrayer = { calls += "dismissDeletePrayer" },
        onRetry = { calls += "retry" },
        onResultShown = { calls += "resultShown" },
        onFailureShown = { calls += "failureShown" },
        onPrayPrayer = { calls += "pray $it" },
        onClose = { calls += "close" },
    )
    private var state by mutableStateOf(CardDetailState())
    private var searchText by mutableStateOf("")

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private var services: AppServices? = null
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("CardDetailScreenTests-${testName.methodName}")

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

    private fun show(initial: CardDetailState, size: DpSize = PHONE, fontScale: Float = 1f) {
        state = initial
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                Themed { CardDetailContent(state, searchText, actions) }
            }
        }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun quantity(id: Int, count: Int, vararg more: Any) =
        compose.activity.resources.getQuantityString(id, count, count, *more)

    private fun prayedLine(date: String) = compose.activity.getString(R.string.last_prayed_date, date)

    private fun mediumDate(day: LocalDate): String {
        val format = DateFormat.getMediumDateFormat(compose.activity)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()))
    }

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun rowNode(title: String) = compose.onNode(row(title))

    private fun button(description: Int) = compose.onNodeWithContentDescription(string(description))

    private fun menuItem(id: Int) = compose.onNode(hasText(string(id)) and hasClickAction())

    // The page's own button says "Pray" too.
    private fun prayMenuItem() = compose.onNode(
        hasText(compose.activity.getString(R.string.pray)) and hasClickAction() and hasAnyAncestor(isPopup()),
    )

    private fun answeredLine(count: Int) =
        compose.onNode(hasText(compose.activity.getString(R.string.answered_count, count)) and hasClickAction())

    private fun hasState(id: Int) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(id))

    private fun header(description: String) =
        compose.onNode(hasContentDescription(description) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))

    private fun openMenu() {
        button(R.string.more_options).performClick()
        compose.waitForIdle()
    }

    private fun choose(id: Int) {
        openMenu()
        menuItem(id).performClick()
        compose.waitForIdle()
    }

    private fun runAction(title: String, label: Int) {
        val action = rowNode(title).fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .first { it.label == string(label) }
        compose.runOnIdle { action.action() }
    }

    private fun longPress(title: String) {
        rowNode(title).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun bounds(text: String) =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun layout(node: SemanticsNodeInteraction): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun assertWrapsInFull(text: String) {
        val layout = layout(compose.onNodeWithText(text, useUnmergedTree = true))
        assertTrue("$text is on one line", layout.lineCount > 1)
        (0 until layout.lineCount).forEach { assertFalse(text, layout.isLineEllipsized(it)) }
        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
    }

    private fun awaitDialogFocus() = compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }

    private fun tapAboveTheSheet() {
        compose.waitForIdle()
        val screen = instrumentation.targetContext.resources.displayMetrics
        val downAt = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(
                downAt,
                SystemClock.uptimeMillis(),
                action,
                screen.widthPixels * 0.5f,
                screen.heightPixels * 0.15f,
                0,
            )
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        compose.waitForIdle()
    }

    @Test
    fun theHeaderIsOneHeadingWithTheNameTheStarTheCollectionAndTheLastPraying() {
        val prayed = LocalDateTime.of(LocalDate.now().year, 12, 3, 9, 30)
        show(loaded(detail(record = card(isFavorite = true), collectionName = "Church", lastPrayed = prayed)))
        val line = prayedLine("December 3")

        header("$NAME, ${string(R.string.favorite)}, Church, $line").assertExists()
        compose.onNodeWithTag("favorite-star", useUnmergedTree = true).assertExists()
        assertTrue(bounds(NAME).bottom <= bounds("Church").top + 1f)
        assertTrue(bounds("Church").bottom <= bounds(line).top + 1f)
    }

    @Test
    fun theLastPrayedLineAddsAnotherYearAndSaysWhenThereIsNone() {
        show(loaded(detail(lastPrayed = LocalDateTime.of(2025, 12, 3, 9, 30))))

        compose.onNodeWithText(prayedLine("December 3, 2025"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("favorite-star", useUnmergedTree = true).assertDoesNotExist()

        compose.runOnIdle { state = loaded(detail()) }

        header("$NAME, ${string(R.string.loose_cards)}, ${string(R.string.not_prayed_yet)}").assertExists()
    }

    @Test
    fun aWithheldCollectionNameIsNotDrawnOrRead() {
        show(loaded(detail(collectionName = "")))

        header("$NAME, ${string(R.string.not_prayed_yet)}").assertExists()
        compose.onNodeWithText(string(R.string.loose_cards), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun theBarHoldsItsFiveControlsInOrderWithNoTitle() {
        show(loaded(detail(PEACE).copy(shareButton = ShareButton(isShown = true, isEnabled = true))))
        val controls = listOf(
            R.string.navigate_up,
            R.string.new_prayer,
            R.string.edit_card,
            R.string.share,
            R.string.more_options,
        )

        val lefts = controls.map { button(it).fetchSemanticsNode().boundsInRoot.left }
        assertEquals(lefts.sorted(), lefts)
        compose.onNodeWithTag("card-bar-title").assertDoesNotExist()
        button(R.string.navigate_up).performClick()
        button(R.string.new_prayer).performClick()
        button(R.string.edit_card).performClick()
        button(R.string.share).performClick()

        assertEquals(listOf("up", "new", "editCard", "share"), calls)
    }

    @Test
    fun aRunningChangeDisablesTheEditShareAndMoreButtons() {
        val detail = detail(PEACE).copy(shareButton = ShareButton(isShown = true, isEnabled = true))
        show(loaded(detail).copy(isChanging = true))

        button(R.string.edit_card).assertIsNotEnabled()
        button(R.string.share).assertIsNotEnabled()
        button(R.string.more_options).assertIsNotEnabled()
    }

    @Test
    fun theBarShowsTheNameOnceTheHeaderHasScrolledAway() {
        val prayers = (10L..39L).map { samplePrayer(it, "Prayer $it", NAME) }
        show(loaded(detail(*prayers.toTypedArray())))
        compose.onNodeWithTag("card-bar-title").assertDoesNotExist()

        rowNode("Prayer 39").performScrollTo()
        compose.waitForIdle()

        compose.onNodeWithTag("card-bar-title").assertIsDisplayed().assert(hasText(NAME))
        assertEquals(1, layout(compose.onNodeWithTag("card-bar-title")).lineCount)
    }

    @Test
    fun atTheLargestTextTheBarTitleTakesTwoLinesAndEndsInAnEllipsis() {
        val name = "The small group that meets on the second and fourth Thursday of every month"
        val prayers = (10L..39L).map { samplePrayer(it, "Prayer $it", name) }
        show(loaded(detail(*prayers.toTypedArray(), record = card(title = name))), fontScale = 2f)

        rowNode("Prayer 39").performScrollTo()
        compose.waitForIdle()

        val title = layout(compose.onNodeWithTag("card-bar-title"))
        assertEquals(2, title.lineCount)
        assertTrue(title.isLineEllipsized(1))
    }

    @Test
    fun answeredPrayersSitBehindTheirLineUntilItIsTapped() {
        show(loaded(detail(PEACE, KNEE, JOB)))

        rowNode(PEACE.record.title).assertIsDisplayed()
        rowNode(KNEE.record.title).assertDoesNotExist()
        answeredLine(2).assert(hasState(R.string.collapsed)).performClick()
        assertEquals(listOf("toggleAnswered"), calls)

        compose.runOnIdle { state = state.copy(isAnsweredExpanded = true) }

        answeredLine(2).assert(hasState(R.string.expanded))
        val line = answeredLine(2).fetchSemanticsNode().boundsInRoot
        assertTrue(rowNode(PEACE.record.title).fetchSemanticsNode().boundsInRoot.bottom <= line.top + 1f)
        assertTrue(rowNode(KNEE.record.title).fetchSemanticsNode().boundsInRoot.top >= line.bottom - 1f)
    }

    @Test
    fun aRowShowsItsTitleAndAnAnsweredOneItsDateAndCheckAlone() {
        show(loaded(detail(PEACE, JOB)).copy(isAnsweredExpanded = true))
        val date = mediumDate(LocalDate.of(2026, 11, 28))

        rowNode(PEACE.record.title).assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText(date, useUnmergedTree = true).assertExists()
        assertTrue(bounds(date).top >= bounds(JOB.record.title).bottom - 1f)
        compose.onNodeWithTag("answered-mark", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("imported-mark", useUnmergedTree = true).assertDoesNotExist()
        // The header alone names the card.
        compose.onNodeWithText(NAME, useUnmergedTree = true).assertExists()
        rowNode(JOB.record.title).assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ContentDescription,
                listOf("${JOB.record.title}, ${compose.activity.getString(R.string.answered_date, date)}"),
            ),
        )
    }

    @Test
    fun aRowOpensSwipesAndOffersTheActionsOfThePrayersList() {
        show(loaded(detail(PEACE, KNEE)).copy(isAnsweredExpanded = true))
        val title = PEACE.record.title

        rowNode(title).performClick()
        rowNode(title).performTouchInput { swipeRight() }
        compose.waitForIdle()
        rowNode(title).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        runAction(title, R.string.mark_answered)
        runAction(title, R.string.edit)
        runAction(title, R.string.delete)
        runAction(KNEE.record.title, R.string.mark_active)
        runAction(title, R.string.pray)
        val answeredActions = rowNode(KNEE.record.title).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertFalse(answeredActions.any { it.label == compose.activity.getString(R.string.pray) })
        longPress(title)
        menuItem(R.string.edit).performClick()
        compose.waitForIdle()
        longPress(title)
        prayMenuItem().performClick()
        compose.waitForIdle()
        longPress(KNEE.record.title)
        prayMenuItem().assertIsNotEnabled()
        menuItem(R.string.mark_active).performClick()

        assertEquals(
            listOf(
                "open 1", "answered 1 true", "askDeletePrayer 1", "answered 1 true", "edit 1",
                "askDeletePrayer 1", "answered 3 false", "pray 1", "edit 1", "pray 1", "answered 3 false",
            ),
            calls,
        )
    }

    @Test
    fun thePrayerDeleteQuestionAnswers() {
        show(loaded().copy(deletingPrayerId = 1))
        awaitDialogFocus()

        compose.onNodeWithText(compose.activity.getString(R.string.delete_named, PEACE.record.title))
            .assertIsDisplayed()
        compose.onNodeWithText(string(R.string.delete_prayer)).performClick()
        compose.onNodeWithText(string(R.string.cancel)).performClick()

        assertEquals(listOf("deletePrayer", "dismissDeletePrayer"), calls)
    }

    @Test
    fun theMenuOfACardListsItsActions() {
        show(loaded())

        openMenu()
        listOf(
            R.string.favorite, R.string.move_to_ellipsis, R.string.archive, R.string.delete_ellipsis,
            R.string.search_prayers,
        ).forEach { menuItem(it).assertIsDisplayed() }
        menuItem(R.string.unfavorite).assertDoesNotExist()
        menuItem(R.string.unarchive).assertDoesNotExist()
        menuItem(R.string.favorite).performClick()
        compose.waitForIdle()
        choose(R.string.move_to_ellipsis)
        choose(R.string.archive)
        choose(R.string.delete_ellipsis)
        choose(R.string.search_prayers)

        assertEquals(listOf("favorite", "moveTo", "archive", "askDelete", "search"), calls)
    }

    @Test
    fun theMenuOfAFavoriteArchivedCardOffersToUndoBoth() {
        show(loaded(detail(PEACE, record = card(isFavorite = true), isArchived = true)))

        choose(R.string.unfavorite)
        choose(R.string.unarchive)

        assertEquals(listOf("favorite", "unarchive"), calls)
    }

    @Test
    fun theQuickAddCardCannotBeEditedAndSaysWhy() {
        show(loaded(detail(PEACE, record = card(title = "Quick Add", isSystem = true), collectionName = "System")))

        button(R.string.edit_card).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.quick_add_card_note)).assertIsDisplayed()
        openMenu()
        menuItem(R.string.move_to_ellipsis).assertIsDisplayed()
        menuItem(R.string.search_prayers).assertIsDisplayed()
        listOf(R.string.favorite, R.string.archive, R.string.delete_ellipsis).forEach {
            menuItem(it).assertDoesNotExist()
        }
    }

    @Test
    fun theDeleteQuestionCountsEveryPrayerAndAnswers() {
        show(loaded(detail(PEACE, KNEE)).copy(isDeletingCard = true))
        awaitDialogFocus()

        compose.onNodeWithText(compose.activity.getString(R.string.delete_named, NAME)).assertIsDisplayed()
        compose.onNodeWithText(quantity(R.plurals.also_deletes_prayers, 2)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.delete_card)).performClick()
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.pressSystemBack()
        compose.tapOutside()

        compose.waitUntil(TIMEOUT_MILLIS) { calls.size == 4 }
        assertEquals(listOf("delete", "dismissDelete", "dismissDelete", "dismissDelete"), calls)
    }

    @Test
    fun theDeleteQuestionNamesOnePrayerAndNoneAtAll() {
        show(loaded().copy(isDeletingCard = true))

        compose.onNodeWithText(quantity(R.plurals.also_deletes_prayers, 1)).assertExists()

        compose.runOnIdle { state = loaded(detail()).copy(isDeletingCard = true) }

        compose.onNodeWithText(string(R.string.delete_card)).assertExists()
        compose.onNode(hasText("This also deletes", substring = true)).assertDoesNotExist()
    }

    @Test
    fun aCardWithNoPrayersAsksToAddOne() {
        show(loaded(detail()))

        compose.onNodeWithText(NAME, useUnmergedTree = true).assertExists()
        compose.onNodeWithText(string(R.string.no_prayers)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.add_a_prayer_to_this_card)).assertIsDisplayed()
        menuItem(R.string.new_prayer).performClick()

        assertEquals(listOf("new"), calls)
    }

    @Test
    fun theFirstReadShowsAnIndicatorUnderNavigateUpAlone() {
        show(CardDetailState())

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        button(R.string.navigate_up).assertIsDisplayed()
        listOf(R.string.new_prayer, R.string.edit_card, R.string.more_options).forEach {
            button(it).assertDoesNotExist()
        }
    }

    @Test
    fun aFailedFirstReadOffersToRetry() {
        show(CardDetailState(CardContent.Failed("The disk is full")))

        compose.onNodeWithText(string(R.string.couldnt_update_card)).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        button(R.string.navigate_up).assertIsDisplayed()
        button(R.string.more_options).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.retry)).performClick()

        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun aFailedChangeShowsItsMessageOverThePage() {
        show(loaded().copy(failure = ChangeFailure("The owner must be verified first")))

        compose.onNodeWithText(string(R.string.couldnt_update_card)).assertIsDisplayed()
        compose.onNodeWithText("The owner must be verified first").assertIsDisplayed()
        rowNode(PEACE.record.title).assertExists()
        compose.onNodeWithText(string(R.string.ok)).performClick()

        assertEquals(listOf("failureShown"), calls)
    }

    @Test
    fun theSearchNarrowsTheRowsAndTheAnsweredCount() {
        show(loaded(detail(PEACE, WISDOM, KNEE, JOB)))
        searchText = "e"
        choose(R.string.search_prayers)

        rowNode(PEACE.record.title).assertExists()
        answeredLine(2).assertExists()

        compose.runOnIdle { searchText = "KNEE" }

        rowNode(PEACE.record.title).assertDoesNotExist()
        rowNode(WISDOM.record.title).assertDoesNotExist()
        answeredLine(1).assertExists()

        compose.runOnIdle { searchText = "wisdom" }

        rowNode(WISDOM.record.title).assertExists()
        compose.onNode(hasText("Answered", substring = true) and hasClickAction()).assertDoesNotExist()
    }

    @Test
    fun theSearchFieldOpensWithTheKeyboardUnderTheBarAndReportsTyping() {
        show(loaded())

        choose(R.string.search_prayers)

        compose.waitUntilAtLeastOneExists(hasSetTextAction() and isFocused(), TIMEOUT_MILLIS)
        val field = compose.onNode(hasSetTextAction())
        val top = field.fetchSemanticsNode().boundsInRoot.top
        assertTrue(top >= button(R.string.navigate_up).fetchSemanticsNode().boundsInRoot.bottom - 1f)
        assertTrue(bounds(NAME).top > top)
        field.performTextInput("eli")

        assertEquals(listOf("search", "searchText eli"), calls)
    }

    @Test
    fun aSearchWithNoMatchKeepsTheHeaderAndSpacesFilterNothing() {
        searchText = "zz"
        show(loaded(detail(PEACE, KNEE)).copy(isSearchOpen = true))

        compose.onNodeWithText(NAME, useUnmergedTree = true).assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.no_results_for, "zz")).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.check_spelling)).assertIsDisplayed()
        rowNode(PEACE.record.title).assertDoesNotExist()

        compose.runOnIdle { searchText = "   " }

        rowNode(PEACE.record.title).assertExists()
        answeredLine(1).assertExists()
        compose.onNodeWithText(string(R.string.check_spelling)).assertDoesNotExist()
    }

    @Test
    fun systemBackClosesTheSearch() {
        show(loaded().copy(isSearchOpen = true))

        compose.pressSystemBack()

        assertEquals(listOf("closeSearch"), calls)
    }

    @Test
    fun theMoveToSheetListsLooseCardsThenEachCollectionAndChecksTheCurrentOne() {
        val choices = listOf(choice(5, "Church"), choice(6, "Private", isLocked = true))
        show(loaded(detail(record = card(boxId = 5), collectionName = "Church")).copy(moveChoices = choices))
        compose.waitForIdle()
        val locked = compose.activity.getString(R.string.name_locked, "Private")

        compose.onNodeWithText(string(R.string.move_to)).assertIsDisplayed()
        val loose = compose.onNode(hasText(string(R.string.loose_cards)) and isSelectable())
        val church = compose.onNode(hasText("Church") and isSelectable())
        val private = compose.onNode(hasContentDescription(locked) and isSelectable())
        loose.assertIsNotSelected()
        church.assertIsSelected()
        private.assertIsNotSelected()
        val tops = listOf(loose, church, private).map { it.fetchSemanticsNode().boundsInRoot.top }
        assertEquals(tops.sorted(), tops)

        church.performClick()
        loose.performClick()

        assertEquals(listOf("move 5", "move 0"), calls)
    }

    @Test
    fun theSheetWithNoCollectionHoldsLooseCardsAlone() {
        show(loaded().copy(moveChoices = emptyList()))
        compose.waitForIdle()

        compose.onNode(hasText(string(R.string.loose_cards)) and isSelectable()).assertIsSelected()
        assertEquals(1, compose.onAllNodes(isSelectable()).fetchSemanticsNodes().size)
    }

    @Test
    fun aCardInArchivedChecksNoRow() {
        show(loaded(detail(record = card(boxId = 999), isArchived = true)).copy(moveChoices = emptyList()))
        compose.waitForIdle()

        compose.onNode(hasText(string(R.string.loose_cards)) and isSelectable()).assertIsNotSelected()
    }

    @Test
    fun backASwipeAndATapOutsideCloseTheSheetWithNothingWritten() {
        show(loaded().copy(moveChoices = emptyList()))

        compose.pressSystemBack()
        compose.waitUntil(TIMEOUT_MILLIS) { calls.size == 1 }
        compose.runOnIdle { state = loaded() }
        compose.runOnIdle { state = loaded().copy(moveChoices = emptyList()) }
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.move_to)).performTouchInput { swipeDown(endY = 2_000f) }
        compose.waitUntil(TIMEOUT_MILLIS) { calls.size == 2 }
        compose.runOnIdle { state = loaded() }
        compose.runOnIdle { state = loaded().copy(moveChoices = emptyList()) }
        tapAboveTheSheet()
        compose.waitUntil(TIMEOUT_MILLIS) { calls.size == 3 }

        assertEquals(List(3) { "dismissMove" }, calls)
    }

    @Test
    fun oneBackClosesATallSheetFromFullyOpen() {
        show(loaded().copy(moveChoices = (1L..20L).map { choice(it, "Collection $it") }))
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.move_to)).performTouchInput { swipeUp(endY = -2_000f) }

        compose.pressSystemBack()

        compose.waitUntil(TIMEOUT_MILLIS) { calls == listOf("dismissMove") }
    }

    @Test
    fun aResultShowsInASnackbar() {
        show(loaded().copy(result = CardResult.Moved(null)))
        val message = quantity(R.plurals.moved_cards_to, 1, string(R.string.loose_cards))

        compose.waitUntilAtLeastOneExists(hasText(message), TIMEOUT_MILLIS)

        assertEquals(listOf("resultShown"), calls)
    }

    @Test
    fun aClosedPageShowsItsResultAndAsksToClose() {
        show(loaded().copy(result = CardResult.Deleted, isClosed = true))

        compose.waitUntilAtLeastOneExists(hasText(quantity(R.plurals.deleted_cards, 1)), TIMEOUT_MILLIS)
        compose.waitUntil(TIMEOUT_MILLIS) { "close" in calls }
    }

    @Test
    fun aLongNameCollectionAndTitleWrapInFull() {
        val name = "The small group that meets on the second and fourth Thursday of every month"
        val collection = "Everyone we have promised to pray for since the retreat in the spring"
        val title = "New members to feel welcome, and time to get to know each other over many meals"
        show(
            loaded(detail(samplePrayer(1, title, name), record = card(title = name), collectionName = collection)),
            size = DpSize(320.dp, 800.dp),
        )

        assertWrapsInFull(name)
        assertWrapsInFull(collection)
        assertWrapsInFull(title)
    }

    @Test
    fun aWidePageKeepsItsContentAt600AndCentered() {
        show(loaded(), size = DpSize(900.dp, 800.dp))

        val row = rowNode(PEACE.record.title).fetchSemanticsNode()
        val width = with(row.layoutInfo.density) { row.boundsInRoot.width.toDp() }
        // A forced size wider than the window scales the density, so the 600 dp cap rounds to whole pixels.
        assertTrue("$width", width < 601.dp && width > 560.dp)
        val page = compose.onNodeWithTag("card-page").fetchSemanticsNode().boundsInRoot
        assertEquals(page.center.x, row.boundsInRoot.center.x, 2f)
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
            authenticator = StubDeviceOwnerAuthenticator(DeviceOwnerAuthOutcome.Success),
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

    private fun AppServices.addCollection(name: String) =
        CollectionStore(checkNotNull(database)).create(name, LocalDateTime.now()).id

    private fun entries(opened: AppServices): EntryProviderScope<NavKey>.(Navigator) -> Unit = { current ->
        navigator = current
        prayersEntry(opened, current)
        cardDetailEntries(opened, current)
    }

    @Composable
    private fun App(entries: EntryProviderScope<NavKey>.(Navigator) -> Unit) {
        Themed { AppShell(AppServices.Phase.Open, databaseGeneration = 0, onTryAgain = {}, entries = entries) }
    }

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    /** From Home to the Prayers destination, whose list shows the messages a closed page leaves. */
    private fun openPrayersFromHome() {
        compose.onNode(destination(R.string.home)).assertIsSelected()
        compose.onNode(destination(R.string.prayers)).performClick()
        compose.waitForIdle()
    }

    private fun openCard(id: Long) {
        compose.runOnIdle { navigator.open(PrayersRoute.Card(id)) }
        compose.waitForIdle()
    }

    private fun await(text: String) =
        compose.waitUntilAtLeastOneExists(hasText(text, substring = true), TIMEOUT_MILLIS)

    private fun awaitRow(title: String) = compose.waitUntilAtLeastOneExists(row(title), TIMEOUT_MILLIS)

    private fun awaitClosed() = compose.waitUntilDoesNotExist(
        hasContentDescription(string(R.string.navigate_up)),
        TIMEOUT_MILLIS,
    )

    @Test
    fun aCardIsFavoritedMarkedAndMovedThroughTheApp() {
        val opened = openServices()
        val name = testName.methodName
        val card = opened.addCard("Card $name")
        opened.addPrayer(card, "Praying $name")
        // A collection's name holds 50 characters at most.
        val collection = "Church"
        opened.addCollection(collection)
        val entries = entries(opened)
        compose.setContent { App(entries) }
        openPrayersFromHome()
        openCard(card)
        awaitRow("Praying $name")

        choose(R.string.favorite)
        await(string(R.string.card_favorited))
        compose.waitUntilAtLeastOneExists(
            hasContentDescription("Card $name, ${string(R.string.favorite)}", substring = true),
            TIMEOUT_MILLIS,
        )

        choose(R.string.move_to_ellipsis)
        compose.waitUntilAtLeastOneExists(hasText(collection) and isSelectable(), TIMEOUT_MILLIS)
        compose.onNode(hasText(collection) and isSelectable()).performClick()
        await(quantity(R.plurals.moved_cards_to, 1, collection))
        compose.waitUntilAtLeastOneExists(
            hasContentDescription(collection, substring = true),
            TIMEOUT_MILLIS,
        )

        rowNode("Praying $name").performTouchInput { swipeRight() }
        await(string(R.string.prayer_marked_answered))
        compose.waitUntilAtLeastOneExists(
            hasText(compose.activity.getString(R.string.answered_count, 1)),
            TIMEOUT_MILLIS,
        )
    }

    @Test
    fun aSecondTapOnNavigateUpLeavesTheListUnderTheCard() {
        val opened = openServices()
        val card = opened.addCard("Card ${testName.methodName}")
        val entries = entries(opened)
        compose.setContent { App(entries) }
        openPrayersFromHome()
        openCard(card)
        val navigateUp = hasContentDescription(string(R.string.navigate_up))
        compose.waitUntilAtLeastOneExists(navigateUp, TIMEOUT_MILLIS)
        val tap = checkNotNull(compose.onNode(navigateUp).fetchSemanticsNode().config[SemanticsActions.OnClick].action)

        // Both before the next frame, as a double tap lands while the card page still shows.
        compose.runOnUiThread { repeat(2) { tap() } }
        compose.waitForIdle()

        assertEquals(AppTab.Prayers, compose.runOnIdle { navigator.tab })
    }

    @Test
    fun theCardPageKeepsItsPlaceAndChoicesThroughARestore() {
        val opened = openServices()
        val name = testName.methodName
        val card = opened.addCard("Card $name")
        opened.addPrayer(card, "Praying $name")
        val answered = opened.addPrayer(card, "Thankful $name")
        PrayerStore(checkNotNull(opened.database)).markAnswered(answered, now = LocalDateTime.now())
        val entries = entries(opened)
        val restoration = StateRestorationTester(compose)
        restoration.setContent { App(entries) }
        openPrayersFromHome()
        openCard(card)
        awaitRow("Praying $name")

        answeredLine(1).performClick()
        choose(R.string.search_prayers)
        compose.onNode(hasSetTextAction()).performTextInput("Thankful")
        compose.onNode(hasSetTextAction()).performImeAction()
        choose(R.string.delete_ellipsis)
        val question = compose.activity.getString(R.string.delete_named, "Card $name")
        compose.onNodeWithText(question).assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntilAtLeastOneExists(hasText(question), TIMEOUT_MILLIS)
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.waitForIdle()

        awaitRow("Thankful $name")
        rowNode("Praying $name").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assert(hasText("Thankful"))
        answeredLine(1).assert(hasState(R.string.expanded))

        compose.pressSystemBack()
        compose.pressSystemBack()
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        }

        openCard(card)
        awaitRow("Praying $name")
        choose(R.string.move_to_ellipsis)
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.move_to)), TIMEOUT_MILLIS)
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.move_to)), TIMEOUT_MILLIS)
    }

    @Test
    fun thePageReadsAgainOnEachReturnAndClosesWhenItsCardIsGone() {
        val opened = openServices()
        val name = testName.methodName
        val card = opened.addCard("Card $name")
        opened.addPrayer(card, "First $name")
        val entries = entries(opened)
        compose.setContent { App(entries) }
        openPrayersFromHome()
        openCard(card)
        awaitRow("First $name")

        compose.onNode(destination(R.string.home)).performClick()
        opened.addPrayer(card, "Second $name")
        compose.onNode(destination(R.string.prayers)).performClick()
        awaitRow("Second $name")

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        opened.addPrayer(card, "Third $name")
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitRow("Third $name")

        // An editor is a window over the page, which only resumes, and does not leave composition.
        button(R.string.edit_card).performClick()
        awaitDialogFocus()
        CardMutations(checkNotNull(opened.database), preferences).delete(card)
        compose.pressSystemBack()

        awaitClosed()
    }

    @Test
    fun archiveAndDeleteCloseThePageAndSayWhat() {
        val opened = openServices()
        val name = testName.methodName
        val archived = opened.addCard("Archive $name")
        val deleted = opened.addCard("Delete $name")
        opened.addPrayer(deleted, "Praying $name")
        val entries = entries(opened)
        compose.setContent { App(entries) }
        openPrayersFromHome()

        openCard(archived)
        await("Archive $name")
        choose(R.string.archive)
        awaitClosed()
        await(quantity(R.plurals.archived_cards, 1))

        openCard(archived)
        await("Archive $name")
        choose(R.string.unarchive)
        await(quantity(R.plurals.unarchived_cards, 1))
        button(R.string.navigate_up).assertIsDisplayed()
        button(R.string.navigate_up).performClick()

        openCard(deleted)
        awaitRow("Praying $name")
        choose(R.string.delete_ellipsis)
        compose.onNodeWithText(string(R.string.delete_card)).performClick()
        awaitClosed()
        await(quantity(R.plurals.deleted_cards, 1))
    }

    @Test
    fun theHiddenMarkSitsAfterTheNameAndBeforeTheStarAndIsReadBetweenThem() {
        show(loaded(detail(PEACE, record = card(isFavorite = true)).copy(isHidden = true, isProtected = true)))

        header("$NAME, Hidden, Favorite, ${string(R.string.loose_cards)}, ${string(R.string.not_prayed_yet)}")
            .assertIsDisplayed()
        fun tag(name: String) = compose.onNodeWithTag(name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val mark = tag("hidden-mark")
        assertTrue(bounds(NAME).right <= mark.left)
        assertTrue(mark.right <= tag("favorite-star").left)
    }

    @Test
    fun anUnlockedHiddenCardShowsItsNameAndKeepsItAndTheSearchThroughALock() {
        val opened = openServices()
        val name = testName.methodName.take(20)
        val card = opened.addCard("Card $name")
        opened.addPrayer(card, "Praying $name")
        val collection = opened.addCollection("Kept apart")
        val database = checkNotNull(opened.database)
        CardMutations(database, preferences).move(card, collection, LocalDateTime.now(), ownerVerified = false)
        CollectionStore(database).setProtection(
            collection, true, CardProtectionMode.Hidden, LocalDateTime.now(), ownerVerified = false,
        )
        val entries = entries(opened)
        compose.setContent { App(entries) }
        openPrayersFromHome()
        compose.runOnUiThread { opened.confidential.toggle() }
        compose.waitForIdle()

        openCard(card)
        awaitRow("Praying $name")
        val shown = hasContentDescription("Card $name, Hidden, Kept apart", substring = true)
        compose.onNode(shown).assertIsDisplayed()
        choose(R.string.search_prayers)
        compose.onNode(hasSetTextAction()).performTextInput("Praying")
        compose.onNode(hasSetTextAction()).performImeAction()

        compose.runOnUiThread { opened.confidential.relock() }

        compose.waitUntilDoesNotExist(shown, TIMEOUT_MILLIS)
        compose.onNode(hasContentDescription("Card $name, Hidden", substring = true)).assertIsDisplayed()
        compose.onNodeWithText("Kept apart").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assert(hasText("Praying"))
        awaitRow("Praying $name")
    }

    @Test
    fun aMissingLockedOrHiddenCardClosesWithoutShowingAnything() {
        val opened = openServices()
        val name = testName.methodName
        val locked = opened.addCard("Locked $name", CardProtectionMode.LockedVisible)
        val hidden = opened.addCard("Hidden $name", CardProtectionMode.Hidden)
        val entries = entries(opened)
        compose.setContent { App(entries) }
        openPrayersFromHome()

        listOf(locked, hidden, 987_654L).forEach { id ->
            openCard(id)

            awaitClosed()
            compose.onNode(hasText("Locked $name", substring = true)).assertDoesNotExist()
            compose.onNode(hasText("Hidden $name", substring = true)).assertDoesNotExist()
        }
    }
}
