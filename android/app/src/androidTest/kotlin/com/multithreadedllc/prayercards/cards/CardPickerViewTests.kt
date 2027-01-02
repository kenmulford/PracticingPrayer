package com.multithreadedllc.prayercards.cards

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isNotSelected
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.EditorHost
import com.multithreadedllc.prayercards.assertDrawnIn
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.preferences.KeyValueStore
import com.multithreadedllc.prayercards.themedAccentText
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val BEHIND = "Card picker test caller"
private const val SEARCH_CARDS = "Search Cards"
private const val LOCKED_ROW = "Protected, locked"
private const val SCREEN = "card-picker-screen"

/** [CardMutations] takes the settings, which no write here reads. */
private class UnusedSettings : KeyValueStore {
    override fun get(key: String): Any? = null

    override fun putBoolean(key: String, value: Boolean) = Unit

    override fun putInt(key: String, value: Int) = Unit

    override fun putString(key: String, value: String) = Unit
}

/** Holds each read until the test runs it. */
private class HeldDispatcher : CoroutineDispatcher() {
    val held = ConcurrentLinkedDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        held.add(block)
    }

    /** The newest first, so that an older read ends after a newer one. */
    fun runNewestFirst() {
        generateSequence { held.pollLast() }.forEach { it.run() }
    }
}

/**
 * The picker over a stand-in caller. Each test has a database of its own,
 * with cards and collections named for it, so none reads or changes the app's data.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CardPickerViewTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("CardPickerViewTests-${testName.methodName}")

    private lateinit var database: PrayerDatabase
    private val collections by lazy { CollectionStore(database) }
    private val cards by lazy { CardMutations(database, AppPreferences(UnusedSettings())) }
    private val now = LocalDateTime.of(2026, 1, 5, 9, 0)

    private var isOpen by mutableStateOf(true)
    private var chosen: Long? = null
    private var dispatcher: CoroutineDispatcher = Dispatchers.IO
    private val picked = mutableListOf<Pair<Long, String>>()
    private var dismissals = 0
    private val masked = mutableListOf<Long>()
    private var isPickFailed by mutableStateOf(false)
    private var pickRetries = 0
    private val session =
        ConfidentialSession({ DeviceOwnerAuthOutcome.Success }, CoroutineScope(Dispatchers.Main), announce = {})

    @Before
    fun createDatabase() {
        directory.deleteRecursively()
        database = PrayerDatabase.openOrCreate(directory.resolve("prayer_app.db").path)
        SchemaUpkeep.runAtLaunch(database)
    }

    @After
    fun removeDatabase() {
        database.close()
        directory.deleteRecursively()
    }

    private fun collection(name: String, mode: CardProtectionMode = CardProtectionMode.Unprotected): Long {
        val id = collections.create(name, now).id
        if (mode != CardProtectionMode.Unprotected) {
            collections.setProtection(id, protectAllCards = true, mode, now, ownerVerified = true)
        }
        return id
    }

    private fun card(
        title: String,
        boxId: Long = 0,
        mode: CardProtectionMode = CardProtectionMode.Unprotected,
    ): Long = cards.create(CardDraft(title, boxId, mode), now).id

    private fun systemBox(key: String) = collections.collections().first { it.systemKey == key }

    // The picker opens no window, so it is hosted in a dialog, as an editor route is.
    @Composable
    private fun Caller() {
        // A dialog's window saves its own state, which a restoration tester does not reach.
        val saved = LocalSaveableStateRegistry.current
        EditorHost(open = true, dark = false, onDismiss = {}) {
            CompositionLocalProvider(LocalSaveableStateRegistry provides saved) {
                Text(BEHIND)
                if (isOpen) {
                    CardPickerView(
                        database = database,
                        session = session,
                        selectedCardId = chosen,
                        onSelect = { id, title -> picked += id to title },
                        onMaskedSelect = { masked += it },
                        onDismiss = {
                            dismissals++
                            isOpen = false
                        },
                        isPickFailed = isPickFailed,
                        onRetryPick = {
                            pickRetries++
                            isPickFailed = false
                        },
                        ioDispatcher = dispatcher,
                    )
                }
            }
        }
    }

    private fun setPicker() = compose.setContent { Caller() }

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun awaitGone(text: String) = compose.waitUntilDoesNotExist(hasText(text), TIMEOUT_MILLIS)

    private fun row(name: String) = compose.onNode(hasText(name) and isSelectable())

    private fun lockedRows() = compose.onAllNodes(hasContentDescription(LOCKED_ROW))

    private val field = hasSetTextAction()

    private fun type(text: String) = compose.onNode(field).performTextReplacement(text)

    private fun checks() = compose.onAllNodes(hasTestTag(CARD_PICKER_CHECK_TAG), useUnmergedTree = true)

    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    private val isHeading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    /** A dialog takes keys only once its window has the focus. */
    private fun pressBack() {
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }

    private fun indicator() = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))

    @Test
    fun cardsAreListedUnderTheirCollectionsInOrder() {
        val beta = collection("beta order")
        val alpha = collection("Gamma order")
        collection("Delta order empty")
        card("Order b loose")
        cards.setFavorite(card("Order c loose favorite"), isFavorite = true, now)
        card("order A loose")
        card("Order in beta", beta)
        card("Order in gamma", alpha)
        val system = systemBox("system")
        val archived = systemBox("archived")
        card("Order system", system.id)
        card("Order archived", archived.id)
        // Outside the dialog, so that a forced height composes every row on every destination.
        setContent(
            CardPickerState.Loaded(sectionsOnDisk()),
            override = DeviceConfigurationOverride.ForcedSize(DpSize(400.dp, 1600.dp)),
        )

        compose.onNodeWithText("Select Card").assertIsDisplayed()
        compose.onNodeWithContentDescription("Navigate up").assertIsDisplayed()
        compose.onNodeWithText(SEARCH_CARDS).assertIsDisplayed()
        listOf("Loose Cards", "beta order", "Gamma order", system.name, archived.name).forEach {
            compose.onNodeWithText(it).assert(isHeading).assertDrawnIn(themedAccentText, it)
        }
        val order = listOf(
            "Loose Cards", "Order c loose favorite", "order A loose", "Order b loose",
            "beta order", "Order in beta",
            "Gamma order", "Order in gamma",
            system.name, "Order system",
            archived.name, "Order archived",
        )
        val tops = order.map(::top)
        assertEquals(tops.sorted(), tops)
        compose.onNodeWithText("Delta order empty").assertDoesNotExist()
        checks().assertCountEquals(0)
    }

    @Test
    fun aTapOnACardReturnsItOnceAndClosesThePicker() {
        card("Pick other")
        val id = card("Pick chosen")
        chosen = id
        setPicker()
        await("Pick chosen")

        row("Pick chosen").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Select Card").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(id to "Pick chosen"), picked)
            assertEquals(1, dismissals)
        }
    }

    @Test
    fun onlyTheChosenCardsRowHasACheck() {
        card("Check other")
        chosen = card("Check chosen")
        setPicker()
        await("Check chosen")

        compose.onAllNodes(isDialog()).assertCountEquals(1)
        row("Check chosen").assertIsSelected()
        row("Check other").assertIsNotSelected()
        checks().assertCountEquals(1)
        val chosenRow = isSelectable() and hasAnyDescendant(hasText("Check chosen"))
        compose.onNode(
            hasTestTag(CARD_PICKER_CHECK_TAG) and hasAnyAncestor(chosenRow),
            useUnmergedTree = true,
        ).assertExists()
    }

    @Test
    fun aChosenCardThatIsNotListedLeavesNoRowChecked() {
        card("Unlisted other")
        chosen = card("Unlisted hidden", mode = CardProtectionMode.Hidden)
        setPicker()
        await("Unlisted other")

        row("Unlisted other").assertIsNotSelected()
        checks().assertCountEquals(0)
    }

    @Test
    fun theBackButtonAndSystemBackCloseThePickerWithoutAChoice() {
        card("Close card")
        setPicker()
        await("Close card")

        compose.onNodeWithContentDescription("Navigate up").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Select Card").assertDoesNotExist()
        compose.onNodeWithText(BEHIND).assertIsDisplayed()

        isOpen = true
        await("Close card")
        pressBack()

        compose.onNodeWithText("Select Card").assertDoesNotExist()
        compose.onNodeWithText(BEHIND).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(emptyList<Pair<Long, String>>(), picked)
            assertEquals(2, dismissals)
        }
    }

    @Test
    fun theListFiltersByNameAsThePersonTypes() {
        card("Filter Healing")
        card("Filter Travel")
        setPicker()
        await("Filter Travel")

        type("  hEALING ")

        awaitGone("Filter Travel")
        row("Filter Healing").assertIsDisplayed()

        compose.onNodeWithContentDescription("Clear text").performClick()

        await("Filter Travel")
        compose.onNodeWithText(SEARCH_CARDS).assertIsDisplayed()

        compose.onNode(field).performClick()
        compose.onNode(field).performTextInput("travel")
        compose.onNode(field).performImeAction()

        compose.onNode(field).assertIsNotFocused().assertTextContains("travel")
        awaitGone("Filter Healing")
    }

    @Test
    fun aLockedCardShowsProtectedAndATapAsksForItAlone() {
        card("Locked before")
        chosen = card("Locked middle secret", mode = CardProtectionMode.LockedVisible)
        cards.setFavorite(card("Locked z favorite"), isFavorite = true, now)
        card("Locked zz after")
        setPicker()
        await("Locked zz after")

        compose.onNodeWithText("Locked middle secret").assertDoesNotExist()
        val locked = compose.onNode(hasContentDescription(LOCKED_ROW))
        locked.assert(hasText("Protected")).assertIsEnabled().assertHasClickAction().assertIsSelected()
        checks().assertCountEquals(1)
        row("Locked before").assertIsEnabled()
        // The stored name places it, between "before" and "zz after".
        val lockedTop = locked.fetchSemanticsNode().positionInRoot.y
        assertTrue(top("Locked before") < lockedTop)
        assertTrue(lockedTop < top("Locked zz after"))

        locked.performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Select Card").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(chosen), masked)
            assertEquals(emptyList<Pair<Long, String>>(), picked)
            assertEquals(0, dismissals)
        }
    }

    @Test
    fun unlockedProtectedCardsAreListedByNameAndALockDropsThemAtOnce() {
        val hidden = collection("Relock hidden box", CardProtectionMode.Hidden)
        card("Relock in hidden", hidden)
        card("Relock locked", mode = CardProtectionMode.LockedVisible)
        card("Relock open")
        val held = HeldDispatcher()
        dispatcher = held
        fun runRead() {
            compose.waitUntil(TIMEOUT_MILLIS) { held.held.isNotEmpty() }
            held.runNewestFirst()
            compose.waitForIdle()
        }
        setPicker()
        runRead()
        await("Relock open")
        compose.onNodeWithText("Relock locked").assertDoesNotExist()

        compose.runOnUiThread { session.toggle() }
        runRead()
        await("Relock in hidden")
        row("Relock locked").assertIsDisplayed()
        lockedRows().assertCountEquals(0)
        type("Relock")
        runRead()

        compose.runOnUiThread { session.relock() }

        // The locked read is held, as a slow one would be.
        awaitGone("Relock locked")
        compose.onNodeWithText("Relock in hidden").assertDoesNotExist()
        compose.onNodeWithText("Relock open").assertDoesNotExist()
        indicator().assertIsDisplayed()
        compose.onNode(field).assertTextContains("Relock")

        runRead()

        await("Relock open")
        compose.onNodeWithText("Relock locked").assertDoesNotExist()
        compose.onNodeWithText("Relock in hidden").assertDoesNotExist()
    }

    @Test
    fun rowsReadUnlockedAreNotDrawnOnceLocked() {
        card("Stale row")
        setContent(CardPickerState.Loaded(sectionsOnDisk(), isSessionUnlocked = true))

        indicator().assertIsDisplayed()
        compose.onNodeWithText("Stale row").assertDoesNotExist()
    }

    @Test
    fun aPickThatCouldNotBeReadShowsCantLoadCardsUntilRetry() {
        card("Unread pick")
        setPicker()
        await("Unread pick")

        isPickFailed = true

        await("Can't Load Cards")
        compose.onNodeWithText("Unread pick").assertDoesNotExist()
        compose.onNodeWithText("Retry").performClick()
        await("Unread pick")
        compose.runOnIdle { assertEquals(1, pickRetries) }
    }

    @Test
    fun atTheLargestTextALockedRowShowsProtectedInFull() {
        card("Largest secret", mode = CardProtectionMode.LockedVisible)
        setContent(
            CardPickerState.Loaded(sectionsOnDisk()),
            override = DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                DeviceConfigurationOverride.FontScale(2f),
        )

        assertShowsInFull("Protected")
    }

    @Test
    fun talkBackReadsEachRowsNameAndWhetherItIsChosenAndALockedNameOnce() {
        val box = collection("Spoken locked box", CardProtectionMode.LockedVisible)
        card("Spoken boxed secret", box)
        chosen = card("Spoken chosen secret", mode = CardProtectionMode.LockedVisible)
        card("Spoken open")
        setPicker()
        await("Spoken open")
        val isUnread = SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility)

        row("Spoken open").assertIsNotSelected()
        lockedRows().assertCountEquals(2)
        compose.onNode(hasContentDescription(LOCKED_ROW) and isSelected()).assertExists()
        compose.onNode(hasContentDescription(LOCKED_ROW) and isNotSelected()).assertExists()
        compose.onAllNodes(hasText("Protected"), useUnmergedTree = true).assertCountEquals(2).assertAll(isUnread)
        listOf("Spoken boxed secret", "Spoken chosen secret").forEach {
            compose.onNodeWithText(it, useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithContentDescription(it, substring = true).assertDoesNotExist()
        }

        compose.onNodeWithText("Loose Cards").assert(isHeading)
        compose.onNodeWithText("Spoken locked box")
            .assert(isHeading)
            .assert(hasContentDescription("Spoken locked box, locked"))
        compose.onNode(hasText("Spoken locked box"), useUnmergedTree = true).assert(isUnread)
    }

    @Test
    fun atTheLargestTextEachStateOfThePickerShowsInFullAndRetryWorks() {
        var state by mutableStateOf<CardPickerState>(CardPickerState.Loaded(emptyList()))
        var retries = 0
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                    DeviceConfigurationOverride.FontScale(2f),
            ) {
                PracticingPrayerTheme {
                    CardPickerContent(
                        state = state,
                        searchText = "",
                        selectedCardId = null,
                        onSearchTextChange = {},
                        onPick = { _, _ -> },
                        onPickMasked = {},
                        onRetry = { retries++ },
                        onNavigateUp = {},
                    )
                }
            }
        }

        assertShowsInFull("No Cards")

        state = CardPickerState.Loaded(emptyList(), searchText = "Largest nothing")
        assertShowsInFull("No Results for \u201CLargest nothing\u201D")

        state = CardPickerState.Failed
        assertShowsInFull("Can't Load Cards")
        compose.onNodeWithText("Retry").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun aLockedCollectionIsMarkedAndAHiddenOneIsAbsent() {
        val locked = collection("Marked locked box", CardProtectionMode.LockedVisible)
        val hidden = collection("Marked hidden box", CardProtectionMode.Hidden)
        card("Marked in locked", locked)
        card("Marked in hidden", hidden)
        card("Marked locked in hidden", hidden, CardProtectionMode.LockedVisible)
        card("Marked hidden card", mode = CardProtectionMode.Hidden)
        card("Marked open")
        setPicker()
        await("Marked open")

        compose.onNodeWithText("Marked locked box")
            .assert(isHeading)
            .assert(hasContentDescription("Marked locked box, locked"))
        lockedRows().assertCountEquals(1)
        listOf(
            "Marked hidden box",
            "Marked in hidden",
            "Marked locked in hidden",
            "Marked hidden card",
            "Marked in locked",
        ).forEach { compose.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test
    fun aSearchNeverMatchesAProtectedName() {
        card("Secret open")
        card("Secret locked", mode = CardProtectionMode.LockedVisible)
        card("Secret hidden", mode = CardProtectionMode.Hidden)
        card("Unrelated open")
        setPicker()
        await("Unrelated open")
        lockedRows().assertCountEquals(1)

        type("Secret")

        awaitGone("Unrelated open")
        row("Secret open").assertIsDisplayed()
        lockedRows().assertCountEquals(0)
        compose.onNodeWithText("Protected").assertDoesNotExist()

        type("Secret locked")

        await("No Results for “Secret locked”")
        compose.onNodeWithText("Check the spelling or try a new search.").assertIsDisplayed()
    }

    @Test
    fun withNoCardThePickerSaysSoAndNamesASearchThatFindsNothing() {
        collection("Empty state box")
        setPicker()

        await("No Cards")
        compose.onNodeWithText("Loose Cards").assertDoesNotExist()
        compose.onNodeWithText("Empty state box").assertDoesNotExist()

        type("peace")

        await("No Results for “peace”")
        compose.onNodeWithText("Check the spelling or try a new search.").assertIsDisplayed()
        compose.onNodeWithText("No Cards").assertDoesNotExist()

        compose.onNodeWithContentDescription("Clear text").performClick()

        await("No Cards")
    }

    @Test
    fun rowsStayWhileALaterReadRunsAndAnOlderSearchNeverReplacesANewerOne() {
        card("Held first")
        card("Held second")
        val held = HeldDispatcher()
        dispatcher = held
        fun awaitReads(count: Int) = compose.waitUntil(TIMEOUT_MILLIS) { held.held.size >= count }
        setPicker()

        awaitReads(1)
        indicator().assertIsDisplayed()
        compose.onNodeWithText("Held first").assertDoesNotExist()
        held.runNewestFirst()
        await("Held first")
        indicator().assertDoesNotExist()

        type("first")
        awaitReads(1)
        row("Held second").assertIsDisplayed()
        indicator().assertDoesNotExist()

        type("second")
        awaitReads(2)
        held.runNewestFirst()

        awaitGone("Held first")
        compose.waitForIdle()
        row("Held second").assertIsDisplayed()
    }

    @Test
    fun theLoadingStateShowsOnlyAProgressIndicator() {
        setContent(CardPickerState.Loading)

        indicator().assertIsDisplayed()
        compose.onNodeWithText(SEARCH_CARDS).assertIsDisplayed()
        compose.onAllNodes(isSelectable()).assertCountEquals(0)
    }

    @Test
    fun theErrorStateOffersToRetry() {
        var retries = 0
        setContent(CardPickerState.Failed, onRetry = { retries++ })

        compose.onNodeWithText("Can't Load Cards").assertIsDisplayed()
        compose.onNodeWithText(SEARCH_CARDS).assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()

        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun retryReadsAgainWithTheTextInTheSearchField() {
        card("Retry wanted")
        card("Retry other")
        setPicker()
        await("Retry other")
        database.write { it.execSQL("ALTER TABLE PrayerCard RENAME TO PrayerCardAway") }

        type("wanted")
        await("Can't Load Cards")
        database.write { it.execSQL("ALTER TABLE PrayerCardAway RENAME TO PrayerCard") }
        compose.onNodeWithText("Retry").performClick()

        await("Retry wanted")
        compose.onNodeWithText("Retry other").assertDoesNotExist()
        compose.onNode(field).assertTextContains("wanted")
    }

    @Test
    fun theSearchAndScrollSurviveRestorationAndAnotherOpeningStartsEmpty() {
        (1..60).forEach { card("Restored row %02d".format(it)) }
        card("Aaa left out")
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Caller() }
        await("Aaa left out")
        type("Restored")
        awaitGone("Aaa left out")
        // The keyboard goes first, so that the list has the same height before and after the restore.
        compose.onNode(field).performImeAction()
        compose.waitForIdle()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(20)
        await("Restored row 20")
        compose.waitForIdle()
        val scrolled = top("Restored row 20")

        restoration.emulateSavedInstanceStateRestore()

        await("Restored row 20")
        compose.onNode(field).assertTextContains("Restored")
        assertEquals(scrolled, top("Restored row 20"), 1f)

        isOpen = false
        compose.waitForIdle()
        isOpen = true
        await("Restored row 01")
        compose.onNodeWithText(SEARCH_CARDS).assertIsDisplayed()
    }

    @Test
    fun aNewSearchShowsItsResultsFromTheTop() {
        (1..30).forEach { card("Top row %02d".format(it)) }
        card("Top zz only", collection("Top box"))
        setPicker()
        await("Top row 01")

        type("only")
        awaitGone("Top row 01")
        compose.onNodeWithContentDescription("Clear text").performClick()

        await("Top row 01")
        compose.onNodeWithText("Loose Cards").assertIsDisplayed()
        row("Top row 01").assertIsDisplayed()
    }

    @Test
    fun atTheLargestTextNamesWrapInFullAndNothingSitsUnderTheBarsOrTheKeyboard() {
        val name = "A card with a name long enough to wrap onto a second and a third line"
        val box = "A collection with a long name that has to wrap"
        val wrapped = collection(box)
        card(name, wrapped)
        (1..10).forEach { card("Zz wrap row $it", wrapped) }
        setContent(
            CardPickerState.Loaded(sectionsOnDisk()),
            override = DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                DeviceConfigurationOverride.FontScale(2f),
            keyboard = 250,
        )

        assertWrapsInFull(box)
        assertWrapsInFull(name)
        val title = compose.onNodeWithText("Select Card").fetchSemanticsNode()
        val density = title.layoutInfo.density.density
        val screen = compose.onNodeWithTag(SCREEN).fetchSemanticsNode().boundsInRoot
        val back = compose.onNodeWithContentDescription("Navigate up").fetchSemanticsNode()
        assertTrue(back.positionInRoot.y - screen.top >= 32 * density - 1f)
        assertTrue(back.positionInRoot.x - screen.left >= 40 * density - 1f)
        assertTrue(row(name).fetchSemanticsNode().positionInRoot.x - screen.left >= 40 * density - 1f)
        assertTrue(row(name).fetchSemanticsNode().size.height >= 56 * density - 1f)

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        compose.waitForIdle()

        // The list sorts "10" before "9".
        val last = row("Zz wrap row 9").fetchSemanticsNode()
        assertTrue(last.boundsInRoot.bottom <= screen.bottom - 250 * density + 1f)
    }

    private fun sectionsOnDisk() =
        pickerSections(database.cardList(isSessionUnlocked = false), isSessionUnlocked = false)

    private fun setContent(
        state: CardPickerState,
        onRetry: () -> Unit = {},
        override: DeviceConfigurationOverride? = null,
        keyboard: Int? = null,
    ) = compose.setContent {
        val content = @Composable {
            PracticingPrayerTheme {
                CardPickerContent(
                    state = state,
                    searchText = "",
                    selectedCardId = null,
                    onSearchTextChange = {},
                    onPick = { _, _ -> },
                    onPickMasked = {},
                    onRetry = onRetry,
                    onNavigateUp = {},
                    modifier = Modifier.testTag(SCREEN),
                )
            }
        }
        if (override == null) {
            content()
        } else {
            DeviceConfigurationOverride(override) {
                val density = LocalDensity.current.density
                fun px(dp: Int) = (dp * density).toInt()
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.WindowInsets(
                        WindowInsetsCompat.Builder()
                            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(32), 0, 0))
                            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(px(40), 0, 0, 0))
                            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px(keyboard ?: 0)))
                            .build(),
                    ),
                ) { content() }
            }
        }
    }

    private fun assertWrapsInFull(text: String) = assertTrue(text, assertShowsInFull(text).lineCount > 1)

    private fun assertShowsInFull(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        val node: SemanticsNodeInteraction = compose.onNodeWithText(text, useUnmergedTree = true)
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertFalse(text, layout.didOverflowHeight)
        (0 until layout.lineCount).forEach { assertFalse(text, layout.isLineEllipsized(it)) }
        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
        return layout
    }
}
