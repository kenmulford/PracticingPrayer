package com.multithreadedllc.prayercards.prayers

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.FoldHelper
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Posture
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SeededAppRule
import com.multithreadedllc.prayercards.TestPracticingPrayerApplication
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.pressSystemBack
import java.time.LocalDateTime
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** The width from which a window with no fold shows two panes. */
private const val TWO_PANE_DP = 840

/**
 * Prayers beside the open prayer, in the app's own activity over a database of one test's own. A test is
 * skipped on a device with no room for two panes, and a test of the fold on a device that has no fold.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayersPanesTests {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @get:Rule
    val testName = TestName()

    private val compose get() = app.compose

    private val first get() = app.prayer

    private val second get() = "Second ${testName.methodName}"

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    // On another card than the first prayer's, so that the first one's card page does not list it.
    private fun addSecondPrayer() {
        val services = checkNotNull(
            (instrumentation.targetContext.applicationContext as TestPracticingPrayerApplication).replacement,
        )
        val database = checkNotNull(services.database)
        val now = LocalDateTime.now()
        val card = CardMutations(database, AppPreferences(MemoryStore()))
            .create(CardDraft("Other ${testName.methodName}"), now).id
        PrayerStore(database).create(PrayerDraft(card, second), now)
    }

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun marked(title: String) = hasText(title) and isSelected()

    private fun pageTitle(title: String) = hasText(title) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private val navigateUp get() = hasContentDescription(string(R.string.navigate_up))

    private val placeholder get() = hasText(string(R.string.select_a_prayer))

    private val cardLink get() = hasText(string(R.string.card)) and hasClickAction()

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun awaitGone(matcher: SemanticsMatcher) = compose.waitUntilDoesNotExist(matcher, TIMEOUT_MILLIS)

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
    }

    private fun bounds(matcher: SemanticsMatcher): Rect {
        await(matcher)
        return compose.onNode(matcher).fetchSemanticsNode().boundsInRoot
    }

    private fun openPrayers() {
        click(app.destination(R.string.prayers))
        await(row(first))
    }

    private fun startWithTwoPanes() {
        app.awaitHome()
        // A foldable's cover screen is opened. A phone has no fold states, so this skips the test there.
        if (compose.activity.resources.configuration.screenWidthDp < TWO_PANE_DP) foldable.hold(Posture.Flat)
        addSecondPrayer()
        openPrayers()
    }

    private fun open(title: String) {
        click(row(title))
        await(pageTitle(title))
        compose.waitForIdle()
    }

    @Test
    fun theEmptyPaneAsksForAPrayerAndTheChosenPrayersRowIsMarked() {
        startWithTwoPanes()
        await(placeholder)
        compose.onNode(placeholder).assertIsDisplayed()

        open(first)

        compose.onNode(marked(first)).assertIsDisplayed()
        compose.onNode(row(second)).assertIsDisplayed()
        compose.onNode(placeholder).assertDoesNotExist()
        compose.onNode(navigateUp).assertDoesNotExist()

        open(second)

        compose.onNode(marked(second)).assertIsDisplayed()
        compose.onNode(marked(first)).assertDoesNotExist()
        compose.onNode(pageTitle(first)).assertDoesNotExist()
    }

    @Test
    fun backEmptiesThePaneAndThenGoesToHome() {
        startWithTwoPanes()
        open(first)

        compose.pressSystemBack()

        await(placeholder)
        compose.onNode(row(first)).assertIsDisplayed()
        compose.onNode(marked(first)).assertDoesNotExist()

        compose.pressSystemBack()

        await(app.destination(R.string.home) and isSelected())
    }

    @Test
    fun aPageOpenedFromThePrayerStaysInItsPaneUntilBackOrAnotherRow() {
        startWithTwoPanes()
        open(first)

        click(cardLink)
        await(navigateUp)

        compose.onNode(marked(first)).assertIsDisplayed()
        compose.onNode(row(second)).assertIsDisplayed()

        compose.onNode(marked(first)).performClick()
        compose.waitForIdle()
        compose.onNode(navigateUp).assertIsDisplayed()

        compose.pressSystemBack()
        await(pageTitle(first))
        awaitGone(navigateUp)

        click(cardLink)
        await(navigateUp)
        open(second)

        compose.onNode(navigateUp).assertDoesNotExist()
        compose.onNode(marked(second)).assertIsDisplayed()
    }

    @Test
    fun aMarkInThePaneTakesTheRowOffTheActiveListAndReportsOnce() {
        startWithTwoPanes()
        open(first)

        compose.onNode(hasText(string(R.string.mark_answered)) and hasClickAction())
            .performScrollTo()
            .performClick()

        awaitGone(row(first))
        await(hasText(string(R.string.prayer_marked_answered)))
        compose.onAllNodes(hasText(string(R.string.prayer_marked_answered))).assertCountEquals(1)
        compose.onNode(pageTitle(first)).assertExists()
        compose.onNode(row(second)).assertIsDisplayed()
    }

    @Test
    fun deletingTheOpenPrayerFromItsPageEmptiesThePane() {
        startWithTwoPanes()
        open(first)
        val delete = hasText(string(R.string.delete_prayer)) and hasClickAction()

        compose.onNode(delete).performScrollTo().performClick()
        click(delete and hasAnyAncestor(isDialog()))

        await(placeholder)
        awaitGone(row(first))
        await(hasText(string(R.string.prayer_deleted)))
        compose.onAllNodes(hasText(string(R.string.prayer_deleted))).assertCountEquals(1)
        compose.onNode(row(second)).assertIsDisplayed()
    }

    @Test
    fun deletingTheOpenPrayerFromTheListEmptiesThePaneOfItsCardPageToo() {
        startWithTwoPanes()
        open(first)
        click(cardLink)
        await(navigateUp)

        compose.onNode(marked(first)).performTouchInput { longClick() }
        click(hasText(string(R.string.delete)) and hasClickAction())
        click(hasText(string(R.string.delete_prayer)) and hasClickAction() and hasAnyAncestor(isDialog()))

        await(placeholder)
        compose.onNode(navigateUp).assertDoesNotExist()
        compose.onNode(row(second)).assertIsDisplayed()
    }

    @Test
    fun anUprightFoldPartsTheListFromThePrayer() {
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Upright).fold)
        addSecondPrayer()
        openPrayers()

        open(first)

        val row = bounds(marked(first))
        val page = bounds(pageTitle(first))
        assertTrue("The list is over the fold: $row, ${fold.bounds}", row.right <= fold.bounds.left + 1)
        assertTrue("The prayer is over the fold: $page, ${fold.bounds}", page.left >= fold.bounds.right - 1)
    }

    @Test
    fun aLevelFoldPutsTheListAboveThePrayerAndKeepsBothOffTheFold() {
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Level).fold)
        addSecondPrayer()
        openPrayers()

        open(first)

        val middle = fold.bounds.exactCenterY()
        val margin = 20 * compose.activity.resources.displayMetrics.density
        val row = bounds(marked(first))
        val bar = bounds(hasContentDescription(string(R.string.edit_prayer)))
        assertTrue("The list is at the fold: $row, $middle", row.bottom <= middle - margin + 1)
        assertTrue("The prayer is at the fold: $bar, $middle", bar.top >= middle + margin - 1)
    }

    @Test
    fun foldingToOnePaneKeepsTheOpenPrayerAndTheListsChoices() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        addSecondPrayer()
        openPrayers()
        val all = hasText(string(R.string.all)) and isSelectable()
        click(all)
        open(first)

        foldable.hold(Posture.Closed)

        await(navigateUp)
        compose.onNode(pageTitle(first)).assertIsDisplayed()
        compose.onNode(row(second)).assertDoesNotExist()

        compose.onNode(navigateUp).performClick()

        await(row(second))
        compose.onNode(row(first)).assertIsDisplayed()
        compose.onNode(marked(first)).assertDoesNotExist()
        compose.onNode(all).assertIsSelected()
    }
}
