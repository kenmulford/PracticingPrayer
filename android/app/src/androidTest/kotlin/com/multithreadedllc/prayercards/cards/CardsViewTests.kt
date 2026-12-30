package com.multithreadedllc.prayercards.cards

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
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
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

/** Collections, opened from Home. Each test has a database of its own, with rows named for it. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CardsViewTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(CollectionsListSettings())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private lateinit var services: AppServices
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("CardsViewTests-${testName.methodName}")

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
                        cardsEntry(services, current)
                        entry<CardsRoute.Collection> { Text("Collection page ${it.id}") }
                        entry<CardsRoute.Card> { Text("Card page ${it.id}") }
                        editorEntry<EditorRoute.CardEditor> {
                            Text("Card editor ${it.cardId} ${it.collectionId}")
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
            reminderCenter = { CollectionsListNoReminders },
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
    fun theRowsAreInOrderWithTheDividerAboveArchivedCards() {
        collection("order b church")
        val first = collection("Order A church")
        card("Order loose", LOOSE_CARDS_ID)
        card("Order in A", first)
        card("Order in System", systemId())
        archive(card("Order archived", first))

        showCollections()

        val rows = listOf(
            row("Loose Cards", "1 card"),
            row("Order A church", "1 card"),
            row("order b church", "0 cards"),
            row("System", "1 card"),
            row("Archived Cards", "1 card"),
        )
        val bounds = rows.map { bounds(it) }
        assertEquals(bounds.map { it.top }.sortedBy { it.value }, bounds.map { it.top })
        assertTrue("no divider above Archived Cards", (bounds[4].top - bounds[3].bottom).value >= 16f)
        rows.forEach { compose.onNode(it).assertHasClickAction() }
        compose.onNodeWithText("Collections").assertIsDisplayed()
        compose.onNodeWithText(SEARCH).assertIsDisplayed()
        compose.onNodeWithContentDescription(ADD).assertHasClickAction()
    }

    @Test
    fun withNoRowAboveItArchivedCardsHasNoDivider() {
        archive(card("Alone archived", LOOSE_CARDS_ID))

        showCollections()

        assertEquals(bounds(hasScrollToNodeAction()).top, bounds(row("Archived Cards", "1 card")).top)
        compose.onNodeWithText("Loose Cards").assertDoesNotExist()
        compose.onNodeWithText("System").assertDoesNotExist()
    }

    @Test
    fun aCountHoldsLockedCardsAndNoHiddenOnes() {
        val id = collection("Tally church")
        card("Tally open", id)
        card("Tally locked", id, mode = CardProtectionMode.LockedVisible)
        card("Tally hidden", id, mode = CardProtectionMode.Hidden)
        card("Tally unlisted loose", LOOSE_CARDS_ID, mode = CardProtectionMode.Hidden)

        showCollections()

        compose.onNode(row("Tally church", "2 cards")).assertIsDisplayed()
        compose.onNodeWithText("Loose Cards").assertDoesNotExist()
        compose.onNodeWithText("System").assertDoesNotExist()
    }

    @Test
    fun aLockedRowShowsNoCountAndOpensNothing() {
        val id = collection("Shut church")
        card("Shut card", id)
        protect(id, CardProtectionMode.LockedVisible)

        showCollections()

        compose.onNode(hasContentDescription("Shut church, locked"))
            .assert(hasText("Shut church"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
            .assertHasNoClickAction()
            .performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Collection page $id").assertDoesNotExist()
        compose.onNodeWithText("Collections").assertIsDisplayed()
        compose.onNodeWithText("1").assertDoesNotExist()
    }

    @Test
    fun aHiddenCollectionIsNowhereAndASearchListsNoProtectedCard() {
        val hidden = collection("Unseen church")
        card("Veil in hidden", hidden)
        protect(hidden, CardProtectionMode.Hidden)
        val locked = collection("Barred church")
        card("Veil in locked", locked)
        protect(locked, CardProtectionMode.LockedVisible)
        card("Veil locked card", LOOSE_CARDS_ID, mode = CardProtectionMode.LockedVisible)
        card("Veil open card", LOOSE_CARDS_ID)

        showCollections()
        compose.onNodeWithText("Unseen church").assertDoesNotExist()

        search("Veil")

        compose.waitUntilAtLeastOneExists(hasText("Loose Cards · 1"), TIMEOUT)
        compose.onNodeWithText("Veil open card").assertIsDisplayed()
        listOf("Veil in hidden", "Veil in locked", "Veil locked card", "Protected")
            .forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithText("Unseen church", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Barred church", substring = true).assertDoesNotExist()
    }

    @Test
    fun aTapOpensTheCollectionAndLooseCards() {
        val id = collection("Open church")
        card("Open loose", LOOSE_CARDS_ID)
        showCollections()

        compose.onNode(row("Open church", "0 cards")).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Collection page $id"), TIMEOUT)
        back()
        compose.waitUntilAtLeastOneExists(row("Loose Cards", "1 card"), TIMEOUT)
        compose.onNode(row("Loose Cards", "1 card")).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Collection page $LOOSE_CARDS_ID"), TIMEOUT)
    }

    @Test
    fun theAddMenuOpensTheNewCardEditorWithNoCollection() {
        card("Menu card", LOOSE_CARDS_ID)
        showCollections()

        openMenu()
        compose.onNodeWithText("New Collection").assertIsDisplayed()
        compose.onNodeWithText("New Card").performClick()

        compose.waitUntilAtLeastOneExists(hasText("Card editor null null"), TIMEOUT)
    }

    @Test
    fun aNewCollectionShowsAfterTheEditorCloses() {
        card("Fresh card", LOOSE_CARDS_ID)
        showCollections()

        openMenu()
        compose.onNodeWithText("New Collection").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Save"), TIMEOUT)
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
            .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("Fresh church")) }
        compose.onNodeWithText("Save").performClick()

        compose.waitUntilAtLeastOneExists(row("Fresh church", "0 cards"), TIMEOUT)
    }

    @Test
    fun backAndATapOutsideCloseTheMenu() {
        card("Leave card", LOOSE_CARDS_ID)
        showCollections()

        listOf<() -> Unit>({ back() }, { compose.tapOutside() }).forEach { leave ->
            openMenu()
            leave()
            compose.waitUntilDoesNotExist(hasText("New Collection"), TIMEOUT)
            compose.onNodeWithText("Collections").assertIsDisplayed()
        }

        compose.onNodeWithText("Card editor null null").assertDoesNotExist()
    }

    @Test
    fun aSearchGroupsTheMatchingCardsAndBackFromACardKeepsIt() {
        val church = collection("Find church")
        collection("Find nobody")
        val plain = card("Find Amy", church)
        card("Find Zed", church, favorite = true)
        val loose = card("Find loose", LOOSE_CARDS_ID)
        prayer(loose, "Find first")
        prayer(loose, "Find second")
        archive(card("Find old", church))
        showCollections()

        search("Find")

        compose.waitUntilAtLeastOneExists(hasText("Find church · 2"), TIMEOUT)
        val order = listOf(
            hasText("Loose Cards · 1"),
            hasText("Find loose") and hasContentDescription("2 prayers"),
            hasText("Find church · 2"),
            hasText("Find Zed") and hasContentDescription(FAVORITE),
            hasText("Find Amy"),
            hasText("Archived · 1"),
            hasText("Find old"),
        ).map { bounds(it).top }
        assertEquals(order.sortedBy { it.value }, order)
        compose.onNodeWithText("Find church · 2")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText("Find nobody", substring = true).assertDoesNotExist()
        compose.onNodeWithText("0").assertDoesNotExist()

        compose.onNodeWithText("Find Amy").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Card page $plain"), TIMEOUT)
        back()

        compose.waitUntilAtLeastOneExists(hasText("Find church · 2"), TIMEOUT)
        compose.onNode(hasSetTextAction()).assert(hasText("Find"))
    }

    @Test
    fun clearingTheSearchOrLeavingSpacesShowsTheCollections() {
        val id = collection("Back church")
        card("Back card", id)
        showCollections()

        val leaves = listOf<() -> Unit>(
            { compose.onNodeWithContentDescription("Clear text").performClick() },
            { search("   ") },
        )
        for (leave in leaves) {
            search("Back card")
            compose.waitUntilAtLeastOneExists(hasText("Back church · 1"), TIMEOUT)
            leave()
            compose.waitUntilAtLeastOneExists(row("Back church", "1 card"), TIMEOUT)
            compose.onNodeWithText("Back church · 1").assertDoesNotExist()
        }
    }

    @Test
    fun aSearchWithNoMatchReadsNoResults() {
        card("Present card", LOOSE_CARDS_ID)
        showCollections()

        search("zzz")

        compose.waitUntilAtLeastOneExists(hasText("No Results for “zzz”"), TIMEOUT)
        compose.onNodeWithText("Check the spelling or try a new search.").assertIsDisplayed()
        compose.onNodeWithContentDescription(ADD).assertIsDisplayed()
    }

    @Test
    fun withNoListableCardTheScreenOffersAddCard() {
        val id = collection("Bare church")
        card("Bare hidden", id, mode = CardProtectionMode.Hidden)
        showCollections()

        compose.onNodeWithText("No Prayer Cards").assertIsDisplayed()
        compose.onNodeWithText("Bare church").assertDoesNotExist()
        compose.onNodeWithContentDescription(ADD).assertIsDisplayed()
        compose.onNodeWithText("Add Card").performClick()

        compose.waitUntilAtLeastOneExists(hasText("Card editor null null"), TIMEOUT)
    }

    @Test
    fun theListIsReadAgainAfterAnotherDestinationAndTheBackground() {
        val id = collection("Again church")
        card("Again one", id)
        showCollections()

        choose("Home")
        card("Again two", id)
        choose("Cards")
        compose.waitUntilAtLeastOneExists(row("Again church", "2 cards"), TIMEOUT)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        card("Again three", id)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        compose.waitUntilAtLeastOneExists(row("Again church", "3 cards"), TIMEOUT)
    }

    @Test
    fun theScrollPositionSurvivesASwitchAndRecreation() {
        manyCollections()
        showCollections()
        scrollTo(numbered(30))
        val before = bounds(numbered(30))

        choose("Home")
        choose("Cards")
        compose.waitUntilAtLeastOneExists(numbered(30), TIMEOUT)
        assertEquals(before, bounds(numbered(30)))

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(numbered(30), TIMEOUT)
        assertEquals(before, bounds(numbered(30)))
    }

    @Test
    fun theSearchTextAndItsResultsSurviveRecreation() {
        repeat(30) { card("Kept %02d".format(it), LOOSE_CARDS_ID) }
        showCollections()
        search("Kept")
        compose.waitUntilAtLeastOneExists(hasText("Loose Cards · 30"), TIMEOUT)
        scrollTo(hasText("Kept 20"))
        val before = bounds(hasText("Kept 20"))

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText("Kept 20"), TIMEOUT)
        assertEquals(before, bounds(hasText("Kept 20")))
        compose.onNode(hasSetTextAction()).assert(hasText("Kept"))
    }

    @Test
    fun tappingCardsAgainScrollsToTheTop() {
        manyCollections()
        showCollections()
        scrollTo(numbered(30))

        choose("Cards")

        compose.waitUntilAtLeastOneExists(row("Loose Cards", "1 card"), TIMEOUT)
        compose.onNode(row("Loose Cards", "1 card")).assertIsDisplayed()
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryControlCanBeReached() {
        val id = collection("Largest church of friends who keep praying")
        card("Largest card", id)

        showCollections()

        assertEquals(2f, compose.activity.resources.configuration.fontScale)
        compose.assertOnScreen(compose.onNodeWithContentDescription(ADD))
        compose.assertOnScreen(compose.onNodeWithText(SEARCH))
        scrollTo(hasText("Largest church of friends who keep praying") and hasText("1 card"))
        openMenu()
        compose.assertOnScreen(compose.onNodeWithText("New Card"))
        compose.assertOnScreen(compose.onNodeWithText("New Collection"))
    }

    @Test
    fun aCountSitsAtTheEndAtUsualTextAndUnderTheNameAtLargeText() {
        val id = collection("Size church")
        repeat(5) { card("Size card $it", id) }
        showContent(CardsState.Loaded(database.cardList(isSessionUnlocked = false)))
        compose.onNodeWithText("5", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("5 cards", useUnmergedTree = true).assertDoesNotExist()

        fontScale = 2f
        compose.waitForIdle()
        compose.onNodeWithText("5 cards", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("5", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aResultCountsItsPrayersWithTheirUnitAtLargeText() {
        val one = card("Unit one", LOOSE_CARDS_ID)
        prayer(one, "Unit prayer")
        card("Unit none", LOOSE_CARDS_ID)
        fontScale = 2f

        showContent(CardsState.Loaded(database.cardList(isSessionUnlocked = false), query = "Unit"))

        compose.onNodeWithText("1 prayer", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("0 prayers", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun loadingShowsASpinnerAndNoRows() {
        showContent(CardsState.Loading)

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNode(hasScrollToNodeAction()).assertDoesNotExist()
        compose.onNodeWithText("No Prayer Cards").assertDoesNotExist()
        compose.onNodeWithContentDescription(ADD).assertIsDisplayed()
    }

    @Test
    fun aFailedReadOffersRetry() {
        var retries = 0
        showContent(CardsState.Failed, actions = CardsActions(onRetry = { retries++ }))

        compose.onNodeWithText("Can't Load Prayer Cards").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()

        assertEquals(1, retries)
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    private fun showCollections() {
        show()
        choose("Cards")
        compose.waitUntilAtLeastOneExists(hasContentDescription(ADD), TIMEOUT)
        compose.waitUntilDoesNotExist(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate), TIMEOUT)
    }

    private fun choose(destination: String) {
        compose.onNode(hasText(destination) and isSelectable()).performClick()
        compose.waitForIdle()
    }

    private var fontScale by mutableFloatStateOf(1f)

    private fun showContent(state: CardsState, actions: CardsActions = CardsActions()) = compose.setContent {
        DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
            PracticingPrayerTheme { CardsContent(state = CardsUiState(state), searchText = "", actions = actions) }
        }
    }

    private fun row(name: String, count: String): SemanticsMatcher = hasText(name) and hasContentDescription(count)

    private fun numbered(index: Int) = row("Numbered %02d".format(index), "0 cards")

    private fun manyCollections() {
        repeat(40) { collection("Numbered %02d".format(it)) }
        card("Numbered anchor", LOOSE_CARDS_ID)
    }

    private fun bounds(node: SemanticsMatcher) = compose.onNode(node).getUnclippedBoundsInRoot()

    private fun scrollTo(node: SemanticsMatcher) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(node)
        compose.waitForIdle()
    }

    private fun search(text: String) {
        compose.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun openMenu() {
        compose.onNodeWithContentDescription(ADD).performClick()
        compose.waitUntilAtLeastOneExists(hasText("New Collection"), TIMEOUT)
    }

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT)
        compose.pressSystemBack()
    }

    private fun collection(name: String): Long = CollectionStore(database).create(name, now).id

    private fun systemId(): Long = CollectionStore(database).collections().single { it.systemKey == "system" }.id

    private fun protect(id: Long, mode: CardProtectionMode) =
        CollectionStore(database).setProtection(id, true, mode, now, ownerVerified = false)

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

    private fun archive(cardId: Long) =
        CardMutations(database, preferences).archive(cardId, now, ownerVerified = false)

    private fun prayer(cardId: Long, title: String): Long =
        PrayerStore(database).create(PrayerDraft(cardId, title), now)

    private companion object {
        const val HOME = "Collections test home"
        const val SEARCH = "Search Cards"
        const val ADD = "Add a card or a collection"
        const val FAVORITE = "Favorite"
        const val TIMEOUT = 10_000L
    }
}

private class CollectionsListSettings : KeyValueStore {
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

private object CollectionsListNoReminders : ReminderCenter {
    override fun removeLegacyRequests() = Unit

    override fun removeAllPendingRequests() = Unit

    override fun add(request: ReminderRequest) = Unit

    override fun recordedRequests(): List<ReminderRequest> = emptyList()

    override fun post(prayerId: Long, body: String) = Unit
}
