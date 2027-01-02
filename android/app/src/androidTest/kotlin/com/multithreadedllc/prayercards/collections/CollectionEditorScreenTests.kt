package com.multithreadedllc.prayercards.collections

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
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
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.assertOnScreen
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
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CollectionEditorScreenTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private var outcome = DeviceOwnerAuthOutcome.Success
    private val prompts = mutableListOf<Int>()

    /** A prompt waits for this while it is set. */
    private var held: CompletableDeferred<Unit>? = null
    private lateinit var services: AppServices
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("CollectionEditorScreenTests-${testName.methodName}")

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
                        collectionEditorEntry(services, current)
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
            reminderCenter = { NoReminders },
            authenticator = { reason ->
                prompts += reason
                held?.await()
                StubDeviceOwnerAuthenticator(outcome).authenticate(reason)
            },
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
    fun aNewCollectionIsStoredUnderItsTrimmedName() {
        show()
        open(null)

        compose.onNodeWithText(NEW).assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
        type("  Neighbors  ")
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(NEW), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("Collection saved"), TIMEOUT)
        assertNotNull(stored("Neighbors"))
    }

    @Test
    fun anExistingCollectionIsRenamed() {
        val id = collection("Church")
        show()
        open(id)

        compose.onNodeWithText(EDIT).assertIsDisplayed()
        assertEquals("Church", fieldText())
        type("Church family")
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("Collection saved"), TIMEOUT)
        assertEquals("Church family", CollectionStore(database).collections().single { it.id == id }.name)
    }

    @Test
    fun saveIsOffForAnEmptyNameAndForOneThatIsTooLong() {
        show()
        open(null)

        type("   ")
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        type("a".repeat(CollectionStore.maxNameLength + 1))
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        type("a".repeat(CollectionStore.maxNameLength))
        compose.onNodeWithText(SAVE).assertIsEnabled()
    }

    @Test
    fun aNameInUseShowsItsMessageAndKeepsTheText() {
        collection("Family")
        show()
        open(null)

        type("Family")
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Duplicate Collection Name"), TIMEOUT)
        compose.onNodeWithText("A collection named 'Family' already exists. Please choose a different name.")
            .assertIsDisplayed()
        compose.onNodeWithText(OK).performClick()
        compose.onNodeWithText("Duplicate Collection Name").assertDoesNotExist()
        assertEquals("Family", fieldText())
        compose.onNodeWithText(SAVE).assertIsEnabled()
    }

    @Test
    fun unassignCardsKeepsTheCardsAndTheirPrayers() {
        val id = collection("Church")
        val card = card("Sarah", id)
        val prayer = prayer(card)
        show()
        open(id)
        // An edit that was not saved is dropped with the collection, with no question about it.
        type("Changed")

        askToDelete()
        compose.onNodeWithText("Delete “Church”?").assertIsDisplayed()
        compose.onNodeWithText(UNASSIGN).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(DELETED), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        assertTrue(CollectionStore(database).collections().none { it.id == id })
        assertEquals(0L, storedCard(card)?.boxId)
        assertNotNull(storedPrayer(prayer))
    }

    @Test
    fun deleteAllRemovesTheCardsAndTheirPrayers() {
        val id = collection("Church")
        val card = card("Sarah", id)
        val prayer = prayer(card)
        show()
        open(id)

        askToDelete()
        compose.onNodeWithText(DELETE_ALL).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(DELETED), TIMEOUT)
        assertTrue(CollectionStore(database).collections().none { it.id == id })
        assertNull(storedCard(card))
        assertNull(storedPrayer(prayer))
    }

    @Test
    fun deleteAllOfAProtectedCardAsksAtOnceAndACancelledCheckDeletesNothing() {
        val name = "Guarded $suffix"
        val id = collection(name)
        val card = card("Card $name", id, CardProtectionMode.LockedVisible)
        show()
        open(id)

        outcome = DeviceOwnerAuthOutcome.Failed
        askToDelete()
        compose.onNodeWithText(DELETE_ALL).performClick()

        awaitPrompts(1)
        compose.onNodeWithText("Couldn't Delete").assertDoesNotExist()
        compose.onNodeWithText(UNASSIGN).assertDoesNotExist()
        compose.onNodeWithText(EDIT).assertIsDisplayed()
        assertNotNull(stored(name))
        assertEquals(id, storedCard(card)?.boxId)

        outcome = DeviceOwnerAuthOutcome.Success
        askToDelete()
        compose.onNodeWithText(DELETE_ALL).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(DELETED), TIMEOUT)
        assertNull(stored(name))
        assertNull(storedCard(card))
        assertEquals(List(2) { R.string.delete_protected_cards }, prompts)
    }

    @Test
    fun aProtectedDeleteAsksAfterTheChoiceAndACancelledCheckKeepsTheEditor() {
        val name = "Sealed $suffix"
        val id = protectedCollection(name, CardProtectionMode.LockedVisible)
        val card = card("Card $name", id)
        show()
        open(id)

        outcome = DeviceOwnerAuthOutcome.Failed
        askToDelete()
        assertEquals(emptyList<Int>(), prompts)
        compose.onNodeWithText(UNASSIGN).performClick()

        awaitPrompts(1)
        compose.onNodeWithText("Couldn't Delete").assertDoesNotExist()
        compose.onNodeWithText(UNASSIGN).assertDoesNotExist()
        compose.onNodeWithText(DELETE).performScrollTo().assertIsEnabled()
        assertNotNull(stored(name))
        assertEquals(id, storedCard(card)?.boxId)

        outcome = DeviceOwnerAuthOutcome.Success
        askToDelete()
        compose.onNodeWithText(UNASSIGN).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(DELETED), TIMEOUT)
        assertNull(stored(name))
        assertEquals(0L, storedCard(card)?.boxId)
        assertEquals(List(2) { R.string.delete_protected_collection }, prompts)
    }

    @Test
    fun theSwitchRowShowsTheChoiceAndANewCollectionIsStoredWithIt() {
        val name = "Protected $suffix"
        show()
        open(null)

        compose.onNodeWithText(PROTECT).assertIsOff()
        compose.onNodeWithText(NOTE).assertIsDisplayed()
        compose.onNodeWithText(LOCKED).assertDoesNotExist()
        compose.onNodeWithText(HIDDEN).assertDoesNotExist()

        compose.onNodeWithText(PROTECT).performClick()
        compose.onNodeWithText(PROTECT).assertIsOn()
        compose.onNodeWithContentDescription("Protection").assertIsDisplayed()
        compose.onNodeWithText(LOCKED).assertIsSelected()
        compose.onNodeWithText(HIDDEN).assertIsNotSelected().performClick()
        compose.onNodeWithText(HIDDEN).assertIsSelected()
        compose.onNodeWithText(NOTE).assertIsDisplayed()
        type(name)
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(NEW), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("Collection saved"), TIMEOUT)
        val saved = checkNotNull(stored(name))
        assertTrue(saved.protectAllCards)
        assertEquals(CardProtectionMode.Hidden, saved.cardProtectionMode)
        assertEquals(emptyList<Int>(), prompts)
    }

    @Test
    fun aLoweringSaveAsksFirstAndACancelledCheckKeepsTheEditor() {
        val name = "Lowered $suffix"
        val id = protectedCollection(name, CardProtectionMode.LockedVisible)
        show()
        open(id)
        assertEquals(name, fieldText())
        compose.onNodeWithText(PROTECT).assertIsOn()
        compose.onNodeWithText(LOCKED).assertIsSelected()
        type("Open $suffix")
        compose.onNodeWithText(PROTECT).performClick()

        outcome = DeviceOwnerAuthOutcome.Failed
        compose.onNodeWithText(SAVE).performClick()

        awaitPrompts(1)
        compose.onNodeWithText("Couldn't Save").assertDoesNotExist()
        compose.onNodeWithText(EDIT).assertIsDisplayed()
        compose.onNodeWithText(PROTECT).assertIsOff()
        compose.onNodeWithText(SAVE).assertIsEnabled()
        assertEquals("Open $suffix", fieldText())
        assertEquals(name, box(id).name)
        assertTrue(box(id).protectAllCards)

        outcome = DeviceOwnerAuthOutcome.Success
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("Collection saved"), TIMEOUT)
        assertEquals("Open $suffix", box(id).name)
        assertFalse(box(id).protectAllCards)
        assertEquals(CardProtectionMode.LockedVisible, box(id).cardProtectionMode)
        assertEquals(List(2) { R.string.change_collection_protection }, prompts)
    }

    @Test
    fun anOwnerCheckThatIsOpenAcrossRecreationStillSaves() {
        val id = protectedCollection("Turned $suffix", CardProtectionMode.LockedVisible)
        show()
        open(id)
        compose.onNodeWithText(PROTECT).performClick()
        val prompt = CompletableDeferred<Unit>()
        held = prompt
        compose.onNodeWithText(SAVE).performClick()
        awaitPrompts(1)

        compose.activityRule.scenario.recreate()
        show()
        compose.waitUntilAtLeastOneExists(hasText(EDIT), TIMEOUT)
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.runOnUiThread { prompt.complete(Unit) }

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertFalse(box(id).protectAllCards)
    }

    @Test
    fun cancelBackAndATapOutsideDeleteNothing() {
        val id = collection("Church")
        val card = card("Sarah", id)
        show()
        open(id)

        listOf<() -> Unit>(
            { compose.onNodeWithText("Cancel").performClick() },
            { back() },
            { compose.tapOutside() },
        ).forEach { leave ->
            askToDelete()
            leave()
            compose.waitUntilDoesNotExist(hasText(UNASSIGN), TIMEOUT)
            compose.onNodeWithText(EDIT).assertIsDisplayed()
        }

        assertNotNull(stored("Church"))
        assertEquals(id, storedCard(card)?.boxId)
    }

    @Test
    fun anUnchangedEditorClosesAtOnceAndAChangedOneAsks() {
        val id = collection("Church")
        show()
        open(id)

        close()
        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()

        open(id)
        type("Changed")
        close()
        compose.onNodeWithText(DISCARD).assertIsDisplayed()
        compose.onNodeWithText(KEEP).assertIsDisplayed()
        back()
        compose.waitUntilDoesNotExist(hasText(DISCARD), TIMEOUT)
        assertEquals("Changed", fieldText())

        close()
        compose.onNodeWithText(DISCARD).performClick()
        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertNotNull(stored("Church"))
    }

    @Test
    fun typedTextAndTheDeleteQuestionSurviveRecreation() {
        val id = collection("Church")
        show()
        open(id)
        type("Changed")
        compose.onNodeWithText(PROTECT).performClick()
        compose.onNodeWithText(HIDDEN).performClick()
        askToDelete()

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText(UNASSIGN), TIMEOUT)
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntilDoesNotExist(hasText(UNASSIGN), TIMEOUT)
        assertEquals("Changed", fieldText())
        compose.onNodeWithText(PROTECT).assertIsOn()
        compose.onNodeWithText(HIDDEN).assertIsSelected()
        assertNotNull(stored("Church"))
    }

    @Test
    fun aSystemCollectionClosesTheEditorUnnamed() {
        show()

        open(checkNotNull(SchemaUpkeep.archivedBoxId(database)), waitForField = false)

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.onNodeWithText("Archived").assertDoesNotExist()
        compose.onNodeWithText(HOME).assertIsDisplayed()
    }

    @Test
    fun aHiddenCollectionClosesTheEditorUnnamed() {
        val id = collection("Kept apart")
        CollectionStore(database).setProtection(id, true, CardProtectionMode.Hidden, now, ownerVerified = false)
        show()

        open(id, waitForField = false)

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.onNodeWithText("Kept apart").assertDoesNotExist()
        compose.onNodeWithText(HOME).assertIsDisplayed()
    }

    @Test
    fun theEditorShowsASpinnerWhileItReads() {
        showContent(CollectionEditorState(isNew = false))

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(PROTECT).assertDoesNotExist()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
    }

    @Test
    fun aFailedSaveShowsTheErrorsOwnMessage() {
        val error = CollectionEditorError.Failure("The disk is full")

        showContent(read("Church").copy(error = error))

        compose.onNodeWithText("Couldn't Save").assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        compose.onNodeWithText(OK).assertIsDisplayed()
    }

    @Test
    fun controlsAreOffWhileASaveRuns() {
        showContent(read("Church").copy(isSaving = true))

        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertIsNotEnabled()
    }

    @Test
    fun controlsAreOffWhileADeleteRuns() {
        showContent(read("Church"), isDeleting = true)

        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertIsNotEnabled()
    }

    @Test
    fun theDeleteCollectionButtonIsCentered() {
        showContent(read("Church"))

        val button = compose.onNodeWithText(DELETE).performScrollTo().fetchSemanticsNode().boundsInRoot

        assertEquals(compose.onRoot().fetchSemanticsNode().boundsInRoot.center.x, button.center.x, 1f)
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryControlCanBeReached() {
        val name = "Neighbors and friends who asked us to keep praying"
        val id = collection(name)
        show()
        open(id)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        val layouts = mutableListOf<TextLayoutResult>()
        val field = compose.onNode(hasSetTextAction())
        field.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        // A tablet's field holds all 50 characters on one line, and a field that never wraps runs past its own width.
        val layout = layouts.single()
        val width = field.fetchSemanticsNode().size.width
        assertTrue("the name wraps or fits", layout.lineCount > 1 || layout.getLineRight(0) <= width)
        compose.assertOnScreen(compose.onNodeWithContentDescription("Close"))
        compose.assertOnScreen(compose.onNodeWithText(SAVE))

        compose.onNodeWithText(PROTECT).performScrollTo().performClick()
        compose.onNodeWithText(LOCKED).performScrollTo().performClick()
        compose.onNodeWithText(HIDDEN).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(HIDDEN).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(NOTE).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(DELETE).performScrollTo().assertIsDisplayed()
        askToDelete()
        compose.assertOnScreen(compose.onNodeWithText("Cancel"))
        compose.assertOnScreen(compose.onNodeWithText(UNASSIGN))
        compose.assertOnScreen(compose.onNodeWithText(DELETE_ALL))
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    private fun showContent(state: CollectionEditorState, isDeleting: Boolean = false) = compose.setContent {
        PracticingPrayerTheme {
            CollectionEditorContent(
                state = state,
                onNameChange = {},
                onProtectAllChange = {},
                onProtectionModeChange = {},
                onSave = {},
                onClose = {},
                onDelete = {},
                onDismissError = {},
                isDeleting = isDeleting,
            )
        }
    }

    private fun read(name: String) =
        CollectionEditorState(isNew = false, name = name, openedName = name, isRead = true)

    private fun open(id: Long?, waitForField: Boolean = true) {
        compose.runOnIdle { navigator.open(EditorRoute.CollectionEditor(id)) }
        compose.waitForIdle()
        if (waitForField) compose.waitUntilAtLeastOneExists(hasSetTextAction(), TIMEOUT)
    }

    /** Sets the text with no focus, so that no keyboard takes the next Back. */
    private fun type(text: String) {
        compose.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun fieldText(): String =
        compose.onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun askToDelete() {
        compose.onNodeWithText(DELETE).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(UNASSIGN), TIMEOUT)
    }

    private fun awaitPrompts(count: Int) {
        compose.waitUntil(TIMEOUT) { prompts.size == count }
        compose.waitForIdle()
    }

    private fun close() = compose.onNodeWithContentDescription("Close").performClick()

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT)
        compose.pressSystemBack()
    }

    // A collection name holds 50 characters.
    private val suffix get() = testName.methodName.take(38)

    private fun collection(name: String): Long = CollectionStore(database).create(name, now).id

    private fun protectedCollection(name: String, mode: CardProtectionMode): Long = collection(name).also {
        CollectionStore(database).setProtection(it, protectAllCards = true, mode, now, ownerVerified = true)
    }

    private fun box(id: Long): CardBoxRecord = CollectionStore(database).collections().single { it.id == id }

    private fun card(title: String, boxId: Long, mode: CardProtectionMode = CardProtectionMode.Unprotected): Long =
        CardMutations(database, preferences).create(CardDraft(title, boxId, mode), now).id

    private fun prayer(cardId: Long): Long =
        PrayerStore(database).create(PrayerDraft(cardId, "Healing"), now)

    private fun stored(name: String): CardBoxRecord? =
        CollectionStore(database).collections().firstOrNull { it.name == name }

    private fun storedCard(id: Long): PrayerCardRecord? = database.read { PrayerCardRecord.fetch(it, id) }

    private fun storedPrayer(id: Long): PrayerRequestRecord? = database.read { PrayerRequestRecord.fetch(it, id) }

    private companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()

        const val HOME = "Collection editor test home"
        const val NEW = "New Collection"
        const val EDIT = "Edit Collection"
        const val SAVE = "Save"
        const val OK = "OK"
        const val DELETE = "Delete Collection"
        const val PROTECT = "Protect All Cards"
        const val NOTE = "Cards with no protection of their own take the collection's setting."
        const val LOCKED = "Locked"
        const val HIDDEN = "Hidden"
        const val UNASSIGN = "Unassign Cards"
        const val DELETE_ALL = "Delete All Cards & Prayers"
        const val DELETED = "Collection deleted"
        const val DISCARD = "Discard Changes"
        const val KEEP = "Keep Editing"
        const val TIMEOUT = 10_000L
    }
}
