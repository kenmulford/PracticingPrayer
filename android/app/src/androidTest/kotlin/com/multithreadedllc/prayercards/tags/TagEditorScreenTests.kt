package com.multithreadedllc.prayercards.tags

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TagEditorScreenTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(TagEditorSettings())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private lateinit var services: AppServices
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("TagEditorScreenTests-${testName.methodName}")

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

    private val app: @Composable () -> Unit = {
        CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
            PracticingPrayerTheme {
                AppShell(
                    phase = AppServices.Phase.Open,
                    databaseGeneration = 0,
                    onTryAgain = {},
                    entries = { current ->
                        navigator = current
                        entry(AppTab.Home) {
                            ListScaffold(state = ListContentState.Empty(title = HOME)) {}
                        }
                        tagEditorEntry(services, current)
                    },
                )
            }
        }
    }

    @Before
    fun openDatabase() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { TagEditorNoReminders },
        )
        runBlocking { withTimeout(TIMEOUT) { services.open().join() } }
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
    }

    @Test
    fun aNewTagIsStoredUnderItsTrimmedNameWithTheChosenColor() {
        show()
        open(null)

        compose.onNodeWithText(NEW).assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
        swatch("Red").assertIsSelected()
        type("  Neighbors  ")
        swatch("Blue").performClick()
        swatch("Blue").assertIsSelected()
        swatch("Red").assertIsNotSelected()
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(NEW), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(SAVED), TIMEOUT)
        assertEquals(BLUE, stored("Neighbors")?.color)
    }

    @Test
    fun anExistingTagIsRenamed() {
        val id = tag("Renamed by the editor test", BLUE.lowercase())
        show()
        open(id)

        compose.onNodeWithText(EDIT).assertIsDisplayed()
        assertEquals("Renamed by the editor test", fieldText())
        swatch("Blue").assertIsSelected()
        type("Name after the editor test")
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(SAVED), TIMEOUT)
        val saved = storedById(id)
        assertEquals("Name after the editor test", saved?.name)
        assertEquals(BLUE.lowercase(), saved?.color)
    }

    @Test
    fun anExistingTagIsRecolored() {
        val id = tag("Recolored by the editor test", BLUE)
        show()
        open(id)

        swatch("Teal").performClick()
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(UserColorStore.defaultPaletteHexValues[3], storedById(id)?.color)
        assertEquals("Recolored by the editor test", storedById(id)?.name)
    }

    @Test
    fun deletingATagRemovesItAndItsLinksAndKeepsThePrayer() {
        val id = tag("Deleted by the editor test", BLUE)
        val boxId = CollectionStore(database).create("Tag editor test collection", now).id
        val cardId = CardMutations(database, preferences)
            .create(CardDraft("Tag editor test card", boxId, CardProtectionMode.Unprotected), now).id
        val prayerId = PrayerStore(database).create(PrayerDraft(cardId, "Healing", tagIds = listOf(id)), now)
        assertEquals(1, links(id))
        show()
        open(id)
        // An edit that was not saved goes with the tag, with no question about it.
        type("Changed")

        askToDelete()
        compose.onNodeWithText("Delete “Deleted by the editor test”?").assertIsDisplayed()
        confirmDelete()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("Tag deleted"), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        assertNull(storedById(id))
        assertEquals(0, links(id))
        assertNotNull(database.read { PrayerRequestRecord.fetch(it, prayerId) })
    }

    @Test
    fun cancelBackAndATapOutsideDeleteNothing() {
        val id = tag("Kept by the editor test", BLUE)
        show()
        open(id)

        listOf<() -> Unit>(
            { compose.onNodeWithText("Cancel").performClick() },
            { back() },
            { compose.tapOutside() },
        ).forEach { leave ->
            askToDelete()
            leave()
            compose.waitUntilDoesNotExist(hasText(REMOVED), TIMEOUT)
            compose.onNodeWithText(EDIT).assertIsDisplayed()
        }

        assertNotNull(storedById(id))
    }

    @Test
    fun saveIsOffForABlankName() {
        show()
        open(null)

        type("   ")
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        type("Named by the editor test")
        compose.onNodeWithText(SAVE).assertIsEnabled()
    }

    @Test
    fun theSystemTagCannotBeRenamedOrDeletedButTakesAColor() {
        val id = checkNotNull(TagStore(database).recentlyNotifiedTagId())
        show()
        open(id)

        assertEquals(TagStore.recentlyNotifiedName, fieldText())
        compose.onNode(hasText(TagStore.recentlyNotifiedName)).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
        compose.onNodeWithText(SAVE).assertIsEnabled()
        swatch("Teal").performClick()
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(UserColorStore.defaultPaletteHexValues[3], storedById(id)?.color)
        assertEquals(TagStore.recentlyNotifiedName, storedById(id)?.name)
    }

    @Test
    fun aNameInUseShowsItsMessageAndKeepsTheEntry() {
        tag("Taken in the editor test", BLUE)
        show()
        open(null)

        type("Taken in the editor test")
        swatch("Pink").performClick()
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Duplicate Tag Name"), TIMEOUT)
        compose.onNodeWithText(
            "A tag named 'Taken in the editor test' already exists. Please choose a different name.",
        ).assertIsDisplayed()
        compose.onNodeWithText(OK).performClick()
        compose.onNodeWithText("Duplicate Tag Name").assertDoesNotExist()
        assertEquals("Taken in the editor test", fieldText())
        swatch("Pink").assertIsSelected()
        compose.onNodeWithText(SAVE).assertIsEnabled()
    }

    @Test
    fun aStoredColorThatIsNoSwatchChoosesNoneAndIsKept() {
        val id = tag("Off palette in the editor test", "#0000FF")
        show()
        open(id)

        UserColorStore.defaultPaletteHexValues.indices.forEach { swatch(NAMES[it]).assertIsNotSelected() }
        type("Still off palette in the editor test")
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals("#0000FF", storedById(id)?.color)
    }

    @Test
    fun aSwatchIsARadioButtonOfAtLeast48DpNamedByItsColor() {
        UserColorStore(database).saveColor("#112233", now)
        show()
        open(null)

        (NAMES + "Dark Blue").forEach { name ->
            swatch(name)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun aTagThatIsGoneClosesTheEditor() {
        show()

        open(Long.MAX_VALUE, waitForField = false)

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.onNodeWithText(HOME).assertIsDisplayed()
    }

    @Test
    fun theEntryAndTheDeleteQuestionSurviveRecreation() {
        val id = tag("Recreated in the editor test", BLUE)
        show()
        open(id)
        type("Changed")
        swatch("Pink").performClick()
        askToDelete()

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText(REMOVED), TIMEOUT)
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntilDoesNotExist(hasText(REMOVED), TIMEOUT)
        assertEquals("Changed", fieldText())
        swatch("Pink").assertIsSelected()
        close()
        compose.onNodeWithText(DISCARD).assertIsDisplayed()
        assertEquals("Recreated in the editor test", storedById(id)?.name)
    }

    @Test
    fun theEditorShowsASpinnerWhileItReads() {
        showContent(TagEditorState(isNew = false))

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
    }

    @Test
    fun aFailedSaveShowsTheErrorsOwnMessage() {
        showContent(read("Failed save").copy(error = TagEditorError.SaveFailed("The disk is full")))

        compose.onNodeWithText("Couldn't Save").assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        compose.onNodeWithText(OK).assertIsDisplayed()
    }

    @Test
    fun aFailedDeleteShowsTheErrorsOwnMessage() {
        showContent(read("Failed delete").copy(error = TagEditorError.DeleteFailed("The disk is full")))

        compose.onNodeWithText("Couldn't Delete").assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
    }

    @Test
    fun controlsAreOffWhileASaveOrADeleteRuns() {
        showContent(read("Busy").copy(isDeleting = true))

        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertIsNotEnabled()
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryControlCanBeReached() {
        val name = "Neighbors and friends who asked the editor test to keep praying"
        val id = tag(name, BLUE)
        show()
        open(id)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        assertTrue("the name wraps", layouts.single().lineCount > 1)
        compose.assertOnScreen(compose.onNodeWithContentDescription("Close"))
        compose.assertOnScreen(compose.onNodeWithText(SAVE))
        NAMES.forEach {
            swatch(it).performScrollTo()
            compose.assertOnScreen(swatch(it))
        }

        compose.onNodeWithText(DELETE).performScrollTo()
        compose.assertOnScreen(compose.onNodeWithText(DELETE))
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    private fun showContent(state: TagEditorState) = compose.setContent {
        PracticingPrayerTheme {
            TagEditorContent(
                state = state,
                onNameChange = {},
                onSelectColor = {},
                onSave = {},
                onClose = {},
                onDelete = {},
                onConfirmDelete = {},
                onDismissDelete = {},
                onDismissError = {},
            )
        }
    }

    private fun read(name: String) = TagEditorState(isNew = false, name = name, openedName = name, isRead = true)

    private fun open(id: Long?, waitForField: Boolean = true) {
        compose.runOnIdle { navigator.open(EditorRoute.TagEditor(id)) }
        compose.waitForIdle()
        if (waitForField) compose.waitUntilAtLeastOneExists(hasSetTextAction() or hasText(SYSTEM), TIMEOUT)
    }

    /** Sets the text with no focus, so that no keyboard takes the next Back. */
    private fun type(text: String) {
        compose.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    // By the editable text, because a disabled field offers no action to type into it.
    private fun fieldText(): String = compose
        .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
        .fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun swatch(name: String) = compose.onNode(hasContentDescription(name))

    private fun askToDelete() {
        compose.onNodeWithText(DELETE).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(REMOVED), TIMEOUT)
    }

    // The editor is a dialog too, so the question is told apart by its message.
    private fun confirmDelete() {
        compose.onNode(hasText(DELETE) and hasAnyAncestor(isDialog() and hasAnyDescendant(hasText(REMOVED))))
            .performClick()
    }

    private fun close() = compose.onNodeWithContentDescription("Close").performClick()

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT)
        compose.pressSystemBack()
    }

    private fun tag(name: String, color: String): Long = TagStore(database).createTag(name, color, now).id

    private fun stored(name: String): PrayerTagRecord? =
        TagStore(database).tags().map { it.tag }.firstOrNull { it.name == name }

    private fun storedById(id: Long): PrayerTagRecord? = database.read { PrayerTagRecord.fetch(it, id) }

    private fun links(tagId: Long): Int = database.read { connection ->
        connection.prepare("SELECT COUNT(*) FROM PrayerCardTag WHERE PrayerTagId = ?").use {
            it.bindLong(1, tagId)
            it.step()
            it.getInt(0)
        }
    }

    private companion object {
        const val HOME = "Tag editor test home"
        const val NEW = "New Tag"
        const val EDIT = "Edit Tag"
        const val SAVE = "Save"
        const val SAVED = "Tag saved"
        const val OK = "OK"
        const val DELETE = "Delete Tag"
        const val REMOVED = "It will be removed from all prayers."
        const val DISCARD = "Discard Changes"
        const val SYSTEM = TagStore.recentlyNotifiedName
        const val TIMEOUT = 10_000L
        val NAMES = listOf("Red", "Orange", "Brown", "Teal", "Blue", "Purple", "Pink", "Gray")
        val BLUE = UserColorStore.defaultPaletteHexValues[4]
    }
}

private class TagEditorSettings : KeyValueStore {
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

private object TagEditorNoReminders : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit
}
