package com.multithreadedllc.prayercards.collections

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.then
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.cards.ListedCollection
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private val PHONE_SIZE = DpSize(400.dp, 800.dp)

private const val PAGE_TAG = "collections-page"

private fun listed(id: Long, name: String, isSystem: Boolean = false, isLocked: Boolean = false) =
    ListedCollection(
        CardBoxRecord(
            id = id,
            name = name,
            isSystem = isSystem,
            systemKey = null,
            sortOrder = 0,
            protectAllCards = isLocked,
            cardProtectionMode =
                if (isLocked) CardProtectionMode.LockedVisible else CardProtectionMode.Unprotected,
            createdAtTicks = 0,
            updatedAtTicks = 0,
        ),
        isLocked,
    )

private val CHURCH = listed(1, "Church")
private val COUNSELING = listed(2, "Counseling", isLocked = true)
private val FAMILY = listed(3, "Family")
private val ARCHIVED = listed(4, "Archived", isSystem = true)

private fun page(vararg collections: ListedCollection) = CollectionsState.Loaded(
    collections.toList(),
    mapOf(CHURCH.id to 5, COUNSELING.id to 2, FAMILY.id to 1),
)

/**
 * The page with states that a test names, and its flows through the app over a database of the test's
 * own, whose collections and cards carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CollectionsViewTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val calls = mutableListOf<String>()
    private var menuId by mutableStateOf<Long?>(null)
    private var isDark by mutableStateOf(false)
    private val actions = CollectionsActions(
        onNavigateUp = { calls += "up" },
        onRetry = { calls += "retry" },
        onNewCollection = { calls += "new" },
        onEdit = { calls += "edit $it" },
        onRequestDelete = { calls += "askDelete $it" },
        onOpenMenu = { menuId = it },
        onCloseMenu = { menuId = null },
    )

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private var services: AppServices? = null
    private var outcome = DeviceOwnerAuthOutcome.Success
    private val prompts = mutableListOf<Int>()
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("CollectionsViewTests-${testName.methodName}")

    private val database: PrayerDatabase
        get() = checkNotNull(services?.database)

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
        PracticingPrayerTheme(darkTheme = isDark) {
            CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content)
        }
    }

    private fun show(state: CollectionsState, size: DpSize = PHONE_SIZE, fontScale: Float = 1f) =
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                Themed { CollectionsContent(state, actions, Modifier.testTag(PAGE_TAG), menuId = menuId) }
            }
        }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun cards(count: Int) =
        compose.activity.resources.getQuantityString(R.plurals.card_count, count, count)

    private fun locked(name: String) = compose.activity.getString(R.string.name_locked, name)

    private fun question(name: String) = compose.activity.getString(R.string.delete_named, name)

    private fun row(name: String) = hasText(name) and hasClickAction()

    private fun rowNode(name: String) = compose.onNode(row(name))

    private fun systemRow(name: String) = hasText(name) and hasText(string(R.string.system))

    private fun addButton() = compose.onNodeWithContentDescription(string(R.string.add_collection))

    private fun emptyButton() = compose.onNode(row(string(R.string.add_collection)))

    private fun menuItem(id: Int) = compose.onNode(hasText(string(id)) and hasClickAction())

    private fun customActions(name: String) =
        compose.onNode(hasText(name))
            .fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()

    // A collection name holds 50 characters.
    private val suffix get() = testName.methodName.take(38)

    private fun longPress(name: String) {
        compose.onNode(hasText(name)).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun bounds(text: String) =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun rowBounds(name: String) = compose.onNode(hasText(name)).fetchSemanticsNode().boundsInRoot

    private fun assertShowsInFull(text: String): Int {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertFalse(text, layout.didOverflowHeight)
        (0 until layout.lineCount).forEach { assertFalse(text, layout.isLineEllipsized(it)) }
        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
        return layout.lineCount
    }

    private fun assertWrapsInFull(text: String) =
        assertTrue("$text is on one line", assertShowsInFull(text) > 1)

    private val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    /** A window over the page takes keys and touches only once it has the focus. */
    private fun awaitWindowOver() = compose.waitUntil(TIMEOUT) { !compose.activity.hasWindowFocus() }

    @Test
    fun eachRowHasItsNameAndItsCountOrSystem() {
        show(page(CHURCH, COUNSELING, FAMILY, ARCHIVED))

        compose.onNodeWithText(string(R.string.collections)).assertIsDisplayed()
        addButton().assertIsDisplayed().assertIsEnabled()
        rowNode("Church").assert(hasContentDescription(cards(5)))
        rowNode("Family").assert(hasContentDescription(cards(1)))
        compose.onNode(hasContentDescription(locked("Counseling")))
            .assert(hasText("Counseling"))
            .assert(hasContentDescription(cards(2)))
        compose.onNode(systemRow("Archived")).assertIsDisplayed()
        compose.onNode(hasText("Archived") and hasContentDescription(cards(0))).assertDoesNotExist()
        rowNode("Church").assert(hasText(string(R.string.system)).not())
        val names = listOf("Church", "Counseling", "Family", "Archived")
        names.zipWithNext().forEach { (above, below) ->
            assertTrue("$above is over $below", rowBounds(above).bottom <= rowBounds(below).top + 1f)
        }
        assertTrue(bounds("5").left >= bounds("Church").right)
        assertTrue(bounds("5").right > rowBounds("Church").center.x)
        compose.onNodeWithText(string(R.string.no_collections_yet)).assertDoesNotExist()

        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        addButton().performClick()

        assertEquals(listOf("up", "new"), calls)
    }

    @Test
    fun atTheLargestTextEachCountAndSystemMoveUnderTheName() {
        show(page(CHURCH, COUNSELING, FAMILY, ARCHIVED), fontScale = 2f)

        listOf("Church" to cards(5), "Family" to cards(1), "Archived" to string(R.string.system))
            .forEach { (name, under) ->
                assertTrue(under, bounds(under).top >= bounds(name).bottom - 1f)
                assertEquals(under, bounds(name).left, bounds(under).left, 1f)
            }
        assertTrue(bounds(cards(2)).top >= bounds("Counseling").bottom - 1f)
        compose.onNodeWithText("5", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aLongNameWrapsInFull() {
        val name = "Unreached people groups of the world and the teams that serve among them"
        show(page(listed(9, name)), size = DpSize(320.dp, 800.dp))

        assertWrapsInFull(name)
    }

    @Test
    fun aTapEditsACollectionAndALongPressOpensItsMenu() {
        show(page(CHURCH))

        rowNode("Church").performClick()
        longPress("Church")
        menuItem(R.string.delete_collection_ellipsis).assertIsDisplayed()
        menuItem(R.string.edit_collection).performClick()
        compose.waitForIdle()
        menuItem(R.string.edit_collection).assertDoesNotExist()
        longPress("Church")
        menuItem(R.string.delete_collection_ellipsis).performClick()
        compose.waitForIdle()
        menuItem(R.string.delete_collection_ellipsis).assertDoesNotExist()

        assertEquals(listOf("edit 1", "edit 1", "askDelete 1"), calls)
    }

    @Test
    fun systemBackAndATapOutsideCloseTheMenuWithNothingChanged() {
        show(page(CHURCH))

        listOf<() -> Unit>({ compose.pressSystemBack() }, { compose.tapOutside() }).forEach { leave ->
            longPress("Church")
            awaitWindowOver()
            leave()
            compose.waitUntilDoesNotExist(hasText(string(R.string.edit_collection)), TIMEOUT)
        }

        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aRowWithAMenuOffersEditAndDeleteAsActions() {
        show(page(CHURCH))

        val offered = customActions("Church")
        assertEquals(
            listOf(R.string.edit_collection, R.string.delete_collection_ellipsis).map(::string),
            offered.map { it.label },
        )
        compose.runOnIdle { offered.forEach { it.action() } }

        assertEquals(listOf("edit 1", "askDelete 1"), calls)
    }

    @Test
    fun aSystemRowHasNoTapNoLongPressAndNoActions() {
        show(page(ARCHIVED))

        compose.onNode(hasText("Archived")).assertHasNoClickAction()
        assertNull(
            compose.onNode(hasText("Archived")).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick),
        )
        assertEquals(emptyList<String>(), customActions("Archived").map { it.label })
        compose.onNode(hasText("Archived")).performClick()
        longPress("Archived")
        menuItem(R.string.edit_collection).assertDoesNotExist()
        menuItem(R.string.delete_collection_ellipsis).assertDoesNotExist()

        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aLockedRowEditsOnATapAndHasItsMenuAndActions() {
        show(page(COUNSELING))

        rowNode("Counseling").performClick()
        longPress("Counseling")
        menuItem(R.string.edit_collection).assertIsDisplayed()
        menuItem(R.string.delete_collection_ellipsis).performClick()
        compose.waitForIdle()

        val offered = customActions("Counseling")
        assertEquals(
            listOf(R.string.edit_collection, R.string.delete_collection_ellipsis).map(::string),
            offered.map { it.label },
        )
        assertEquals(listOf("edit 2", "askDelete 2"), calls)
    }

    @Test
    fun withNoCollectionOfTheirOwnTheSystemRowsStayOverTheOffer() {
        show(page(ARCHIVED))

        compose.onNode(systemRow("Archived")).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.no_collections_yet)).assertIsDisplayed()
        val words = bounds(string(R.string.no_collections_yet))
        assertTrue(words.top >= rowBounds("Archived").bottom)
        assertEquals(compose.onNodeWithTag(PAGE_TAG).fetchSemanticsNode().boundsInRoot.center.x, words.center.x, 2f)
        emptyButton().assert(button).performClick()
        addButton().assertIsEnabled().assert(button).performClick()

        assertEquals(listOf("new", "new"), calls)
    }

    @Test
    fun theFirstReadShowsAnIndicatorAndNoRows() {
        show(CollectionsState.Loading)

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).assertDoesNotExist()
        addButton().assertIsEnabled().assert(button).performClick()

        assertEquals(listOf("new"), calls)
    }

    @Test
    fun aFailedReadOffersToRetryAndShowsNoList() {
        show(CollectionsState.Failed)

        compose.onNodeWithText(string(R.string.cant_load_collections)).assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.retry)).assert(button).performClick()
        addButton().assertIsEnabled().assert(button).performClick()

        assertEquals(listOf("retry", "new"), calls)
    }

    @Test
    fun aWideListStopsAt600DpInTheMiddle() {
        show(page(CHURCH), size = DpSize(900.dp, 800.dp))

        val row = rowNode("Church").fetchSemanticsNode()
        assertEquals(600f, row.size.width / row.layoutInfo.density.density, 1f)
        assertEquals(
            compose.onNodeWithTag(PAGE_TAG).fetchSemanticsNode().boundsInRoot.center.x,
            row.boundsInRoot.center.x,
            2f,
        )
    }

    @Test
    fun theLastRowScrollsClearOfTheAddButton() {
        show(page(*(1..30).map { listed(it.toLong(), "Collection number $it") }.toTypedArray()))

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(29)
        compose.onNode(hasScrollToIndexAction())
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()

        assertTrue(rowBounds("Collection number 30").bottom <= addButton().fetchSemanticsNode().boundsInRoot.top + 1f)
    }

    @Test
    fun atTheLargestTextEveryTitleNameAndCountShowsInFullInLightAndDark() {
        val rows = page(CHURCH, COUNSELING, FAMILY, ARCHIVED)
        var state by mutableStateOf<CollectionsState>(rows)
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                    DeviceConfigurationOverride.FontScale(2f),
            ) {
                Themed { CollectionsContent(state, actions, Modifier.testTag(PAGE_TAG)) }
            }
        }
        val underNames = listOf(
            "Church" to cards(5),
            "Counseling" to cards(2),
            "Family" to cards(1),
            "Archived" to string(R.string.system),
        )

        listOf(false, true).forEach { dark ->
            compose.runOnIdle {
                isDark = dark
                state = rows
            }
            assertShowsInFull(string(R.string.collections))
            underNames.forEach { (name, under) ->
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(name))
                assertShowsInFull(name)
                assertShowsInFull(under)
            }
            compose.onNode(hasScrollToIndexAction())
                .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
            compose.waitForIdle()
            assertTrue(rowBounds("Archived").bottom <= addButton().fetchSemanticsNode().boundsInRoot.top + 1f)

            compose.runOnIdle { state = page(ARCHIVED) }
            compose.onNode(hasScrollToIndexAction())
                .performScrollToNode(hasText(string(R.string.add_collection)))
            assertShowsInFull(string(R.string.no_collections_yet))
            assertShowsInFull(string(R.string.add_collection))
        }
    }

    private val app: @Composable () -> Unit = {
        Themed {
            AppShell(
                phase = AppServices.Phase.Open,
                databaseGeneration = 0,
                onTryAgain = {},
                entries = { current ->
                    navigator = current
                    entry(AppTab.Home) { ListScaffold(state = ListContentState.Empty(title = HOME)) {} }
                    entry(AppTab.Settings) { Text(SETTINGS) }
                    collectionsEntry(checkNotNull(services), current)
                    collectionEditorEntry(checkNotNull(services), current)
                },
            )
        }
    }

    private fun openDatabase() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        val opened = AppServices(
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
        runBlocking { withTimeout(TIMEOUT) { opened.open().join() } }
        services = opened
    }

    private fun collection(name: String): Long = CollectionStore(database).create(name, now).id

    private fun protect(id: Long, mode: CardProtectionMode) =
        CollectionStore(database).setProtection(id, protectAllCards = true, mode, now, ownerVerified = true)

    private fun card(title: String, boxId: Long, mode: CardProtectionMode = CardProtectionMode.Unprotected): Long =
        CardMutations(database, preferences).create(CardDraft(title, boxId, mode), now).id

    private fun prayer(cardId: Long): Long = PrayerStore(database).create(PrayerDraft(cardId, "Healing"), now)

    private fun stored(name: String): CardBoxRecord? =
        CollectionStore(database).collections().firstOrNull { it.name == name }

    private fun storedCard(id: Long): PrayerCardRecord? = database.read { PrayerCardRecord.fetch(it, id) }

    private fun storedPrayer(id: Long): PrayerRequestRecord? = database.read { PrayerRequestRecord.fetch(it, id) }

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT)

    private fun awaitCount(name: String, count: Int) =
        compose.waitUntilAtLeastOneExists(hasText(name) and hasContentDescription(cards(count)), TIMEOUT)

    private fun awaitGone(text: String) = compose.waitUntilDoesNotExist(hasText(text), TIMEOUT)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun choose(label: Int) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    /** The Settings list has its own issue, so the page's key is pushed as its row will push it. */
    private fun openPage() {
        compose.onNodeWithText(HOME).assertIsDisplayed()
        choose(R.string.settings)
        compose.runOnIdle { navigator.open(SettingsRoute.Collections) }
        // The list shows only once the first read is in.
        compose.waitUntilAtLeastOneExists(hasScrollToIndexAction(), TIMEOUT)
    }

    private fun showPage() {
        compose.setContent(app)
        openPage()
    }

    /** Sets the text with no focus, so that no keyboard takes the next Back. */
    private fun type(text: String) {
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
            .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    /** [name] is the stored one that the field opens with, which a new collection has none of. */
    private fun awaitEditor(title: Int, name: String? = null) {
        compose.waitUntilAtLeastOneExists(hasText(string(title)) and hasAnyAncestor(isDialog()), TIMEOUT)
        val field = if (name == null) hasSetTextAction() else hasSetTextAction() and hasText(name)
        compose.waitUntilAtLeastOneExists(field, TIMEOUT)
    }

    private fun save() {
        compose.onNodeWithText(string(R.string.save)).performClick()
        compose.waitUntilDoesNotExist(hasSetTextAction(), TIMEOUT)
    }

    private fun closeEditor() {
        compose.onNodeWithContentDescription(string(R.string.close)).performClick()
        compose.waitUntilDoesNotExist(hasSetTextAction(), TIMEOUT)
    }

    private fun unlock() {
        compose.runOnUiThread { checkNotNull(services).confidential.toggle() }
        compose.waitUntil(TIMEOUT) { checkNotNull(services).confidential.isUnlocked.value }
        compose.waitForIdle()
        prompts.clear()
    }

    private fun awaitPrompts(count: Int) {
        compose.waitUntil(TIMEOUT) { prompts.size == count }
        compose.waitForIdle()
    }

    private fun askToDelete(name: String) {
        longPress(name)
        menuItem(R.string.delete_collection_ellipsis).performClick()
        await(question(name))
        awaitWindowOver()
    }

    @Test
    fun aCollectionIsAddedAndEditedThroughTheApp() {
        openDatabase()
        val name = testName.methodName
        showPage()
        compose.onNodeWithText(string(R.string.no_collections_yet)).assertIsDisplayed()

        emptyButton().performClick()
        awaitEditor(R.string.new_collection)
        type("First $name")
        save()

        await(string(R.string.collection_saved))
        awaitCount("First $name", 0)
        compose.onNodeWithText(string(R.string.no_collections_yet)).assertDoesNotExist()

        addButton().performClick()
        awaitEditor(R.string.new_collection)
        type("Second $name")
        save()
        awaitCount("Second $name", 0)

        rowNode("First $name").performClick()
        awaitEditor(R.string.edit_collection, "First $name")
        type("Renamed $name")
        save()
        awaitCount("Renamed $name", 0)
        compose.onNodeWithText("First $name").assertDoesNotExist()

        longPress("Second $name")
        menuItem(R.string.edit_collection).performClick()
        awaitEditor(R.string.edit_collection, "Second $name")
        card("Card $name", checkNotNull(stored("Second $name")).id)
        closeEditor()
        awaitCount("Second $name", 1)
        compose.onNodeWithText(string(R.string.collections)).assertIsDisplayed()
    }

    @Test
    fun cancelBackAndATapOutsideTheDeleteQuestionWriteNothing() {
        openDatabase()
        val name = "Kept $suffix"
        val id = collection(name)
        val card = card("Card $name", id)
        showPage()

        listOf<() -> Unit>(
            { compose.onNodeWithText(string(R.string.cancel)).performClick() },
            { compose.pressSystemBack() },
            { compose.tapOutside() },
        ).forEach { leave ->
            askToDelete(name)
            compose.onNodeWithText(string(R.string.unassign_cards)).assertIsDisplayed()
            compose.onNodeWithText(string(R.string.delete_all_cards_and_prayers)).assertIsDisplayed()
            leave()
            awaitGone(question(name))
        }

        awaitCount(name, 1)
        assertNotNull(stored(name))
        assertEquals(id, storedCard(card)?.boxId)
        compose.onNodeWithText(string(R.string.collection_deleted)).assertDoesNotExist()
    }

    @Test
    fun eachDeleteChoiceRemovesTheRowAndKeepsThePage() {
        openDatabase()
        val unassigned = "Unassigned $suffix"
        val removed = "Removed $suffix"
        val kept = card("Card $unassigned", collection(unassigned))
        val gone = card("Card $removed", collection(removed))
        val gonePrayer = prayer(gone)
        showPage()

        askToDelete(unassigned)
        compose.onNodeWithText(string(R.string.unassign_cards)).performClick()
        await(string(R.string.collection_deleted))
        awaitGone(unassigned)
        compose.onNodeWithText(string(R.string.collections)).assertIsDisplayed()
        assertEquals(0L, storedCard(kept)?.boxId)

        askToDelete(removed)
        compose.onNodeWithText(string(R.string.delete_all_cards_and_prayers)).performClick()
        awaitGone(removed)
        await(string(R.string.no_collections_yet))
        compose.onNodeWithText(string(R.string.collections)).assertIsDisplayed()
        assertNull(storedCard(gone))
        assertNull(storedPrayer(gonePrayer))
    }

    @Test
    fun deleteAllOfAProtectedCardAsksAtOnceAndACancelledCheckKeepsTheRow() {
        openDatabase()
        val name = "Guarded $suffix"
        val card = card("Card $name", collection(name), mode = CardProtectionMode.LockedVisible)
        showPage()

        outcome = DeviceOwnerAuthOutcome.Failed
        askToDelete(name)
        compose.onNodeWithText(string(R.string.delete_all_cards_and_prayers)).performClick()

        awaitPrompts(1)
        awaitGone(question(name))
        compose.onNodeWithText(string(R.string.couldnt_delete)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.collection_deleted)).assertDoesNotExist()
        awaitCount(name, 1)
        assertNotNull(stored(name))

        outcome = DeviceOwnerAuthOutcome.Success
        askToDelete(name)
        compose.onNodeWithText(string(R.string.delete_all_cards_and_prayers)).performClick()

        await(string(R.string.collection_deleted))
        awaitGone(name)
        assertNull(storedCard(card))
        assertEquals(List(2) { R.string.delete_protected_cards }, prompts)
    }

    @Test
    fun aProtectedDeleteAsksAfterTheChoiceAndACancelledCheckKeepsTheRow() {
        openDatabase()
        val name = "Sealed $suffix"
        val id = collection(name)
        val card = card("Card $name", id)
        protect(id, CardProtectionMode.LockedVisible)
        showPage()

        outcome = DeviceOwnerAuthOutcome.Failed
        askToDelete(name)
        assertEquals(emptyList<Int>(), prompts)
        compose.onNodeWithText(string(R.string.unassign_cards)).performClick()

        awaitPrompts(1)
        awaitGone(question(name))
        compose.onNodeWithText(string(R.string.couldnt_delete)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.collections)).assertIsDisplayed()
        awaitCount(name, 1)
        assertEquals(id, storedCard(card)?.boxId)

        outcome = DeviceOwnerAuthOutcome.Success
        askToDelete(name)
        compose.onNodeWithText(string(R.string.unassign_cards)).performClick()

        await(string(R.string.collection_deleted))
        awaitGone(name)
        assertNull(stored(name))
        assertEquals(0L, storedCard(card)?.boxId)
        assertEquals(List(2) { R.string.delete_protected_collection }, prompts)
    }

    @Test
    fun thePageFollowsTheSessionAndALockedRowOpensItsEditor() {
        openDatabase()
        val shown = "Shown $suffix"
        val unseen = "Unseen $suffix"
        val barred = collection(shown)
        card("Card $shown", barred)
        protect(barred, CardProtectionMode.LockedVisible)
        val apart = collection(unseen)
        card("Card $unseen", apart)
        protect(apart, CardProtectionMode.Hidden)
        showPage()

        compose.onNodeWithText(unseen).assertDoesNotExist()
        compose.onNode(hasContentDescription(locked(shown))).assert(hasContentDescription(cards(1))).performClick()
        awaitEditor(R.string.edit_collection, shown)
        assertEquals(emptyList<Int>(), prompts)
        closeEditor()

        unlock()
        awaitCount(unseen, 1)
        compose.onNode(hasContentDescription(locked(shown))).assertDoesNotExist()
        rowNode(shown).assert(hasContentDescription(cards(1)))
    }

    @Test
    fun anUnlockKeepsTheScrollPosition() {
        openDatabase()
        val name = suffix
        (10..49).forEach { collection("$it $name") }
        showPage()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(39)

        unlock()

        await("49 $name")
        rowNode("49 $name").assertIsDisplayed()
    }

    @Test
    fun theRowsFollowTheStoreAndHiddenOnesShowNowhere() {
        openDatabase()
        val name = suffix
        collection("order b $name")
        val first = collection("Order A $name")
        card("Open $name", first)
        card("Locked $name", first, mode = CardProtectionMode.LockedVisible)
        card("Hidden $name", first, mode = CardProtectionMode.Hidden)
        card("Loose $name", 0)
        val barred = collection("Order C $name")
        card("Barred card $name", barred)
        protect(barred, CardProtectionMode.LockedVisible)
        val unseen = collection("Unseen $name")
        protect(unseen, CardProtectionMode.Hidden)
        showPage()

        val names = listOf("Order A $name", "order b $name", "Order C $name")
        names.zipWithNext().forEach { (above, below) ->
            assertTrue("$above is over $below", rowBounds(above).bottom <= rowBounds(below).top + 1f)
        }
        // Its name is the word that the Archived row ends with too.
        val system = compose.onNode(hasText("System") and hasText("Archived").not()).fetchSemanticsNode().boundsInRoot
        assertTrue(rowBounds("Order C $name").bottom <= system.top + 1f)
        assertTrue(system.bottom <= rowBounds("Archived").top + 1f)
        rowNode("Order A $name").assert(hasContentDescription(cards(2)))
        compose.onNode(hasContentDescription(locked("Order C $name")))
            .assert(hasContentDescription(cards(1)))
            .assertHasClickAction()
        compose.onNodeWithText("Unseen $name", substring = true).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.loose_cards)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.no_collections_yet)).assertDoesNotExist()
    }

    @Test
    fun aPersonWithOnlyAHiddenCollectionIsOfferedANewOne() {
        openDatabase()
        val name = "Unseen $suffix"
        protect(collection(name), CardProtectionMode.Hidden)
        showPage()

        compose.onNodeWithText(string(R.string.no_collections_yet)).assertIsDisplayed()
        emptyButton().assertHasClickAction()
        compose.onNodeWithText(name, substring = true).assertDoesNotExist()
    }

    @Test
    fun navigateUpAndSystemBackReturnToSettings() {
        openDatabase()
        showPage()

        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        await(SETTINGS)
        compose.runOnIdle { navigator.open(SettingsRoute.Collections) }
        await(string(R.string.collections))
        compose.pressSystemBack()

        await(SETTINGS)
        awaitGone(string(R.string.collections))
    }

    @Test
    fun theListIsReadAgainAfterTheBackground() {
        openDatabase()
        val name = testName.methodName
        showPage()

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        card("Card $name", collection("Later $name"))
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        awaitCount("Later $name", 1)
    }

    @Test
    fun theScrollAndTheDeleteQuestionSurviveRecreationAndAnotherDestination() {
        openDatabase()
        val name = suffix
        (10..49).forEach { collection("$it $name") }
        val restoration = StateRestorationTester(compose)
        restoration.setContent(app)
        openPage()

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(39)
        rowNode("49 $name").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        await("49 $name")
        rowNode("49 $name").assertIsDisplayed()
        choose(R.string.home)
        choose(R.string.settings)
        await("49 $name")
        rowNode("49 $name").assertIsDisplayed()

        askToDelete("49 $name")
        restoration.emulateSavedInstanceStateRestore()
        await(question("49 $name"))
        // The question covers the navigation bar, so the switch is made as a notification would make it.
        compose.runOnIdle { navigator.select(AppTab.Home) }
        awaitGone(question("49 $name"))
        compose.runOnIdle { navigator.select(AppTab.Settings) }

        await(question("49 $name"))
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryControlCanBeReached() {
        openDatabase()
        val name = "Neighbors and friends of the largest text test"
        collection(name)
        showPage()
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        assertWrapsInFull(name)
        compose.assertOnScreen(addButton())
        compose.assertOnScreen(compose.onNodeWithContentDescription(string(R.string.navigate_up)))
        longPress(name)
        compose.assertOnScreen(menuItem(R.string.edit_collection))
        menuItem(R.string.delete_collection_ellipsis).performClick()
        await(question(name))
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.cancel)))
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.unassign_cards)))
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.delete_all_cards_and_prayers)))
    }

    private companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()

        const val HOME = "Collections page test home"
        const val SETTINGS = "Collections page test settings"
        const val TIMEOUT = 10_000L
    }
}
