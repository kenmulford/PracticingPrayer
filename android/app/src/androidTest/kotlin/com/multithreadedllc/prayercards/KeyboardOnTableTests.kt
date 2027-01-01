package com.multithreadedllc.prayercards

import android.graphics.Rect as FoldBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.cards.openPaneCard
import com.multithreadedllc.prayercards.cards.openPaneCollection
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val SETTLE_MILLIS = 500L

private const val CHURCH = "Church"
private const val SARAH = "Sarah Mitchell"
private const val FAMILY = "Family"
private const val KNEE = "Knee surgery"
private const val NOTHING = "zzz"

// The keys of the pages, as the tags of their panes begin.
private const val COLLECTIONS = "Cards"
private const val TAG_PAGE = "TagPrayers("
private const val CARD_PAGE = "Card("

/**
 * The searches below the fold of a half-folded table, with the on-screen keyboard up. A test is skipped on a
 * device that has no fold.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class KeyboardOnTableTests : SeededAppTest {
    private val foldable = FoldHelper()
    override val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    private lateinit var fold: FoldBounds

    @Test
    fun collectionsKeepsTheSearchAndWhatItFindsAboveTheKeyboard() {
        startOnTable(R.string.cards)
        await(row(CHURCH))
        val search = field(COLLECTIONS)
        val atRest = window(search)
        focus(search)
        assertShown("the empty field" to search)

        type(search, "Sar")
        val found = row(SARAH) and inPage(COLLECTIONS)
        assertShown("the field" to (search and hasText("Sar")), "the first card" to found)
        assertAddCoversNoneOf(search, found, filter)

        type(search, NOTHING)
        assertShown("the field" to (search and hasText(NOTHING)), "No Results" to noResults(COLLECTIONS))
        assertAddCoversNoneOf(search, noResults(COLLECTIONS), filter)

        type(search, "Sar")
        val add = hasContentDescription(string(R.string.add_a_card_or_a_collection)) and inPage(COLLECTIONS)
        val raised = window(add)
        click(add)
        await(row(string(R.string.new_card)))
        settle()
        // The menu takes the window's focus or it does not, and either way it opens in view.
        assertTrue("The menu is left under the keyboard", keyboardHeight() == 0 || window(add) == raised)
        compose.pressSystemBack()
        awaitGone(row(string(R.string.new_card)))
        focus(search)

        compose.onNode(search).performImeAction()
        awaitKeyboard(up = false)
        compose.waitUntil(TIMEOUT_MILLIS) { window(search) == atRest }
        await(search and hasText("Sar"))
        await(found)
    }

    @Test
    fun aTagsPageFromTagsKeepsTheSearchAndWhatItFindsAboveTheKeyboard() {
        startOnTable(R.string.tags)
        click(row(FAMILY))

        searchTheTagsPage()
    }

    @Test
    fun aTagsPageFromPrayersKeepsTheSearchAndWhatItFindsAboveTheKeyboard() {
        startOnTable(R.string.prayers)
        click(row(KNEE))
        click(chip)

        searchTheTagsPage()
    }

    @Test
    fun aTagsPageFromCardsKeepsTheSearchAndWhatItFindsAboveTheKeyboard() {
        startOnTable(R.string.cards)
        compose.openPaneCollection(CHURCH, SARAH)
        compose.openPaneCard(SARAH)
        click(row(KNEE))
        click(chip)

        searchTheTagsPage()
    }

    @Test
    fun aCardsPageKeepsTheSearchAndWhatItFindsAboveTheKeyboard() {
        startOnTable(R.string.cards)
        compose.openPaneCollection(CHURCH, SARAH)
        compose.openPaneCard(SARAH)
        click(hasContentDescription(string(R.string.more_options)) and hasClickAction() and inPage(CARD_PAGE))
        click(row(string(R.string.search_prayers)))
        val search = field(CARD_PAGE)
        focus(search)
        assertShown("the empty field" to search)

        type(search, "Kne")
        val found = hasText(KNEE) and hasClickAction() and inPage(CARD_PAGE)
        assertShown("the field" to (search and hasText("Kne")), "the first prayer" to found)

        type(search, NOTHING)
        assertShown("the field" to (search and hasText(NOTHING)), "No Results" to noResults(CARD_PAGE))
    }

    @Test
    fun aFieldAboveTheFoldAndOneOfAnEditorLeaveBothHalvesAsTheyWere() {
        startOnTable(R.string.prayers)
        click(row(KNEE))
        await(pageTitle(KNEE))
        val upper = hasSetTextAction() and hasText(string(R.string.search_prayers))
        val upperAtRest = window(upper)
        val lowerAtRest = window(pageTitle(KNEE))

        focus(upper)
        settle()

        assertEquals("The upper field moved", upperAtRest, window(upper))
        assertEquals("The lower half moved", lowerAtRest, window(pageTitle(KNEE)))

        compose.onNode(upper).performImeAction()
        awaitKeyboard(up = false)
        click(chip)
        val search = field(TAG_PAGE)
        focus(search)
        assertShown("the field" to search)

        click(hasContentDescription(string(R.string.edit_tag)) and inPage(TAG_PAGE))
        val name = hasSetTextAction() and hasAnyAncestor(isDialog())
        await(name)
        compose.onNode(name).performClick()
        settle()

        val bounds = window(search)
        assertEquals("The page under the editor is raised: $bounds, $fold", true, bounds.top > fold.exactCenterY())
    }

    @Test
    fun aSearchKeepsItsTextAndResultAsTheDeviceFoldsAnotherWay() {
        startOnTable(R.string.cards)
        await(row(CHURCH))
        val search = field(COLLECTIONS)
        focus(search)
        type(search, "Sar")
        val typed = hasSetTextAction() and hasText("Sar")
        val found = row(SARAH)

        listOf(Posture.Flat, Posture.Upright, Posture.Closed, Posture.Level).forEach {
            foldable.hold(it)
            await(typed)
            await(found)
        }
    }

    @Test
    fun aFailedReadOfCollectionsKeepsTheFieldInViewAndRetryWithinReach() {
        startOnTable(R.string.cards)
        await(row(CHURCH))

        failASearch(field(COLLECTIONS), COLLECTIONS, R.string.cant_load_prayer_cards)
    }

    @Test
    fun aFailedReadOfATagsPageKeepsTheFieldInViewAndRetryWithinReach() {
        startOnTable(R.string.tags)
        click(row(FAMILY))
        await(field(TAG_PAGE))

        failASearch(field(TAG_PAGE), TAG_PAGE, R.string.cant_load_prayers)
    }

    private val filter get() = hasContentDescription(string(R.string.filter)) and inPage(COLLECTIONS)

    private val chip get() = hasText(FAMILY) and hasClickAction()

    private fun startOnTable(destination: Int) {
        app.awaitHome()
        fold = checkNotNull(foldable.hold(Posture.Level).fold).bounds
        add()
        click(app.destination(destination))
    }

    private fun add() {
        val database = app.database
        val now = LocalDateTime.now()
        val church = CollectionStore(database).create(CHURCH, now).id
        val card = CardMutations(database, AppPreferences(MemoryStore())).create(CardDraft(SARAH, church), now).id
        val family = TagStore(database).createTag(FAMILY, "#B84040", now).id
        PrayerStore(database).create(PrayerDraft(card, KNEE, tagIds = listOf(family)), now)
    }

    private fun searchTheTagsPage() {
        val search = field(TAG_PAGE)
        focus(search)
        assertShown("the empty field" to search)

        type(search, "Kne")
        val found = hasText(KNEE) and hasClickAction() and inPage(TAG_PAGE)
        assertShown("the field" to (search and hasText("Kne")), "the first prayer" to found)

        type(search, NOTHING)
        assertShown("the field" to (search and hasText(NOTHING)), "No Results" to noResults(TAG_PAGE))
    }

    private fun failASearch(search: SemanticsMatcher, page: String, message: Int) {
        focus(search)
        type(search, "Kne")
        app.database.close()
        type(search, "Knee")

        val error = hasText(string(message)) and inPage(page)
        await(error)
        assertShown("the field" to (search and hasText("Knee")))
        compose.onNode(error).performScrollTo()
        assertShown("the field" to search, "the error" to error)
        val retry = hasText(string(R.string.retry)) and hasClickAction() and inPage(page)
        compose.onNode(retry).performScrollTo()
        assertShown("the field" to search, "Retry" to retry)
    }

    private fun inPage(key: String) = hasAnyAncestor(
        SemanticsMatcher("is the pane of $key") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("page-$key") == true
        },
    )

    private fun field(page: String) = hasSetTextAction() and inPage(page)

    private fun noResults(page: String) = hasText(string(R.string.no_results_for, NOTHING)) and inPage(page)

    private fun window(matcher: SemanticsMatcher): Rect {
        await(matcher)
        return compose.onNode(matcher).fetchSemanticsNode().boundsInWindow
    }

    private fun focus(search: SemanticsMatcher) {
        click(search)
        awaitKeyboard(up = true)
    }

    private fun type(search: SemanticsMatcher, text: String) {
        compose.onNode(search).performTextReplacement(text)
        compose.waitForIdle()
    }

    private fun keyboardHeight() = imeHeight(compose.activity.window.decorView)

    private fun awaitKeyboard(up: Boolean) {
        compose.waitUntil(TIMEOUT_MILLIS) { (keyboardHeight() > 0) == up }
        settle()
    }

    // The keyboard slides in and out for longer than Compose waits for.
    private fun settle() {
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.waitForIdle()
    }

    /** All of each node is on the screen, above the keyboard and on one side of the fold. */
    private fun assertShown(vararg nodes: Pair<String, SemanticsMatcher>) {
        try {
            compose.waitUntil(TIMEOUT_MILLIS) { nodes.all { problem(it.first, it.second) == null } }
        } catch (_: ComposeTimeoutException) {
            // The assertion below says which node is where.
        }
        assertEquals(emptyList<String>(), nodes.mapNotNull { problem(it.first, it.second) })
    }

    private fun problem(what: String, matcher: SemanticsMatcher): String? {
        val found = compose.onAllNodes(matcher).fetchSemanticsNodes()
        val node = found.singleOrNull() ?: return "$what: ${found.size} nodes"
        val view = compose.activity.window.decorView
        val keyboardTop = view.height - keyboardHeight()
        var statusBar = 0
        instrumentation.runOnMainSync {
            statusBar = ViewCompat.getRootWindowInsets(view)
                ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
        }
        val margin = FoldClearance.value * view.resources.displayMetrics.density
        val above = fold.exactCenterY() - margin + 1
        val below = fold.exactCenterY() + margin - 1
        val bounds = node.boundsInWindow
        val isWhole = bounds.width >= node.size.width - 1 && bounds.height >= node.size.height - 1
        val isAcrossFold = bounds.bottom > above && bounds.top < below
        val where = "$what at $bounds of size ${node.size}, status bar $statusBar, keyboard from $keyboardTop, " +
            "fold $above to $below"
        return where.takeUnless {
            isWhole && bounds.top >= statusBar && bounds.bottom <= keyboardTop && !isAcrossFold
        }
    }

    private fun assertAddCoversNoneOf(vararg covered: SemanticsMatcher) {
        val add = window(hasContentDescription(string(R.string.add_a_card_or_a_collection)) and inPage(COLLECTIONS))
        covered.forEach {
            val bounds = window(it)
            assertEquals("The add button at $add covers ${it.description} at $bounds", false, add.overlaps(bounds))
        }
    }
}
