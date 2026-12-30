package com.multithreadedllc.prayercards.tags

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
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
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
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
 * Tags beside the chosen tag's prayers, in the app's own activity over a database of one test's own. A test is
 * skipped on a device with no room for two panes, and a test of the fold on a device that has no fold.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TagsTwoPaneTests {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @get:Rule
    val testName = TestName()

    private val compose get() = app.compose

    private val family get() = "Family ${testName.methodName}"

    private val work get() = "Work ${testName.methodName}"

    private val familyPrayer get() = "Peace ${testName.methodName}"

    private val workPrayer get() = "Focus ${testName.methodName}"

    private fun string(id: Int) = compose.activity.getString(id)

    private fun addTags() {
        val services = checkNotNull(
            (instrumentation.targetContext.applicationContext as TestPracticingPrayerApplication).replacement,
        )
        val database = checkNotNull(services.database)
        val now = LocalDateTime.now()
        val tags = TagStore(database)
        val familyId = tags.createTag(family, "#B84040", now).id
        val workId = tags.createTag(work, "#2E5A9A", now).id
        val card = CardMutations(database, AppPreferences(MemoryStore()))
            .create(CardDraft("Tagged ${testName.methodName}"), now).id
        val prayers = PrayerStore(database)
        prayers.create(PrayerDraft(card, familyPrayer, tagIds = listOf(familyId)), now)
        prayers.create(PrayerDraft(card, workPrayer, tagIds = listOf(workId)), now)
    }

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun marked(title: String) = hasText(title) and isSelected()

    private fun counted(tag: String, count: Int) = row(tag) and
        hasContentDescription(compose.activity.resources.getQuantityString(R.plurals.prayer_count, count, count))

    private val navigateUp get() = hasContentDescription(string(R.string.navigate_up))

    private val editTag get() = hasContentDescription(string(R.string.edit_tag))

    private val placeholder get() = hasText(string(R.string.select_a_tag))

    private fun choice(id: Int) = hasText(string(id)) and isSelectable()

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun awaitGone(matcher: SemanticsMatcher) = compose.waitUntilDoesNotExist(matcher, TIMEOUT_MILLIS)

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
    }

    private fun longPress(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performTouchInput { longClick() }
    }

    private fun bounds(matcher: SemanticsMatcher): Rect {
        await(matcher)
        return compose.onNode(matcher).fetchSemanticsNode().boundsInRoot
    }

    private fun openTags() {
        click(app.destination(R.string.tags))
        await(row(family))
    }

    private fun startWithTwoPanes() {
        app.awaitHome()
        // A foldable's cover screen is opened. A phone has no fold states, so this skips the test there.
        if (compose.activity.resources.configuration.screenWidthDp < TWO_PANE_DP) foldable.hold(Posture.Flat)
        addTags()
        openTags()
    }

    private fun choose(tag: String, prayer: String) {
        click(row(tag))
        await(row(prayer))
        compose.waitForIdle()
    }

    @Test
    fun theEmptyPaneAsksForATagAndTheChosenTagsRowIsMarkedBesideItsPrayers() {
        startWithTwoPanes()
        await(placeholder)
        compose.onNode(placeholder).assertIsDisplayed()

        choose(family, familyPrayer)

        compose.onNode(marked(family)).assertIsDisplayed()
        compose.onNode(row(work)).assertIsDisplayed()
        compose.onNode(editTag).assertIsDisplayed()
        compose.onNode(placeholder).assertDoesNotExist()
        compose.onNode(navigateUp).assertDoesNotExist()

        click(choice(R.string.all))
        choose(work, workPrayer)

        compose.onNode(marked(work)).assertIsDisplayed()
        compose.onNode(marked(family)).assertDoesNotExist()
        compose.onNode(row(familyPrayer)).assertDoesNotExist()
        compose.onNode(choice(R.string.active)).assertIsSelected()
    }

    @Test
    fun aPageOpenedFromTheTagsPrayersStaysInItsPaneUntilBack() {
        startWithTwoPanes()
        choose(family, familyPrayer)

        click(row(familyPrayer))
        await(navigateUp)
        compose.onNode(marked(family)).performClick()
        compose.waitForIdle()

        compose.onNode(navigateUp).assertIsDisplayed()
        compose.onNode(marked(family)).assertIsDisplayed()

        compose.pressSystemBack()

        await(editTag)
        awaitGone(navigateUp)

        compose.pressSystemBack()

        await(placeholder)
        compose.onNode(marked(family)).assertDoesNotExist()
        compose.onNode(row(family)).assertIsDisplayed()
    }

    @Test
    fun anAnswerInTheSecondPaneUpdatesTheTagsCount() {
        startWithTwoPanes()
        choose(family, familyPrayer)
        await(counted(family, 1))

        longPress(row(familyPrayer))
        click(hasText(string(R.string.mark_answered)) and hasClickAction())

        await(counted(family, 0))
        awaitGone(row(familyPrayer))
    }

    @Test
    fun deletingTheOpenTagFromItsRowEmptiesThePaneAndThePageOverTheTag() {
        startWithTwoPanes()
        choose(family, familyPrayer)
        click(row(familyPrayer))
        await(navigateUp)
        val delete = hasText(string(R.string.delete_tag)) and hasClickAction()

        longPress(marked(family))
        click(delete)
        click(delete and hasAnyAncestor(isDialog()))

        await(placeholder)
        awaitGone(row(family))
        compose.onNode(navigateUp).assertDoesNotExist()
        compose.onNode(row(work)).assertIsDisplayed()
    }

    @Test
    fun anUprightFoldPartsTheTagsFromTheChosenTagsPrayers() {
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Upright).fold)
        addTags()
        openTags()

        choose(family, familyPrayer)

        val row = bounds(marked(family))
        val page = bounds(editTag)
        assertTrue("The list is over the fold: $row, ${fold.bounds}", row.right <= fold.bounds.left + 1)
        assertTrue("The tag's page is over the fold: $page, ${fold.bounds}", page.left >= fold.bounds.right - 1)
    }

    @Test
    fun aLevelFoldPutsTheTagsAboveTheChosenTagsPrayersAndKeepsBothOffTheFold() {
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Level).fold)
        addTags()
        openTags()

        choose(family, familyPrayer)

        val middle = fold.bounds.exactCenterY()
        val margin = 20 * compose.activity.resources.displayMetrics.density
        val row = bounds(marked(family))
        val bar = bounds(editTag)
        assertTrue("The list is at the fold: $row, $middle", row.bottom <= middle - margin + 1)
        assertTrue("The tag's page is at the fold: $bar, $middle", bar.top >= middle + margin - 1)
    }

    @Test
    fun foldingToOnePaneAndBackKeepsTheOpenTagAndItsChoice() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        addTags()
        openTags()
        choose(family, familyPrayer)
        click(choice(R.string.all))

        foldable.hold(Posture.Closed)

        await(navigateUp)
        compose.onNode(editTag).assertIsDisplayed()
        compose.onNode(row(work)).assertDoesNotExist()
        compose.onNode(choice(R.string.all)).assertIsSelected()

        foldable.hold(Posture.Flat)

        await(marked(family))
        awaitGone(navigateUp)
        compose.onNode(row(work)).assertIsDisplayed()
        compose.onNode(choice(R.string.all)).assertIsSelected()
    }
}
