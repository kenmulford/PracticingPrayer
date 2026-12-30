package com.multithreadedllc.prayercards.tags

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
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
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.prayers.ChangeFailure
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private val PHONE = DpSize(400.dp, 800.dp)

private fun sample(id: Long, name: String, count: Int, isSystem: Boolean = false) = TagSummary(
    PrayerTagRecord(
        id = id,
        name = name,
        color = "#1E7870",
        isSystem = isSystem,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    count,
)

private val SYSTEM = sample(1, TagStore.recentlyNotifiedName, 0, isSystem = true)
private val FAMILY = sample(2, "Family", 4)
private val WORK = sample(3, "Work", 1)

/** In memory, so that no test writes the app's settings. */
private class TagsMemoryStore : KeyValueStore {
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
private object TagsNoReminders : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}

private fun loaded(vararg tags: TagSummary) = TagsUiState(TagRows.Loaded(tags.toList()))

/**
 * The list with states that a test names, and its flows through the app over a database of the test's
 * own, whose card, prayers and tags carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TagsScreenTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val calls = mutableListOf<String>()
    private val actions = TagsActions(
        onRetry = { calls += "retry" },
        onNewTag = { calls += "new" },
        onOpen = { calls += "open $it" },
        onEdit = { calls += "edit $it" },
        onRequestDelete = { calls += "askDelete $it" },
        onConfirmDelete = { calls += "delete" },
        onDismissDelete = { calls += "dismiss" },
        onResultShown = { calls += "resultShown" },
        onFailureShown = { calls += "failureShown" },
    )
    private var state by mutableStateOf(TagsUiState())

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(TagsMemoryStore())
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("TagsScreenTests-${testName.methodName}")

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

    private fun show(initial: TagsUiState, size: DpSize = PHONE, fontScale: Float = 1f) {
        state = initial
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                Themed { TagsContent(state, actions) }
            }
        }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun prayers(count: Int) =
        compose.activity.resources.getQuantityString(R.plurals.prayer_count, count, count)

    private fun row(name: String) = hasText(name) and hasClickAction()

    private fun rowNode(name: String) = compose.onNode(row(name))

    private fun newTagButton() = compose.onNodeWithContentDescription(string(R.string.new_tag))

    private fun menuItem(id: Int) = compose.onNode(hasText(string(id)) and hasClickAction())

    private fun question(name: String) = compose.activity.getString(R.string.delete_named, name)

    private fun customActions(name: String) =
        rowNode(name).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()

    private fun runAction(name: String, label: Int) {
        val action = customActions(name).first { it.label == string(label) }
        compose.runOnIdle { action.action() }
    }

    private fun longPress(name: String) {
        rowNode(name).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun bounds(text: String) =
        compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun rowBounds(name: String) = rowNode(name).fetchSemanticsNode().boundsInRoot

    private fun assertWrapsInFull(text: String) =
        assertTrue("$text is on one line", assertShownInFull(text).lineCount > 1)

    /** Nothing of [text] is cut off, on however many lines the window gives it. */
    private fun assertShownInFull(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertFalse(text, layout.didOverflowHeight)
        (0 until layout.lineCount).forEach {
            assertFalse(text, layout.isLineEllipsized(it))
            assertTrue(text, layout.getLineRight(it) <= layout.size.width + 1f)
        }
        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
        return layout
    }

    /** A window over the list takes keys and touches only once it has the focus. */
    private fun awaitWindowOver() = compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }

    @Test
    fun eachRowHasItsNameAndItsCountAtTheEndAndTheSystemTagSaysSystem() {
        show(loaded(SYSTEM, FAMILY, WORK))

        compose.onNodeWithText(string(R.string.tags)).assertIsDisplayed()
        newTagButton().assertIsDisplayed()
        rowNode(FAMILY.tag.name)
            .assert(hasContentDescription(prayers(4)))
            .assertHeightIsAtLeast(56.dp)
        rowNode(WORK.tag.name).assert(hasContentDescription(prayers(1)))
        rowNode(SYSTEM.tag.name)
            .assert(hasText(string(R.string.system)))
            .assert(hasContentDescription(prayers(0)))
            .assertHeightIsAtLeast(64.dp)
        rowNode(FAMILY.tag.name).assert(hasText(string(R.string.system)).not())
        assertTrue(rowBounds(SYSTEM.tag.name).bottom <= rowBounds(FAMILY.tag.name).top + 1f)
        assertTrue(rowBounds(FAMILY.tag.name).bottom <= rowBounds(WORK.tag.name).top + 1f)
        val count = bounds("4")
        assertTrue(count.left >= bounds(FAMILY.tag.name).right)
        assertTrue(count.right > rowBounds(FAMILY.tag.name).center.x)
        compose.onNodeWithText(prayers(4), useUnmergedTree = true).assertDoesNotExist()

        rowNode(FAMILY.tag.name).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        rowNode(FAMILY.tag.name).performTouchInput { swipeRight() }
        compose.waitForIdle()

        // A swipe on a row with no swipe action can still land as a tap.
        assertEquals(emptyList<String>(), calls.filterNot { it.startsWith("open") })
    }

    @Test
    fun atTheLargestTextEachCountMovesUnderTheNameAndSystemWithItsUnit() {
        show(loaded(SYSTEM, FAMILY, WORK), fontScale = 2f)

        listOf(FAMILY, WORK).forEach {
            val name = bounds(it.tag.name)
            val count = bounds(prayers(it.prayerCount))
            assertTrue(count.top >= name.bottom - 1f)
            assertEquals(name.left, count.left, 1f)
        }
        assertTrue(bounds(string(R.string.system)).top >= bounds(SYSTEM.tag.name).bottom - 1f)
        assertTrue(bounds(prayers(0)).top >= bounds(string(R.string.system)).bottom - 1f)
        compose.onNodeWithText("4", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aLongNameWrapsInFull() {
        val name = "Unreached people groups of the world and the teams that serve among them"
        show(loaded(sample(1, name, 3)), size = DpSize(320.dp, 800.dp))

        assertWrapsInFull(name)
    }

    @Test
    fun aTapOnARowOpensItsTag() {
        show(loaded(SYSTEM, FAMILY))

        rowNode(FAMILY.tag.name).performClick()
        rowNode(SYSTEM.tag.name).performClick()

        assertEquals(listOf("open 2", "open 1"), calls)
    }

    @Test
    fun aLongPressOpensTheMenuThatEditsOrAsksToDelete() {
        show(loaded(FAMILY))

        longPress(FAMILY.tag.name)
        menuItem(R.string.delete_tag).assertIsDisplayed()
        menuItem(R.string.edit_tag).performClick()
        compose.waitForIdle()
        menuItem(R.string.edit_tag).assertDoesNotExist()

        longPress(FAMILY.tag.name)
        menuItem(R.string.delete_tag).performClick()
        compose.waitForIdle()

        assertEquals(listOf("edit 2", "askDelete 2"), calls)
    }

    @Test
    fun systemBackAndATapOutsideCloseTheMenuWithNothingChanged() {
        show(loaded(FAMILY))

        listOf<() -> Unit>({ compose.pressSystemBack() }, { compose.tapOutside() }).forEach { leave ->
            longPress(FAMILY.tag.name)
            awaitWindowOver()
            leave()
            compose.waitUntilDoesNotExist(hasText(string(R.string.edit_tag)), TIMEOUT_MILLIS)
        }

        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aRowOffersEditAndDeleteAsActions() {
        show(loaded(FAMILY))

        assertEquals(
            listOf(R.string.edit_tag, R.string.delete_tag).map(::string),
            customActions(FAMILY.tag.name).map { it.label },
        )
        runAction(FAMILY.tag.name, R.string.edit_tag)
        runAction(FAMILY.tag.name, R.string.delete_tag)

        assertEquals(listOf("edit 2", "askDelete 2"), calls)
    }

    @Test
    fun theSystemTagHasNoMenuAndNoActions() {
        show(loaded(SYSTEM))

        assertEquals(emptyList<String>(), customActions(SYSTEM.tag.name).map { it.label })
        assertNull(rowNode(SYSTEM.tag.name).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))

        longPress(SYSTEM.tag.name)

        menuItem(R.string.edit_tag).assertDoesNotExist()
        menuItem(R.string.delete_tag).assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)

        rowNode(SYSTEM.tag.name).performClick()

        assertEquals(listOf("open 1"), calls)
    }

    @Test
    fun anEmptyListOffersANewTag() {
        show(loaded())

        compose.onNodeWithText(string(R.string.no_tags)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.new_tag)).performClick()
        newTagButton().performClick()

        assertEquals(listOf("new", "new"), calls)
    }

    @Test
    fun theFirstReadShowsAnIndicatorAndNoRows() {
        show(TagsUiState())

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).assertDoesNotExist()
        newTagButton().performClick()

        assertEquals(listOf("new"), calls)
    }

    @Test
    fun aFailedReadOffersToRetry() {
        show(TagsUiState(TagRows.Failed))

        compose.onNodeWithText(string(R.string.cant_load_tags)).assertIsDisplayed()
        newTagButton().assertIsDisplayed()
        compose.onNodeWithText(string(R.string.retry)).performClick()

        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun theDeleteQuestionAnswersWithItsButtonsBackAndATapOutside() {
        show(loaded(FAMILY).copy(deletingId = 2))
        awaitWindowOver()

        compose.onNodeWithText(question(FAMILY.tag.name)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.removed_from_all_prayers)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.delete_tag)).performClick()
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.pressSystemBack()
        compose.tapOutside()

        compose.waitUntil(TIMEOUT_MILLIS) { calls.size == 4 }
        assertEquals(listOf("delete", "dismiss", "dismiss", "dismiss"), calls)
    }

    @Test
    fun aFailedDeleteShowsItsMessageUntilOk() {
        show(loaded(FAMILY).copy(failure = ChangeFailure("The disk is full")))

        compose.onNodeWithText(string(R.string.couldnt_delete_tag)).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        compose.onNodeWithText(string(R.string.tag_deleted)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.ok)).performClick()
        assertEquals(listOf("failureShown"), calls)

        compose.runOnIdle { state = loaded(FAMILY).copy(failure = ChangeFailure(null)) }

        compose.onNodeWithText(string(R.string.couldnt_delete_tag)).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertDoesNotExist()
    }

    @Test
    fun aResultShowsInASnackbar() {
        show(loaded(FAMILY).copy(result = R.string.tag_deleted))

        compose.waitUntilAtLeastOneExists(hasText(string(R.string.tag_deleted)), TIMEOUT_MILLIS)

        assertEquals(listOf("resultShown"), calls)
    }

    @Test
    fun theLastRowScrollsClearOfTheNewTagButton() {
        show(loaded(*(1..30).map { sample(it.toLong(), "Tag number $it", 0) }.toTypedArray()))

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(29)
        compose.onNode(hasScrollToIndexAction())
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()

        assertTrue(rowBounds("Tag number 30").bottom <= newTagButton().fetchSemanticsNode().boundsInRoot.top + 1f)
    }

    private fun openServices(): AppServices {
        directory.deleteRecursively()
        directory.mkdirs()
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { TagsNoReminders },
            isOnboardingSuppressed = true,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        services = opened
        return opened
    }

    private fun AppServices.addTag(name: String): Long =
        TagStore(checkNotNull(database)).createTag(name, "#1E7870", LocalDateTime.now()).id

    private fun AppServices.addCard(
        title: String,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ) = CardMutations(checkNotNull(database), preferences)
        .create(CardDraft(title, protectionMode = protection), LocalDateTime.now())
        .id

    private fun AppServices.addPrayer(cardId: Long, title: String, tagId: Long) =
        PrayerStore(checkNotNull(database))
            .create(PrayerDraft(cardId, title, tagIds = listOf(tagId)), LocalDateTime.now())

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun choose(label: Int) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    private fun await(name: String) = compose.waitUntilAtLeastOneExists(row(name), TIMEOUT_MILLIS)

    private fun awaitGone(name: String) = compose.waitUntilDoesNotExist(row(name), TIMEOUT_MILLIS)

    private fun openTagsFromHome() {
        compose.onNode(destination(R.string.home)).assertIsSelected()
        choose(R.string.tags)
    }

    private fun closeEditor() {
        compose.onNodeWithContentDescription(string(R.string.close)).performClick()
        compose.waitForIdle()
    }

    @Test
    fun aTagIsCountedAndDeletedThroughTheApp() {
        val services = openServices()
        val name = testName.methodName
        val tag = services.addTag("Tag 10 $name")
        services.addTag("Tag 9 $name")
        val card = services.addCard("Card $name")
        val prayer = services.addPrayer(card, "Praying $name", tag)
        val store = PrayerStore(checkNotNull(services.database))
        store.markAnswered(services.addPrayer(card, "Thankful $name", tag), now = LocalDateTime.now())
        val archived = services.addCard("Archived card $name")
        services.addPrayer(archived, "Archived $name", tag)
        CardMutations(checkNotNull(services.database), preferences)
            .archive(archived, LocalDateTime.now(), ownerVerified = true)
        services.addPrayer(services.addCard("Locked $name", CardProtectionMode.LockedVisible), "Locked $name", tag)
        services.addPrayer(services.addCard("Hidden $name", CardProtectionMode.Hidden), "Hidden $name", tag)
        compose.setContent { Themed { AppShell(services) } }
        openTagsFromHome()

        await("Tag 10 $name")
        rowNode("Tag 10 $name").assert(hasContentDescription(prayers(1)))
        rowNode("Tag 9 $name").assert(hasContentDescription(prayers(0)))
        // The system tag first, then by name with 9 before 10.
        assertTrue(rowBounds(TagStore.recentlyNotifiedName).top < rowBounds("Tag 9 $name").top)
        assertTrue(rowBounds("Tag 9 $name").top < rowBounds("Tag 10 $name").top)

        longPress("Tag 10 $name")
        menuItem(R.string.delete_tag).performClick()
        compose.onNodeWithText(question("Tag 10 $name")).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.delete_tag)).performClick()

        compose.waitUntilAtLeastOneExists(hasText(string(R.string.tag_deleted)), TIMEOUT_MILLIS)
        awaitGone("Tag 10 $name")
        rowNode("Tag 9 $name").assertIsDisplayed()
        val database = checkNotNull(services.database)
        assertNull(database.read { PrayerTagRecord.fetch(it, tag) })
        assertNotNull(database.read { PrayerRequestRecord.fetch(it, prayer) })
    }

    @Test
    fun theListIsReadAgainOnEachReturnAndKeepsTheDeleteQuestion() {
        val services = openServices()
        val name = testName.methodName
        services.addTag("First $name")
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { AppShell(services) } }
        openTagsFromHome()
        await("First $name")

        longPress("First $name")
        menuItem(R.string.delete_tag).performClick()
        compose.onNodeWithText(question("First $name")).assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntilAtLeastOneExists(hasText(question("First $name")), TIMEOUT_MILLIS)
        compose.onNodeWithText(string(R.string.cancel)).performClick()

        choose(R.string.home)
        services.addTag("Second $name")
        choose(R.string.tags)
        await("Second $name")

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        services.addTag("Third $name")
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        await("Third $name")

        // An editor is a window over the list, which only resumes, and does not leave composition.
        newTagButton().performClick()
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), TIMEOUT_MILLIS)
        services.addTag("Fourth $name")
        closeEditor()
        await("Fourth $name")

        longPress("First $name")
        menuItem(R.string.edit_tag).performClick()
        compose.waitUntilAtLeastOneExists(hasSetTextAction() and hasText("First $name"), TIMEOUT_MILLIS)
        services.addTag("Fifth $name")
        closeEditor()
        await("Fifth $name")

        rowNode("First $name").performClick()
        awaitGone("Second $name")
        services.addTag("Sixth $name")
        compose.pressSystemBack()
        await("Sixth $name")
    }

    @Test
    fun theScrollIsKeptAndATapOnTagsReturnsToTheTop() {
        val services = openServices()
        val name = testName.methodName
        (10..49).forEach { services.addTag("$it $name") }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { AppShell(services) } }
        openTagsFromHome()
        await("10 $name")

        // The system tag is first, so the last of the forty is at index 40.
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(40)
        rowNode("49 $name").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        await("49 $name")
        rowNode("49 $name").assertIsDisplayed()
        choose(R.string.home)
        choose(R.string.tags)
        await("49 $name")
        rowNode("49 $name").assertIsDisplayed()

        choose(R.string.tags)

        await("10 $name")
        rowNode(TagStore.recentlyNotifiedName).assertIsDisplayed()
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeTheRowTheButtonAndTheQuestionCanBeReached() {
        val services = openServices()
        val name = "Neighbors and friends of the largest text test"
        services.addTag(name)
        compose.setContent { Themed { AppShell(services) } }
        openTagsFromHome()
        await(name)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        // A tablet's row holds the name on one line.
        assertShownInFull(name)
        compose.assertOnScreen(newTagButton())
        longPress(name)
        compose.assertOnScreen(menuItem(R.string.edit_tag))
        menuItem(R.string.delete_tag).performClick()
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.cancel)))
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.delete_tag)))
    }
}
