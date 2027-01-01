package com.multithreadedllc.prayercards

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.layout.FoldingFeature
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.prayertime.PrayerCardFocus
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val SETTLE_MILLIS = 500L

private val BOOK = listOf(Posture.Upright, Posture.Level)
private val TABLE = listOf(Posture.Level, Posture.Upright)

/**
 * Every menu and tour tip on a foldable held half folded, as a book and as a table: none crosses the fold, and
 * the last item of each can be tapped. A device with no fold states skips them.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FoldMenuTests : SeededAppTest {
    private val foldable = FoldHelper()
    override val app = SeededAppRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(DeviceSettingsRule()).around(app)

    private val card get() = app.prayer.replaceFirst("Prayer", "Card")
    private val cards get() = CardMutations(app.database, app.services.preferences)
    private val prayers get() = PrayerStore(app.database)

    private val popupItem = hasClickAction() and hasAnyAncestor(isPopup())
    private val longPress: (SemanticsNodeInteraction) -> Unit = { it.performTouchInput { longClick() } }

    // The keyboard comes back after a turn and moves the fields, so a touch can miss the one it was meant for.
    private val act: (SemanticsNodeInteraction) -> Unit = { it.performSemanticsAction(SemanticsActions.OnClick) }

    @Before
    fun openFlat() {
        assumeTrue(foldable.isFoldable)
        hold(Posture.Flat)
        app.awaitHome()
        // It would be a second popup beside each menu of Collections.
        compose.runOnIdle { app.services.preferences.collectionsBannerDismissed = true }
    }

    private fun boundsOnScreen(interaction: SemanticsNodeInteraction): Rect {
        val node = interaction.fetchSemanticsNode()
        return compose.runOnUiThread { Rect(node.positionOnScreen, node.size.toSize()) }
    }

    private fun popup() = compose.onNode(isPopup())

    // The app reports a posture before its window has finished turning, and a touch in that time is lost.
    private fun hold(posture: Posture): FoldReport {
        val report = foldable.hold(posture)
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.waitForIdle()
        return report
    }

    private fun assertOnSide(report: FoldReport, control: Rect, what: String) {
        await(isPopup())
        compose.waitForIdle()
        val menu = boundsOnScreen(popup())
        val fold = checkNotNull(report.fold)
        val window = compose.runOnUiThread {
            val decor = compose.activity.window.decorView
            val at = IntArray(2).also(decor::getLocationOnScreen)
            android.graphics.Rect(at[0], at[1], at[0] + decor.width, at[1] + decor.height)
        }
        val bounds = android.graphics.Rect(fold.bounds).apply { offset(window.left, window.top) }
        val isOnSide = if (fold.orientation == FoldingFeature.Orientation.VERTICAL) {
            if (control.center.x < bounds.exactCenterX()) menu.right <= bounds.left else menu.left >= bounds.right
        } else {
            if (control.center.y < bounds.exactCenterY()) menu.bottom <= bounds.top else menu.top >= bounds.bottom
        }
        assertTrue("$what: $menu crosses the fold $bounds, control $control", isOnSide)
        val isInWindow = menu.left >= window.left - 1 && menu.top >= window.top - 1 &&
            menu.right <= window.right + 1 && menu.bottom <= window.bottom + 1
        assertTrue("$what: $menu leaves the window $window", isInWindow)
    }

    /** A touch through the system, which only lands where the node is on screen. */
    private fun touch(interaction: SemanticsNodeInteraction) {
        val center = boundsOnScreen(interaction).center
        val downAt = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, center.x, center.y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        compose.waitForIdle()
    }

    private fun closeMenu() {
        compose.pressSystemBack()
        awaitGone(isPopup())
    }

    private fun tapLast() {
        val items = compose.onAllNodes(popupItem)
        val last = items[items.fetchSemanticsNodes().lastIndex]
        last.performScrollTo()
        touch(last)
        awaitGone(isPopup())
    }

    /** Holds the device each way in [postures], opens a menu and checks it, and taps the last item in the last. */
    private fun assertMenuKeepsToItsSide(
        postures: List<Posture>,
        control: () -> SemanticsNodeInteraction,
        open: (SemanticsNodeInteraction) -> Unit = { it.performClick() },
    ) {
        postures.forEachIndexed { index, posture ->
            val report = hold(posture)
            val node = control()
            val at = boundsOnScreen(node)
            open(node)
            assertOnSide(report, at, "$posture")
            if (index < postures.lastIndex) closeMenu() else tapLast()
        }
    }

    private fun assertTipKeepsToItsSide(
        postures: List<Posture>,
        title: Int,
        control: () -> SemanticsNodeInteraction,
    ) {
        val tip = hasText(string(title)) and hasAnyAncestor(isPopup())
        postures.forEachIndexed { index, posture ->
            val report = hold(posture)
            await(tip)
            assertOnSide(report, boundsOnScreen(control()), "$posture")
            if (index == postures.lastIndex) {
                touch(compose.onNode(hasText(string(R.string.close)) and popupItem))
                awaitGone(tip)
            }
        }
    }

    private fun scrolled(matcher: SemanticsMatcher) = compose.onNode(matcher).also { it.performScrollTo() }

    // The nodes of a lazy list, and of two panes, that share a matcher.
    private fun lowest(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        val found = compose.onAllNodes(matcher)
        val index = found.fetchSemanticsNodes().withIndex()
            .filter { it.value.boundsInRoot.height >= it.value.size.height - 1 }
            .maxBy { it.value.boundsInRoot.bottom }
            .index
        return found[index]
    }

    private val more get() = hasContentDescription(string(R.string.more_options)) and hasClickAction()

    private val addButton
        get() = compose.onNode(
            hasContentDescription(string(R.string.add_a_card_or_a_collection)) and hasClickAction(),
        )

    /** The card page's own button, beside which a collection's page has one too. */
    private fun cardMoreOptions(): SemanticsNodeInteraction {
        val page = compose.onNode(hasTestTag("card-page")).fetchSemanticsNode().boundsInRoot
        val found = compose.onAllNodes(more)
        val index = found.fetchSemanticsNodes().withIndex()
            .filter { it.value.boundsInRoot.center.x in page.left..page.right }
            .filter { it.value.boundsInRoot.center.y <= page.bottom }
            .maxBy { it.value.boundsInRoot.center.y }
            .index
        return found[index]
    }

    private fun openCards() {
        click(app.destination(R.string.cards))
        compose.waitForIdle()
    }

    private fun openCardPage(title: String = card, collection: String = string(R.string.loose_cards)) {
        openCards()
        click(row(collection))
        click(cardOnPage(title))
        await(hasTestTag("card-page"))
        compose.waitForIdle()
    }

    private fun addCollection() {
        val group = CollectionStore(app.database).create("Group", LocalDateTime.now()).id
        cards.create(CardDraft("Grouped", boxId = group), LocalDateTime.now())
    }

    @Test
    fun theCollectionsAddMenu() {
        openCards()
        assertMenuKeepsToItsSide(BOOK, { addButton })
    }

    @Test
    fun theCardMenu() {
        openCardPage()
        assertMenuKeepsToItsSide(TABLE, ::cardMoreOptions)
    }

    @Test
    fun anArchivedCardsMenu() {
        val old = cards.create(CardDraft("Old card"), LocalDateTime.now()).id
        cards.archive(old, LocalDateTime.now(), ownerVerified = true)
        openCardPage("Old card", string(R.string.archived_cards))
        assertMenuKeepsToItsSide(TABLE, ::cardMoreOptions)
    }

    private fun openReminder() {
        openCardPage()
        click(hasContentDescription(string(R.string.new_prayer)) and hasClickAction())
        val remind = hasText(string(R.string.remind_me)) and isToggleable()
        await(remind)
        scrolled(remind).performClick()
        compose.waitForIdle()
    }

    private fun field(label: Int) = scrolled(hasText(string(label)) and hasClickAction())

    private fun choose(label: Int, choice: Int) {
        act(field(label))
        scrolled(hasText(string(choice)) and popupItem).performClick()
        awaitGone(isPopup())
    }

    @Test
    fun theRepeatMenu() {
        openReminder()
        assertMenuKeepsToItsSide(TABLE, { field(R.string.repeat) }, act)
    }

    @Test
    fun theDayOfTheMonthMenu() {
        openReminder()
        choose(R.string.repeat, R.string.monthly)
        assertMenuKeepsToItsSide(TABLE, { field(R.string.day_of_month) }, act)
    }

    @Test
    fun theDayOfTheWeekMenu() {
        openReminder()
        choose(R.string.repeat, R.string.weekly)
        assertMenuKeepsToItsSide(TABLE, { field(R.string.day) }, act)
    }

    private fun addTags(count: Int) {
        val tags = TagStore(app.database)
        repeat(count) {
            tags.createTag("Tag %02d".format(it), UserColorStore.defaultPaletteHexValues[0], LocalDateTime.now())
        }
        click(app.destination(R.string.tags))
        await(row("Tag 00"))
    }

    @Test
    fun theLastTagRowOnScreensMenu() {
        addTags(15)
        val tagRow = hasText("Tag ", substring = true) and hasClickAction()
        assertMenuKeepsToItsSide(TABLE, { lowest(tagRow) }, longPress)
    }

    @Test
    fun theTagPagesMenu() {
        addTags(1)
        click(row("Tag 00"))
        await(more)
        assertMenuKeepsToItsSide(BOOK, { compose.onNode(more) })
    }

    @Test
    fun theDeleteColorMenu() {
        val color = UserColorStore(app.database).saveColor("#123456", LocalDateTime.now()).hexValue
        addTags(1)
        click(row("Tag 00"))
        click(hasContentDescription(string(R.string.edit_tag)) and hasClickAction())
        await(hasTestTag(color))
        assertMenuKeepsToItsSide(BOOK, { scrolled(hasTestTag(color)) }, longPress)
    }

    @Test
    fun theCardSelectionMenu() {
        cards.create(CardDraft("Second"), LocalDateTime.now())
        openCards()
        click(row(string(R.string.loose_cards)))
        click(more)
        click(hasText(string(R.string.select_cards)) and popupItem)
        awaitGone(isPopup())
        click(cardOnPage(card))
        click(cardOnPage("Second"))
        assertMenuKeepsToItsSide(BOOK, { lowest(more) })
    }

    @Test
    fun aCollectionPagesMenu() {
        addCollection()
        openCards()
        click(row("Group"))
        await(more)
        assertMenuKeepsToItsSide(BOOK, { compose.onNode(more) })
    }

    @Test
    fun aCollectionRowsMenuWhereCollectionsAreEdited() {
        addCollection()
        click(app.destination(R.string.settings))
        click(row(string(R.string.collections)))
        await(row("Group"))
        assertMenuKeepsToItsSide(TABLE, { scrolled(row("Group")) }, longPress)
    }

    @Test
    fun theCollectionFieldsMenu() {
        addCollection()
        openCards()
        addButton.performClick()
        click(hasText(string(R.string.new_card)) and popupItem)
        await(hasTestTag("collection-field"))
        assertMenuKeepsToItsSide(BOOK, { scrolled(hasTestTag("collection-field")) })
    }

    @Test
    fun aPrayerRowsMenu() {
        openCardPage()
        assertMenuKeepsToItsSide(BOOK, { scrolled(row(app.prayer)) }, longPress)
    }

    @Test
    fun anAnsweredPrayersMenuKeepsPrayDisabled() {
        val id = prayers.create(PrayerDraft(app.cardId, "Answered one"), LocalDateTime.now())
        prayers.markAnswered(id, now = LocalDateTime.now())
        openCardPage()
        click(hasText(string(R.string.answered_count, 1)) and hasClickAction())
        val report = hold(Posture.Upright)
        val answered = scrolled(row("Answered one"))
        val at = boundsOnScreen(answered)
        longPress(answered)
        assertOnSide(report, at, "${Posture.Upright}")
        compose.onNode(hasText(string(R.string.pray)) and popupItem).assertIsNotEnabled()
    }

    @LargestSizes
    @Test
    fun theMenuThatConnectedButtonsBecome() {
        // The app is letterboxed at this size, and the system's lesson on letterboxing would take every touch.
        shell("wm set-letterbox-style --isEducationEnabled false")
        try {
            click(app.destination(R.string.prayers))
            val button = hasText(string(R.string.active)) and hasClickAction()
            await(button)
            assertMenuKeepsToItsSide(BOOK, { scrolled(button) })
        } finally {
            shell("wm reset-letterbox-style isEducationEnabled")
        }
    }

    @Test
    fun thePrayerTimeCardMenu() {
        app.startPrayerTime()
        val button = hasContentDescription(string(R.string.more_options_for, app.prayer)) and hasClickAction()
        await(button)
        assertMenuKeepsToItsSide(TABLE, { compose.onNode(button) })
    }

    @Test
    fun theAutoAdvanceMenu() {
        app.startPrayerTime()
        val button = hasTestTag(PrayerCardFocus.AutoAdvance.tag)
        await(button)
        assertMenuKeepsToItsSide(BOOK, { compose.onNode(button) })
    }

    /** Starts the tour again at its tip on the add button. */
    private fun startTour() = compose.runOnIdle {
        app.services.onboarding.replay()
        app.services.onboarding.getStarted()
    }

    @Test
    fun theCreateYourFirstPrayerCardTip() {
        startTour()
        openCards()
        assertTipKeepsToItsSide(BOOK, R.string.create_first_prayer_card) { addButton }
    }

    @Test
    fun theCollectionsTip() {
        compose.runOnIdle { app.services.preferences.collectionsBannerDismissed = false }
        openCards()
        assertTipKeepsToItsSide(BOOK, R.string.collections) { addButton }
    }

    @Test
    fun theAddAPrayerTip() {
        startTour()
        compose.runOnIdle { app.services.onboarding.advance(app.services.onboarding.stage) }
        openCardPage()
        assertTipKeepsToItsSide(TABLE, R.string.add_a_prayer) {
            compose.onNode(hasContentDescription(string(R.string.new_prayer)) and hasClickAction())
        }
    }

    @Test
    fun thePrayerTimeTip() {
        startTour()
        compose.runOnIdle { repeat(2) { app.services.onboarding.advance(app.services.onboarding.stage) } }
        assertTipKeepsToItsSide(BOOK, R.string.prayer_time) {
            compose.onNode(hasText(string(R.string.prayer_time)) and hasClickAction())
        }
    }

    @Test
    fun withNoCardsTheTipAndTheAddMenuKeepToTheButtonsSide() {
        cards.delete(app.cardId)
        startTour()
        openCards()
        assertTipKeepsToItsSide(BOOK, R.string.create_first_prayer_card) { addButton }
        assertMenuKeepsToItsSide(BOOK, { addButton })
    }

    // The button itself can move over a fold and back, with the system bars.
    private fun fromAddButton(): Rect {
        val button = boundsOnScreen(addButton)
        return boundsOnScreen(popup()).translate(-button.left, -button.top)
    }

    @Test
    fun aMenuThatIsOpenMovesToItsSideAndBack() {
        openCards()
        addButton.performClick()
        await(isPopup())
        compose.waitForIdle()
        val flat = fromAddButton()
        val report = hold(Posture.Upright)
        compose.waitForIdle()
        assertOnSide(report, boundsOnScreen(addButton), "Already open")
        hold(Posture.Flat)
        await(isPopup())
        compose.waitForIdle()
        assertEquals(flat, fromAddButton())
    }

    @Test
    fun aTipThatIsOpenMovesToItsSideAndBack() {
        startTour()
        openCards()
        await(isPopup())
        compose.waitForIdle()
        val flat = fromAddButton()
        val report = hold(Posture.Upright)
        compose.waitForIdle()
        assertOnSide(report, boundsOnScreen(addButton), "Already open")
        hold(Posture.Flat)
        await(isPopup())
        compose.waitForIdle()
        assertEquals(flat, fromAddButton())
    }

    @Test
    fun aMenuOnASideIsAsSecureAsTheWindow() {
        val draft = CardDraft("Locked", protectionMode = CardProtectionMode.LockedVisible)
        cards.create(draft, LocalDateTime.now())
        openCards()
        hold(Posture.Upright)
        addButton.performClick()
        await(isPopup())
        val window = (popup().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.waitUntil(TIMEOUT_MILLIS) {
            val params = window.layoutParams as WindowManager.LayoutParams
            params.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        }
    }
}
