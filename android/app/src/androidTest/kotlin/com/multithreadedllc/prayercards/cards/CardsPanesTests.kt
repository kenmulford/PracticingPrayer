package com.multithreadedllc.prayercards.cards

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.FoldHelper
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Posture
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SeededAppRule
import com.multithreadedllc.prayercards.TWO_PANE_DP
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import java.time.LocalDateTime
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/**
 * What each pane of Cards shows when nothing was tapped, a filter matches nothing, the open collection or card
 * goes, or the device folds, in the app's own activity over a database of one test's own. A test is skipped on
 * a device with no room for two panes, and a test of the fold on a device that has no fold.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CardsPanesTests {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(foldable).around(app)

    @get:Rule
    val testName = TestName()

    private val compose get() = app.compose

    private val services get() = app.services

    private val database: PrayerDatabase get() = app.database

    private val mutations get() = CardMutations(database, AppPreferences(MemoryStore()))

    // The seeded rule's own card, which Loose Cards lists.
    private val looseCard get() = "Card ${testName.methodName}"

    private val church get() = "Church"

    private val vault get() = "Vault"

    private val work get() = "Work"

    // A collection lists its cards by title, so this one is first in Church.
    private val david get() = "David ${testName.methodName}"

    private val sarah get() = "Sarah ${testName.methodName}"

    private val ruth get() = "Ruth ${testName.methodName}"

    private val secret get() = "Secret ${testName.methodName}"

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun addCollections() {
        val now = LocalDateTime.now()
        val collections = CollectionStore(database)
        val churchId = collections.create(church, now).id
        mutations.create(CardDraft(david, churchId), now)
        val sarahId = mutations.create(CardDraft(sarah, churchId), now).id
        PrayerStore(database).create(PrayerDraft(sarahId, "Knee ${testName.methodName}"), now)
        mutations.create(CardDraft(ruth, collections.create(work, now).id), now)
    }

    private fun addVault() {
        val now = LocalDateTime.now()
        val collections = CollectionStore(database)
        val id = collections.create(vault, now).id
        mutations.create(CardDraft(secret, id), now)
        collections.setProtection(id, true, CardProtectionMode.LockedVisible, now, ownerVerified = false)
    }

    private fun deleteSeededCard() {
        database.cardList(isSessionUnlocked = false).sections.flatMap { it.cards }
            .forEach { mutations.delete(it.card.id) }
    }

    private fun row(name: String) = hasText(name) and hasClickAction()

    private fun markedRow(name: String) = hasText(name) and isSelected()

    private fun button(label: Int) = hasText(string(label)) and hasClickAction()

    private val navigateUp get() = hasContentDescription(string(R.string.navigate_up))

    private val more get() = hasContentDescription(string(R.string.more_options))

    private val placeholder get() = hasText(string(R.string.select_a_collection))

    private fun selected(count: Int) = hasText(string(R.string.selected_count, count))

    private val sheetTitle
        get() = hasText(string(R.string.filter)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun awaitGone(matcher: SemanticsMatcher) = compose.waitUntilDoesNotExist(matcher, TIMEOUT_MILLIS)

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
    }

    private fun bounds(matcher: SemanticsMatcher) = compose.onNode(matcher).fetchSemanticsNode().boundsInRoot

    private fun assertShown(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).assertIsDisplayed()
    }

    private fun assertNavigateUps(count: Int) {
        compose.onAllNodes(navigateUp).assertCountEquals(count)
    }

    /** The match furthest to the end, which of two panes side by side is the card's own page. */
    private fun last(matcher: SemanticsMatcher) = furthest(matcher) { it.maxBy { (_, left) -> left } }

    /** The match nearest the start, which of two panes side by side is the collection beside the card. */
    private fun first(matcher: SemanticsMatcher) = furthest(matcher) { it.minBy { (_, left) -> left } }

    private fun furthest(
        matcher: SemanticsMatcher,
        pick: (List<IndexedValue<Float>>) -> IndexedValue<Float>,
    ): SemanticsNodeInteraction {
        await(matcher)
        val nodes = compose.onAllNodes(matcher)
        val lefts = nodes.fetchSemanticsNodes().map { it.boundsInRoot.left }
        return nodes[pick(lefts.withIndex().toList()).index]
    }

    private fun openCards() {
        click(app.destination(R.string.cards))
        compose.waitForIdle()
    }

    private fun startWithTwoPanes() {
        app.awaitTwoPaneHome(foldable)
    }

    private fun chooseUnusedTag() {
        val tag = "Unused ${testName.methodName}"
        TagStore(database).createTag(tag, "#1E7870", LocalDateTime.now())
        openCards()
        click(hasContentDescription(string(R.string.filter)) and isEnabled())
        await(sheetTitle)
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
        click(hasText(tag) and isToggleable())
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        compose.pressSystemBack()
        awaitGone(sheetTitle)
    }

    @Test
    fun theFilledInCollectionIsTheFirstRowAndASearchKeepsItAndTheChosenOne() {
        startWithTwoPanes()
        addCollections()
        openCards()
        val loose = string(R.string.loose_cards)

        assertShown(paneCard(looseCard))
        assertShown(markedRow(loose))
        val first = bounds(markedRow(loose))
        val next = bounds(row(church))
        assertTrue("The marked row is not the first: $first, $next", first.top < next.top)

        compose.onNode(hasSetTextAction()).performTextInput("Sarah")

        assertShown(row(sarah))
        compose.onNode(paneCard(looseCard)).assertIsDisplayed()

        compose.onNode(hasSetTextAction()).performTextReplacement("")
        compose.openPaneCollection(church, sarah)
        compose.onNode(hasSetTextAction()).performTextInput("zz")
        compose.waitForIdle()

        compose.onNode(paneCard(sarah)).assertIsDisplayed()
        compose.onNode(paneCard(looseCard)).assertDoesNotExist()
    }

    @Test
    fun aTagFilterWithNoMatchSaysSoInCollectionsAndKeepsTheOtherPane() {
        startWithTwoPanes()
        chooseUnusedTag()
        val none = hasText(string(R.string.no_matching_cards))

        assertShown(none)
        compose.onNode(hasText(string(R.string.no_cards_with_selected_tags))).assertIsDisplayed()
        compose.onNode(button(R.string.clear_filter)).assertIsDisplayed()
        compose.onNode(paneCard(looseCard)).assertIsDisplayed()

        compose.openPaneCard(looseCard)
        compose.onNode(markedPaneCard(looseCard)).assertIsDisplayed()
        click(navigateUp)

        assertShown(none)
        compose.onNode(paneCard(looseCard)).assertIsDisplayed()
    }

    @Test
    fun deletingTheOpenCardFromItsPageClosesItsPane() {
        startWithTwoPanes()
        addCollections()
        openCards()
        compose.openPaneCollection(church, sarah)
        compose.openPaneCard(sarah)

        last(more).performClick()
        click(button(R.string.delete_ellipsis))
        click(button(R.string.delete_card))

        awaitGone(paneCardHeader(sarah))
        awaitGone(paneCard(sarah))
        compose.onNode(paneCard(david)).assertIsDisplayed()
        assertShown(markedRow(church))
    }

    @Test
    fun archivingTheOpenCardFromASelectionClosesItsPaneAndCollectionsShowsTheWrite() {
        startWithTwoPanes()
        addCollections()
        openCards()
        compose.openPaneCollection(church, sarah)
        compose.openPaneCard(sarah)

        compose.onNode(paneCard(david)).performTouchInput { longClick() }
        await(selected(1))
        click(paneCard(sarah))
        await(selected(2))
        click(hasContentDescription(string(R.string.archive)) and hasClickAction())

        awaitGone(paneCardHeader(sarah))
        assertShown(row(string(R.string.archived_cards)))
        assertShown(markedRow(church))
    }

    @Test
    fun deletingTheLastCardLeavesNoCollectionOpen() {
        startWithTwoPanes()
        openCards()
        compose.openPaneCard(looseCard)

        last(more).performClick()
        click(button(R.string.delete_ellipsis))
        click(button(R.string.delete_card))

        awaitGone(paneCardHeader(looseCard))
        assertShown(hasText(string(R.string.no_prayer_cards)))
        assertShown(placeholder)
        compose.onNode(markedRow(string(R.string.loose_cards))).assertDoesNotExist()
    }

    @Test
    fun withNoCardAtAllCollectionsOffersAddCardBesideAnEmptyPane() {
        startWithTwoPanes()
        deleteSeededCard()
        openCards()

        assertShown(hasText(string(R.string.no_prayer_cards)))
        compose.onNode(button(R.string.add_card)).assertIsDisplayed()
        compose.onNode(placeholder).assertIsDisplayed()
    }

    @Test
    fun aLockedCollectionIsNeverFilledIn() {
        startWithTwoPanes()
        deleteSeededCard()
        addVault()
        openCards()

        // Archived Cards is the one listed collection left that is not Locked.
        assertShown(markedRow(string(R.string.archived_cards)))
        compose.onNode(hasContentDescription(string(R.string.name_locked, vault))).assertIsDisplayed()
        compose.onNode(paneCard(secret)).assertDoesNotExist()
    }

    @Test
    fun unassigningTheOpenCardsCollectionClosesTheCardAndOpensTheNextOne() =
        deletingTheCollectionClosesTheCardAndOpensTheNextOne(R.string.unassign_cards)

    @Test
    fun deletingTheOpenCardsCollectionWithItsCardsClosesTheCardAndOpensTheNextOne() =
        deletingTheCollectionClosesTheCardAndOpensTheNextOne(R.string.delete_all_cards_and_prayers)

    private fun deletingTheCollectionClosesTheCardAndOpensTheNextOne(choice: Int) {
        startWithTwoPanes()
        addCollections()
        openCards()
        compose.openPaneCollection(church, sarah)
        compose.openPaneCard(sarah)

        first(more).performClick()
        click(button(R.string.delete_collection_ellipsis))
        click(button(choice))

        awaitGone(paneCardHeader(sarah))
        assertShown(markedRow(work))
        assertShown(paneCard(ruth))
    }

    @Test
    fun aLockClosesACardMovedOutOfAProtectedCollectionAndMovesTheChoiceOn() {
        startWithTwoPanes()
        addCollections()
        addVault()
        openCards()
        moveOutOfTheVault()

        compose.runOnUiThread { services.confidential.relock() }

        awaitGone(paneCardHeader(secret))
        assertShown(markedRow(work))
        assertShown(paneCard(secret))
        compose.onNode(hasContentDescription(string(R.string.name_locked, vault))).assertIsDisplayed()
    }

    @Test
    fun inOnePaneALockReturnsToCollectionsFromACardMovedOutOfAProtectedCollection() {
        app.awaitHome()
        foldable.hold(Posture.Closed)
        addCollections()
        addVault()
        openCards()
        moveOutOfTheVault()

        compose.runOnUiThread { services.confidential.relock() }

        awaitGone(paneCardHeader(secret))
        assertShown(row(work))
        compose.onNode(hasContentDescription(string(R.string.name_locked, vault))).assertIsDisplayed()
    }

    private fun moveOutOfTheVault() {
        click(hasContentDescription(string(R.string.name_locked, vault)))
        await(paneCard(secret))
        compose.openPaneCard(secret)

        last(more).performClick()
        click(button(R.string.move_to_ellipsis))
        click(row(work))

        await(hasContentDescription("$secret, $work", substring = true))
        compose.waitForIdle()
    }

    @Test
    fun foldingFromAFilledInCollectionShowsCollections() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        addCollections()
        openCards()
        await(paneCard(looseCard))

        foldable.hold(Posture.Closed)

        assertShown(row(church))
        compose.onNode(row(work)).assertIsDisplayed()
        compose.onNode(paneCard(looseCard)).assertDoesNotExist()
        assertNavigateUps(0)
    }

    @Test
    fun foldingFromAChosenCollectionShowsItAndBackShowsCollections() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        addCollections()
        openCards()
        compose.openPaneCollection(church, sarah)

        foldable.hold(Posture.Closed)

        assertShown(paneCard(sarah))
        compose.onNode(row(work)).assertDoesNotExist()
        assertNavigateUps(1)

        click(navigateUp)

        assertShown(row(work))
    }

    @Test
    fun foldingFromACardOfAFilledInCollectionKeepsTheCardAndTheWayBackThroughIt() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        addCollections()
        openCards()
        compose.openPaneCard(looseCard)

        foldable.hold(Posture.Closed)

        assertShown(paneCardHeader(looseCard))
        assertNavigateUps(1)
        click(navigateUp)

        assertShown(paneCard(looseCard))
        compose.onNode(row(work)).assertDoesNotExist()
        click(navigateUp)

        assertShown(row(work))
    }

    @Test
    fun aCardOpenedFromResultsKeepsThemThroughAFoldAnUnfoldAndBack() {
        app.awaitHome()
        foldable.hold(Posture.Flat)
        addCollections()
        openCards()
        compose.onNode(hasSetTextAction()).performTextInput("Sarah")
        click(row(sarah))
        await(paneCardHeader(sarah))
        assertNavigateUps(0)

        foldable.hold(Posture.Closed)
        assertShown(paneCardHeader(sarah))
        assertNavigateUps(1)

        foldable.hold(Posture.Flat)
        assertShown(paneCardHeader(sarah))
        compose.onNode(markedRow(sarah)).assertIsDisplayed()
        assertNavigateUps(0)

        foldable.hold(Posture.Closed)
        click(navigateUp)

        assertShown(row(sarah))
        compose.onNode(hasSetTextAction() and hasText("Sarah")).assertIsDisplayed()
        compose.onNode(paneCard(david)).assertDoesNotExist()
        compose.onNode(row(work)).assertDoesNotExist()
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeTheMessagesOfBothPanesCanBeRead() {
        app.awaitHome()
        assumeTrue(compose.activity.resources.configuration.screenWidthDp >= TWO_PANE_DP)
        deleteSeededCard()
        openCards()
        await(placeholder)

        compose.assertOnScreen(compose.onNode(hasText(string(R.string.no_prayer_cards))))
        compose.assertOnScreen(compose.onNode(placeholder))
    }
}
