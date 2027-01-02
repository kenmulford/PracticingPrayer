package com.multithreadedllc.prayercards.prayers

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.LocalScreenReader
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ScreenReader
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val SETTLE_MILLIS = 300L
private const val HOME = "Prayer editor test home"

/** [CardMutations] takes the settings, which no write here reads. */
private class UnusedSettings : KeyValueStore {
    override fun get(key: String): Any? = null

    override fun putBoolean(key: String, value: Boolean) = Unit

    override fun putInt(key: String, value: Int) = Unit

    override fun putString(key: String, value: String) = Unit
}

/**
 * The editor over a Home that stands in for the real one. Each test has a database of its own, with a
 * card and prayers named for it, starts on Home and opens the editor by pushing its key.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerEditorScreenTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val folder by lazy {
        instrumentation.targetContext.cacheDir.resolve("PrayerEditorScreenTests-${testName.methodName}")
    }
    private lateinit var database: PrayerDatabase
    private lateinit var navigator: Navigator
    private val prayers by lazy { PrayerStore(database) }
    private val tags by lazy { TagStore(database) }
    private val snackbar = AppSnackbar()
    private val session =
        ConfidentialSession({ DeviceOwnerAuthOutcome.Success }, CoroutineScope(Dispatchers.Main), announce = {})
    private val now = LocalDateTime.of(2026, 1, 5, 9, 0)

    private val entries: EntryProviderScope<NavKey>.(Navigator) -> Unit = { current ->
        navigator = current
        entry(AppTab.Home) { HomeStandIn() }
        prayerEditorEntry(current, reconcile = {}, removeShownReminder = {}, session) { database }
    }

    @Before
    fun createDatabase() {
        folder.deleteRecursively()
        database = PrayerDatabase.openOrCreate(folder.resolve("prayer_app.db").path)
        SchemaUpkeep.runAtLaunch(database)
    }

    @After
    fun removeDatabase() {
        database.close()
        folder.deleteRecursively()
    }

    private fun named(name: String) = "$name ${testName.methodName}"

    private fun card(mode: CardProtectionMode = CardProtectionMode.Unprotected): Long =
        CardMutations(database, AppPreferences(UnusedSettings()))
            .create(CardDraft(named("Card"), protectionMode = mode), now)
            .id

    private fun prayer(cardId: Long, title: String = named("Prayer"), details: String? = null): Long =
        prayers.create(PrayerDraft(cardId, title, details), now)

    private fun storedOn(cardId: Long): List<PrayerListItem> = prayers.prayers(cardId)

    @Composable
    private fun HomeStandIn() {
        Scaffold(snackbarHost = { AppSnackbarHost() }) { padding -> Text(HOME, Modifier.padding(padding)) }
    }

    @Composable
    private fun App() {
        WithoutKeyboard {
            PracticingPrayerTheme {
                CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
                    AppShell(
                        phase = AppServices.Phase.Open,
                        databaseGeneration = 0,
                        onTryAgain = {},
                        entries = entries,
                    )
                }
            }
        }
    }

    private fun open(prayerId: Long? = null, cardId: Long? = null, reader: ScreenReader? = null) {
        compose.setContent { CompositionLocalProvider(LocalScreenReader provides reader) { App() } }
        compose.runOnIdle { navigator.open(EditorRoute.PrayerEditor(prayerId, cardId)) }
        compose.waitForIdle()
    }

    private fun string(id: Int, vararg arguments: Any) = compose.activity.getString(id, *arguments)

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun awaitClosed(title: Int) = compose.waitUntilDoesNotExist(hasText(string(title)), TIMEOUT_MILLIS)

    private fun field(label: Int) = compose.onNode(hasSetTextAction() and hasText(string(label)))

    private fun awaitCursorInTitle() =
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.title)) and isFocused(), TIMEOUT_MILLIS)

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    // The field speaks its label and value as one, and holds no text of its own.
    private fun cardFieldSays(name: String) =
        hasContentDescription(string(R.string.label_and_value, string(R.string.card), name))

    private fun cardField() =
        compose.onNode(hasContentDescription(string(R.string.card), substring = true) and isButton)

    private fun assertCardField(name: String) = cardField().assert(cardFieldSays(name))

    private fun awaitCardField(name: String) =
        compose.waitUntilAtLeastOneExists(cardFieldSays(name), TIMEOUT_MILLIS)

    private fun tagsRow() = compose.onNode(hasText(string(R.string.tags)) and isButton)

    private fun answeredRow() = compose.onNode(hasText(string(R.string.answered)) and isToggleable())

    private fun save() = compose.onNodeWithText(string(R.string.save))

    private fun addAnother() = compose.onNodeWithText(string(R.string.save_and_add_another))

    private fun deleteButton() = compose.onNodeWithText(string(R.string.delete_prayer))

    /** The button of the delete question, apart from the editor's own of the same words. */
    private fun confirmDelete(): SemanticsNodeInteraction {
        val question = isDialog() and hasAnyDescendant(hasText(string(R.string.cancel)))
        return compose.onNode(hasText(string(R.string.delete_prayer)) and hasClickAction() and hasAnyAncestor(question))
    }

    /** Through the system, as the back button goes. A window that just opened takes keys once focused. */
    private fun pressBack() {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.waitForIdle()
    }

    @Test
    fun aNewPrayerIsSavedFromThePickedCardAndSaysSo() {
        val cardId = card()
        open()
        await(string(R.string.new_prayer))
        awaitCursorInTitle()
        assertCardField(string(R.string.select_card))
        save().assertIsNotEnabled()

        field(R.string.title).performTextInput("  ${named("Added")}  ")
        save().assertIsNotEnabled()
        cardField().performClick()
        await(named("Card"))
        compose.onNodeWithText(named("Card")).performClick()
        assertCardField(named("Card"))
        field(R.string.details).performTextInput(named("Details"))
        save().assertIsEnabled().performClick()

        awaitClosed(R.string.new_prayer)
        await(string(R.string.prayer_saved))
        compose.onNodeWithText(HOME).assertIsDisplayed()
        val stored = storedOn(cardId).single().record
        assertEquals(named("Added"), stored.title)
        assertEquals(named("Details"), stored.details)
        assertEquals(false, stored.canNotify)
    }

    @Test
    fun aPassedCardStartsTheEditorUnchangedAndCloseLeavesAtOnce() {
        val cardId = card()
        open(cardId = cardId)
        awaitCardField(named("Card"))

        compose.onNodeWithContentDescription(string(R.string.close)).performClick()

        awaitClosed(R.string.new_prayer)
        compose.onNodeWithText(string(R.string.discard_changes)).assertDoesNotExist()
    }

    @Test
    fun aLockedPassedCardReadsProtected() {
        val cardId = card(CardProtectionMode.LockedVisible)
        open(cardId = cardId)

        awaitCardField(string(R.string.protected_label))
        compose.onNodeWithText(named("Card")).assertDoesNotExist()
        compose.onNode(hasContentDescription(named("Card"), substring = true)).assertDoesNotExist()
    }

    @Test
    fun aHiddenPassedCardIsNotPreselected() {
        val cardId = card(CardProtectionMode.Hidden)
        open(cardId = cardId)
        await(string(R.string.new_prayer))
        field(R.string.title).performTextInput(named("Hidden"))

        assertCardField(string(R.string.select_card))
        save().assertIsNotEnabled()
    }

    @Test
    fun anUnlockFromSelectCardPicksTheLockedCardAndKeepsTheTypedText() {
        val cardId = card(CardProtectionMode.LockedVisible)
        open()
        await(string(R.string.new_prayer))
        field(R.string.title).performTextInput(named("Typed"))

        cardField().performClick()
        val row = hasContentDescription(string(R.string.protected_locked)) and isSelectable()
        compose.waitUntilAtLeastOneExists(row, TIMEOUT_MILLIS)
        compose.onNodeWithText(named("Card")).assertDoesNotExist()
        compose.onNode(row).performClick()

        awaitCardField(named("Card"))
        field(R.string.title).assertTextContains(named("Typed"))
        save().assertIsEnabled().performClick()
        awaitClosed(R.string.new_prayer)
        assertEquals(named("Typed"), storedOn(cardId).single().record.title)
    }

    @Test
    fun editingAPrayerKeepsItsReminderAndStoresTheChanges() {
        val cardId = card()
        val reminder = PrayerReminder(canNotify = true, PrayerFrequency.Daily, hour = 7, minute = 30)
        prayers.create(PrayerDraft(cardId, named("Prayer"), named("Old"), reminder = reminder), now)
        val id = storedOn(cardId).single().record.id
        open(prayerId = id)
        await(named("Prayer"))
        compose.onNodeWithText(string(R.string.save_and_add_another)).assertDoesNotExist()
        assertCardField(named("Card"))
        field(R.string.details).assertTextContains(named("Old"))
        answeredRow().assertIsOff()

        field(R.string.title).performTextReplacement(named("Edited"))
        answeredRow().performScrollTo().performClick()
        answeredRow().assertIsOn()
        compose.onNodeWithText(string(R.string.answered_on)).performScrollTo().assertIsDisplayed()
        save().performClick()

        awaitClosed(R.string.edit_prayer)
        val stored = storedOn(cardId).single().record
        assertEquals(named("Edited"), stored.title)
        assertEquals(true, stored.isAnswered)
        assertEquals(true, stored.canNotify)
        assertEquals(PrayerFrequency.Daily, stored.prayerFrequency)
        assertEquals(7L, stored.notifyHour)
        assertEquals(30L, stored.notifyMinute)
    }

    @Test
    fun turningAnsweredOffStoresAnActivePrayer() {
        val cardId = card()
        val id = prayer(cardId)
        prayers.markAnswered(id, LocalDate.of(2026, 1, 2).atStartOfDay(), now)
        open(prayerId = id)
        await(named("Prayer"))
        answeredRow().assertIsOn()

        answeredRow().performScrollTo().performClick()
        save().performClick()

        awaitClosed(R.string.edit_prayer)
        val stored = storedOn(cardId).single().record
        assertEquals(false, stored.isAnswered)
        assertNull(stored.answeredAtTicks)
    }

    @Test
    fun deletingAPrayerAsksFirstAndSaysSo() {
        val cardId = card()
        val id = prayer(cardId)
        open(prayerId = id)
        await(named("Prayer"))
        val question = string(R.string.delete_named, named("Prayer"))

        deleteButton().performScrollTo().performClick()
        compose.onNodeWithText(question).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.onNodeWithText(question).assertDoesNotExist()
        deleteButton().performClick()
        pressBack()
        compose.onNodeWithText(question).assertDoesNotExist()
        assertEquals(1, storedOn(cardId).size)

        deleteButton().performClick()
        confirmDelete().performClick()

        awaitClosed(R.string.edit_prayer)
        await(string(R.string.prayer_deleted))
        assertEquals(0, storedOn(cardId).size)
    }

    @Test
    fun saveAndAddAnotherSaysSoKeepsTheCardAndTakesTheCursorBack() {
        val cardId = card()
        open(cardId = cardId)
        awaitCardField(named("Card"))
        addAnother().assertIsNotEnabled()
        field(R.string.title).performTextInput(named("First"))
        field(R.string.details).performTextInput(named("Details"))
        answeredRow().performScrollTo().performClick()

        addAnother().performScrollTo().assertIsEnabled().performClick()

        await(string(R.string.prayer_saved))
        compose.onNodeWithText(named("First")).assertDoesNotExist()
        compose.onNodeWithText(named("Details")).assertDoesNotExist()
        answeredRow().assertIsOff()
        assertCardField(named("Card"))
        awaitCursorInTitle()
        save().assertIsNotEnabled()
        assertEquals(listOf(named("First")), storedOn(cardId).map { it.record.title })
    }

    @Test
    fun theTagsRowNamesTheChosenTagsAndOneMadeInThePicker() {
        val cardId = card()
        tags.createTag(named("Family"), "#2E5A9A", now)
        open(cardId = cardId)
        awaitCardField(named("Card"))

        tagsRow().performScrollTo().performClick()
        await(named("Family"))
        compose.onNodeWithText(named("Family")).performClick()
        compose.onNode(hasSetTextAction() and hasText(string(R.string.search_or_create_tags)))
            .performTextInput(named("Grief"))
        compose.onNodeWithContentDescription(string(R.string.create_name, named("Grief"))).performClick()
        await(string(R.string.created_tag, named("Grief")))
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()

        tagsRow().assertTextContains("${named("Family")}, ${named("Grief")}")
    }

    @Test
    fun theTagPickerLeavesTheFormsTextAndScrollAsTheyWere() {
        val cardId = card()
        open(cardId = cardId)
        awaitCardField(named("Card"))
        field(R.string.details).performTextInput(List(60) { "Line $it" }.joinToString("\n"))
        // The cursor stays in the title, which the scroll to Tags takes out of view.
        field(R.string.title).performTextInput(named("Typed"))
        tagsRow().performScrollTo()
        compose.waitForIdle()
        val top = tagsRow().fetchSemanticsNode().positionInRoot.y

        tagsRow().performClick()
        compose.waitUntilDoesNotExist(hasText(string(R.string.save)), TIMEOUT_MILLIS)
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()
        compose.waitForIdle()

        assertEquals(top, tagsRow().fetchSemanticsNode().positionInRoot.y, 1f)
        field(R.string.title).assertIsNotFocused().assertTextContains(named("Typed"))
        assertCardField(named("Card"))
    }

    @Test
    fun talkBackComesBackToTheRowOrFieldThatOpenedAPage() {
        val cardId = card()
        val reader = object : ScreenReader {
            override val isOn = true

            override fun focusedName(): String? = null
        }
        open(cardId = cardId, reader = reader)
        awaitCardField(named("Card"))

        listOf("tags" to { tagsRow().performScrollTo() }, "card" to { cardField().performScrollTo() })
            .forEach { (name, opener) ->
                opener().performClick()
                compose.waitUntilDoesNotExist(hasText(string(R.string.save)), TIMEOUT_MILLIS)
                compose.onNodeWithContentDescription(string(R.string.navigate_up)).performClick()

                compose.waitUntilAtLeastOneExists(hasTestTag(name) and isFocused(), TIMEOUT_MILLIS)
            }
    }

    @Test
    fun aPrayerOnALockedCardIsNotFound() {
        val id = prayer(card(CardProtectionMode.LockedVisible))
        open(prayerId = id)

        await(string(R.string.prayer_not_found))
        save().assertIsNotEnabled()
        compose.onNodeWithText(string(R.string.delete_prayer)).assertDoesNotExist()
        compose.onNodeWithText(named("Prayer")).assertDoesNotExist()
    }

    @Test
    fun aMissingPrayerIsNotFound() {
        open(prayerId = 987_654)

        await(string(R.string.prayer_not_found))
        save().assertIsNotEnabled()
    }

    @Test
    fun aPrayerOnAnArchivedCardOpens() {
        val cardId = card()
        val id = prayer(cardId)
        // The app keeps the Archived Cards id in its settings, which an archive reads.
        val preferences = AppPreferences(MemoryStore())
        preferences.archivedFolderId = checkNotNull(SchemaUpkeep.archivedBoxId(database)).toInt()
        CardMutations(database, preferences).archive(cardId, now, ownerVerified = true)
        open(prayerId = id)

        await(named("Prayer"))
        assertCardField(named("Card"))
    }

    @Test
    fun aRecreatedEditorKeepsItsEntriesAndItsDeleteQuestion() {
        val cardId = card()
        val id = prayer(cardId)
        val content: @Composable () -> Unit = { App() }
        compose.activityRule.scenario.onActivity { it.setContent(content = content) }
        compose.runOnIdle { navigator.open(EditorRoute.PrayerEditor(id, null)) }
        await(named("Prayer"))
        field(R.string.title).performTextReplacement(named("Typed"))
        answeredRow().performScrollTo().performClick()
        deleteButton().performScrollTo().performClick()

        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { it.setContent(content = content) }

        await(string(R.string.delete_named, named("Typed")))
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        field(R.string.title).assertTextContains(named("Typed"))
        answeredRow().assertIsOn()
        pressBack()
        compose.onNodeWithText(string(R.string.discard_changes)).assertIsDisplayed()
    }

    @Test
    fun theErrorDialogShowsItsMessageOverTheKeptValues() {
        compose.setContent {
            PracticingPrayerTheme {
                PrayerEditorContent(
                    state = PrayerEditorState(
                        answeredOn = LocalDate.of(2026, 3, 9),
                        cardId = 1,
                        cardName = named("Card"),
                        failure = ChangeFailure(named("The disk is full")),
                    ),
                    title = rememberTextFieldState(named("Prayer")),
                    details = rememberTextFieldState(),
                    isNew = true,
                    onPickCard = {},
                    onPickTags = {},
                    onAnsweredChange = {},
                    onAnsweredOnChange = {},
                    onReminderChange = {},
                    onSave = {},
                    onSaveAndAddAnother = {},
                    onDelete = {},
                    onDismissRefusal = {},
                    onDismissFailure = {},
                    onClose = {},
                )
            }
        }

        compose.onNodeWithText(string(R.string.couldnt_save)).assertIsDisplayed()
        compose.onNodeWithText(named("The disk is full")).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.ok)).assertIsDisplayed()
        compose.onNodeWithText(named("Prayer")).assertExists()
    }
}
