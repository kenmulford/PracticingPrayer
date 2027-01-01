package com.multithreadedllc.prayercards.cards

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.pressSystemBack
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
 * Merging selected cards, from Home through the app's own screens. Each test has a database of its own,
 * with a collection, cards and prayers named for it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CardMergeTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("CardMergeTests-${testName.methodName}")

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

    private val app: @Composable () -> Unit = {
        CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
            PracticingPrayerTheme { AppShell(services) }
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
            isOnboardingSuppressed = true,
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
    fun twoCardsMergeIntoOneUnderTheTypedName() {
        val box = collection("Merge flow church")
        val sarah = card("Merge flow Sarah", box)
        val david = card("Merge flow David", box)
        prayer(sarah, "Merge flow healing")
        prayer(david, "Merge flow wisdom")
        show()
        openCollection("Merge flow church")
        longPress(card("Merge flow Sarah, 1 active prayer, Merge flow healing"))
        compose.onNode(card("Merge flow David, 1 active prayer, Merge flow wisdom")).performClick()

        openMergePage()
        compose.onNodeWithText("Merge 2 Cards").assertIsDisplayed()
        nameField().assertTextContains("Merge flow Sarah")
        nameField().performTextReplacement("Merge flow family")
        compose.onNodeWithText(MERGE).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Merged 2 cards into Merge flow family"), TIMEOUT)
        compose.waitUntilAtLeastOneExists(card("Merge flow family, 2 active prayers", substring = true), TIMEOUT)
        compose.onNode(card("Merge flow Sarah", substring = true)).assertDoesNotExist()
        compose.onNode(card("Merge flow David", substring = true)).assertDoesNotExist()
        compose.onNodeWithContentDescription(NEW_CARD).assertIsDisplayed()
        assertNull(storedCard(sarah))
        assertNull(storedCard(david))

        compose.onNode(card("Merge flow family, 2 active prayers", substring = true)).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Merge flow healing"), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("Merge flow wisdom"), TIMEOUT)
    }

    @Test
    fun mergeIsDisabledUntilASecondCardIsSelected() {
        val box = collection("Enable church")
        card("Enable Sarah", box)
        card("Enable David", box)
        show()
        openCollection("Enable church")
        longPress(plain("Enable Sarah"))

        openMenu()
        compose.onNodeWithText(MERGE_ITEM).assertIsNotEnabled()
        back()
        compose.waitUntilDoesNotExist(hasText(MERGE_ITEM), TIMEOUT)
        compose.onNode(plain("Enable David")).performClick()

        openMenu()
        compose.onNodeWithText(MERGE_ITEM).assertIsEnabled()
    }

    @Test
    fun thePageNamesTheCardsAndCloseAndBackWriteNothing() {
        val box = collection("Page church")
        val cards = listOf(card("Page Sarah", box), card("Page David", box), card("Page Rosa", box))
        show()
        openCollection("Page church")
        select("Page Sarah", "Page David", "Page Rosa")

        listOf<() -> Unit>(
            { compose.onNode(hasContentDescription(CLOSE_PAGE) and hasAnyAncestor(isDialog())).performClick() },
            { back() },
        ).forEach { leave ->
            openMergePage()
            compose.onNodeWithText("Merge 3 Cards").assertIsDisplayed()
            listOf("Page David", "Page Rosa").forEach { inDialog(it).assertIsDisplayed() }
            compose.onNodeWithText(MESSAGE).assertIsDisplayed()
            compose.onNodeWithText("The new card will be", substring = true).assertDoesNotExist()

            leave()

            compose.waitUntilDoesNotExist(hasText("Merge 3 Cards"), TIMEOUT)
            compose.onNodeWithText("3 Selected").assertIsDisplayed()
            compose.onNode(plain("Page Sarah")).assertIsSelected()
        }

        cards.forEach { assertNotNull(storedCard(it)) }
    }

    @Test
    fun aBlankNameDisablesMerge() {
        val box = collection("Blank church")
        card("Blank Sarah", box)
        card("Blank David", box)
        show()
        openCollection("Blank church")
        select("Blank Sarah", "Blank David")
        openMergePage()

        nameField().performTextReplacement("  ")

        compose.onNodeWithText(MERGE).assertIsNotEnabled()
    }

    @Test
    fun theMergePageAndTheTypedNameSurviveRecreation() {
        val box = collection("Turn merge church")
        card("Turn merge Sarah", box)
        card("Turn merge David", box)
        show()
        openCollection("Turn merge church")
        select("Turn merge Sarah", "Turn merge David")
        openMergePage()
        nameField().performTextReplacement("Turn merge family")

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText("Merge 2 Cards"), TIMEOUT)
        nameField().assertTextContains("Turn merge family")
    }

    @Test
    fun aCardThatIsGoneMergesNothingAndKeepsTheSelection() {
        val box = collection("Gone church")
        val sarah = card("Gone Sarah", box)
        val david = card("Gone David", box)
        val rosa = card("Gone Rosa", box)
        show()
        openCollection("Gone church")
        select("Gone Sarah", "Gone David", "Gone Rosa")
        openMergePage()

        CardMutations(database, preferences).delete(rosa)
        compose.onNodeWithText(MERGE).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Couldn't Merge Cards"), TIMEOUT)
        compose.onNodeWithText("OK").performClick()
        compose.waitUntilDoesNotExist(hasText("Couldn't Merge Cards"), TIMEOUT)
        compose.onNode(hasContentDescription(CLOSE_PAGE) and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntilDoesNotExist(hasText(MESSAGE), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("2 Selected"), TIMEOUT)
        assertNotNull(storedCard(sarah))
        assertNotNull(storedCard(david))
        assertEquals(0, PrayerStore(database).prayers(sarah).size)
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryNameWrapsInFullAndMergeCanBeReached() {
        val first = "Largest merge card of everyone who asked us to keep praying for their families"
        val second = "Largest merge card of the teams that serve among unreached people groups"
        val box = collection("Largest merge church")
        card(first, box)
        card(second, box)
        show()
        openCollection("Largest merge church")
        assertEquals(2f, compose.activity.resources.configuration.fontScale)
        // At this size the second card can be below the screen, where the list has not composed it.
        // The collection's list, which two panes show after that of Collections.
        val lists = compose.onAllNodes(hasScrollToNodeAction())
        val list = lists[lists.fetchSemanticsNodes().withIndex().maxBy { it.value.boundsInRoot.left }.index]
        list.performScrollToNode(plain(first))
        longPress(plain(first))
        list.performScrollToNode(plain(second))
        compose.onNode(plain(second)).performClick()
        openMergePage()

        compose.assertOnScreen(compose.onNodeWithText(MERGE))
        listOf(first, second).forEach { name ->
            val text = compose.onNode(hasText(name) and !hasSetTextAction() and hasAnyAncestor(isDialog()))
            text.performScrollTo()
            val layouts = mutableListOf<TextLayoutResult>()
            text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertTrue(name, !layout.hasVisualOverflow)
            assertEquals(name, name.length, layout.getLineEnd(layout.lineCount - 1))
        }
        compose.assertOnScreen(compose.onNodeWithText(MERGE))
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeTheNameLabelStandsAboveItsField() {
        val box = collection("Label merge church")
        card("Label merge Sarah", box)
        card("Label merge Ruth", box)
        show()
        openCollection("Label merge church")
        val lists = compose.onAllNodes(hasScrollToNodeAction())
        val list = lists[lists.fetchSemanticsNodes().withIndex().maxBy { it.value.boundsInRoot.left }.index]
        list.performScrollToNode(plain("Label merge Sarah"))
        longPress(plain("Label merge Sarah"))
        list.performScrollToNode(plain("Label merge Ruth"))
        compose.onNode(plain("Label merge Ruth")).performClick()
        openMergePage()

        val field = compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).fetchSemanticsNode()
        val label = compose.onNode(
            hasText("Name") and hasAnyAncestor(hasSetTextAction()),
            useUnmergedTree = true,
        ).fetchSemanticsNode()
        // A label above the field starts 4 dp in, and one on the field's own line 16 dp in.
        val limit = with(field.layoutInfo.density) { 8.dp.toPx() }
        assertTrue("Name is not above its field", label.positionInRoot.x - field.positionInRoot.x < limit)
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    /** From Home, by the Cards destination and the collection's row. */
    private fun openCollection(name: String) {
        compose.waitUntilAtLeastOneExists(hasText("Cards") and isSelectable(), TIMEOUT)
        compose.onNode(hasText("Cards") and isSelectable()).performClick()
        compose.waitUntilAtLeastOneExists(hasText(name), TIMEOUT)
        // The row and not the title of the pane beside it, which two panes fill with a collection.
        compose.onNode(hasText(name) and hasClickAction()).performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription(NEW_CARD), TIMEOUT)
        compose.waitUntilDoesNotExist(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate), TIMEOUT)
    }

    private fun card(label: String, substring: Boolean = false): SemanticsMatcher =
        hasContentDescription(label, substring = substring)

    private fun plain(title: String) = card("$title, No prayers yet")

    private fun longPress(card: SemanticsMatcher) {
        compose.onNode(card).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    /** Starts selection on the first of [titles] and taps the rest. */
    private fun select(vararg titles: String) {
        longPress(plain(titles.first()))
        titles.drop(1).forEach { compose.onNode(plain(it)).performClick() }
        compose.waitForIdle()
    }

    private fun openMenu() {
        compose.onNodeWithContentDescription(MORE).performClick()
        compose.waitUntilAtLeastOneExists(hasText(MERGE_ITEM), TIMEOUT)
    }

    private fun openMergePage() {
        openMenu()
        compose.onNodeWithText(MERGE_ITEM).performClick()
        compose.waitUntilAtLeastOneExists(hasText(MESSAGE), TIMEOUT)
    }

    private fun nameField() = compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))

    private fun inDialog(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT)
        compose.pressSystemBack()
    }

    private fun collection(name: String): Long = CollectionStore(database).create(name, now).id

    private fun card(title: String, boxId: Long): Long =
        CardMutations(database, preferences).create(CardDraft(title, boxId), now).id

    private fun prayer(cardId: Long, title: String): Long =
        PrayerStore(database).create(PrayerDraft(cardId, title), now)

    private fun storedCard(id: Long): PrayerCardRecord? = database.read { PrayerCardRecord.fetch(it, id) }

    private companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()

        const val NEW_CARD = "New Card"
        const val MORE = "More options"
        const val MERGE_ITEM = "Merge…"
        const val MERGE = "Merge"
        const val CLOSE_PAGE = "Close"
        const val MESSAGE = "All of their prayers move to this new card, including answered ones. " +
            "The original cards are deleted. This can't be undone."
        const val TIMEOUT = 10_000L
    }
}
