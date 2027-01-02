package com.multithreadedllc.prayercards

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayers.prayerTestTag
import java.time.LocalDateTime
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val FADE_MILLIS = 1_000L

/**
 * Waits until the dialog pane [dialog] has made room for the keyboard. The keyboard rises on its own clock,
 * which waitForIdle does not wait for, and shortens the dialog's list from below. A row scrolled to before then
 * drops out of the tree or out of sight, where a tap on it lands on the scrim.
 */
internal fun ComposeTestRule.awaitDialogAboveKeyboard(dialog: SemanticsMatcher) {
    val window = onNode(isDialog()).fetchSemanticsNode()
    val view = (window.root as ViewRootForTest).view
    // A centered dialog keeps a margin to the keyboard, and a full-screen one reaches it.
    val isWide = view.resources.configuration.screenWidthDp >= 600
    val margin = if (isWide) (16 * view.resources.displayMetrics.density).roundToInt() else 0
    waitUntil(TIMEOUT_MILLIS) {
        val keyboard = imeHeight(view)
        val pane = onNode(dialog).fetchSemanticsNode()
        keyboard > 0 && pane.positionOnScreen.y + pane.size.height <= window.size.height - keyboard - margin
    }
}

/**
 * The editors as dialogs on the app's own activity: their form in a wide and a narrow window, which side of a
 * fold they, a confirmation, a sheet and a message keep to, what a sheet darkens there and the margin that a
 * message keeps. A test of a display or a fold state that the device does not have is skipped.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AdaptiveDialogTests {
    private val testName = TestName()
    private val foldable = FoldHelper()
    private val app = SeededAppRule()
    private val compose = app.compose

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(testName).around(foldable).around(app)

    private val typed get() = "Typed ${testName.methodName}"

    private val inDialog = hasAnyAncestor(isDialog())

    @Test
    fun aWideWindowShowsTheEditorAsADialog() {
        assumeWideWindow()

        openQuickAdd()

        val window = compose.onNode(isDialog()).fetchSemanticsNode().size
        val dialog = pane().fetchSemanticsNode().size
        val widest = 560 * compose.activity.resources.displayMetrics.density
        assertTrue("$dialog in $window", dialog.width <= widest + 1 && dialog.width < window.width)
        assertTrue("$dialog in $window", dialog.height < window.height)
    }

    @Test
    fun aTapOnTheScrimClosesAnUnchangedEditor() {
        assumeWideWindow()
        openQuickAdd()

        tapScrim()

        compose.waitUntilDoesNotExist(isDialog(), TIMEOUT_MILLIS)
    }

    @Test
    fun aTapOnTheScrimAsksBeforeAChangedEditorCloses() {
        assumeWideWindow()
        openQuickAdd()
        typeTitle()

        tapScrim()

        click(hasText(app.string(R.string.keep_editing)) and hasClickAction())
        await(hasText(typed))
    }

    @Test
    fun aClosedFoldableShowsTheEditorFullScreen() {
        foldable.hold(Posture.Closed)

        openQuickAdd()

        val window = compose.onNode(isDialog()).fetchSemanticsNode().size
        assertEquals(window.width, pane().fetchSemanticsNode().size.width)
    }

    @Test
    fun anUprightFoldPutsTheDialogInTheHalfAtTheEnd() {
        val fold = hold(Posture.Upright)

        openQuickAdd()

        val left = pane().fetchSemanticsNode().positionOnScreen.x
        assertTrue("$left of $fold", left >= fold.right)
    }

    @Test
    fun aLevelHalfFoldPutsTheDialogAboveTheFold() {
        val fold = hold(Posture.Level)

        openQuickAdd()

        val node = pane().fetchSemanticsNode()
        val bottom = node.positionOnScreen.y + node.size.height
        assertTrue("$bottom of $fold", bottom <= fold.top)
    }

    @Test
    fun aConfirmationKeepsToOneSideOfTheFold() {
        val fold = hold(Posture.Upright)
        openQuickAdd()
        typeTitle()

        click(hasContentDescription(app.string(R.string.close)) and hasClickAction())

        awaitAtTheEnd(hasText(app.string(R.string.discard_changes)) and hasClickAction(), fold)
        awaitAtTheEnd(hasText(app.string(R.string.keep_editing)) and hasClickAction(), fold)
    }

    @Test
    fun aSheetKeepsToOneSideOfTheFold() {
        val fold = hold(Posture.Upright)
        app.awaitHome()

        click(hasText(app.string(R.string.prayer_time)) and hasClickAction())

        awaitAtTheEnd(hasText(app.string(R.string.all_prayers)) and hasClickAction(), fold)
    }

    @Test
    fun anOpenSheetDarkensTheWholeScreenAroundAnUprightFold() = assertASheetDarkensTheWholeScreen(Posture.Upright)

    @Test
    fun anOpenSheetDarkensTheWholeScreenAroundALevelFold() = assertASheetDarkensTheWholeScreen(Posture.Level)

    @Test
    fun aWideMessageKeepsItsMarginBesideAnUprightFold() = assertAWideMessageKeepsItsMargin(Posture.Upright)

    @Test
    fun aTallMessageAtLargeTextKeepsItsMarginAboveALevelFold() = atLargeText {
        assertAWideMessageKeepsItsMargin(Posture.Level)
    }

    @Test
    fun aMessageShowsOffTheFold() {
        val fold = hold(Posture.Upright)
        openQuickAdd()
        typeTitle()

        click(hasText(app.string(R.string.save)) and hasClickAction())

        val saved = hasText(app.string(R.string.prayer_saved))
        await(saved)
        val node = compose.onNode(saved).fetchSemanticsNode()
        val left = node.positionOnScreen.x
        val right = left + node.size.width
        assertTrue("$left..$right over $fold", right <= fold.left || left >= fold.right)
    }

    @Test
    fun aTypedValueAndItsFocusOutliveFolding() {
        foldable.hold(Posture.Closed)
        openQuickAdd()
        val field = titleField()
        compose.onNode(field).performClick()
        compose.onNode(field).performTextInput(typed)

        foldable.hold(Posture.Flat)

        await(hasSetTextAction() and hasText(typed) and isFocused())

        foldable.hold(Posture.Closed)

        await(hasSetTextAction() and hasText(typed) and isFocused())
    }

    @Test
    fun theCursorInQuickAddsDetailsOutlivesARebuiltActivity() {
        openQuickAdd()
        val details = shownField(R.string.details)
        compose.onNode(details).performClick()
        compose.waitForIdle()

        compose.activityRule.scenario.recreate()

        await(details and isFocused())
    }

    @Test
    fun addingAPrayerKeepsTheCursorInTheDetailsOfQuickAdd() {
        openQuickAdd()
        val details = shownField(R.string.details)
        compose.onNode(details).performClick()
        compose.awaitDialogAboveKeyboard(paneTitle())

        val add = hasText(app.string(R.string.add_prayer)) and hasClickAction() and inDialog
        compose.onNode(hasScrollToNodeAction() and inDialog).performScrollToNode(add)
        // A tap that moves no focus, as a touch on the button does.
        compose.onNode(add).performSemanticsAction(SemanticsActions.OnClick)
        // The first prayer can be deleted only once a second one is there, which can be out of sight.
        await(hasContentDescription(compose.activity.getString(R.string.delete_prayer_number, 1)))

        compose.onNode(details and hasAnyAncestor(hasTestTag(prayerTestTag(0)))).assertIsFocused()
    }

    @Test
    fun selectCardTakesQuickAddsPlaceInItsOneDialog() {
        assumeWideWindow()
        openQuickAdd()

        openSelectCard()

        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onAllNodes(page(R.string.select_card)).assertCountEquals(1)
        pane().assertDoesNotExist()
        val widest = 560 * compose.activity.resources.displayMetrics.density
        val width = compose.onNode(page(R.string.select_card)).fetchSemanticsNode().size.width
        assertTrue("$width over $widest", width <= widest + 1)
    }

    @Test
    fun theTagPickerTakesThePrayerEditorsPlaceInItsOneDialog() {
        assumeWideWindow()
        openNewPrayer()

        openTags()

        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onAllNodes(page(R.string.tags)).assertCountEquals(1)
        compose.onNode(page(R.string.new_prayer)).assertDoesNotExist()
    }

    @Test
    fun eachWayBackFromSelectCardReturnsToTheUnclosedForm() {
        assumeWideWindow()
        openQuickAdd()
        typeTitle()

        assertEachWayBackReturns(::openSelectCard, R.string.select_card, paneTitle()) {
            compose.onNode(titleField()).assert(hasText(typed))
        }
    }

    @Test
    fun eachWayBackFromTheTagPickerReturnsToTheUnclosedForm() {
        assumeWideWindow()
        openNewPrayer()
        val title = hasSetTextAction() and hasText(app.string(R.string.title)) and inDialog
        await(title)
        compose.onNode(title).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(typed)) }

        assertEachWayBackReturns(::openTags, R.string.tags, page(R.string.new_prayer)) {
            await(hasSetTextAction() and hasText(typed))
        }
    }

    @Test
    fun anOpenPageAndItsSearchTextOutliveFolding() {
        foldable.hold(Posture.Closed)
        openQuickAdd()
        typeTitle()
        openSelectCard()
        val search = "Sought ${testName.methodName}"
        compose.onNode(hasSetTextAction() and inDialog)
            .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(search)) }

        listOf(Posture.Flat, Posture.Closed).forEach { posture ->
            foldable.hold(posture)

            await(hasSetTextAction() and hasText(search))
            await(page(R.string.select_card))
            compose.onAllNodes(isDialog()).assertCountEquals(1)
            pane().assertDoesNotExist()
        }

        click(hasContentDescription(app.string(R.string.navigate_up)) and hasClickAction())
        await(paneTitle())
        compose.onNode(titleField()).assert(hasText(typed))
    }

    /** Opens a page by [open] and leaves it by each way, which returns to [form] with no question asked. */
    private fun assertEachWayBackReturns(
        open: () -> Unit,
        pageTitle: Int,
        form: SemanticsMatcher,
        assertKept: () -> Unit,
    ) {
        val arrow = hasContentDescription(app.string(R.string.navigate_up)) and hasClickAction()
        listOf<() -> Unit>({ click(arrow) }, ::pressBack, ::pressEscape, ::tapScrim).forEach { leave ->
            open()

            leave()

            compose.waitUntilDoesNotExist(page(pageTitle), TIMEOUT_MILLIS)
            await(form)
            compose.onAllNodes(isDialog()).assertCountEquals(1)
            compose.onNode(hasText(app.string(R.string.discard_changes))).assertDoesNotExist()
            assertKept()
        }
    }

    private fun page(title: Int) = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, app.string(title))

    private fun openSelectCard() {
        val list = hasScrollToNodeAction() and inDialog
        await(list)
        val existing = hasText(app.string(R.string.existing_card)) and hasClickAction() and inDialog
        compose.onNode(list).performScrollToNode(existing)
        click(existing)
        val card = hasContentDescription(
            app.string(R.string.label_and_value, app.string(R.string.card), ""),
            substring = true,
        ) and hasClickAction()
        compose.onNode(list).performScrollToNode(card)
        click(card)
        await(page(R.string.select_card))
    }

    private fun openNewPrayer() {
        app.awaitHome()
        click(app.destination(R.string.prayers))
        click(hasContentDescription(app.string(R.string.new_prayer)) and hasClickAction())
        await(page(R.string.new_prayer))
        // A new prayer takes the cursor, so its keyboard is still to come.
        compose.awaitDialogAboveKeyboard(page(R.string.new_prayer))
    }

    private fun openTags() {
        val tags = hasText(app.string(R.string.tags)) and hasClickAction() and inDialog
        await(tags)
        compose.onNode(tags).performScrollTo().performClick()
        await(page(R.string.tags))
    }

    // A window that just changed takes keys only once it has the focus.
    private fun pressKey(keyCode: Int) {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT_MILLIS)
        instrumentation.sendKeyDownUpSync(keyCode)
        compose.waitForIdle()
    }

    private fun pressBack() = pressKey(KeyEvent.KEYCODE_BACK)

    private fun pressEscape() = pressKey(KeyEvent.KEYCODE_ESCAPE)

    // Read from screenshots, because a window's dim is in no view and no semantics.
    private fun assertASheetDarkensTheWholeScreen(posture: Posture) {
        val fold = hold(posture)
        app.awaitHome()
        val prayerTime = hasText(app.string(R.string.prayer_time)) and hasClickAction()
        await(prayerTime)
        val before = screen()

        click(prayerTime)

        val allPrayers = hasText(app.string(R.string.all_prayers)) and hasClickAction()
        await(allPrayers)
        val sheet = SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle) and hasAnyDescendant(allPrayers)
        val after = screen()
        val node = compose.onNode(sheet).fetchSemanticsNode()
        val clearOfSheet = (8 * density).roundToInt()
        val covered = Rect(
            node.positionOnScreen.x.roundToInt(),
            node.positionOnScreen.y.roundToInt(),
            node.positionOnScreen.x.roundToInt() + node.size.width,
            node.positionOnScreen.y.roundToInt() + node.size.height,
        ).apply { inset(-clearOfSheet, -clearOfSheet) }
        val shades = samples(before.width, before.height)
            .filterNot { (x, y) -> covered.contains(x, y) }
            // A dark spot says too little of how much darker it became.
            .filter { (x, y) -> brightness(before, x, y) > 150 }
            .associateWith { (x, y) -> brightness(after, x, y).toFloat() / brightness(before, x, y) }
        val seen = "around $covered, with the fold at $fold: $shades"
        val sides = shades.keys.map { (x, y) ->
            if (posture == Posture.Upright) x < fold.centerX() else y < fold.centerY()
        }
        assertEquals("samples on both sides of the fold, $seen", setOf(true, false), sides.toSet())
        assertTrue("samples in the status bar, $seen", shades.keys.any { it.second < before.height / 100 })
        assertTrue("samples in the gesture bar, $seen", shades.keys.any { it.second > before.height * 99 / 100 })
        assertTrue("darkened everywhere, $seen", shades.values.max() < 0.85f)
        assertTrue("one shade, $seen", shades.values.max() - shades.values.min() < 0.05f)

        // A tap on the side of the fold that has no sheet.
        val x = if (posture == Posture.Upright) fold.left / 2 else before.width / 2
        val y = if (posture == Posture.Upright) before.height / 2 else (fold.bottom + before.height) / 2
        shell("input tap $x $y")

        compose.waitUntilDoesNotExist(allPrayers, TIMEOUT_MILLIS)
        compose.onNode(app.destination(R.string.home)).assertIsSelected()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    private fun samples(width: Int, height: Int): List<Pair<Int, Int>> = listOf(10, 30, 70, 90).flatMap { across ->
        listOf(3, height / 10, height * 3 / 10, height * 7 / 10, height - 4).map { width * across / 100 to it }
    }

    private fun brightness(shot: Bitmap, x: Int, y: Int): Int =
        shot.getPixel(x, y).let { Color.red(it) + Color.green(it) + Color.blue(it) }

    private fun screen(): Bitmap {
        compose.waitForIdle()
        // A window's dim fades in on the system's clock, which no test rule waits for.
        SystemClock.sleep(FADE_MILLIS)
        return instrumentation.uiAutomation.takeScreenshot()
    }

    private val density get() = compose.activity.resources.displayMetrics.density

    private fun assertAWideMessageKeepsItsMargin(posture: Posture) {
        val fold = hold(posture)
        app.awaitHome()
        // As long as a name may be, so that the question fills the width of its side.
        val name = "Everyone we have promised to pray for this spring"
        CollectionStore(app.database).create(name, LocalDateTime.now())
        click(app.destination(R.string.settings))
        click(hasText(app.string(R.string.collections)) and hasClickAction())
        val row = hasText(name) and hasClickAction()
        await(row)
        val delete = compose.onNode(row).fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .single { it.label == app.string(R.string.delete_collection_ellipsis) }
        compose.runOnUiThread { delete.action() }

        val message = SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle) and inDialog
        await(message)
        fun bounds(): Rect {
            val node = compose.onNode(message).fetchSemanticsNode()
            val left = node.positionOnScreen.x.roundToInt()
            val top = node.positionOnScreen.y.roundToInt()
            return Rect(left, top, left + node.size.width, top + node.size.height)
        }
        compose.waitUntil("the message is on its side of $fold", TIMEOUT_MILLIS) {
            if (posture == Posture.Upright) bounds().left >= fold.right else bounds().bottom <= fold.top
        }
        compose.waitForIdle()

        val screen = compose.activity.window.decorView
        val margin = (16 * density).toInt()
        val room = Rect(margin, margin, screen.width - margin, screen.height - margin)
        if (posture == Posture.Upright) room.left = fold.right + margin else room.bottom = fold.top - margin
        val seen = "inside $room, with the fold at $fold"
        assertTrue("${bounds()} is not $seen", room.contains(bounds()))
        listOf(R.string.delete_all_cards_and_prayers, R.string.unassign_cards, R.string.cancel).forEach {
            compose.onNode(hasText(app.string(it)) and hasClickAction()).assertIsDisplayed()
        }
        val title = hasText(app.string(R.string.delete_named, name))
        val words = compose.onNode(title and inDialog).fetchSemanticsNode().boundsInRoot
        assertTrue("$words leaves no room to read and scroll the question", words.height >= 24 * density)
    }

    private fun atLargeText(test: () -> Unit) {
        val before = textSizeSetting()
        try {
            setTextSize("2.0")
            test()
        } finally {
            setTextSize(before)
        }
    }

    private val isWide get() = compose.activity.resources.configuration.screenWidthDp >= 600

    private fun assumeWideWindow() {
        assumeTrue(isWide)
    }

    /** Returns where the fold lies, in the window of the app. */
    private fun hold(posture: Posture): Rect = checkNotNull(foldable.hold(posture).fold).bounds

    private fun openQuickAdd() {
        app.awaitHome()
        val quickAdd = app.string(R.string.quick_add)
        click((hasText(quickAdd) or hasContentDescription(quickAdd)) and hasClickAction())
        compose.waitUntilAtLeastOneExists(paneTitle(), TIMEOUT_MILLIS)
    }

    private fun paneTitle() =
        SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, app.string(R.string.quick_add))

    private fun pane() = compose.onNode(paneTitle())

    /** The title field of the first prayer, scrolled into view. */
    private fun titleField() = shownField(R.string.title)

    /** The field of the first prayer with [label], scrolled into view. */
    private fun shownField(label: Int): SemanticsMatcher {
        val field = hasSetTextAction() and hasText(app.string(label)) and inDialog
        val list = hasScrollToNodeAction() and inDialog
        await(list)
        compose.onNode(list).performScrollToNode(field)
        compose.waitForIdle()
        return field
    }

    /** Sets the text with no focus, so that no keyboard covers the screen. */
    private fun typeTitle() {
        val field = titleField()
        compose.onNode(field).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(typed)) }
        compose.waitForIdle()
    }

    // The dialog's window covers the screen, and the dialog itself stops short of its left edge.
    private fun tapScrim() {
        compose.onNode(isDialog()).performTouchInput { click(Offset(4f, height / 2f)) }
        compose.waitForIdle()
    }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
        compose.waitForIdle()
    }

    // Waits, because a window takes its bounds after its content is composed.
    private fun awaitAtTheEnd(matcher: SemanticsMatcher, fold: Rect) {
        await(matcher)
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.onNode(matcher).fetchSemanticsNode().positionOnScreen.x >= fold.right
        }
    }
}
