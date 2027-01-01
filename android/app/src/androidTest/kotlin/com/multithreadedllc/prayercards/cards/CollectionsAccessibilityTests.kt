package com.multithreadedllc.prayercards.cards

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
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
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.assertUncut
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/**
 * What TalkBack and the largest text get from Collections and from the cards of a collection. A test of a
 * screen's rows starts on Home, with a database of its own and data named for it. A test of a top bar sets
 * the window and the text size itself.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CollectionsAccessibilityTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("CollectionsAccessibilityTests-${testName.methodName}")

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
                        entry(AppTab.Home) {
                            ListScaffold(state = ListContentState.Empty(title = HOME)) {}
                        }
                        cardsEntry(services, current)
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
            reminderCenter = { NoReminders },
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
    fun aCollectionRowIsOneElementAndALockedRowSaysItsNameOnceWithoutACount() {
        val open = collection("Spoken open church")
        card("Spoken Sarah", open)
        card("Spoken David", open)
        val locked = collection("Spoken locked church")
        card("Spoken secret", locked)
        CollectionStore(database)
            .setProtection(locked, true, CardProtectionMode.LockedVisible, now, ownerVerified = false)

        showCollections()

        compose.onNode(hasText("Collections") and isHeading).assertIsDisplayed()
        compose.onNode(hasText("Spoken open church"))
            .assert(descriptionsAre("2 cards"))
            .assertHasClickAction()
        compose.onNode(hasText("Spoken locked church"))
            .assert(descriptionsAre("Spoken locked church, locked"))
            .assertHasClickAction()
        compose.onNode(hasText("Spoken locked church"), useUnmergedTree = true)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
    }

    @Test
    fun aCardIsOneElementAndSelectionMarksOnlyTheCardsThatCanBePicked() {
        val id = collection("Marked church")
        val sarah = card("Marked Sarah", id)
        CardMutations(database, preferences).setFavorite(sarah, true, now)
        prayer(sarah, "Marked Rest")
        prayer(sarah, "Marked Healing")
        card("Marked David", id)
        card("Marked secret", id, CardProtectionMode.LockedVisible)
        showCollections()
        compose.onNode(hasText("Marked church")).performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription(NAVIGATE_UP), TIMEOUT)
        compose.waitUntilDoesNotExist(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate), TIMEOUT)

        val first = hasContentDescription("Marked Sarah, Favorite, 2 active prayers, Marked Healing, Marked Rest")
        val second = hasContentDescription("Marked David, No prayers yet")
        val masked = hasContentDescription(LOCKED)
        compose.onNodeWithText("Marked church").assert(isHeading)
        listOf(NAVIGATE_UP, "Pray", "More options", "New Card").forEach {
            compose.onNodeWithContentDescription(it).assertIsDisplayed()
        }
        compose.onNode(first)
            .assert(longPressIs("Select Cards"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        compose.onNode(masked)
            .assertHasClickAction()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))

        compose.onNode(first).performTouchInput { longClick() }
        compose.waitForIdle()

        compose.onNodeWithText("1 Selected").assertIsDisplayed()
        compose.onNode(first).assertIsSelected()
        compose.onNode(second).assertIsNotSelected()
        compose.onNode(masked)
            .assertHasNoClickAction()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
    }

    @Test
    fun aNameThatFitsStaysBesideTheButtonsAndALongerOneTakesItsOwnLinesInFull() {
        val long = "A collection with a name too long for the line between the buttons"
        var name by mutableStateOf("Kin")
        showNarrow(DpSize(320.dp, 900.dp)) { state(name) }

        val up = { compose.onNodeWithContentDescription(NAVIGATE_UP).getUnclippedBoundsInRoot() }
        assertTrue("Kin is not beside the buttons", overlapsDown(bounds("Kin"), up()))

        compose.runOnIdle { name = long }
        compose.waitForIdle()

        compose.onNodeWithText(long).assert(isHeading)
        assertTrue("${bounds(long)} is not under ${up()}", bounds(long).top >= up().bottom)
        assertTrue(layout(long).lineCount > 1)
        assertFalse(layout(long).hasVisualOverflow)
        listOf(NAVIGATE_UP, "Pray", "More options").forEach {
            compose.onNodeWithContentDescription(it).assertIsDisplayed()
        }
    }

    @Test
    fun aNameTallerThanHalfTheWindowScrollsInTheBarAndTheCardsKeepTheRest() {
        val name = "A collection with a very long name ".repeat(6).trim()
        showNarrow(DpSize(320.dp, 640.dp)) { state(name) }

        val scroller = compose.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
                hasAnyDescendant(hasText(name)),
            useUnmergedTree = true,
        )
        val range = scroller.fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
        assertTrue("the name does not scroll", checkNotNull(range).maxValue() > 0f)

        val page = compose.onNodeWithTag(PAGE).getUnclippedBoundsInRoot()
        val bar = scroller.getUnclippedBoundsInRoot().bottom - page.top
        assertTrue("$bar is more than half of ${page.height}", bar <= page.height / 2)
        compose.onNodeWithContentDescription("Bar card, No prayers yet").assertIsDisplayed()
    }

    @Test
    fun theSelectionCountIsBesideTheButtonsInAWideWindowAndUnderThemInANarrowOne() {
        var size by mutableStateOf(DpSize(700.dp, 900.dp))
        val cards = listOf(item("Bar card"))
        showNarrow({ size }, CardSelectionState(true, setOf(1), cards)) { state("Counted church") }

        val close = { compose.onNodeWithContentDescription("Close").getUnclippedBoundsInRoot() }
        assertTrue("the count is not beside the buttons", overlapsDown(bounds("1 Selected"), close()))

        compose.runOnIdle { size = DpSize(320.dp, 900.dp) }
        compose.waitForIdle()

        assertTrue("${bounds("1 Selected")} is not under ${close()}", bounds("1 Selected").top >= close().bottom)
        assertUncut("1 Selected", layout("1 Selected"))
        listOf("Close", "Move To", "Archive", "Delete", "More options").forEach {
            compose.onNodeWithContentDescription(it).assertIsDisplayed()
        }
    }

    private fun showCollections() {
        // A wide window shows the open collection beside Collections, where each name is on screen twice.
        assumeTrue(compose.activity.resources.configuration.smallestScreenWidthDp < 600)
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
        compose.onNode(hasText("Cards") and isSelectable()).performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Add a card or a collection"), TIMEOUT)
        compose.waitUntilDoesNotExist(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate), TIMEOUT)
    }

    private fun showNarrow(size: DpSize, state: () -> CollectionCardsState) =
        showNarrow({ size }, CardSelectionState(), state)

    /** The page at twice the text size in a window of [size]. */
    private fun showNarrow(
        size: () -> DpSize,
        selection: CardSelectionState,
        state: () -> CollectionCardsState,
    ) = compose.setContent {
        DeviceConfigurationOverride(
            DeviceConfigurationOverride.ForcedSize(size()) then DeviceConfigurationOverride.FontScale(2f),
        ) {
            PracticingPrayerTheme {
                CollectionCardsContent(
                    state = state(),
                    onNavigateUp = {},
                    onCardClick = {},
                    onNewCard = {},
                    onEditCollection = {},
                    onDeleteCollection = {},
                    onRetry = {},
                    modifier = Modifier.testTag(PAGE),
                    selection = selection,
                )
            }
        }
    }

    private fun state(name: String) = CollectionCardsState(name = name, cards = listOf(item("Bar card")))

    private fun item(title: String) = CardListItem(
        card = PrayerCardRecord(
            id = 1,
            title = title,
            canNotify = false,
            prayerFrequency = PrayerFrequency.Weekly,
            isAnswered = false,
            isFavorite = false,
            isSystem = false,
            isImported = false,
            protectionMode = null,
            boxId = null,
            preArchiveBoxId = null,
            systemKey = null,
            createdAtTicks = 0,
            updatedAtTicks = 0,
        ),
        activePrayerCount = 0,
        previewTitles = emptyList(),
        hasAnsweredPrayers = false,
        isMasked = false,
    )

    private fun bounds(text: String): DpRect = compose.onNodeWithText(text).getUnclippedBoundsInRoot()

    private fun overlapsDown(a: DpRect, b: DpRect) = a.top < b.bottom && a.bottom > b.top

    private fun layout(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private val isHeading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun descriptionsAre(vararg descriptions: String) =
        SemanticsMatcher("is described as ${descriptions.toList()} and nothing else") {
            it.config.getOrNull(SemanticsProperties.ContentDescription) == descriptions.toList()
        }

    private fun longPressIs(label: String) = SemanticsMatcher("long press is $label") {
        it.config.getOrNull(SemanticsActions.OnLongClick)?.label == label
    }

    private fun collection(name: String): Long = CollectionStore(database).create(name, now).id

    private fun card(title: String, boxId: Long, mode: CardProtectionMode = CardProtectionMode.Unprotected): Long =
        CardMutations(database, preferences).create(CardDraft(title, boxId, mode), now).id

    private fun prayer(cardId: Long, title: String): Long =
        PrayerStore(database).create(PrayerDraft(cardId, title), now)

    private companion object {
        const val HOME = "Collections accessibility test home"
        const val PAGE = "collections accessibility page"
        const val NAVIGATE_UP = "Navigate up"
        const val LOCKED = "Protected, locked"
        const val TIMEOUT = 10_000L
    }
}
