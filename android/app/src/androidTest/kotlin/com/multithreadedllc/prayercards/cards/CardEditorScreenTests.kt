package com.multithreadedllc.prayercards.cards

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.HomeRoute
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnMenu
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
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

/**
 * The editor over a Home and a card page that stand in for the real ones. Each test has a database of its
 * own, seeds cards, collections and prayers named for it, starts on Home and opens the editor by its key.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CardEditorScreenTests {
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
    private lateinit var services: AppServices
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("CardEditorScreenTests-${testName.methodName}")

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

    private val app: @Composable () -> Unit = {
        WithoutKeyboard {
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
                            entry<HomeRoute.Card> { Text(CARD_PAGE) }
                            cardEditorEntry(services, current)
                        },
                    )
                }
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

    private fun named(name: String) = "$name ${testName.methodName.take(38)}"

    @Test
    fun aNewCardTakesTheCursorAndIsSavedUnprotectedIntoItsCollection() {
        val boxId = collection(named("Church"))
        show()
        openNew(boxId)

        compose.onNodeWithText(NEW).assertIsDisplayed()
        compose.waitUntilAtLeastOneExists(hasText(TITLE) and isFocused(), TIMEOUT)
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(ADD_ANOTHER).assertIsNotEnabled()
        compose.onNodeWithText(ARCHIVE).assertDoesNotExist()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
        segment(OFF).assertIsSelected()
        awaitCollection(named("Church"))

        type("  ${named("Added")}  ")
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(NEW), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(SAVED), TIMEOUT)
        val stored = cards().single { it.title == named("Added") }
        assertEquals(boxId, stored.boxId)
        assertEquals(CardProtectionMode.Unprotected, stored.protectionMode)
    }

    @Test
    fun anExistingLockedCardOpensWithItsRealNameAndKeepsItsProtection() {
        val id = card(named("Real"), mode = CardProtectionMode.LockedVisible)
        show()
        open(id)

        compose.onNodeWithText(EDIT).assertIsDisplayed()
        assertEquals(named("Real"), titleText())
        segment(LOCKED).assertIsSelected()
        compose.onNodeWithText(ADD_ANOTHER).assertDoesNotExist()
        type(named("Renamed"))
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(named("Renamed"), storedCard(id)?.title)
        assertEquals(CardProtectionMode.LockedVisible, storedCard(id)?.protectionMode)
    }

    @Test
    fun saveAndAddAnotherSaysSoOverTheEditorClearsTheTitleAndKeepsTheCollection() {
        val boxId = collection(named("Church"))
        show()
        openNew(boxId)
        awaitCollection(named("Church"))
        type(named("First"))

        compose.onNodeWithText(ADD_ANOTHER).performScrollTo().performClick()

        val overTheEditor = hasText(SAVED) and hasAnyAncestor(isDialog() and hasAnyDescendant(hasText(NEW)))
        compose.waitUntilAtLeastOneExists(overTheEditor, TIMEOUT)
        assertEquals("", titleText())
        awaitCollection(named("Church"))
        compose.waitUntilAtLeastOneExists(hasText(TITLE) and isFocused(), TIMEOUT)
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        assertEquals(boxId, cards().single { it.title == named("First") }.boxId)

        close()
        compose.waitUntilDoesNotExist(hasText(NEW), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
    }

    @Test
    fun theMenuHoldsLooseCardsThenThePersonsCollectionsAndReadsALockedOne() {
        collection(named("zeal"))
        collection(named("Alpha"))
        protect(collection(named("Men")), CardProtectionMode.LockedVisible)
        protect(collection(named("Kept apart")), CardProtectionMode.Hidden)
        show()
        openNew(null)
        awaitCollection("Loose Cards")

        openMenu()

        assertEquals(
            listOf("Loose Cards", named("Alpha"), "${named("Men")}, locked", named("zeal")),
            menuItems(),
        )
        menuItem(hasText("Loose Cards")).assertOnMenu()
        menuItem(hasContentDescription("${named("Men")}, locked")).performClick()
        compose.onNodeWithContentDescription("Collection, ${named("Men")}, locked").assertIsDisplayed()
        compose.onNodeWithText(named("Kept apart")).assertDoesNotExist()
    }

    @Test
    fun aHiddenCollectionLeavesTheFieldBlankAndKeepsTheCard() {
        val boxId = collection(named("Kept apart"))
        val id = card(named("Card"), boxId)
        protect(boxId, CardProtectionMode.Hidden)
        show()
        open(id)

        assertEquals("", fieldText())
        compose.onNodeWithText(named("Kept apart")).assertDoesNotExist()
        openMenu()
        assertEquals(listOf("Loose Cards"), menuItems())
        back()
        type(named("Renamed"))
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(boxId, storedCard(id)?.boxId)
    }

    @Test
    fun protectionSitsUnderCollectionItsNoteFollowsTheChoiceAndSaveStoresIt() {
        show()
        openNew(null)

        val control = compose.onNodeWithContentDescription(PROTECTION)
        control.assertIsDisplayed()
        assertTrue(
            control.fetchSemanticsNode().boundsInRoot.top >=
                compose.onNodeWithTag(FIELD).fetchSemanticsNode().boundsInRoot.bottom,
        )
        segment(OFF).assertIsSelected()
        compose.onNodeWithText(OFF_NOTE).performScrollTo().assertIsDisplayed()
        segment(LOCKED).performClick()
        segment(LOCKED).assertIsSelected()
        compose.onNodeWithText(LOCKED_NOTE).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(OFF_NOTE).assertDoesNotExist()
        segment(HIDDEN).performClick()
        compose.onNodeWithText(HIDDEN_NOTE).performScrollTo().assertIsDisplayed()
        assertTrue(
            compose.onNodeWithText(HIDDEN_NOTE).fetchSemanticsNode().boundsInRoot.top >=
                control.fetchSemanticsNode().boundsInRoot.bottom,
        )
        type(named("Kept"))
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(NEW), TIMEOUT)
        assertEquals(CardProtectionMode.Hidden, cards().single { it.title == named("Kept") }.protectionMode)
        assertEquals(emptyList<Int>(), prompts)
    }

    @Test
    fun atTheLargestTextProtectionIsOneButtonThatOpensAMenu() {
        val chosen = mutableListOf<CardProtectionMode>()
        showContent(
            CardEditorState(isNew = true, isRead = true),
            fontScale = 2f,
            onProtectionChange = { chosen += it },
        )

        val button = compose.onNode(
            hasText(OFF) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList),
        )
        button.performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasClickAction() and hasAnyAncestor(isPopup()), TIMEOUT)
        assertEquals(listOf(OFF, LOCKED, HIDDEN), menuItems())
        menuItem(hasText(LOCKED)).performClick()

        compose.runOnIdle { assertEquals(listOf(CardProtectionMode.LockedVisible), chosen) }
    }

    @Test
    fun saveAndAddAnotherStoresTheProtectionThenReturnsToOffAndKeepsTheCollection() {
        val boxId = collection(named("Church"))
        show()
        openNew(boxId)
        awaitCollection(named("Church"))
        segment(HIDDEN).performClick()
        type(named("First"))

        compose.onNodeWithText(ADD_ANOTHER).performScrollTo().performClick()

        compose.waitUntilAtLeastOneExists(hasText(SAVED), TIMEOUT)
        segment(OFF).assertIsSelected()
        awaitCollection(named("Church"))
        val stored = cards().single { it.title == named("First") }
        assertEquals(CardProtectionMode.Hidden, stored.protectionMode)
        assertEquals(boxId, stored.boxId)
    }

    @Test
    fun aPassedCheckWritesASaveThatLowersProtection() {
        val id = card(named("Card"), mode = CardProtectionMode.LockedVisible)
        show()
        open(id)

        segment(OFF).performClick()
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(listOf(R.string.change_card_protection), prompts)
        assertEquals(CardProtectionMode.Unprotected, storedCard(id)?.protectionMode)
    }

    @Test
    fun aCancelledCheckWritesNothingAndKeepsTheEditorWithItsValues() {
        collection(named("Church"))
        val id = card(named("Card"), mode = CardProtectionMode.Hidden)
        outcome = DeviceOwnerAuthOutcome.Failed
        show()
        open(id)
        type(named("Typed"))
        openMenu()
        menuItem(hasText(named("Church"))).performClick()
        segment(OFF).performClick()

        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntil(TIMEOUT) { prompts.size == 1 }
        compose.waitForIdle()
        compose.onNodeWithText(EDIT).assertIsDisplayed()
        compose.onNodeWithText(COULDNT_SAVE).assertDoesNotExist()
        compose.onNodeWithText(SAVE).assertIsEnabled()
        assertEquals(named("Typed"), titleText())
        awaitCollection(named("Church"))
        segment(OFF).assertIsSelected()
        assertEquals(named("Card"), storedCard(id)?.title)
        assertEquals(0L, storedCard(id)?.boxId)
        assertEquals(CardProtectionMode.Hidden, storedCard(id)?.protectionMode)
    }

    @Test
    fun archivingOutOfAProtectedCollectionAsksAndOnlyAPassedCheckWrites() {
        val boxId = collection(named("Church"))
        val id = card(named("Card"), boxId)
        protect(boxId, CardProtectionMode.LockedVisible)
        outcome = DeviceOwnerAuthOutcome.Failed
        show()
        openOverItsPage(id)

        compose.onNodeWithText(ARCHIVE).performScrollTo().performClick()

        compose.waitUntil(TIMEOUT) { prompts.size == 1 }
        compose.waitForIdle()
        compose.onNodeWithText(EDIT).assertIsDisplayed()
        assertEquals(boxId, storedCard(id)?.boxId)

        outcome = DeviceOwnerAuthOutcome.Success
        compose.onNodeWithText(ARCHIVE).performScrollTo().performClick()

        compose.waitUntilAtLeastOneExists(hasText(HOME), TIMEOUT)
        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(List(2) { R.string.change_card_protection }, prompts)
        assertEquals(SchemaUpkeep.archivedBoxId(database), storedCard(id)?.boxId)
    }

    @Test
    fun theCollectionFieldRelistsAsTheSessionUnlocksAndLocksAndKeepsTheChoices() {
        protect(collection(named("Men")), CardProtectionMode.LockedVisible)
        protect(collection(named("Kept apart")), CardProtectionMode.Hidden)
        show()
        openNew(null)
        awaitCollection("Loose Cards")
        type(named("Typed"))
        segment(LOCKED).performClick()

        compose.runOnUiThread { services.confidential.toggle() }
        compose.waitForIdle()
        openMenu()
        assertEquals(listOf("Loose Cards", named("Kept apart"), named("Men")), menuItems())
        menuItem(hasText(named("Kept apart"))).performClick()
        awaitCollection(named("Kept apart"))

        compose.runOnUiThread { services.confidential.relock() }
        compose.waitForIdle()

        assertEquals("", fieldText())
        openMenu()
        assertEquals(listOf("Loose Cards", "${named("Men")}, locked"), menuItems())
        back()
        assertEquals(named("Typed"), titleText())
        segment(LOCKED).assertIsSelected()
    }

    @Test
    fun cancelBackAndATapOutsideLeaveACardWithoutPrayers() {
        val id = card(named("Card"))
        show()
        open(id)

        listOf<() -> Unit>(
            { compose.onNodeWithText(CANCEL).performClick() },
            { back() },
            { compose.tapOutside() },
        ).forEach { leave ->
            askToDelete()
            compose.onNodeWithText("Delete “${named("Card")}”?").assertIsDisplayed()
            compose.onNodeWithText("This card has no prayers.").assertIsDisplayed()
            leave()
            compose.waitUntilDoesNotExist(hasText("This card has no prayers."), TIMEOUT)
            compose.onNodeWithText(EDIT).assertIsDisplayed()
        }
        assertNotNull(storedCard(id))
    }

    @Test
    fun deletingACardCountsEveryPrayerAndClosesItsPage() {
        val id = card(named("Card"))
        prayer(id, named("Active"))
        val answered = prayer(id, named("Answered"))
        PrayerStore(database).markAnswered(answered, now, now)
        show()
        openOverItsPage(id)
        // The question names the stored card, not what is typed.
        type(named("Typed"))

        askToDelete()
        compose.onNodeWithText("Delete “${named("Card")}”?").assertIsDisplayed()
        compose.onNodeWithText("This also deletes its 2 prayers.").assertIsDisplayed()
        confirmDelete()

        compose.waitUntilAtLeastOneExists(hasText(HOME), TIMEOUT)
        compose.waitUntilDoesNotExist(hasText(CARD_PAGE), TIMEOUT)
        compose.onNodeWithText(EDIT).assertDoesNotExist()
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        assertNull(storedCard(id))
        assertEquals(0, PrayerStore(database).prayers(id).size)
    }

    @Test
    fun archiveClosesTheCardsPageAndAsksNothing() {
        val id = card(named("Card"))
        show()
        openOverItsPage(id)
        type(named("Unsaved"))

        compose.onNodeWithText(ARCHIVE).performScrollTo().performClick()

        compose.waitUntilAtLeastOneExists(hasText(HOME), TIMEOUT)
        compose.waitUntilDoesNotExist(hasText(CARD_PAGE), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        compose.onNodeWithText(SAVED).assertDoesNotExist()
        assertEquals(named("Card"), storedCard(id)?.title)
        assertEquals(SchemaUpkeep.archivedBoxId(database), storedCard(id)?.boxId)
    }

    @Test
    fun unarchiveReturnsTheCardAndLeavesItsPage() {
        val boxId = collection(named("Church"))
        val id = card(named("Card"), boxId)
        CardMutations(database, preferences).archive(id, now, ownerVerified = false)
        val archived = CollectionStore(database).collections().single { it.id == preferences.archivedFolderId.toLong() }
        show()
        openOverItsPage(id)
        awaitCollection(archived.name)
        openMenu()
        menuItem(hasText(archived.name)).assertIsNotEnabled()
        back()

        compose.onNodeWithText(UNARCHIVE).performScrollTo().performClick()

        compose.waitUntilAtLeastOneExists(hasText(CARD_PAGE), TIMEOUT)
        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(boxId, storedCard(id)?.boxId)
    }

    @Test
    fun anUnchangedEditorClosesAtOnceAndAChangedOneAsks() {
        val id = card(named("Card"))
        show()
        open(id)

        close()
        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()

        open(id)
        type(named("Changed"))
        close()
        compose.onNodeWithText(DISCARD).assertIsDisplayed()
        compose.onNodeWithText(KEEP).performClick()
        assertEquals(named("Changed"), titleText())

        close()
        compose.onNodeWithText(DISCARD).performClick()
        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(named("Card"), storedCard(id)?.title)
    }

    @Test
    fun aCardThatIsGoneShowsCouldntSaveAndCloseLeaves() {
        show()
        compose.runOnIdle { navigator.open(EditorRoute.CardEditor(987_654, null)) }

        compose.waitUntilAtLeastOneExists(hasText(COULDNT_SAVE), TIMEOUT)
        compose.onNodeWithText(OK).performClick()

        assertEquals("", titleText())
        compose.onNodeWithContentDescription(PROTECTION).assertDoesNotExist()
        compose.onNodeWithText(OFF_NOTE).assertDoesNotExist()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(ARCHIVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertIsNotEnabled()
        close()
        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
    }

    @Test
    fun editsAndTheDeleteQuestionSurviveRecreation() {
        collection(named("Church"))
        val id = card(named("Card"))
        show()
        open(id)
        type(named("Typed"))
        openMenu()
        menuItem(hasText(named("Church"))).performClick()
        segment(HIDDEN).performClick()
        askToDelete()

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText("This card has no prayers."), TIMEOUT)
        compose.onNodeWithText(CANCEL).performClick()
        assertEquals(named("Typed"), titleText())
        awaitCollection(named("Church"))
        segment(HIDDEN).assertIsSelected()
        close()
        compose.onNodeWithText(DISCARD).assertIsDisplayed()
        assertEquals(0L, storedCard(id)?.boxId)
    }

    @Test
    fun anExistingCardShowsASpinnerUntilItIsRead() {
        showContent(CardEditorState(isNew = false, phase = CardEditorPhase.Loading))

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun aFailedReadForANewCardShowsItsMessageAndKeepsTheTitle() {
        showContent(
            CardEditorState(isNew = true, isRead = true, failure = ChangeFailure("The disk is full")),
            title = "Typed",
        )

        compose.onNodeWithText(COULDNT_SAVE).assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        compose.onNodeWithText(OK).assertIsDisplayed()
        compose.onNodeWithText("Typed").assertExists()
    }

    @Test
    fun everyWriteIsOffWhileOneRuns() {
        showContent(CardEditorState(isNew = false, isRead = true, prayerCount = 0, isBusy = true), title = "Card")

        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(ARCHIVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertIsNotEnabled()
    }

    @Test
    fun deleteIsOffUntilThePrayersAreCounted() {
        showContent(CardEditorState(isNew = false, isRead = true), title = "Card")

        compose.onNodeWithText(ARCHIVE).assertIsEnabled()
        compose.onNodeWithText(DELETE).assertIsNotEnabled()
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryControlCanBeReached() {
        val boxId = collection("Neighbors and friends who asked us to keep praying")
        val id = card(named("A card with a name long enough to wrap"), boxId)
        show()
        open(id)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        compose.assertOnScreen(compose.onNodeWithContentDescription("Close"))
        compose.assertOnScreen(compose.onNodeWithText(SAVE))
        compose.onNodeWithTag(FIELD).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText(OFF) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList))
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText(ARCHIVE).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(DELETE).performScrollTo().assertIsDisplayed()
        askToDelete()
        compose.assertOnScreen(compose.onNodeWithText(CANCEL))
        compose.assertOnScreen(compose.onNode(inTheQuestion(DELETE)))
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    private fun showContent(
        state: CardEditorState,
        title: String = "",
        fontScale: Float = 1f,
        onProtectionChange: (CardProtectionMode) -> Unit = {},
    ) = compose.setContent {
        DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
            PracticingPrayerTheme {
                CardEditorContent(
                    state = state,
                    title = rememberTextFieldState(title),
                    onCollectionChange = {},
                    onProtectionChange = onProtectionChange,
                    onSave = {},
                    onSaveAndAddAnother = {},
                    onArchive = {},
                    onUnarchive = {},
                    onDelete = {},
                    onDismissFailure = {},
                    onClose = {},
                )
            }
        }
    }

    /** A Protection choice while the text is small enough for connected buttons. */
    private fun segment(choice: String) =
        compose.onNode(hasText(choice) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))

    private fun open(id: Long) {
        compose.runOnIdle { navigator.open(EditorRoute.CardEditor(id, null)) }
        awaitRead()
    }

    private fun openOverItsPage(id: Long) {
        compose.runOnIdle {
            navigator.open(HomeRoute.Card(id))
            navigator.open(EditorRoute.CardEditor(id, null))
        }
        awaitRead()
    }

    private fun openNew(collectionId: Long?) {
        compose.runOnIdle { navigator.open(EditorRoute.CardEditor(null, collectionId)) }
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), TIMEOUT)
    }

    private fun awaitRead() {
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), TIMEOUT)
        compose.waitForIdle()
    }

    /** Sets the title with no focus, so that no keyboard takes the next Back. */
    private fun type(text: String) {
        title().performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun title() = compose.onNode(hasSetTextAction() and hasText(TITLE))

    private fun titleText(): String = title().fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun fieldText(): String =
        compose.onNodeWithTag(FIELD).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun awaitCollection(name: String) {
        compose.waitForIdle()
        compose.onNodeWithTag(FIELD).assertTextContains(name)
    }

    private fun openMenu() {
        compose.onNodeWithTag(FIELD).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasClickAction() and hasAnyAncestor(isPopup()), TIMEOUT)
    }

    private fun menuItem(matcher: SemanticsMatcher): SemanticsNodeInteraction =
        compose.onNode(matcher and hasClickAction() and hasAnyAncestor(isPopup()))

    /** What TalkBack reads for each item, in order. */
    private fun menuItems(): List<String> =
        compose.onAllNodes(hasClickAction() and hasAnyAncestor(isPopup())).fetchSemanticsNodes().map { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
                ?: node.config[SemanticsProperties.Text].joinToString { it.text }
        }

    private fun askToDelete() {
        compose.onNodeWithText(DELETE).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(CANCEL), TIMEOUT)
    }

    /** A button of the delete question, apart from the editor's own of the same words. */
    private fun inTheQuestion(text: String) =
        hasText(text) and hasClickAction() and hasAnyAncestor(isDialog() and hasAnyDescendant(hasText(CANCEL)))

    private fun confirmDelete() = compose.onNode(inTheQuestion(DELETE)).performClick()

    private fun close() = compose.onNodeWithContentDescription("Close").performClick()

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT)
        compose.pressSystemBack()
    }

    private fun collection(name: String): Long = CollectionStore(database).create(name, now).id

    private fun protect(boxId: Long, mode: CardProtectionMode) =
        CollectionStore(database).setProtection(boxId, true, mode, now, ownerVerified = false)

    private fun card(title: String, boxId: Long = 0, mode: CardProtectionMode = CardProtectionMode.Unprotected): Long =
        CardMutations(database, preferences).create(CardDraft(title, boxId, mode), now).id

    private fun prayer(cardId: Long, title: String): Long =
        PrayerStore(database).create(PrayerDraft(cardId, title), now)

    private fun cards(): List<PrayerCardRecord> = database.read { PrayerCardRecord.fetchAll(it) }

    private fun storedCard(id: Long): PrayerCardRecord? = database.read { PrayerCardRecord.fetch(it, id) }

    private companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()

        const val HOME = "Card editor test home"
        const val CARD_PAGE = "Card editor test card page"
        const val FIELD = "collection-field"
        const val NEW = "New Card"
        const val EDIT = "Edit Card"
        const val TITLE = "Title"
        const val SAVE = "Save"
        const val SAVED = "Card saved"
        const val ADD_ANOTHER = "Save and Add Another"
        const val ARCHIVE = "Archive Card"
        const val UNARCHIVE = "Unarchive Card"
        const val DELETE = "Delete Card"
        const val CANCEL = "Cancel"
        const val OK = "OK"
        const val COULDNT_SAVE = "Couldn't Save"
        const val DISCARD = "Discard Changes"
        const val KEEP = "Keep Editing"
        const val PROTECTION = "Protection"
        const val OFF = "Off"
        const val LOCKED = "Locked"
        const val HIDDEN = "Hidden"
        const val OFF_NOTE = "Anyone using this device can see this card."
        const val LOCKED_NOTE =
            "The card shows as “Protected” until you unlock with your fingerprint, face or screen lock."
        const val HIDDEN_NOTE = "The card is hidden from every list until you choose Show Confidential."
        const val TIMEOUT = 10_000L
    }
}
