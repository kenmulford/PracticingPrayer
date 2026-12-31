package com.multithreadedllc.prayercards.cards

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.FoldHelper
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Posture
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SeededAppRule
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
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

/** A card's row on a page of cards. */
internal fun paneCard(title: String) = hasContentDescription(title, substring = true) and hasClickAction()

/** The row of the card that the other pane shows. */
internal fun markedPaneCard(title: String) = hasContentDescription(title, substring = true) and isSelected()

/** The header of a card's own page. */
internal fun paneCardHeader(title: String) = hasContentDescription(title, substring = true) and
    SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

/** Opens the collection [name] from Cards, and waits for its pane to list [firstCard]. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeTestRule.openPaneCollection(name: String, firstCard: String) {
    val row = hasText(name) and hasClickAction()
    waitUntilAtLeastOneExists(row, TIMEOUT_MILLIS)
    onNode(row).performClick()
    waitUntilAtLeastOneExists(paneCard(firstCard), TIMEOUT_MILLIS)
    waitForIdle()
}

/** Opens the card [title] from its row, and waits for its page. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeTestRule.openPaneCard(title: String) {
    waitUntilAtLeastOneExists(paneCard(title), TIMEOUT_MILLIS)
    onNode(paneCard(title)).performClick()
    waitUntilAtLeastOneExists(paneCardHeader(title), TIMEOUT_MILLIS)
    waitForIdle()
}

/**
 * Collections beside a collection, and a collection beside its card, in the app's own activity over a
 * database of one test's own. A test is skipped on a device with no room for two panes, and a test of the
 * fold on a device that has no fold.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CardsTwoPaneTests {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @get:Rule
    val testName = TestName()

    private val compose get() = app.compose

    private val church get() = "Church"

    private val work get() = "Work"

    // A collection lists its cards by title, so this one is first in Church.
    private val david get() = "David ${testName.methodName}"

    private val sarah get() = "Sarah ${testName.methodName}"

    private val ruth get() = "Ruth ${testName.methodName}"

    private val knee get() = "Knee ${testName.methodName}"

    // The seeded rule's own, which Loose Cards lists first of the collections.
    private val looseCard get() = "Card ${testName.methodName}"

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun addCollections() {
        val database = app.database
        val now = LocalDateTime.now()
        val collections = CollectionStore(database)
        val cards = CardMutations(database, AppPreferences(MemoryStore()))
        val churchId = collections.create(church, now).id
        cards.create(CardDraft(david, churchId), now)
        val sarahId = cards.create(CardDraft(sarah, churchId), now).id
        PrayerStore(database).create(PrayerDraft(sarahId, knee), now)
        cards.create(CardDraft(ruth, collections.create(work, now).id), now)
    }

    private fun row(name: String) = hasText(name) and hasClickAction()

    private fun markedRow(name: String) = hasText(name) and isSelected()

    private fun pageTitle(title: String) = hasText(title) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private val navigateUp get() = hasContentDescription(string(R.string.navigate_up))

    private val placeholder get() = hasText(string(R.string.select_a_collection))

    private fun selected(count: Int) = hasText(string(R.string.selected_count, count))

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

    private fun assertNavigateUps(count: Int) {
        compose.onAllNodes(navigateUp).assertCountEquals(count)
    }

    private fun openCollections() {
        addCollections()
        click(app.destination(R.string.cards))
        await(row(church))
    }

    private fun startWithTwoPanes() {
        app.awaitTwoPaneHome(foldable)
        openCollections()
    }

    @Test
    fun theFirstCollectionFillsThePaneAndTheOpenCollectionsRowIsMarked() {
        startWithTwoPanes()
        await(paneCard(looseCard))
        compose.onNode(markedRow(string(R.string.loose_cards))).assertIsDisplayed()
        compose.onNode(placeholder).assertDoesNotExist()
        assertNavigateUps(0)

        compose.openPaneCollection(church, sarah)

        compose.onNode(markedRow(church)).assertIsDisplayed()
        compose.onNode(row(work)).assertIsDisplayed()
        compose.onNode(placeholder).assertDoesNotExist()
        assertNavigateUps(0)

        compose.openPaneCollection(work, ruth)

        compose.onNode(markedRow(work)).assertIsDisplayed()
        compose.onNode(markedRow(church)).assertDoesNotExist()
        compose.onNode(paneCard(sarah)).assertDoesNotExist()
    }

    @Test
    fun aCardOpensBesideItsCollectionAndNavigateUpBringsCollectionsBack() {
        startWithTwoPanes()
        compose.openPaneCollection(church, sarah)

        compose.openPaneCard(sarah)

        compose.onNode(markedPaneCard(sarah)).assertIsDisplayed()
        compose.onNode(paneCard(david)).assertIsDisplayed()
        compose.onNode(row(work)).assertDoesNotExist()
        assertNavigateUps(1)
        val up = bounds(navigateUp)
        val page = bounds(paneCardHeader(sarah))
        assertTrue("Navigate up is not the collection's: $up, $page", up.right <= page.left + 1)

        compose.onNode(navigateUp).performClick()

        await(row(work))
        compose.onNode(paneCardHeader(sarah)).assertDoesNotExist()
        compose.onNode(markedRow(church)).assertIsDisplayed()
        assertNavigateUps(0)
    }

    @Test
    fun backRemovesTheTopPageFirstAndEndsOnHome() {
        startWithTwoPanes()
        compose.openPaneCollection(church, sarah)
        compose.openPaneCard(sarah)
        click(row(knee))
        await(pageTitle(knee))

        compose.pressSystemBack()

        await(paneCardHeader(sarah))
        awaitGone(pageTitle(knee))
        assertNavigateUps(1)

        compose.pressSystemBack()

        await(row(work))
        compose.onNode(paneCardHeader(sarah)).assertDoesNotExist()
        compose.onNode(markedRow(church)).assertIsDisplayed()

        compose.pressSystemBack()

        await(app.destination(R.string.home) and isSelected())

        click(app.destination(R.string.cards))

        await(markedRow(church))
        compose.onNode(paneCard(sarah)).assertIsDisplayed()
    }

    @Test
    fun aPageFromTheCardStaysInItsPaneUntilAnotherCardsRow() {
        startWithTwoPanes()
        compose.openPaneCollection(church, sarah)
        compose.openPaneCard(sarah)

        click(row(knee))
        await(pageTitle(knee))

        compose.onNode(markedPaneCard(sarah)).assertIsDisplayed()
        // The collection's, which closes the card, and the prayer's own.
        assertNavigateUps(2)

        compose.onNode(paneCard(sarah)).performClick()
        compose.waitForIdle()
        compose.onNode(pageTitle(knee)).assertIsDisplayed()

        compose.openPaneCard(david)

        awaitGone(pageTitle(knee))
        compose.onNode(markedPaneCard(david)).assertIsDisplayed()
        compose.onNode(markedPaneCard(sarah)).assertDoesNotExist()
        assertNavigateUps(1)
    }

    @Test
    fun aSearchResultOpensBesideTheResultsWithNoCollectionOpen() {
        startWithTwoPanes()
        compose.onNode(hasSetTextAction()).performTextInput("Sarah")

        click(row(sarah))
        await(paneCardHeader(sarah))

        compose.onNode(markedRow(sarah)).assertIsDisplayed()
        compose.onNode(placeholder).assertDoesNotExist()
        assertNavigateUps(0)
    }

    @Test
    fun selectingBesideACardLeavesItsPageAndBackEndsTheSelectionFirst() {
        startWithTwoPanes()
        compose.openPaneCollection(church, sarah)
        compose.openPaneCard(sarah)

        compose.onNode(paneCard(david)).performTouchInput { longClick() }
        await(selected(1))
        click(paneCard(sarah))
        await(selected(2))

        compose.onNode(paneCardHeader(sarah)).assertIsDisplayed()
        compose.onNode(paneCardHeader(david)).assertDoesNotExist()

        compose.pressSystemBack()

        awaitGone(selected(2))
        compose.onNode(paneCardHeader(sarah)).assertIsDisplayed()

        compose.pressSystemBack()

        await(row(work))
        compose.onNode(paneCardHeader(sarah)).assertDoesNotExist()
    }

    @Test
    fun anUprightFoldPartsThePanesOfBothPairs() {
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Upright).fold)
        openCollections()

        compose.openPaneCollection(church, sarah)

        val collectionRow = bounds(markedRow(church))
        val beside = bounds(paneCard(sarah))
        val left = fold.bounds.left + 1
        val right = fold.bounds.right - 1
        assertTrue("Collections are over the fold: $collectionRow, ${fold.bounds}", collectionRow.right <= left)
        assertTrue("The collection is over the fold: $beside, ${fold.bounds}", beside.left >= right)

        compose.openPaneCard(sarah)

        val collectionCard = bounds(markedPaneCard(sarah))
        val page = bounds(paneCardHeader(sarah))
        assertTrue("The collection is over the fold: $collectionCard, ${fold.bounds}", collectionCard.right <= left)
        assertTrue("The card is over the fold: $page, ${fold.bounds}", page.left >= right)
    }

    @Test
    fun aLevelFoldPutsTheCollectionAboveAndNavigateUpOnlyWhileACardIsOpen() {
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Level).fold)
        openCollections()
        val margin = 20 * compose.activity.resources.displayMetrics.density
        val above = fold.bounds.exactCenterY() - margin + 1
        val below = fold.bounds.exactCenterY() + margin - 1

        val filled = bounds(paneCard(looseCard))
        val collectionRow = bounds(row(church))
        assertTrue("The filled-in collection is at the fold: $filled, $above", filled.bottom <= above)
        assertTrue("Collections are at the fold: $collectionRow, $below", collectionRow.top >= below)
        assertNavigateUps(0)

        compose.openPaneCollection(church, david)

        val upper = bounds(paneCard(david))
        val lower = bounds(markedRow(church))
        assertTrue("The collection is at the fold: $upper, $above", upper.bottom <= above)
        assertTrue("Collections are at the fold: $lower, $below", lower.top >= below)
        assertNavigateUps(0)

        compose.openPaneCard(david)

        val kept = bounds(markedPaneCard(david))
        val page = bounds(paneCardHeader(david))
        val up = bounds(navigateUp)
        assertTrue("The collection is at the fold: $kept, $above", kept.bottom <= above)
        assertTrue("The card is at the fold: $page, $below", page.top >= below)
        assertTrue("Navigate up is not in the upper half: $up, $above", up.bottom <= above)

        compose.onNode(navigateUp).performClick()

        await(row(church))
        compose.onNode(paneCardHeader(david)).assertDoesNotExist()
        assertNavigateUps(0)
    }

    @Test
    fun foldingToOnePaneKeepsTheOpenCardAndTheWayBackThroughItsCollection() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        openCollections()
        compose.openPaneCollection(church, sarah)
        compose.openPaneCard(sarah)

        foldable.hold(Posture.Closed)

        await(paneCardHeader(sarah))
        compose.onNode(paneCard(david)).assertDoesNotExist()
        assertNavigateUps(1)

        compose.onNode(navigateUp).performClick()

        await(paneCard(sarah))
        compose.onNode(markedPaneCard(sarah)).assertDoesNotExist()
        compose.onNode(row(work)).assertDoesNotExist()

        compose.onNode(navigateUp).performClick()

        await(row(work))
        compose.onNode(markedRow(church)).assertDoesNotExist()
    }
}
