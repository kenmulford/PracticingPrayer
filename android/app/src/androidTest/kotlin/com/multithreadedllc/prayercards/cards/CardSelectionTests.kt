package com.multithreadedllc.prayercards.cards

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.CardsRoute
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderRequest
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlin.math.abs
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

/**
 * Selecting cards on the page of a collection, opened from Home by its key. Each test has a database of
 * its own, with collections, cards and prayers named for it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CardSelectionTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(SelectionSettings())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private lateinit var services: AppServices
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("CardSelectionTests-${testName.methodName}")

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
                        collectionCardsEntry(services, current)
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
            reminderCenter = { SelectionNoReminders },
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
    fun aLongPressStartsSelectionWithThatCardAndIsOfferedAsSelectCards() {
        val id = collection("Press church")
        card("Press Sarah", id)
        card("Press David", id)
        show()
        openPage(id)

        compose.onNode(plain("Press Sarah")).assert(longPressIs(SELECT))
        longPress(plain("Press Sarah"))

        compose.onNodeWithText("1 Selected").assertIsDisplayed()
        compose.onNode(plain("Press Sarah")).assertIsSelected()
        compose.onNode(plain("Press David")).assertIsNotSelected()
        listOf(CLOSE, MOVE_TO, ARCHIVE, DELETE, MORE).forEach {
            compose.onNodeWithContentDescription(it).assertIsEnabled()
        }
        compose.onNodeWithContentDescription(NEW_CARD).assertDoesNotExist()
        compose.onNodeWithTag("navigation-bar").assertIsDisplayed()
    }

    @Test
    fun selectCardsInMoreStartsSelectionWithNoCard() {
        val id = collection("Menu pick church")
        card("Menu pick Sarah", id)
        show()
        openPage(id)

        openMenu()
        val tops = listOf(SELECT, "Edit Collection", "Delete Collection…")
            .map { compose.onNodeWithText(it).getUnclippedBoundsInRoot().top }
        assertEquals(tops.sorted(), tops)
        compose.onNodeWithText(SELECT).performClick()

        compose.waitUntilAtLeastOneExists(hasText(NONE), TIMEOUT)
        compose.onNodeWithContentDescription(CLOSE).assertIsEnabled()
        listOf(MOVE_TO, ARCHIVE, DELETE).forEach {
            compose.onNodeWithContentDescription(it).assertIsNotEnabled()
        }
        compose.onNode(plain("Menu pick Sarah")).assertIsNotSelected()
    }

    @Test
    fun looseCardsAreSelectedFromTheirMenu() {
        card("Loose pick", LOOSE_CARDS_ID)
        show()
        openPage(LOOSE_CARDS_ID)

        openMenu()
        compose.onNodeWithText("Edit Collection").assertDoesNotExist()
        compose.onNodeWithText(SELECT).performClick()
        compose.waitUntilAtLeastOneExists(hasText(NONE), TIMEOUT)
        compose.onNode(plain("Loose pick")).performClick()

        compose.onNodeWithText("1 Selected").assertIsDisplayed()
    }

    @Test
    fun aTapOrALongPressTogglesACardAndNeverOpensIt() {
        val id = collection("Toggle church")
        val sarah = card("Toggle Sarah", id)
        card("Toggle David", id)
        show()
        openPage(id)
        longPress(plain("Toggle Sarah"))

        compose.onNode(plain("Toggle David")).performClick()
        compose.onNodeWithText("2 Selected").assertIsDisplayed()
        compose.onNode(plain("Toggle Sarah")).performClick()
        longPress(plain("Toggle David"))

        compose.onNodeWithText(NONE).assertIsDisplayed()
        compose.onNodeWithContentDescription(CLOSE).assertIsDisplayed()
        longPress(plain("Toggle David"))
        compose.onNodeWithText("1 Selected").assertIsDisplayed()
        compose.onNodeWithText("Card page $sarah").assertDoesNotExist()
    }

    @Test
    fun closeAndSystemBackEndSelectionAndWriteNothing() {
        val id = collection("Leave church")
        val sarah = card("Leave Sarah", id)
        show()
        openPage(id)

        listOf<() -> Unit>(
            { compose.onNodeWithContentDescription(CLOSE).performClick() },
            { back() },
        ).forEach { leave ->
            longPress(plain("Leave Sarah"))
            leave()

            compose.waitUntilAtLeastOneExists(hasContentDescription(NEW_CARD), TIMEOUT)
            compose.onNodeWithText("Leave church").assertIsDisplayed()
            compose.onNode(plain("Leave Sarah"))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        }

        assertEquals(id, storedCard(sarah)?.boxId)
    }

    @Test
    fun aMoveTakesEverySelectedCardToTheChosenCollection() {
        val from = collection("Move from church")
        val family = collection("Move to family")
        val locked = collection("Move locked group")
        val hidden = collection("Move hidden group")
        protect(locked, CardProtectionMode.LockedVisible)
        protect(hidden, CardProtectionMode.Hidden)
        val cards = listOf(card("Move Sarah", from), card("Move David", from))
        show()
        openPage(from)
        select("Move Sarah", "Move David")

        openMoveTo()
        compose.onNodeWithText("Loose Cards").assertIsNotSelected()
        compose.onNodeWithText("Move to family").assertIsNotSelected()
        compose.onNodeWithContentDescription("Move locked group, locked").assertIsDisplayed()
        compose.onNodeWithText("Move hidden group").assertDoesNotExist()
        val tops = listOf("Loose Cards", "Move from church", "Move to family")
            .map { compose.onNodeWithText(it, useUnmergedTree = true) }
        assertTrue(
            tops.first().getUnclippedBoundsInRoot().top < tops.last().getUnclippedBoundsInRoot().top,
        )
        compose.onNodeWithText("Move to family").performClick()

        compose.waitUntilAtLeastOneExists(hasText("Moved 2 cards to Move to family"), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(NO_CARDS), TIMEOUT)
        compose.onNodeWithContentDescription(NEW_CARD).assertIsDisplayed()
        assertEquals(listOf(family, family), cards.map { storedCard(it)?.boxId })
    }

    @Test
    fun oneCardMovedToLooseCardsSaysSo() {
        val id = collection("Loosen church")
        val sarah = card("Loosen Sarah", id)
        show()
        openPage(id)
        select("Loosen Sarah")

        openMoveTo()
        compose.onNodeWithText("Loose Cards").performClick()

        compose.waitUntilAtLeastOneExists(hasText("Moved 1 card to Loose Cards"), TIMEOUT)
        assertEquals(LOOSE_CARDS_ID, storedCard(sarah)?.boxId)
    }

    @Test
    fun closingTheSheetKeepsTheSelectionAndWritesNothing() {
        val id = collection("Sheet church")
        val sarah = card("Sheet Sarah", id)
        show()
        openPage(id)
        select("Sheet Sarah")

        openMoveTo()
        back()

        compose.waitUntilDoesNotExist(hasText("Loose Cards"), TIMEOUT)
        compose.onNodeWithText("1 Selected").assertIsDisplayed()
        compose.onNode(plain("Sheet Sarah")).assertIsSelected()
        assertEquals(id, storedCard(sarah)?.boxId)
    }

    @Test
    fun anArchiveAsksNothingAndMovesTheCardsToArchived() {
        val id = collection("Archive church")
        val cards = listOf(card("Archive Sarah", id), card("Archive David", id))
        val archived = checkNotNull(SchemaUpkeep.archivedBoxId(database))
        show()
        openPage(id)
        select("Archive Sarah", "Archive David")

        compose.onNodeWithContentDescription(ARCHIVE).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Archived 2 cards"), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(NO_CARDS), TIMEOUT)
        assertEquals(listOf(archived, archived), cards.map { storedCard(it)?.boxId })
    }

    @Test
    fun archiveInArchivedWritesNothingAndSaysTheSame() {
        val sarah = card("Again Sarah", LOOSE_CARDS_ID)
        CardMutations(database, preferences).archive(sarah, now, ownerVerified = false)
        val stored = storedCard(sarah)
        show()
        openPage(checkNotNull(SchemaUpkeep.archivedBoxId(database)))
        openMenu()
        compose.onNodeWithText(SELECT).performClick()
        compose.waitUntilAtLeastOneExists(hasText(NONE), TIMEOUT)
        compose.onNode(plain("Again Sarah")).performClick()

        compose.onNodeWithContentDescription(ARCHIVE).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Archived 1 card"), TIMEOUT)
        compose.onNode(plain("Again Sarah")).assertIsDisplayed()
        assertEquals(stored, storedCard(sarah))
    }

    @Test
    fun cancelBackAndATapOutsideTheDeleteQuestionKeepTheSelection() {
        val id = collection("Spared church")
        val sarah = card("Spared Sarah", id)
        show()
        openPage(id)
        select("Spared Sarah")

        listOf<() -> Unit>(
            { compose.onNodeWithText("Cancel").performClick() },
            { back() },
            { compose.tapOutside() },
        ).forEach { leave ->
            askToDelete("Delete 1 Card?")
            leave()
            compose.waitUntilDoesNotExist(hasText(DELETE_CARDS), TIMEOUT)
            compose.onNodeWithText("1 Selected").assertIsDisplayed()
            compose.onNode(plain("Spared Sarah")).assertIsSelected()
        }

        assertNotNull(storedCard(sarah))
    }

    @Test
    fun deleteCardsDeletesThemWithTheirPrayers() {
        val id = collection("Delete pick church")
        val sarah = card("Delete pick Sarah", id)
        val david = card("Delete pick David", id)
        prayer(sarah, "Delete pick healing")
        prayer(david, "Delete pick wisdom")
        show()
        openPage(id)
        longPress(card("Delete pick Sarah, 1 active prayer, Delete pick healing"))
        compose.onNode(card("Delete pick David, 1 active prayer, Delete pick wisdom")).performClick()

        askToDelete("Delete 2 Cards?")
        compose.onNodeWithText("This also deletes their 2 active prayers.").assertIsDisplayed()
        compose.onNodeWithText(DELETE_CARDS).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Deleted 2 cards"), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(NO_CARDS), TIMEOUT)
        assertNull(storedCard(sarah))
        assertNull(storedCard(david))
        assertEquals(0, PrayerStore(database).prayers(sarah).size)
    }

    @Test
    fun aCardWithNoActivePrayerIsAskedAboutWithNoMessage() {
        val id = collection("Bare delete church")
        val sarah = card("Bare delete Sarah", id)
        show()
        openPage(id)
        select("Bare delete Sarah")

        askToDelete("Delete 1 Card?")
        compose.onNodeWithText("This also deletes", substring = true).assertDoesNotExist()
        compose.onNodeWithText(DELETE_CARDS).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Deleted 1 card"), TIMEOUT)
        assertNull(storedCard(sarah))
    }

    @Test
    fun theSelectionAndTheDeleteQuestionSurviveRecreation() {
        val id = collection("Turn church")
        val sarah = card("Turn Sarah", id)
        card("Turn David", id)
        show()
        openPage(id)
        select("Turn Sarah")
        askToDelete("Delete 1 Card?")

        recreate()

        compose.waitUntilAtLeastOneExists(hasText(DELETE_CARDS), TIMEOUT)
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntilDoesNotExist(hasText(DELETE_CARDS), TIMEOUT)
        compose.onNodeWithText("1 Selected").assertIsDisplayed()
        compose.onNode(plain("Turn Sarah")).assertIsSelected()
        compose.onNode(plain("Turn David")).assertIsNotSelected()
        assertNotNull(storedCard(sarah))
    }

    @Test
    fun anOpenMoveToSheetSurvivesRecreation() {
        val id = collection("Turn sheet church")
        card("Turn sheet Sarah", id)
        show()
        openPage(id)
        select("Turn sheet Sarah")
        openMoveTo()

        recreate()

        compose.waitUntilAtLeastOneExists(hasText("Loose Cards"), TIMEOUT)
        back()
        compose.waitUntilDoesNotExist(hasText("Loose Cards"), TIMEOUT)
        compose.onNodeWithText("1 Selected").assertIsDisplayed()
    }

    @Test
    fun theListKeepsItsPlaceEnteringAndLeavingSelection() {
        val id = collection("Place church")
        repeat(30) { card("Place %02d".format(it), id) }
        show()
        openPage(id)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(plain("Place 29"))
        compose.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()
        val before = bounds(plain("Place 29"))

        longPress(plain("Place 29"))
        assertEquals(before, bounds(plain("Place 29")))
        compose.onNodeWithContentDescription(CLOSE).performClick()
        compose.waitForIdle()

        assertEquals(before, bounds(plain("Place 29")))
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeTheBarAndTheQuestionCanBeReached() {
        val id = collection("Largest pick church of friends who keep praying")
        val sarah = card("Largest pick", id)
        prayer(sarah, "Largest pick prayer")
        show()
        openPage(id)

        assertEquals(2f, compose.activity.resources.configuration.fontScale)
        longPress(card("Largest pick, 1 active prayer, Largest pick prayer"))

        assertEquals(1, layout("1 Selected").lineCount)
        listOf(CLOSE, MOVE_TO, ARCHIVE, DELETE, MORE).forEach {
            compose.assertOnScreen(compose.onNodeWithContentDescription(it))
        }
        askToDelete("Delete 1 Card?")
        compose.assertOnScreen(compose.onNodeWithText("Cancel"))
        compose.assertOnScreen(compose.onNodeWithText(DELETE_CARDS))
    }

    @Test
    fun selectCardsIsDisabledWithNoCardToSelect() {
        var state by mutableStateOf(CollectionCardsState(name = "Nothing to pick"))
        compose.setContent { Content(state) }

        listOf(
            state,
            state.copy(cards = listOf(item(1, "Stale")), hasFailed = true),
            state.copy(cards = emptyList()),
            state.copy(cards = listOf(item(1, "Secret", isMasked = true))),
        ).forEach { shown ->
            compose.runOnIdle { state = shown }
            openMenu()
            compose.onNodeWithText(SELECT).assertIsNotEnabled()
            back()
            compose.waitUntilDoesNotExist(hasText(SELECT), TIMEOUT)
        }

        compose.runOnIdle { state = state.copy(cards = listOf(item(1, "Open"))) }
        openMenu()
        compose.onNodeWithText(SELECT).assertIsEnabled()
    }

    @Test
    fun theQuickAddCardMovesButIsNeverArchivedOrDeleted() {
        val cards = listOf(item(1, "Sarah"), item(9, "Quick Add", isSystem = true))
        var selection by mutableStateOf(CardSelectionState(true, setOf(9), cards))
        compose.setContent { Content(CollectionCardsState(isLooseCards = true, cards = cards), selection) }

        compose.onNodeWithContentDescription(MOVE_TO).assertIsEnabled()
        compose.onNodeWithContentDescription(ARCHIVE).assertIsNotEnabled()
        compose.onNodeWithContentDescription(DELETE).assertIsNotEnabled()
        compose.onNodeWithText("1 Selected").assertIsDisplayed()

        compose.runOnIdle { selection = selection.copy(selectedIds = setOf(1, 9), isAskingToDelete = true) }

        compose.waitUntilAtLeastOneExists(hasText("Delete 1 Card?"), TIMEOUT)
    }

    @Test
    fun aMaskedCardCannotBeSelected() {
        val cards = listOf(item(1, "Secret", isMasked = true), item(2, "Sarah"))
        val toggled = mutableListOf<Long>()
        compose.setContent {
            Content(
                CollectionCardsState(name = "Masked pick", cards = cards),
                CardSelectionState(true, emptySet(), cards),
                CardSelectionActions(onToggle = { toggled += it }),
            )
        }

        compose.onNode(card(LOCKED))
            .assertHasNoClickAction()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        compose.onNode(card(LOCKED)).performClick()
        longPress(card(LOCKED))

        compose.runOnIdle { assertEquals(emptyList<Long>(), toggled) }
        compose.onNodeWithText(NONE).assertIsDisplayed()
    }

    @Test
    fun aSelectedCardHasAnAccentOutline() {
        val cards = listOf(item(1, "Outlined"), item(2, "Plain"))
        compose.setContent {
            Content(
                CollectionCardsState(name = "Outline", cards = cards),
                CardSelectionState(true, setOf(1), cards),
            )
        }

        assertTrue(isAccentAtTheEdge(plain("Outlined")))
        assertTrue(!isAccentAtTheEdge(plain("Plain")))
    }

    @Test
    fun theFailureDialogShowsTheMessageWhenThereIsOne() {
        val cards = listOf(item(1, "Sarah"))
        var selection by mutableStateOf(
            CardSelectionState(true, setOf(1), cards, failure = ChangeFailure("The owner must be verified")),
        )
        var shown = 0
        compose.setContent {
            Content(
                CollectionCardsState(name = "Failure", cards = cards),
                selection,
                CardSelectionActions(onFailureShown = { shown++ }),
            )
        }

        compose.onNodeWithText(FAILURE_TITLE).assertIsDisplayed()
        compose.onNodeWithText("The owner must be verified").assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()
        compose.runOnIdle { assertEquals(1, shown) }

        compose.runOnIdle { selection = selection.copy(failure = ChangeFailure(null)) }
        compose.onNodeWithText(FAILURE_TITLE).assertIsDisplayed()
        compose.onNodeWithText("The owner must be verified").assertDoesNotExist()
        compose.onNodeWithText("OK").assertIsDisplayed()
    }

    @Test
    fun whileAnActionRunsTheBarIsDisabled() {
        val cards = listOf(item(1, "Sarah"))
        compose.setContent {
            Content(
                CollectionCardsState(name = "Busy", cards = cards),
                CardSelectionState(true, setOf(1), cards, isWorking = true),
            )
        }

        listOf(CLOSE, MOVE_TO, ARCHIVE, DELETE).forEach {
            compose.onNodeWithContentDescription(it).assertIsNotEnabled()
        }
    }

    @Test
    fun aFailedReadWhileSelectingOffersRetryAndDisablesTheActions() {
        var retries = 0
        compose.setContent {
            Content(
                CollectionCardsState(name = "Failed pick", cards = listOf(item(1, "Sarah")), hasFailed = true),
                CardSelectionState(true, setOf(1)),
                onRetry = { retries++ },
            )
        }

        compose.onNodeWithText("Can't Load Prayer Cards").assertIsDisplayed()
        compose.onNodeWithText("1 Selected").assertIsDisplayed()
        listOf(MOVE_TO, ARCHIVE, DELETE).forEach {
            compose.onNodeWithContentDescription(it).assertIsNotEnabled()
        }
        compose.onNodeWithContentDescription(CLOSE).assertIsEnabled()
        compose.onNodeWithText("Retry").performClick()

        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Composable
    private fun Content(
        state: CollectionCardsState,
        selection: CardSelectionState = CardSelectionState(),
        actions: CardSelectionActions = CardSelectionActions(),
        onRetry: () -> Unit = {},
    ) {
        PracticingPrayerTheme(darkTheme = false) {
            CollectionCardsContent(
                state = state,
                onNavigateUp = {},
                onCardClick = {},
                onNewCard = {},
                onEditCollection = {},
                onDeleteCollection = {},
                onRetry = onRetry,
                selection = selection,
                selectionActions = actions,
            )
        }
    }

    private fun item(id: Long, title: String, isSystem: Boolean = false, isMasked: Boolean = false) = CardListItem(
        card = PrayerCardRecord(
            id = id,
            title = title,
            canNotify = false,
            prayerFrequency = PrayerFrequency.Weekly,
            isAnswered = false,
            isFavorite = false,
            isSystem = isSystem,
            isImported = false,
            protectionMode = null,
            boxId = null,
            preArchiveBoxId = null,
            systemKey = null,
            createdAtTicks = 0,
            updatedAtTicks = 0,
        ),
        activePrayerCount = 0.takeUnless { isMasked },
        previewTitles = emptyList(),
        hasAnsweredPrayers = false.takeUnless { isMasked },
        isMasked = isMasked,
    )

    /** A pixel 2 dp inside the start edge, halfway down, which only the outline reaches. */
    private fun isAccentAtTheEdge(card: SemanticsMatcher): Boolean {
        val pixels = compose.onNode(card).captureToImage().toPixelMap()
        val pixel = pixels[(2 * compose.activity.resources.displayMetrics.density).toInt(), pixels.height / 2]
        return listOf(pixel.red - ACCENT.red, pixel.green - ACCENT.green, pixel.blue - ACCENT.blue)
            .all { abs(it) <= 2f / 255f }
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        show()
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

    private fun plain(title: String) = card("$title, No prayers yet")

    private fun bounds(card: SemanticsMatcher) = compose.onNode(card).getUnclippedBoundsInRoot()

    private fun longPress(card: SemanticsMatcher) {
        compose.onNode(card).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun longPressIs(label: String) = SemanticsMatcher("long press is $label") {
        it.config.getOrNull(SemanticsActions.OnLongClick)?.label == label
    }

    /** Starts selection on the first of [titles] and taps the rest. */
    private fun select(vararg titles: String) {
        longPress(plain(titles.first()))
        titles.drop(1).forEach { compose.onNode(plain(it)).performClick() }
        compose.waitForIdle()
    }

    private fun openMenu() {
        compose.onNodeWithContentDescription(MORE).performClick()
        compose.waitUntilAtLeastOneExists(hasText(SELECT), TIMEOUT)
    }

    private fun openMoveTo() {
        compose.onNodeWithContentDescription(MOVE_TO).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Loose Cards"), TIMEOUT)
    }

    private fun askToDelete(title: String) {
        compose.onNodeWithContentDescription(DELETE).performClick()
        compose.waitUntilAtLeastOneExists(hasText(title), TIMEOUT)
    }

    private fun layout(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT)
        compose.pressSystemBack()
    }

    private fun collection(name: String): Long = CollectionStore(database).create(name, now).id

    private fun protect(id: Long, mode: CardProtectionMode) =
        CollectionStore(database).setProtection(id, true, mode, now, ownerVerified = false)

    private fun card(title: String, boxId: Long): Long =
        CardMutations(database, preferences).create(CardDraft(title, boxId), now).id

    private fun prayer(cardId: Long, title: String): Long =
        PrayerStore(database).create(PrayerDraft(cardId, title), now)

    private fun storedCard(id: Long): PrayerCardRecord? = database.read { PrayerCardRecord.fetch(it, id) }

    private companion object {
        const val HOME = "Card selection test home"
        const val COLLECTIONS = "Card selection test collections"
        const val NAVIGATE_UP = "Navigate up"
        const val MORE = "More options"
        const val NEW_CARD = "New Card"
        const val NO_CARDS = "No Cards"
        const val LOCKED = "Protected, locked"
        const val SELECT = "Select Cards"
        const val NONE = "None Selected"
        const val CLOSE = "Close"
        const val MOVE_TO = "Move To"
        const val ARCHIVE = "Archive"
        const val DELETE = "Delete"
        const val DELETE_CARDS = "Delete Cards"
        const val FAILURE_TITLE = "Couldn't Update Cards"
        const val TIMEOUT = 10_000L
        val ACCENT = Color(0xFF5A6E4B)
    }
}

internal class SelectionSettings : KeyValueStore {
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

internal object SelectionNoReminders : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}
