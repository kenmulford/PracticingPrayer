package com.multithreadedllc.prayercards

import android.content.res.Resources
import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import java.time.LocalDateTime
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

private const val TIMEOUT_MILLIS = 10_000L
private const val BOX = "Title box"
private const val FIRST = "Title first"
private const val SECOND = "Title second"
private const val TAG = "Title tag"

/**
 * The title of each editor, in the app's own activity over a database of one test's own. A foldable is held
 * flat, where a dialog keeps to one side of the fold and so is narrower than a phone's window.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class EditorTitleTests : SeededAppTest {
    private val foldable = FoldHelper()
    override val app = SeededAppRule()
    private val testName = TestName()

    // The text size is set before the app launches, and the helper flattens the device after it has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(testName)
        .around(DeviceSettingsRule())
        .around(TextSizeRule())
        .around(foldable)
        .around(app)

    private val scope = MainScope()

    private val inDialog = hasAnyAncestor(isDialog())

    private val close get() = icon(R.string.close) and inDialog

    @After
    fun cancelThePinRequest() = scope.cancel()

    @TwiceTheTextSize
    @Test
    fun atTwiceTheTextSizeTheMergeAndCollectionTitlesShowInFull() {
        start(textScale = 2f)

        walkCollectionEditors(::assertShownInFull)
    }

    @TwiceTheTextSize
    @Test
    fun atTwiceTheTextSizeTheOtherSevenTitlesShowInFull() {
        start(textScale = 2f)

        walkOtherEditors(::assertShownInFull)
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryTitleShowsInFull() {
        start(textScale = 2f)

        walkOtherEditors(::assertShownInFull)
        walkCollectionEditors(::assertShownInFull)
    }

    @Test
    fun atTheDefaultTextSizeEveryTitleTakesOneLine() {
        start(textScale = 1f)

        walkOtherEditors(::assertOneLine)
        walkCollectionEditors(::assertOneLine)
    }

    /** Home, with the collection, its two cards and the tag that the editors are opened from. */
    private fun start(textScale: Float) {
        app.awaitHome()
        if (foldable.isFoldable) foldable.hold(Posture.Flat)
        // The activity is rebuilt if a text size reaches it after its launch.
        compose.waitUntil(TIMEOUT_MILLIS) { compose.activity.resources.configuration.fontScale == textScale }
        awaitSettledActivity()
        app.awaitHome()

        val now = LocalDateTime.now()
        val box = CollectionStore(app.database).create(BOX, now).id
        val cards = CardMutations(app.database, AppPreferences(MemoryStore()))
        cards.create(CardDraft(FIRST, boxId = box), now)
        cards.create(CardDraft(SECOND, boxId = box), now)
        TagStore(app.database).createTag(TAG, "#2E5A9A", now)
    }

    /** New Collection, Edit Collection and Merge Cards, last because it leaves the cards in selection. */
    private fun walkCollectionEditors(check: (String, Int) -> Unit) {
        openFirstScreen(R.string.cards)
        editor(string(R.string.new_collection), check) {
            tap(icon(R.string.add_a_card_or_a_collection))
            tap(menuItem(R.string.new_collection))
        }
        editor(string(R.string.edit_collection), check) {
            tap(row(BOX))
            tap(icon(R.string.more_options))
            tap(menuItem(R.string.edit_collection))
        }
        val merge = compose.activity.resources.getQuantityString(R.plurals.merge_cards, 2, 2)
        editor(merge, check, save = R.string.merge) {
            reach(cardOnPage(FIRST)).performTouchInput { longClick() }
            tap(cardOnPage(SECOND))
            tap(icon(R.string.more_options))
            tap(menuItem(R.string.merge_ellipsis))
        }
    }

    /** New and Edit of a card, a prayer and a tag, and Set PIN. */
    private fun walkOtherEditors(check: (String, Int) -> Unit) {
        openFirstScreen(R.string.cards)
        editor(string(R.string.new_card), check) {
            tap(icon(R.string.add_a_card_or_a_collection))
            tap(menuItem(R.string.new_card))
        }
        editor(string(R.string.edit_card), check) {
            tap(row(string(R.string.loose_cards)))
            tap(cardOnPage("Card ${testName.methodName}"))
            tap(icon(R.string.edit_card))
        }
        openFirstScreen(R.string.prayers)
        editor(string(R.string.new_prayer), check) { tap(icon(R.string.new_prayer)) }
        editor(string(R.string.edit_prayer), check) {
            tap(row(app.prayer))
            tap(icon(R.string.edit_prayer))
        }
        openFirstScreen(R.string.tags)
        editor(string(R.string.new_tag), check) { tap(icon(R.string.new_tag)) }
        editor(string(R.string.edit_tag), check) {
            tap(row(TAG))
            tap(icon(R.string.edit_tag))
        }
        editor(string(R.string.set_pin), check) { scope.launch { app.services.pinFlow.run() } }
    }

    /** Opens an editor, checks its [title] and its [save] button once its fields are there, and closes it. */
    private fun editor(
        title: String,
        check: (String, Int) -> Unit,
        save: Int = R.string.save,
        open: () -> Unit,
    ) {
        open()
        await(hasText(title) and inDialog)
        await(hasSetTextAction() and inDialog)
        compose.waitForIdle()

        check(title, save)

        compose.onNode(close).performClick()
        awaitGone(isDialog())
    }

    private fun titleLayout(title: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText(title) and inDialog, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        return layouts.single()
    }

    private fun assertShownInFull(title: String, save: Int) {
        assertUncut(title, titleLayout(title))
        compose.assertOnScreen(compose.onNode(close))
        compose.assertOnScreen(compose.onNode(hasText(string(save)) and hasClickAction() and inDialog))
        val fields = compose.onAllNodes(hasSetTextAction() and inDialog)
        repeat(fields.fetchSemanticsNodes().size) { fields[it].performScrollTo().assertIsDisplayed() }
    }

    private fun assertOneLine(title: String, save: Int) {
        val layout = titleLayout(title)
        assertEquals(title, 1, layout.lineCount)
        assertUncut(title, layout)
    }

    private fun icon(description: Int) = hasContentDescription(string(description)) and hasClickAction()

    private fun menuItem(label: Int) = hasText(string(label)) and hasAnyAncestor(isPopup())

    // The destination that shows already goes back to its first screen.
    private fun openFirstScreen(destination: Int) {
        tap(app.destination(destination))
        tap(app.destination(destination))
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun reach(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        compose.waitForIdle()
        compose.waitUntil(TIMEOUT_MILLIS) {
            exists(matcher) || run {
                // A lazy list holds no node for a row that it has not scrolled to.
                val lists = compose.onAllNodes(hasScrollToNodeAction())
                repeat(lists.fetchSemanticsNodes().size) { runCatching { lists[it].performScrollToNode(matcher) } }
                exists(matcher)
            }
        }
        // Not every node has a parent that scrolls.
        return compose.onNode(matcher).also { runCatching { it.performScrollTo() } }
    }

    private fun tap(matcher: SemanticsMatcher) {
        reach(matcher).performClick()
    }
}

/** A test at 200% text and the display size it finds. */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
private annotation class TwiceTheTextSize

private class TextSizeRule : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            if (description.getAnnotation(TwiceTheTextSize::class.java) == null) return base.evaluate()

            val scale = shell("settings get system font_scale").trim()
            try {
                shell("settings put system font_scale 2.0")
                awaitFontScale(2f)
                base.evaluate()
            } finally {
                shell(
                    if (scale == "null") "settings delete system font_scale"
                    else "settings put system font_scale $scale",
                )
                // Or the next test's change can be lost behind this one.
                awaitFontScale(scale.toFloatOrNull() ?: 1f)
            }
        }
    }

    // The system applies the setting after the command has ended.
    private fun awaitFontScale(scale: Float) {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MILLIS
        while (Resources.getSystem().configuration.fontScale != scale) {
            check(SystemClock.elapsedRealtime() < deadline) { "The text size did not become $scale" }
            SystemClock.sleep(100)
        }
    }
}
