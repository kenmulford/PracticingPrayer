package com.multithreadedllc.prayercards.tags

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.AnnotatedString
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
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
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
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private fun sample(id: Long, name: String) =
    PrayerTagRecord(id, name, "#1E7870", isSystem = false, createdAtTicks = 0, updatedAtTicks = 0)

private val FAMILY = sample(2, "Family")
private val WORK = sample(3, "Work")

/**
 * The filter alone with tags that a test names, and on Prayers and Collections through the app over a
 * database of the test's own, whose tags, cards and prayers carry the test's name.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TagFilterTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private var selection by mutableStateOf(emptySet<Long>())

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private var services: AppServices? = null
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("TagFilterTests-${testName.methodName}")

    private val database: PrayerDatabase
        get() = checkNotNull(services?.database)

    @After
    fun closeDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    // A queue of its own, so that no message of an earlier test is shown first.
    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val snackbar = remember { AppSnackbar() }
        PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content) }
    }

    private fun showMenu(vararg tags: PrayerTagRecord) = compose.setContent {
        Themed { TagFilterMenu(tags.toList(), selection, onSelectionChange = { selection = it }) }
    }

    private fun string(id: Int, vararg arguments: Any) = compose.activity.getString(id, *arguments)

    private fun filterButton() = compose.onNodeWithContentDescription(string(R.string.filter))

    private fun stated(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    private val unstated = SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)

    private val sheetTitle
        get() = hasText(string(R.string.filter)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun choice(name: String) = compose.onNode(hasText(name) and isToggleable())

    private fun clearFilter() = compose.onNodeWithText(string(R.string.clear_filter))

    private fun openSheet() {
        compose.waitUntilAtLeastOneExists(
            hasContentDescription(string(R.string.filter)) and isEnabled(),
            TIMEOUT_MILLIS,
        )
        filterButton().performClick()
        compose.waitUntilAtLeastOneExists(sheetTitle, TIMEOUT_MILLIS)
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
    }

    private fun awaitSheetClosed() = compose.waitUntilDoesNotExist(sheetTitle, TIMEOUT_MILLIS)

    private fun closeWithBack() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
        awaitSheetClosed()
    }

    /** Taps high on the screen, clear of a sheet at the bottom. */
    private fun tapAboveTheSheet() {
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        val screen = compose.activity.resources.displayMetrics
        val downAt = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(
                downAt,
                SystemClock.uptimeMillis(),
                action,
                screen.widthPixels * 0.5f,
                screen.heightPixels * 0.12f,
                0,
            )
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        compose.waitForIdle()
    }

    private fun top(name: String) = choice(name).fetchSemanticsNode().positionInRoot.y

    private fun assertWrapsInFull(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue("$text is on one line", layout.lineCount > 1)
        assertFalse(text, layout.didOverflowHeight)
        (0 until layout.lineCount).forEach { assertFalse(text, layout.isLineEllipsized(it)) }
        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
    }

    @Test
    fun withNoTagTheButtonIsOffAndOpensNothing() {
        showMenu()

        filterButton().assertIsNotEnabled().assert(unstated).performClick()
        compose.waitForIdle()

        compose.onNode(sheetTitle).assertDoesNotExist()
    }

    @Test
    fun aRowIsOneCheckboxThatChecksItsTagAndClearFilterLeavesTheSheetOpen() {
        showMenu(FAMILY, WORK)
        filterButton().assertIsEnabled().assert(unstated)
        openSheet()
        clearFilter().assertDoesNotExist()

        listOf(FAMILY, WORK).forEach {
            choice(it.name)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
                // The color dot adds no words.
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                .assertHeightIsAtLeast(56.dp)
                .assertIsOff()
        }
        choice(WORK.name).performClick().assertIsOn()
        choice(FAMILY.name).performClick().assertIsOn()

        compose.runOnIdle { assertEquals(setOf(FAMILY.id, WORK.id), selection) }
        filterButton().assert(stated("Family, Work"))
        clearFilter().performClick()

        compose.runOnIdle { assertEquals(emptySet<Long>(), selection) }
        compose.onNode(sheetTitle).assertIsDisplayed()
        choice(FAMILY.name).assertIsOff()
        clearFilter().assertDoesNotExist()
        filterButton().assert(unstated)
    }

    @Test
    fun aSwipeDownATapOutsideAndSystemBackCloseTheSheetAndKeepTheChoice() {
        showMenu(FAMILY, WORK)
        openSheet()
        choice(FAMILY.name).performClick()

        val leaves = listOf<() -> Unit>(
            {
                compose.onNode(sheetTitle).performTouchInput {
                    swipe(center, center + Offset(0f, 2_000f), durationMillis = 200)
                }
                awaitSheetClosed()
            },
            {
                tapAboveTheSheet()
                awaitSheetClosed()
            },
            { closeWithBack() },
        )
        leaves.forEachIndexed { index, leave ->
            if (index > 0) openSheet()
            leave()
            compose.runOnIdle { assertEquals(setOf(FAMILY.id), selection) }
            filterButton().assert(stated(FAMILY.name))
        }
    }

    @Test
    fun theSheetScrollsToEveryTag() {
        showMenu(*(1L..40L).map { sample(it, "Tag $it") }.toTypedArray())
        openSheet()

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Tag 40") and isToggleable())

        choice("Tag 40").assertIsDisplayed().performClick().assertIsOn()
    }

    private fun openServices() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        services = opened
    }

    private fun showApp() {
        val opened = checkNotNull(services)
        compose.setContent { Themed { AppShell(opened) } }
        compose.onNode(destination(R.string.home)).assertIsSelected()
    }

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun choose(label: Int) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun await(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun awaitGone(text: String) = compose.waitUntilDoesNotExist(hasText(text), TIMEOUT_MILLIS)

    private fun search(text: String) {
        compose.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun tag(name: String) = TagStore(database).createTag(name, "#1E7870", now).id

    private fun card(
        title: String,
        boxId: Long = 0,
        mode: CardProtectionMode = CardProtectionMode.Unprotected,
    ) = CardMutations(database, preferences).create(CardDraft(title, boxId, mode), now).id

    private fun prayer(cardId: Long, title: String, vararg tagIds: Long) =
        PrayerStore(database).create(PrayerDraft(cardId, title, tagIds = tagIds.toList()), now)

    @Test
    fun theChosenTagsNarrowPrayersUntilClearFilterAndSurviveRestoration() {
        openServices()
        val name = testName.methodName
        val family = "Family $name"
        val work = "Work $name"
        val card = card("Card $name")
        prayer(card, "Home $name", tag(family))
        prayer(card, "Office $name", tag(work))
        prayer(card, "Plain $name")
        prayer(card("Locked $name", mode = CardProtectionMode.LockedVisible), "Secret $name", tag("Kept $name"))
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { AppShell(checkNotNull(services)) } }
        compose.onNode(destination(R.string.home)).assertIsSelected()
        choose(R.string.prayers)
        await("Plain $name")

        openSheet()
        val order = listOf(TagStore.recentlyNotifiedName, family, "Kept $name", work)
        assertEquals(order, order.sortedBy { top(it) })
        choice(family).performClick()

        // The list behind the sheet changes while the sheet stays.
        awaitGone("Plain $name")
        compose.onNode(row("Home $name")).assertIsDisplayed()
        compose.onNode(row("Office $name")).assertDoesNotExist()
        choice(family).assertIsOn()
        choice(work).performClick()
        await("Office $name")
        choice("Kept $name").performClick()
        compose.onNode(row("Secret $name")).assertDoesNotExist()
        compose.onNodeWithText("Filtered by", substring = true).assertDoesNotExist()

        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntilAtLeastOneExists(sheetTitle, TIMEOUT_MILLIS)
        choice(family).assertIsOn()
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
        closeWithBack()

        filterButton().assert(stated("$family, Kept $name, $work"))
        compose.onNode(row("Plain $name")).assertDoesNotExist()
        openSheet()
        clearFilter().performClick()

        await("Plain $name")
        compose.onNode(sheetTitle).assertIsDisplayed()
        closeWithBack()
        compose.onNode(row("Home $name")).assertIsDisplayed()
        compose.onNode(row("Office $name")).assertIsDisplayed()
        filterButton().assert(unstated)
    }

    @Test
    fun theChosenTagsGroupTheMatchingCardsOnCollectionsOnly() {
        openServices()
        val name = testName.methodName
        val family = "Family $name"
        val familyId = tag(family)
        val churchName = "Church"
        // Two panes open the first collection beside this list, and its cards would be read with the list's.
        CollectionStore(database).create("Aaa", now)
        val church = CollectionStore(database).create(churchName, now).id
        prayer(card("Tagged $name", church), "Praying $name", familyId)
        prayer(card("Untagged $name", church), "Waiting $name")
        val answered = prayer(card("Answered only $name", church), "Thankful $name", familyId)
        PrayerStore(database).markAnswered(answered, now = now)
        prayer(card("Locked $name", church, CardProtectionMode.LockedVisible), "Secret $name", familyId)
        showApp()
        choose(R.string.cards)
        await(churchName)

        openSheet()
        choice(family).performClick()

        await(string(R.string.name_and_count, churchName, 1))
        closeWithBack()
        compose.onNodeWithText(string(R.string.filtered_by, family)).assertIsDisplayed()
        compose.onNodeWithText("Tagged $name").assertIsDisplayed()
        listOf("Untagged $name", "Answered only $name", "Locked $name", "Protected")
            .forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        filterButton().assert(stated(family))

        // Prayers has its own choice.
        choose(R.string.prayers)
        await("Waiting $name")
        filterButton().assert(unstated)

        choose(R.string.cards)
        await(string(R.string.filtered_by, family))
        filterButton().assert(stated(family))
        openSheet()
        choice(family).assertIsOn().performClick()

        await(churchName)
        awaitGone(string(R.string.filtered_by, family))
        closeWithBack()
        compose.onNode(row(churchName)).assertIsDisplayed()
    }

    @Test
    fun aFilterWithNoMatchSaysSoOnEachScreen() {
        openServices()
        val name = testName.methodName
        val unused = "Unused $name"
        tag(unused)
        val church = CollectionStore(database).create("Church $name", now).id
        prayer(card("Card $name", church), "Praying $name")
        showApp()
        choose(R.string.prayers)
        await("Praying $name")

        openSheet()
        choice(unused).performClick()
        await(string(R.string.no_matching_prayers))
        closeWithBack()

        listOf(R.string.active, R.string.answered, R.string.all).forEach { segment ->
            compose.onNode(hasText(string(segment)) and hasClickAction()).performClick()
            await(string(R.string.no_matching_prayers))
            compose.onNodeWithText(string(R.string.no_prayers_with_selected_tags)).assertIsDisplayed()
            compose.onNodeWithText(string(R.string.clear_filter)).assertDoesNotExist()
            compose.onNodeWithText(string(R.string.add_prayer)).assertDoesNotExist()
        }
        search("zz")
        await(string(R.string.no_results_for, "zz"))
        compose.onNodeWithText(string(R.string.check_spelling)).assertIsDisplayed()

        choose(R.string.cards)
        await("Church $name")
        search("zz")
        await(string(R.string.no_results_for, "zz"))
        compose.onNodeWithText("Filtered by", substring = true).assertDoesNotExist()
        search("")
        await("Church $name")
        openSheet()
        choice(unused).performClick()
        await(string(R.string.no_matching_cards))
        closeWithBack()

        val line = string(R.string.filtered_by, unused)
        assertBetweenTheSearchBarAnd(line, string(R.string.no_matching_cards))
        compose.onNodeWithText(string(R.string.no_cards_with_selected_tags)).assertIsDisplayed()
        compose.onNodeWithContentDescription(string(R.string.add_a_card_or_a_collection)).assertIsDisplayed()
        search("zz")
        await(string(R.string.no_results_for, "zz"))
        assertBetweenTheSearchBarAnd(line, string(R.string.no_results_for, "zz"))
        search("")
        await(string(R.string.no_matching_cards))
        clearFilter().performClick()

        await("Church $name")
        compose.onNodeWithText("Filtered by", substring = true).assertDoesNotExist()
        compose.onNode(row("Church $name")).assertIsDisplayed()
        filterButton().assert(unstated)
    }

    private fun assertBetweenTheSearchBarAnd(line: String, words: String) {
        compose.onNodeWithText(line).assertIsDisplayed()
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        val drawn = compose.onNodeWithText(line).fetchSemanticsNode().boundsInRoot
        val under = compose.onNodeWithText(words).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "$line is not between the search bar and $words: $field, $drawn, $under",
            field.bottom <= drawn.top && drawn.bottom <= under.top,
        )
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeTheLineOverNoMatchWrapsAndClearFilterCanBeReached() {
        openServices()
        val unused = "Largest, the people who asked us to keep praying"
        tag(unused)
        card("Card ${testName.methodName}")
        showApp()
        choose(R.string.cards)
        openSheet()
        compose.onNode(hasScrollToNodeAction() and hasAnyDescendant(isToggleable()))
            .performScrollToNode(hasText(unused) and isToggleable())
        choice(unused).performClick()
        closeWithBack()

        val line = string(R.string.filtered_by, unused)
        await(line)
        assertWrapsInFull(line)
        clearFilter().performScrollTo()
        compose.assertOnScreen(clearFilter())
        clearFilter().performClick()
        awaitGone(line)
    }

    @Test
    fun aDeletedTagLeavesTheFilterOnTheNextReturn() {
        openServices()
        val name = testName.methodName
        val family = "Family $name"
        val familyId = tag(family)
        val card = card("Card $name")
        prayer(card, "Home $name", familyId)
        prayer(card, "Plain $name")
        showApp()
        choose(R.string.prayers)
        await("Plain $name")
        openSheet()
        choice(family).performClick()
        awaitGone("Plain $name")
        closeWithBack()

        choose(R.string.home)
        TagStore(database).deleteTag(familyId)
        choose(R.string.prayers)

        await("Plain $name")
        compose.onNode(row("Home $name")).assertIsDisplayed()
        filterButton().assert(unstated)
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeLongTagNamesWrapAndEveryTagCanBeReached() {
        openServices()
        val name = testName.methodName
        val tags = (1..4).map { "Largest $it, the people who asked us to keep praying" }
        val card = card("Card $name")
        prayer(card, "Praying $name", *tags.map(::tag).toLongArray())
        showApp()
        choose(R.string.cards)
        compose.assertOnScreen(filterButton())

        openSheet()
        // The list behind the sheet scrolls too, and holds no checkbox.
        val sheetList = compose.onNode(hasScrollToNodeAction() and hasAnyDescendant(isToggleable()))
        tags.forEach {
            sheetList.performScrollToNode(hasText(it) and isToggleable())
            choice(it).performClick()
        }
        assertWrapsInFull(tags.last())
        closeWithBack()

        val line = string(R.string.filtered_by, tags.joinToString())
        await(line)
        assertWrapsInFull(line)
    }
}
