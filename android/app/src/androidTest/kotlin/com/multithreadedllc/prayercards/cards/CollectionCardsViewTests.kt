package com.multithreadedllc.prayercards.cards

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.collections.collectionEditorEntry
import com.multithreadedllc.prayercards.editorEntry
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionDeleteOption
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

/**
 * The page of a collection, opened from Home by its key because no screen lists the collections yet. Each
 * test has a database of its own, with collections, cards and prayers named for it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CollectionCardsViewTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(CardsPageSettings())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private lateinit var services: AppServices
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("CollectionCardsViewTests-${testName.methodName}")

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
                        entry(AppTab.Cards) {
                            ListScaffold(state = ListContentState.Empty(title = COLLECTIONS)) {}
                        }
                        entry<CardsRoute.Card> { Text("Card page ${it.id}") }
                        editorEntry<EditorRoute.CardEditor> {
                            Text("Card editor ${it.cardId} ${it.collectionId}")
                        }
                        collectionCardsEntry(services, current)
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
            reminderCenter = { CardsPageNoReminders },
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
    fun theKeyOpensThePageWithFavoritesFirstAndThenByName() {
        val id = collection("Order church")
        card("Order Bob", id)
        card("order amy", id)
        card("Order Zed", id, favorite = true)
        show()

        openPage(id)

        compose.onNodeWithText("Order church").assertIsDisplayed()
        val tops = listOf("Order Zed, Favorite", "order amy", "Order Bob")
            .map { bounds(card("$it, No prayers yet")).top }
        assertEquals(tops.sorted(), tops)
        compose.onNodeWithContentDescription(NAVIGATE_UP).assertHasClickAction()
        compose.onNodeWithContentDescription(MORE).assertHasClickAction()
        compose.onNodeWithContentDescription(NEW_CARD).assertHasClickAction()
    }

    @Test
    fun aCardReadsItsNameCountAndFirstTwoPrayers() {
        val id = collection("Count church")
        val sarah = card("Count Sarah", id)
        listOf("Count Rest", "Count Healing", "Count Wisdom").forEach { prayer(sarah, it) }
        show()

        openPage(id)

        compose.onNode(card("Count Sarah, 3 active prayers, Count Healing, Count Rest")).assertHasClickAction()
    }

    @Test
    fun aCardWithNoActivePrayerSaysWhichKindOfEmptyItIs() {
        val id = collection("Empty line church")
        card("Never prayed", id)
        val answered = card("All answered", id)
        PrayerStore(database).markAnswered(prayer(answered, "Answered thanks"), now = now)
        show()

        openPage(id)

        compose.onNode(card("All answered, No active prayers")).assertIsDisplayed()
        compose.onNode(card("Never prayed, No prayers yet")).assertIsDisplayed()
    }

    @Test
    fun aMaskedCardOpensNothing() {
        val id = collection("Masked church")
        val secret = card("Masked secret", id, mode = CardProtectionMode.LockedVisible)
        prayer(secret, "Masked prayer")
        show()
        openPage(id)

        compose.onNode(card(LOCKED))
            .assertHasNoClickAction()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
            .performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Masked church").assertIsDisplayed()
        compose.onNodeWithText("Card page $secret").assertDoesNotExist()
        compose.onNodeWithText("Masked secret").assertDoesNotExist()
    }

    @Test
    fun aCollectionThatHoldsOnlyHiddenCardsReadsNoCards() {
        val id = collection("Hidden card church")
        card("Out of sight", id, mode = CardProtectionMode.Hidden)
        show()

        openPage(id)

        compose.waitUntilAtLeastOneExists(hasText(NO_CARDS), TIMEOUT)
        compose.onNodeWithContentDescription(NEW_CARD).assertIsDisplayed()
    }

    @Test
    fun aTapOpensTheCardAndBackReturnsToTheSamePlace() {
        val id = collection("Scroll church")
        val ids = manyCards(id)
        show()
        openPage(id)
        scrollTo(numbered(20))
        val before = bounds(numbered(20))

        compose.onNode(numbered(20)).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Card page ${ids[20]}"), TIMEOUT)
        back()

        compose.waitUntilAtLeastOneExists(numbered(20), TIMEOUT)
        assertEquals(before, bounds(numbered(20)))
    }

    @Test
    fun theLastCardScrollsClearOfTheFloatingButton() {
        val id = collection("Clear church")
        manyCards(id)
        show()
        openPage(id)

        scrollTo(numbered(29))
        compose.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()

        val last = bounds(numbered(29))
        val button = compose.onNodeWithContentDescription(NEW_CARD).getUnclippedBoundsInRoot()
        assertTrue("$last reaches under $button", last.bottom <= button.top)
    }

    @Test
    fun newCardOpensTheEditorForAPersonsCollection() {
        val id = collection("New card church")
        show()
        openPage(id)

        compose.onNodeWithContentDescription(NEW_CARD).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Card editor null $id"), TIMEOUT)
    }

    @Test
    fun newCardOpensTheEditorForLooseCards() {
        card("Loose neighbor", LOOSE_CARDS_ID)
        show()
        openPage(LOOSE_CARDS_ID)

        compose.onNodeWithText("Loose Cards").assertIsDisplayed()
        assertMenuOffersSelectCardsAlone(enabled = true)
        compose.onNodeWithContentDescription(NEW_CARD).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Card editor null $LOOSE_CARDS_ID"), TIMEOUT)
    }

    @Test
    fun theSystemAndArchivedPagesOfferSelectCardsAlone() {
        val system = CollectionStore(database).collections().single { it.systemKey == "system" }.id
        val archived = checkNotNull(SchemaUpkeep.archivedBoxId(database))
        show()

        for ((id, name) in listOf(system to "System", archived to "Archived")) {
            openPage(id)

            compose.waitUntilAtLeastOneExists(hasText(name), TIMEOUT)
            // A new database has no card in either, so there is nothing to select.
            assertMenuOffersSelectCardsAlone(enabled = false)
            compose.onNodeWithContentDescription(NEW_CARD).assertIsDisplayed()
            compose.runOnIdle { navigator.goBack() }
            compose.waitUntilDoesNotExist(hasText(name), TIMEOUT)
        }
    }

    @Test
    fun backAndATapOutsideCloseTheMenu() {
        val id = collection("Menu church")
        show()
        openPage(id)

        listOf<() -> Unit>({ back() }, { compose.tapOutside() }).forEach { leave ->
            openMenu()
            leave()
            compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
            compose.onNodeWithText("Menu church").assertIsDisplayed()
        }

        assertNotNull(stored("Menu church"))
    }

    @Test
    fun aNewNameShowsAfterTheEditorCloses() {
        val id = collection("Old name church")
        show()
        openPage(id)
        openMenu()

        compose.onNodeWithText(EDIT).performClick()
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), TIMEOUT)
        compose.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("New name church")) }
        compose.onNodeWithText("Save").performClick()

        compose.waitUntilDoesNotExist(hasSetTextAction(), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("New name church"), TIMEOUT)
    }

    @Test
    fun aDeleteInTheEditorReturnsToCollections() {
        val id = collection("Editor delete church")
        show()
        openPage(id)
        openMenu()
        compose.onNodeWithText(EDIT).performClick()
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), TIMEOUT)

        compose.onNodeWithText("Delete Collection").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(UNASSIGN), TIMEOUT)
        compose.onNodeWithText(UNASSIGN).performClick()

        compose.waitUntilAtLeastOneExists(hasText(COLLECTIONS), TIMEOUT)
        compose.onNodeWithContentDescription(NEW_CARD).assertDoesNotExist()
    }

    @Test
    fun aDeleteFromAnotherDestinationReturnsToCollections() {
        val id = collection("Elsewhere church")
        show()
        openPage(id)

        compose.runOnIdle { navigator.select(AppTab.Home) }
        compose.waitForIdle()
        CollectionStore(database).delete(id, CollectionDeleteOption.UnassignCards, ownerVerified = false)
        compose.runOnIdle { navigator.select(AppTab.Cards) }

        compose.waitUntilAtLeastOneExists(hasText(COLLECTIONS), TIMEOUT)
        compose.onNodeWithContentDescription(NEW_CARD).assertDoesNotExist()
    }

    @Test
    fun aCollectionThatIsHiddenElsewhereReturnsToCollectionsUnnamed() {
        val id = collection("Soon hidden church")
        show()
        openPage(id)

        compose.runOnIdle { navigator.select(AppTab.Home) }
        compose.waitForIdle()
        CollectionStore(database).setProtection(id, true, CardProtectionMode.Hidden, now, ownerVerified = false)
        compose.runOnIdle { navigator.select(AppTab.Cards) }

        compose.waitUntilAtLeastOneExists(hasText(COLLECTIONS), TIMEOUT)
        compose.onNodeWithText("Soon hidden church").assertDoesNotExist()
    }

    @Test
    fun unassignCardsDeletesTheCollectionAndReturns() {
        val id = collection("Unassign church")
        val card = card("Unassign Sarah", id)
        show()
        openPage(id)

        askToDelete()
        compose.onNodeWithText("Delete “Unassign church”?").assertIsDisplayed()
        compose.onNodeWithText(UNASSIGN).performClick()

        compose.waitUntilAtLeastOneExists(hasText(DELETED), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(COLLECTIONS), TIMEOUT)
        assertNull(stored("Unassign church"))
        assertEquals(LOOSE_CARDS_ID, storedCard(card)?.boxId)
    }

    @Test
    fun deleteAllDeletesTheCollectionWithItsCardsAndReturns() {
        val id = collection("Delete all church")
        val card = card("Delete all Sarah", id)
        show()
        openPage(id)

        askToDelete()
        compose.onNodeWithText(DELETE_ALL).performClick()

        compose.waitUntilAtLeastOneExists(hasText(DELETED), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(COLLECTIONS), TIMEOUT)
        assertNull(stored("Delete all church"))
        assertNull(storedCard(card))
    }

    @Test
    fun cancelBackAndATapOutsideTheQuestionWriteNothing() {
        val id = collection("Kept church")
        val card = card("Kept Sarah", id)
        show()
        openPage(id)

        listOf<() -> Unit>(
            { compose.onNodeWithText("Cancel").performClick() },
            { back() },
            { compose.tapOutside() },
        ).forEach { leave ->
            askToDelete()
            leave()
            compose.waitUntilDoesNotExist(hasText(UNASSIGN), TIMEOUT)
            compose.onNodeWithText("Kept church").assertIsDisplayed()
        }

        assertNotNull(stored("Kept church"))
        assertEquals(id, storedCard(card)?.boxId)
        compose.onNodeWithText(DELETED).assertDoesNotExist()
    }

    @Test
    fun aRefusedDeleteKeepsThePageAndTheCollection() {
        val id = collection("Refused church")
        card("Refused secret", id, mode = CardProtectionMode.LockedVisible)
        show()
        openPage(id)

        askToDelete()
        compose.onNodeWithText(DELETE_ALL).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Couldn't Delete"), TIMEOUT)
        compose.onNodeWithText("OK").performClick()
        compose.waitUntilDoesNotExist(hasText("Couldn't Delete"), TIMEOUT)
        compose.onNodeWithText("Refused church").assertIsDisplayed()
        compose.onNodeWithText(DELETED).assertDoesNotExist()
        assertNotNull(stored("Refused church"))
    }

    @Test
    fun theScrollPositionSurvivesASwitchOfDestination() {
        val id = collection("Switch church")
        manyCards(id)
        show()
        openPage(id)
        scrollTo(numbered(20))
        val before = bounds(numbered(20))

        compose.runOnIdle { navigator.select(AppTab.Home) }
        compose.waitForIdle()
        compose.runOnIdle { navigator.select(AppTab.Cards) }

        compose.waitUntilAtLeastOneExists(numbered(20), TIMEOUT)
        assertEquals(before, bounds(numbered(20)))
    }

    @Test
    fun theScrollPositionAndTheDeleteQuestionSurviveRecreation() {
        val id = collection("Recreate church")
        manyCards(id)
        show()
        openPage(id)
        scrollTo(numbered(20))
        val before = bounds(numbered(20))
        askToDelete()

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText(UNASSIGN), TIMEOUT)
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntilDoesNotExist(hasText(UNASSIGN), TIMEOUT)
        compose.waitUntilAtLeastOneExists(numbered(20), TIMEOUT)
        assertEquals(before, bounds(numbered(20)))
        assertNotNull(stored("Recreate church"))
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryControlCanBeReached() {
        val id = collection("Largest church of friends who keep praying")
        card("Largest card with a name long enough to wrap", id)
        show()

        openPage(id)

        assertEquals(2f, compose.activity.resources.configuration.fontScale)
        compose.assertOnScreen(compose.onNodeWithContentDescription(NAVIGATE_UP))
        compose.assertOnScreen(compose.onNodeWithContentDescription(MORE))
        compose.assertOnScreen(compose.onNodeWithContentDescription(NEW_CARD))
        scrollTo(card("Largest card with a name long enough to wrap, No prayers yet"))
        openMenu()
        compose.assertOnScreen(compose.onNodeWithText(EDIT))
        compose.assertOnScreen(compose.onNodeWithText(DELETE))
    }

    @Test
    fun loadingShowsASpinnerWithNewCard() {
        showContent(CollectionCardsState(name = "Loading church"))

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNodeWithText("Loading church").assertIsDisplayed()
        compose.onNodeWithContentDescription(NEW_CARD).assertIsDisplayed()
        compose.onNodeWithText(NO_CARDS).assertDoesNotExist()
    }

    @Test
    fun anEmptyCollectionReadsNoCardsWithNewCard() {
        showContent(CollectionCardsState(name = "Bare church", cards = emptyList()))

        compose.onNodeWithText(NO_CARDS).assertIsDisplayed()
        compose.onNodeWithContentDescription(NEW_CARD).assertIsDisplayed()
    }

    @Test
    fun aFailedReadOffersRetryWithNewCard() {
        var retries = 0
        showContent(CollectionCardsState(name = "Failed church", hasFailed = true), onRetry = { retries++ })

        compose.onNodeWithText("Can't Load Prayer Cards").assertIsDisplayed()
        compose.onNodeWithContentDescription(NEW_CARD).assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()

        assertEquals(1, retries)
    }

    @Test
    fun theTitleTakesASecondLineAtLargeText() {
        val name = "A collection with a name long enough to need more than two lines of the bar"
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
                Content(CollectionCardsState(name = name, cards = emptyList()))
            }
        }

        assertEquals(2, layout(name).lineCount)
    }

    @Test
    fun theCountSitsAtTheEndOfTheNamesLine() {
        showFace(face("Count at end", count = 3), fontScale = 1f)

        val name = compose.onNodeWithText("Count at end").getUnclippedBoundsInRoot()
        val count = compose.onNodeWithText("3").getUnclippedBoundsInRoot()
        assertTrue("$count is not after $name", count.left >= name.right)
        assertTrue("$count is not on the line of $name", count.top < name.bottom && count.bottom > name.top)
    }

    @Test
    fun theCountMovesUnderTheNameWithItsUnitAtLargeText() {
        showFace(face("Count under", count = 3), fontScale = 2f)

        val name = compose.onNodeWithText("Count under").getUnclippedBoundsInRoot()
        val count = compose.onNodeWithText("3 prayers").getUnclippedBoundsInRoot()
        assertTrue("$count is not under $name", count.top >= name.bottom)
        compose.onNodeWithText("3").assertDoesNotExist()
    }

    @Test
    fun oneActivePrayerIsCountedInTheSingularAtLargeText() {
        showFace(face("Count one", count = 1), fontScale = 2f)

        compose.onNodeWithText("1 prayer").assertIsDisplayed()
    }

    @Test
    fun aCardDrawsItsEmptyLineAndACountOfZero() {
        val note = CollectionCardContent.Line("No prayers yet", isSecondary = true)
        showFace(face("Nothing yet", count = 0, lines = listOf(note)), fontScale = 1f)

        compose.onNodeWithText("0").assertIsDisplayed()
        compose.onNodeWithText("No prayers yet").assertIsDisplayed()
    }

    @Test
    fun longNamesAndPrayersWrapInFull() {
        val name = "A card with a name long enough to wrap onto a second line of a phone"
        val prayer = "New members to feel welcome, and time to get to know each other"
        val line = CollectionCardContent.Line(prayer)
        showFace(face(name, count = 1, lines = listOf(line)), fontScale = 2f)

        for (text in listOf(name, prayer)) {
            val layout = layout(text)
            assertTrue("$text does not wrap", layout.lineCount > 1)
            assertFalse("$text is cut off", layout.hasVisualOverflow)
        }
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    private fun showContent(state: CollectionCardsState, onRetry: () -> Unit = {}) =
        compose.setContent { Content(state, onRetry) }

    @Composable
    private fun Content(state: CollectionCardsState, onRetry: () -> Unit = {}) {
        PracticingPrayerTheme {
            CollectionCardsContent(
                state = state,
                onNavigateUp = {},
                onCardClick = {},
                onNewCard = {},
                onEditCollection = {},
                onDeleteCollection = {},
                onRetry = onRetry,
            )
        }
    }

    private fun showFace(content: CollectionCardContent, fontScale: Float) = compose.setContent {
        DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
            PracticingPrayerTheme { CollectionCardFace(content) }
        }
    }

    private fun face(name: String, count: Int, lines: List<CollectionCardContent.Line> = emptyList()) =
        CollectionCardContent(
            isLocked = false,
            name = name,
            isFavorite = false,
            count = count,
            lines = lines,
            voiceOverLabel = name,
        )

    private fun layout(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun openPage(id: Long) {
        compose.runOnIdle {
            if (navigator.tab != AppTab.Cards) navigator.select(AppTab.Cards)
            navigator.open(CardsRoute.Collection(id))
        }
        compose.waitUntilAtLeastOneExists(hasContentDescription(NAVIGATE_UP), TIMEOUT)
        compose.waitUntilDoesNotExist(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate), TIMEOUT)
    }

    private fun card(label: String): SemanticsMatcher = hasContentDescription(label)

    private fun numbered(index: Int) = card("Numbered %02d, No prayers yet".format(index))

    private fun bounds(card: SemanticsMatcher) = compose.onNode(card).getUnclippedBoundsInRoot()

    private fun scrollTo(card: SemanticsMatcher) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(card)
        compose.waitForIdle()
    }

    private fun openMenu() {
        compose.onNodeWithContentDescription(MORE).performClick()
        compose.waitUntilAtLeastOneExists(hasText(EDIT), TIMEOUT)
    }

    private fun assertMenuOffersSelectCardsAlone(enabled: Boolean) {
        compose.onNodeWithContentDescription(MORE).performClick()
        compose.waitUntilAtLeastOneExists(hasText(SELECT), TIMEOUT)
        val select = compose.onNodeWithText(SELECT)
        if (enabled) select.assertIsEnabled() else select.assertIsNotEnabled()
        compose.onNodeWithText(EDIT).assertDoesNotExist()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
        back()
        compose.waitUntilDoesNotExist(hasText(SELECT), TIMEOUT)
    }

    private fun askToDelete() {
        openMenu()
        compose.onNodeWithText(DELETE).performClick()
        compose.waitUntilAtLeastOneExists(hasText(UNASSIGN), TIMEOUT)
    }

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT)
        compose.pressSystemBack()
    }

    private fun collection(name: String): Long = CollectionStore(database).create(name, now).id

    private fun card(
        title: String,
        boxId: Long,
        favorite: Boolean = false,
        mode: CardProtectionMode = CardProtectionMode.Unprotected,
    ): Long {
        val cards = CardMutations(database, preferences)
        val id = cards.create(CardDraft(title, boxId, mode), now).id
        if (favorite) cards.setFavorite(id, true, now)
        return id
    }

    private fun manyCards(boxId: Long): List<Long> = List(30) { card("Numbered %02d".format(it), boxId) }

    private fun prayer(cardId: Long, title: String): Long =
        PrayerStore(database).create(PrayerDraft(cardId, title), now)

    private fun stored(name: String): CardBoxRecord? =
        CollectionStore(database).collections().firstOrNull { it.name == name }

    private fun storedCard(id: Long): PrayerCardRecord? = database.read { PrayerCardRecord.fetch(it, id) }

    private companion object {
        const val HOME = "Collection page test home"
        const val COLLECTIONS = "Collection page test collections"
        const val NAVIGATE_UP = "Navigate up"
        const val MORE = "More options"
        const val NEW_CARD = "New Card"
        const val NO_CARDS = "No Cards"
        const val LOCKED = "Protected, locked"
        const val SELECT = "Select Cards"
        const val EDIT = "Edit Collection"
        const val DELETE = "Delete Collection…"
        const val UNASSIGN = "Unassign Cards"
        const val DELETE_ALL = "Delete All Cards & Prayers"
        const val DELETED = "Collection deleted"
        const val TIMEOUT = 10_000L
    }
}

private class CardsPageSettings : KeyValueStore {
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

private object CardsPageNoReminders : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}
