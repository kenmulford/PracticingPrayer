package com.multithreadedllc.prayercards.tags

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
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
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.PrayersRoute
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TagsRoute
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertUncut
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.prayers.PrayerRows
import com.multithreadedllc.prayercards.prayers.prayersEntry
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
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private val PHONE = DpSize(400.dp, 800.dp)

private val ACTIVE = samplePrayer(1, "Peace for Eli", "Sarah Mitchell")
private val ANSWERED = samplePrayer(2, "Knee surgery", "Sarah Mitchell", answeredOn = LocalDate.of(2026, 12, 3))

private val FAMILY = PrayerTagRecord(1, "Family", "#B84040", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)
private val RECENT = FAMILY.copy(name = TagStore.recentlyNotifiedName, isSystem = true)

private fun page(
    vararg items: PrayerListItem,
    tag: PrayerTagRecord? = FAMILY,
    segment: PrayerSegment = PrayerSegment.Active,
    searchText: String = "",
) = TagPrayersUiState(
    tag = tag,
    segment = segment,
    rows = PrayerRows.Loaded(items.toList(), segment, searchText),
)

/**
 * The page with states that a test names, and its flows through the app over a database of the test's
 * own, whose tag, card and prayers carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TagPrayersScreenTests {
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
    private val actions = TagPrayersActions(
        onNavigateUp = { calls += "up" },
        onEditTag = { calls += "editTag" },
        onRequestTagDelete = { calls += "askTagDelete" },
        onConfirmTagDelete = { calls += "deleteTag" },
        onDismissTagDelete = { calls += "dismissTag" },
        onSearchTextChange = {
            searchText = it
            calls += "search $it"
        },
        onSelectSegment = { calls += "segment $it" },
        onRetry = { calls += "retry" },
        onOpen = { calls += "open $it" },
        onEdit = { calls += "edit $it" },
        onSetAnswered = { id, answered -> calls += "answered $id $answered" },
        onRequestDelete = { calls += "askDelete $it" },
        onConfirmDelete = { calls += "delete" },
        onDismissDelete = { calls += "dismiss" },
        onResultShown = { calls += "resultShown" },
        onFailureShown = { calls += "failureShown" },
        onPray = { calls += "pray $it" },
    )
    private var state by mutableStateOf(TagPrayersUiState())
    private var searchText by mutableStateOf("")

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private var services: AppServices? = null
    private lateinit var navigator: Navigator
    private var density = 0f

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("TagPrayersScreenTests-${testName.methodName}")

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
        WithoutKeyboard {
            PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content) }
        }
    }

    private fun show(initial: TagPrayersUiState, size: DpSize = PHONE, fontScale: Float = 1f) {
        state = initial
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                density = LocalDensity.current.density
                Themed { TagPrayersContent(state, searchText = searchText, actions = actions) }
            }
        }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun rowNode(title: String) = compose.onNode(row(title))

    private fun navigateUp() = compose.onNodeWithContentDescription(string(R.string.navigate_up))

    private fun editTag() = compose.onNodeWithContentDescription(string(R.string.edit_tag))

    private fun moreOptions() = compose.onNodeWithContentDescription(string(R.string.more_options))

    private fun searchField() = compose.onNode(hasSetTextAction())

    private fun choice(id: Int) = compose.onNode(hasText(string(id)) and hasClickAction())

    private fun menuItem(id: Int) = compose.onNode(hasText(string(id)) and hasClickAction())

    // A full-screen editor is a dialog too, so a question is told apart by its message.
    private fun confirmTagDelete() = compose.onNode(
        hasText(string(R.string.delete_tag)) and
            hasAnyAncestor(isDialog() and hasAnyDescendant(hasText(string(R.string.removed_from_all_prayers)))),
    )

    private fun question(name: String) = compose.activity.getString(R.string.delete_named, name)

    private fun customActions(title: String) =
        rowNode(title).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }

    private fun longPress(title: String) {
        rowNode(title).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun bounds(text: String) =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun awaitDialogFocus() = compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }

    private fun titleLayout(name: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        // By its heading, because the bar composes the title a second time, unseen.
        heading(name).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun heading(name: String) = compose.onNode(
        hasText(name) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
        useUnmergedTree = true,
    )

    /** The 14 dp dot and its ring fill 18 dp, which end 8 dp before the name, level with its first line. */
    private fun assertDotBeforeFirstLine(name: String, layout: TextLayoutResult) {
        val words = heading(name).fetchSemanticsNode().boundsInRoot
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val dot = pixels[(words.left - 17 * density).toInt(), (words.top + layout.getLineBottom(0) / 2).toInt()]
        assertEquals(tagColor(FAMILY.color).toArgb(), dot.toArgb())
    }

    /** The 16 dp that the choices keep under the search bar's field. */
    private fun assertSpaceUnderTheSearchBar() {
        val field = searchField().fetchSemanticsNode().boundsInRoot
        val choices = choice(R.string.active).fetchSemanticsNode().boundsInRoot
        assertEquals(16f, (choices.top - field.bottom) / density, 0.5f)
    }

    private fun assertNoFloatingOrPrayControls() {
        listOf("Prayer Time", "Pray", "Share", string(R.string.new_prayer)).forEach {
            compose.onNode(hasText(it) or hasContentDescription(it)).assertDoesNotExist()
        }
    }

    private fun assertHeaderShows() {
        searchField().assertIsDisplayed()
        choice(R.string.active).assertIsDisplayed()
        choice(R.string.answered).assertIsDisplayed()
        choice(R.string.all).assertIsDisplayed()
    }

    @Test
    fun theBarOfAPersonsTagHasBackTheNameAndBothActions() {
        show(page(ACTIVE))

        compose.onNodeWithText("Family", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        moreOptions().assertIsDisplayed()
        navigateUp().performClick()
        editTag().performClick()

        assertEquals(listOf("up", "editTag"), calls)
    }

    @Test
    fun theMoreMenuOffersDeleteTagAndBackOrATapOutsideClosesIt() {
        show(page(ACTIVE))

        listOf<() -> Unit>({ compose.pressSystemBack() }, { compose.tapOutside() }).forEach { close ->
            moreOptions().performClick()
            menuItem(R.string.delete_tag).assertIsDisplayed()
            instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)

            close()

            compose.waitUntilDoesNotExist(hasText(string(R.string.delete_tag)), TIMEOUT_MILLIS)
        }
        assertEquals(emptyList<String>(), calls)

        moreOptions().performClick()
        menuItem(R.string.delete_tag).performClick()

        assertEquals(listOf("askTagDelete"), calls)
    }

    @Test
    fun theSystemTagHasEditTagAndNoMoreButton() {
        show(page(ACTIVE, tag = RECENT))

        compose.onNodeWithText(TagStore.recentlyNotifiedName, useUnmergedTree = true).assertIsDisplayed()
        moreOptions().assertDoesNotExist()
        compose.onNodeWithText(string(R.string.delete_tag)).assertDoesNotExist()
        editTag().performClick()

        assertEquals(listOf("editTag"), calls)
    }

    @Test
    fun theFirstReadShowsAnIndicatorUnderTheSearchAndChoicesWithNoTitle() {
        show(TagPrayersUiState())

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        assertHeaderShows()
        compose.onNodeWithText("Family").assertDoesNotExist()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading), useUnmergedTree = true)
            .assertDoesNotExist()
        editTag().assertIsDisplayed()
        moreOptions().assertDoesNotExist()
    }

    @Test
    fun aNameOfOneLineStaysOnTheButtonsRowAsAHeadingAfterItsDot() {
        show(page(ACTIVE))

        heading("Family").assertIsDisplayed()
        val layout = titleLayout("Family")
        assertEquals(1, layout.lineCount)
        val name = bounds("Family")
        assertEquals(editTag().fetchSemanticsNode().boundsInRoot.center.y, name.center.y, 2f)
        assertTrue(name.left > navigateUp().fetchSemanticsNode().boundsInRoot.right)
        assertDotBeforeFirstLine("Family", layout)
    }

    @Test
    fun theSearchAndTheChoicesStandAboveTheRowsWithActiveChosen() {
        show(page(ACTIVE))

        compose.onNodeWithText(string(R.string.search_prayers), useUnmergedTree = true).assertExists()
        choice(R.string.active).assertIsSelected()
        val field = searchField().fetchSemanticsNode().boundsInRoot
        val active = choice(R.string.active).fetchSemanticsNode().boundsInRoot
        assertTrue(field.bottom <= active.top + 1f)
        assertTrue(active.bottom <= rowNode(ACTIVE.record.title).fetchSemanticsNode().boundsInRoot.top + 1f)
        assertSpaceUnderTheSearchBar()
        assertNoFloatingOrPrayControls()

        choice(R.string.answered).performClick()
        searchField().performTextInput("eli")
        rowNode(ACTIVE.record.title).performClick()

        assertEquals(listOf("segment Answered", "search eli", "open 1"), calls)
    }

    @Test
    fun eachEmptySegmentHasItsOwnWordsAndNoButton() {
        show(page(searchText = "   "))

        mapOf(
            PrayerSegment.Active to R.string.no_active_prayers,
            PrayerSegment.Answered to R.string.no_answered_prayers,
            PrayerSegment.All to R.string.no_prayers,
        ).forEach { (segment, words) ->
            compose.runOnIdle { state = page(segment = segment, searchText = "   ") }

            compose.onNodeWithText(string(words)).assertIsDisplayed()
            compose.onNodeWithText(string(R.string.add_prayer)).assertDoesNotExist()
            compose.onNodeWithText(string(R.string.check_spelling)).assertDoesNotExist()
            assertHeaderShows()
            assertNoFloatingOrPrayControls()
        }
    }

    @Test
    fun aSearchWithNoMatchNamesTheTextInEverySegment() {
        show(page())

        PrayerSegment.entries.forEach { segment ->
            compose.runOnIdle { state = page(segment = segment, searchText = "zz") }

            compose.onNodeWithText(compose.activity.getString(R.string.no_results_for, "zz")).assertIsDisplayed()
            compose.onNodeWithText(string(R.string.check_spelling)).assertIsDisplayed()
        }
    }

    @Test
    fun aFailedReadOffersToRetryUnderTheKeptTitle() {
        show(TagPrayersUiState(tag = FAMILY, rows = PrayerRows.Failed))

        compose.onNodeWithText(string(R.string.cant_load_prayers)).assertIsDisplayed()
        compose.onNodeWithText("Family").assertIsDisplayed()
        assertHeaderShows()
        compose.onNodeWithText(string(R.string.retry)).performClick()

        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun aSwipeEachWayMarksOrAsksToDelete() {
        show(page(ACTIVE, ANSWERED, segment = PrayerSegment.All))

        rowNode(ACTIVE.record.title).performTouchInput { swipeRight() }
        compose.waitForIdle()
        rowNode(ANSWERED.record.title).performTouchInput { swipeRight() }
        compose.waitForIdle()
        rowNode(ACTIVE.record.title).performTouchInput { swipeLeft() }
        compose.waitForIdle()

        assertEquals(listOf("answered 1 true", "answered 2 false", "askDelete 1"), calls)
    }

    @Test
    fun aLongPressOffersPrayMarkEditAndDeleteAndSoDoesAScreenReader() {
        show(page(ACTIVE))
        val title = ACTIVE.record.title

        assertEquals(
            listOf(R.string.pray, R.string.mark_answered, R.string.edit, R.string.delete).map(::string),
            customActions(title),
        )
        compose.onNodeWithText("Sarah Mitchell", useUnmergedTree = true).assertExists()
        longPress(title)
        menuItem(R.string.edit).performClick()
        compose.waitForIdle()
        longPress(title)
        menuItem(R.string.mark_answered).performClick()
        compose.waitForIdle()
        longPress(title)
        menuItem(R.string.delete).performClick()
        compose.waitForIdle()
        longPress(title)
        menuItem(R.string.pray).performClick()

        assertEquals(listOf("edit 1", "answered 1 true", "askDelete 1", "pray 1"), calls)
    }

    @Test
    fun thePrayerDeleteQuestionAnswersWithItsButtonsBackAndATapOutside() {
        show(page(ACTIVE).copy(deletingId = 1))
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
    fun theTagDeleteQuestionNamesTheTagAndAnswersWithItsButtonsBackAndATapOutside() {
        show(page(ACTIVE).copy(isAskingTagDelete = true))
        awaitDialogFocus()

        compose.onNodeWithText(question("Family")).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.removed_from_all_prayers)).assertIsDisplayed()
        confirmTagDelete().performClick()
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.pressSystemBack()
        compose.tapOutside()

        compose.waitUntil(TIMEOUT_MILLIS) { calls.size == 4 }
        assertEquals(listOf("deleteTag", "dismissTag", "dismissTag", "dismissTag"), calls)
    }

    @Test
    fun eachFailedChangeShowsItsOwnTitleUntilOk() {
        show(
            page(ACTIVE).copy(
                failure = TagPrayersFailure(R.string.couldnt_update_prayer, ChangeFailure("The disk is full")),
            ),
        )

        compose.onNodeWithText(string(R.string.couldnt_update_prayer)).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.ok)).performClick()
        assertEquals(listOf("failureShown"), calls)

        compose.runOnIdle {
            state = page(ACTIVE).copy(failure = TagPrayersFailure(R.string.couldnt_delete_tag, ChangeFailure(null)))
        }

        compose.onNodeWithText(string(R.string.couldnt_delete_tag)).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertDoesNotExist()
        compose.onNodeWithText(string(R.string.tag_deleted)).assertDoesNotExist()
    }

    @Test
    fun atTheLargestTextALongNameWrapsInFullAndTheChoicesAreOneMenu() {
        val name = "Unreached people groups of the world and the teams that serve among them, " +
            "with the translators, doctors and pilots who go beside them"
        show(page(ACTIVE, tag = FAMILY.copy(name = name)), fontScale = 2f)

        heading(name).assertExists()
        val layout = titleLayout(name)
        assertTrue(layout.lineCount > 2)
        assertUncut(name, layout)
        assertDotBeforeFirstLine(name, layout)
        // The name is taller than the bar may grow, so it scrolls there and the page keeps the rest.
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText(name)), useUnmergedTree = true).assertExists()
        searchField().assertIsDisplayed()
        choice(R.string.active)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList))
            .assertIsDisplayed()
        compose.onNodeWithText(string(R.string.answered)).assertDoesNotExist()
        assertSpaceUnderTheSearchBar()

        navigateUp().assertIsDisplayed().performClick()
        editTag().assertIsDisplayed().performClick()
        moreOptions().assertIsDisplayed().performClick()
        menuItem(R.string.delete_tag).performClick()
        assertEquals(listOf("up", "editTag", "askTagDelete"), calls)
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

    private fun AppServices.addTag(name: String) =
        TagStore(checkNotNull(database)).createTag(name, "#B84040", LocalDateTime.now()).id

    private fun AppServices.addCard(
        title: String,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ) = CardMutations(checkNotNull(database), preferences)
        .create(CardDraft(title, protectionMode = protection), LocalDateTime.now())
        .id

    private fun AppServices.addPrayer(cardId: Long, title: String, vararg tagIds: Long) =
        PrayerStore(checkNotNull(database))
            .create(PrayerDraft(cardId, title, tagIds = tagIds.toList()), LocalDateTime.now())

    private fun AppServices.tagSummary(id: Long) =
        TagStore(checkNotNull(database)).tags().firstOrNull { it.tag.id == id }

    @Composable
    private fun Shell(services: AppServices) {
        Themed {
            AppShell(
                phase = AppServices.Phase.Open,
                databaseGeneration = 0,
                onTryAgain = {},
                entries = { current ->
                    navigator = current
                    tagPrayersEntries(services, current)
                    tagEditorEntry(services, current)
                    prayersEntry(services, current)
                },
            )
        }
    }

    /** Puts [key] on [destination], which the test reaches from Home. */
    private fun open(destination: AppTab, key: NavKey) {
        compose.waitForIdle()
        compose.runOnIdle {
            if (navigator.tab != destination) navigator.select(destination)
            navigator.open(key)
        }
        compose.waitForIdle()
    }

    private fun top(destination: AppTab) = compose.runOnIdle { navigator.stack(destination).last() }

    private fun goBack() {
        compose.runOnIdle { navigator.goBack() }
        compose.waitForIdle()
    }

    private fun await(title: String) = compose.waitUntilAtLeastOneExists(row(title), TIMEOUT_MILLIS)

    private fun awaitGone(title: String) = compose.waitUntilDoesNotExist(row(title), TIMEOUT_MILLIS)

    private fun awaitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun awaitTop(destination: AppTab, key: NavKey) = compose.waitUntil(TIMEOUT_MILLIS) {
        compose.runOnUiThread { navigator.stack(destination).last() == key }
    }

    @Test
    fun thePageOpensInEveryDestinationAndStaysThere() {
        val services = openServices()
        val name = testName.methodName
        val tag = services.addTag("Tag $name")
        val prayer = services.addPrayer(services.addCard("Card $name"), "Praying $name", tag)
        compose.setContent { Shell(services) }
        assertEquals(AppTab.Home, compose.runOnIdle { navigator.tab })

        listOf(
            Triple(AppTab.Home, HomeRoute.TagPrayers(tag), HomeRoute.Prayer(prayer)),
            Triple(AppTab.Cards, CardsRoute.TagPrayers(tag), CardsRoute.Prayer(prayer)),
            Triple(AppTab.Prayers, PrayersRoute.TagPrayers(tag), PrayersRoute.Prayer(prayer)),
            Triple(AppTab.Tags, TagsRoute.TagPrayers(tag), TagsRoute.Prayer(prayer)),
            Triple(AppTab.Tags, TagsRoute.OpenedTag(tag), TagsRoute.Prayer(prayer)),
        ).forEach { (destination, key, prayerKey) ->
            open(destination, key)
            await("Praying $name")
            compose.onNodeWithText("Tag $name").assertIsDisplayed()

            rowNode("Praying $name").performClick()
            assertEquals(prayerKey, top(destination))
            goBack()
            editTag().performClick()
            assertEquals(EditorRoute.TagEditor(tag), top(destination))
            goBack()
            longPress("Praying $name")
            menuItem(R.string.edit).performClick()
            assertEquals(EditorRoute.PrayerEditor(prayerId = prayer, cardId = null), top(destination))
            goBack()

            navigateUp().performClick()
            compose.waitForIdle()
            assertEquals(destination, top(destination))
        }
    }

    @Test
    fun theTagsPrayersAreListedSearchedMarkedAndDeleted() {
        val services = openServices()
        val name = testName.methodName
        val tag = services.addTag("Tag $name")
        val other = services.addTag("Other $name")
        val card = services.addCard("Card $name")
        services.addPrayer(card, "B $name", tag)
        services.addPrayer(card, "A $name", tag)
        services.addPrayer(card, "Elsewhere $name", other)
        val answered = services.addPrayer(card, "Thankful $name", tag)
        PrayerStore(checkNotNull(services.database)).markAnswered(answered, now = LocalDateTime.now())
        val archived = services.addCard("Archived card $name")
        services.addPrayer(archived, "Archived $name", tag)
        CardMutations(checkNotNull(services.database), preferences)
            .archive(archived, LocalDateTime.now(), ownerVerified = true)
        services.addPrayer(
            services.addCard("Locked $name", CardProtectionMode.LockedVisible),
            "Locked $name",
            tag,
        )
        services.addPrayer(services.addCard("Hidden $name", CardProtectionMode.Hidden), "Hidden $name", tag)
        val leftOut = listOf("Elsewhere $name", "Archived $name", "Locked $name", "Hidden $name")
        fun assertLeftOut() = leftOut.forEach { rowNode(it).assertDoesNotExist() }
        compose.setContent { Shell(services) }
        open(AppTab.Home, HomeRoute.TagPrayers(tag))

        await("A $name")
        rowNode("Thankful $name").assertDoesNotExist()
        assertLeftOut()
        assertEquals(2, services.tagSummary(tag)?.prayerCount)
        assertTrue(bounds("A $name").top < bounds("B $name").top)

        searchField().performTextInput("THANKFUL")
        awaitText(compose.activity.getString(R.string.no_results_for, "THANKFUL"))
        searchField().performTextReplacement("card $name")
        searchField().performImeAction()
        await("A $name")
        assertLeftOut()
        searchField().performTextReplacement("Locked")
        awaitText(compose.activity.getString(R.string.no_results_for, "Locked"))
        compose.onNodeWithContentDescription(string(R.string.clear_text)).performClick()
        await("A $name")

        rowNode("A $name").performTouchInput { swipeRight() }
        awaitText(string(R.string.prayer_marked_answered))
        awaitGone("A $name")

        choice(R.string.answered).performClick()
        await("A $name")
        rowNode("Thankful $name").assertIsDisplayed()
        assertLeftOut()

        choice(R.string.all).performClick()
        await("B $name")
        assertLeftOut()
        longPress("B $name")
        menuItem(R.string.delete).performClick()
        compose.onNodeWithText(string(R.string.delete_prayer)).performClick()

        awaitText(string(R.string.prayer_deleted))
        awaitGone("B $name")
        rowNode("A $name").assertIsDisplayed()
    }

    @Test
    fun deletingTheTagClosesThePageAndKeepsItsPrayers() {
        val services = openServices()
        val name = testName.methodName
        val tag = services.addTag("Tag $name")
        services.addPrayer(services.addCard("Card $name"), "Praying $name", tag)
        compose.setContent { Shell(services) }
        val key = PrayersRoute.TagPrayers(tag)
        open(AppTab.Prayers, key)
        await("Praying $name")

        listOf<() -> Unit>(
            { compose.onNodeWithText(string(R.string.cancel)).performClick() },
            {
                instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
                compose.pressSystemBack()
            },
            { compose.tapOutside() },
        ).forEach { dismiss ->
            moreOptions().performClick()
            menuItem(R.string.delete_tag).performClick()
            compose.onNodeWithText(question("Tag $name")).assertIsDisplayed()
            awaitDialogFocus()

            dismiss()

            compose.waitUntilDoesNotExist(hasText(question("Tag $name")), TIMEOUT_MILLIS)
        }
        assertEquals(key, top(AppTab.Prayers))
        assertEquals(1, services.tagSummary(tag)?.prayerCount)

        moreOptions().performClick()
        menuItem(R.string.delete_tag).performClick()
        confirmTagDelete().performClick()

        awaitText(string(R.string.tag_deleted))
        assertEquals(AppTab.Prayers, top(AppTab.Prayers))
        assertEquals(null, services.tagSummary(tag))
        await("Praying $name")
    }

    @Test
    fun thePageClosesAfterADeleteInTheEditorThatEditTagOpened() {
        val services = openServices()
        val name = testName.methodName
        val tag = services.addTag("Tag $name")
        compose.setContent { Shell(services) }
        open(AppTab.Tags, TagsRoute.OpenedTag(tag))
        awaitText("Tag $name")

        editTag().performClick()
        compose.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("Tag $name"), TIMEOUT_MILLIS)
        compose.onNode(hasText(string(R.string.delete_tag)) and hasClickAction()).performScrollTo().performClick()
        awaitText(string(R.string.removed_from_all_prayers))
        confirmTagDelete().performClick()

        awaitTop(AppTab.Tags, AppTab.Tags)
    }

    @Test
    fun thePageClosesWhenItsTagIsGone() {
        val services = openServices()
        val name = testName.methodName
        val tag = services.addTag("Tag $name")
        compose.setContent { Shell(services) }
        open(AppTab.Cards, CardsRoute.TagPrayers(tag))
        awaitText("Tag $name")

        compose.runOnIdle { navigator.select(AppTab.Home) }
        compose.waitForIdle()
        TagStore(checkNotNull(services.database)).deleteTag(tag)
        compose.runOnIdle { navigator.select(AppTab.Cards) }

        awaitTop(AppTab.Cards, AppTab.Cards)
    }

    @Test
    fun theChoiceTheSearchAndBothQuestionsSurviveARestoredState() {
        val services = openServices()
        val name = testName.methodName
        val tag = services.addTag("Tag $name")
        services.addPrayer(services.addCard("Card $name"), "Praying $name", tag)
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Shell(services) }
        open(AppTab.Home, HomeRoute.TagPrayers(tag))
        await("Praying $name")
        choice(R.string.all).performClick()
        searchField().performTextInput(name)
        searchField().performImeAction()
        await("Praying $name")

        longPress("Praying $name")
        menuItem(R.string.delete).performClick()
        compose.onNodeWithText(question("Praying $name")).assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        awaitText(question("Praying $name"))
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        choice(R.string.all).assertIsSelected()
        searchField().assert(hasText(name))

        moreOptions().performClick()
        menuItem(R.string.delete_tag).performClick()
        compose.onNodeWithText(question("Tag $name")).assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        awaitText(question("Tag $name"))
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        await("Praying $name")
    }
}
