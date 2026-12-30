package com.multithreadedllc.prayercards

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import java.time.LocalDateTime
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val ROW = "Row "

/** What a recreated activity, and a folded and unfolded device, keep on screen. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RecreationTests {
    private val app = SeededAppRule()
    private val fold = FoldHelper()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(fold).around(app)

    private val compose get() = app.compose

    // The name of the running test, which the rule's prayer carries.
    private val testName get() = app.prayer.substringAfter(' ')

    private val database: PrayerDatabase
        get() {
            val application = instrumentation.targetContext.applicationContext as TestPracticingPrayerApplication
            return checkNotNull(application.replacement?.database)
        }

    @Test
    fun aListItsSearchAndItsChoiceComeBackThroughRecreation() {
        val row = searchAndScrollThePrayers()

        recreate()

        assertThePrayersAreKept(row)
    }

    @Test
    fun foldingAndUnfoldingKeepsTheSearchTheChoiceAndThePlaceInTheList() {
        app.awaitHome()
        fold.hold(Posture.Flat)
        val row = searchAndScrollThePrayers()

        fold.hold(Posture.Closed)
        assertThePrayersAreKept(row)
        fold.hold(Posture.Flat)
        assertThePrayersAreKept(row)
    }

    @Test
    fun aSelectionItsSheetAndItsDeleteQuestionComeBackThroughRecreation() {
        val collection = "Turned $testName"
        val title = "Kept $testName"
        val now = LocalDateTime.now()
        val boxId = CollectionStore(database).create(collection, now).id
        val cardId = CardMutations(database, AppPreferences(MemoryStore())).create(CardDraft(title, boxId), now).id
        val selected = app.compose.activity.getString(R.string.selected_count, 1)
        val moveTo = app.string(R.string.move_to)

        app.awaitHome()
        compose.onNode(app.destination(R.string.collections)).performClick()
        await(hasText(collection) and hasClickAction())
        compose.onNode(hasText(collection) and hasClickAction()).performClick()
        val card = hasContentDescription(title, substring = true)
        await(card)
        compose.onNode(card).performTouchInput { longClick() }
        await(hasText(selected))

        compose.onNodeWithContentDescription(moveTo).performClick()
        await(hasText(moveTo))
        recreate()
        await(hasText(moveTo))
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
        compose.waitUntilDoesNotExist(hasText(moveTo), TIMEOUT_MILLIS)
        compose.onNodeWithText(selected).assertIsDisplayed()

        val question = compose.activity.resources.getQuantityString(R.plurals.delete_cards_title, 1, 1)
        compose.onNodeWithContentDescription(app.string(R.string.delete)).performClick()
        await(hasText(question))
        recreate()
        await(hasText(question))
        assertNotNull(database.read { PrayerCardRecord.fetch(it, cardId) })

        compose.onNodeWithText(app.string(R.string.cancel)).performClick()
        await(card)
        compose.onNodeWithText(selected).assertIsDisplayed()
    }

    /**
     * Leaves "Prayers" searched, on "All" and scrolled down, and returns the title of the row at the top.
     */
    private fun searchAndScrollThePrayers(): String {
        val store = PrayerStore(database)
        val now = LocalDateTime.now()
        val card = CardMutations(database, AppPreferences(MemoryStore())).create(CardDraft("Rows $testName"), now)
        repeat(40) { store.create(PrayerDraft(card.id, "$ROW%02d $testName".format(it)), now) }

        app.awaitHome()
        compose.onNode(app.destination(R.string.prayers)).performClick()
        await(hasText(ROW, substring = true))
        compose.onNode(hasSetTextAction()).performTextInput(testName)
        compose.onNode(hasText(app.string(R.string.all)) and isSelectable()).performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        compose.waitForIdle()
        return compose.onAllNodes(hasText(ROW, substring = true) and hasClickAction())
            .fetchSemanticsNodes()
            .minBy { it.boundsInRoot.top }
            .config[SemanticsProperties.Text]
            .first { it.text.startsWith(ROW) }
            .text
    }

    private fun assertThePrayersAreKept(row: String) {
        await(hasText(row))
        compose.onNodeWithText(row).assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertTextContains(testName)
        compose.onNode(hasText(app.string(R.string.all)) and isSelectable()).assertIsSelected()
    }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
    }
}
