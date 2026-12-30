package com.multithreadedllc.prayercards.settings

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.multithreadedllc.prayercards.FoldHelper
import com.multithreadedllc.prayercards.Posture
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SeededAppRule
import com.multithreadedllc.prayercards.TestPracticingPrayerApplication
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import com.multithreadedllc.prayercards.pressSystemBack
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/**
 * Settings as a list and a page around a fold, in the app's own activity over a database of one test's own.
 * A test of the fold is skipped on a device that has none, and the tablet's test on a device that has one.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SettingsPanesTests {
    private val foldable = FoldHelper()
    private val app = SeededAppRule()

    // The helper is outside the app's rule, so that it flattens the device after the app has closed.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(foldable).around(app)

    @get:Rule
    val testName = TestName()

    private val compose get() = app.compose

    private val services
        get() = checkNotNull(
            (instrumentation.targetContext.applicationContext as TestPracticingPrayerApplication).replacement,
        )

    private val database get() = checkNotNull(services.database)

    private fun named(word: String) = "$word ${testName.methodName}"

    private fun string(id: Int) = compose.activity.getString(id)

    private fun row(label: Int) = hasText(string(label)) and hasClickAction()

    private fun marked(label: Int) = hasText(string(label)) and isSelected()

    private val navigateUp get() = hasContentDescription(string(R.string.navigate_up))

    // What only one page shows.
    private val appSettingsPage get() = hasText(string(R.string.allow_notifications))

    private val helpPage get() = hasText(string(R.string.take_the_tour_again))

    private val aboutPage get() = hasText(string(R.string.privacy_policy))

    private val collectionsPage get() = hasContentDescription(string(R.string.add_collection))

    private val question get() = hasText(string(R.string.faq_1_question)) and hasClickAction()

    private fun state(id: Int) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(id))

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun awaitGone(matcher: SemanticsMatcher) = compose.waitUntilDoesNotExist(matcher, TIMEOUT_MILLIS)

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
        compose.waitForIdle()
    }

    private fun bounds(matcher: SemanticsMatcher): Rect {
        await(matcher)
        return compose.onNode(matcher).fetchSemanticsNode().boundsInRoot
    }

    private fun showsOnce(message: Int) {
        await(hasText(string(message)))
        compose.onAllNodes(hasText(string(message))).assertCountEquals(1)
    }

    private fun openSettings() {
        click(app.destination(R.string.settings))
        await(row(R.string.app_settings))
    }

    /** Settings on a foldable held half open with its fold upright, which is two panes. */
    private fun openBesideAFold() {
        app.awaitHome()
        foldable.hold(Posture.Upright)
        openSettings()
        await(appSettingsPage)
    }

    private fun open(label: Int, page: SemanticsMatcher) {
        click(row(label))
        await(page)
    }

    @Test
    fun anUprightFoldPartsTheListFromAppSettingsAndMarksTheChosenRow() {
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Upright).fold)
        openSettings()
        await(appSettingsPage)

        val list = bounds(marked(R.string.app_settings))
        val page = bounds(appSettingsPage)
        assertTrue("The list is over the fold: $list, ${fold.bounds}", list.right <= fold.bounds.left + 1)
        assertTrue("The page is over the fold: $page, ${fold.bounds}", page.left >= fold.bounds.right - 1)
        compose.onNode(navigateUp).assertDoesNotExist()
        compose.onNode(hasText(string(R.string.prayer_time))).assertDoesNotExist()

        open(R.string.help, helpPage)

        compose.onNode(marked(R.string.help)).assertIsDisplayed()
        compose.onNode(marked(R.string.app_settings)).assertDoesNotExist()
        compose.onNode(appSettingsPage).assertDoesNotExist()
        compose.onNode(navigateUp).assertDoesNotExist()

        compose.onNode(marked(R.string.help)).performClick()
        compose.waitForIdle()
        compose.onNode(helpPage).assertIsDisplayed()
    }

    @Test
    fun aFlatUprightFoldAlsoShowsTheListBesideAppSettings() {
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Flat).fold)
        assumeTrue(fold.orientation == FoldingFeature.Orientation.VERTICAL)
        openSettings()
        await(appSettingsPage)

        val list = bounds(marked(R.string.app_settings))
        val page = bounds(appSettingsPage)
        assertTrue("The list is over the fold: $list, ${fold.bounds}", list.right <= fold.bounds.left + 1)
        assertTrue("The page is over the fold: $page, ${fold.bounds}", page.left >= fold.bounds.right - 1)
    }

    @Test
    fun aLevelFoldPutsTheListAboveThePageAndKeepsBothOffTheFold() {
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Level).fold)
        openSettings()
        await(appSettingsPage)

        val middle = fold.bounds.exactCenterY()
        val margin = 20 * compose.activity.resources.displayMetrics.density
        val list = bounds(marked(R.string.app_settings))
        val page = bounds(appSettingsPage)
        assertTrue("The list is at the fold: $list, $middle", list.bottom <= middle - margin + 1)
        assertTrue("The page is at the fold: $page, $middle", page.top >= middle + margin - 1)
    }

    @Test
    fun backRemovesTheChosenPageAndThenGoesToHome() {
        openBesideAFold()
        open(R.string.about, aboutPage)

        compose.pressSystemBack()

        await(appSettingsPage)
        compose.onNode(marked(R.string.app_settings)).assertIsDisplayed()

        compose.pressSystemBack()

        await(app.destination(R.string.home) and isSelected())
    }

    @Test
    fun foldingShowsTheListFromTheDefaultPageAndAppSettingsOnceItsRowIsTapped() {
        openBesideAFold()

        foldable.hold(Posture.Closed)

        await(row(R.string.app_settings))
        compose.onNode(appSettingsPage).assertDoesNotExist()
        compose.onNode(marked(R.string.app_settings)).assertDoesNotExist()

        foldable.hold(Posture.Upright)
        click(marked(R.string.app_settings))
        foldable.hold(Posture.Closed)

        await(appSettingsPage)
        compose.onNode(row(R.string.collections)).assertDoesNotExist()
        click(navigateUp)
        await(row(R.string.collections))
    }

    @Test
    fun theDefaultPageKeepsItsScrollThroughAFoldAndATapOnItsRow() {
        app.awaitHome()
        foldable.hold(Posture.Level)
        openSettings()
        val note = hasText(string(R.string.been_a_while_days_note))
        await(note)
        compose.onNode(note).performScrollTo()
        compose.waitForIdle()
        val scrolled = bounds(note)

        click(marked(R.string.app_settings))
        assertEquals(scrolled.top, bounds(note).top, 1f)

        compose.pressSystemBack()
        await(app.destination(R.string.home) and isSelected())
        openSettings()
        foldable.hold(Posture.Closed)
        await(row(R.string.collections))
        foldable.hold(Posture.Level)

        assertEquals(scrolled.top, bounds(note).top, 1f)
    }

    @Test
    fun helpsOpenQuestionStaysThroughAFoldAndClosesWithAnotherPage() {
        openBesideAFold()
        open(R.string.help, helpPage)
        click(question)
        compose.onNode(question).assert(state(R.string.expanded))

        foldable.hold(Posture.Closed)

        await(navigateUp)
        await(question and state(R.string.expanded))

        foldable.hold(Posture.Upright)

        await(question and state(R.string.expanded))
        compose.onNode(marked(R.string.help)).assertIsDisplayed()

        open(R.string.collections, collectionsPage)
        open(R.string.help, helpPage)

        await(question and state(R.string.collapsed))
    }

    @Test
    fun theEditorAndTheDeleteQuestionGoThroughAFoldAndEachWritesOnce() {
        val shelf = named("Shelf")
        val renamed = named("Renamed")
        val id = CollectionStore(database).create(shelf, LocalDateTime.now()).id
        CardMutations(database, services.preferences).create(CardDraft(named("Shelved"), id), LocalDateTime.now())
        fun stored(name: String) = CollectionStore(database).collections().count { it.name == name }
        val collectionRow = hasText(renamed) and hasClickAction()
        val field = hasSetTextAction() and hasAnyAncestor(isDialog())
        openBesideAFold()
        open(R.string.collections, collectionsPage)

        click(hasText(shelf) and hasClickAction())
        await(field and hasText(shelf))
        compose.onNode(field).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(renamed)) }
        foldable.hold(Posture.Closed)

        await(field and hasText(renamed))
        foldable.hold(Posture.Upright)
        click(row(R.string.save))

        awaitGone(field)
        showsOnce(R.string.collection_saved)
        assertEquals(1, stored(renamed))

        await(collectionRow)
        compose.onNode(collectionRow).performTouchInput { longClick() }
        click(row(R.string.delete_collection_ellipsis))
        val unassign = row(R.string.unassign_cards) and hasAnyAncestor(isDialog())
        await(unassign)
        foldable.hold(Posture.Closed)

        await(unassign)
        foldable.hold(Posture.Upright)
        click(unassign)

        awaitGone(collectionRow)
        showsOnce(R.string.collection_deleted)
        assertEquals(0, stored(renamed))
    }

    @Test
    fun aBackupStepStaysDisabledAndShownThroughAFold() {
        val guarded = CardDraft(named("Guarded"), protectionMode = CardProtectionMode.LockedVisible)
        CardMutations(database, services.preferences).create(guarded, LocalDateTime.now())
        val backUp = row(R.string.back_up_now)
        val sheet = hasText(string(R.string.backup_includes_confidential_cards))
        openBesideAFold()
        open(R.string.backup_and_restore, backUp)

        click(backUp)
        await(sheet)
        foldable.hold(Posture.Closed)

        await(sheet)
        compose.onAllNodes(sheet).assertCountEquals(1)
        compose.onNode(backUp).assertIsNotEnabled()

        click(row(R.string.protect_with_passphrase))
        val passphrase = hasText(string(R.string.protect_backup))
        await(passphrase)
        foldable.hold(Posture.Upright)

        await(passphrase)
        compose.onAllNodes(passphrase).assertCountEquals(1)
        compose.onNode(backUp).assertIsNotEnabled()

        click(row(R.string.cancel) and hasAnyAncestor(isDialog()))
        await(backUp and isEnabled())
    }

    @Test
    fun aLockClosesOnlyTheCollectionsPage() {
        openBesideAFold()
        open(R.string.about, aboutPage)
        unlockThenLock()
        compose.onNode(aboutPage).assertIsDisplayed()

        open(R.string.collections, collectionsPage)
        unlockThenLock()

        await(appSettingsPage)
        compose.onNode(collectionsPage).assertDoesNotExist()
        compose.onNode(marked(R.string.app_settings)).assertIsDisplayed()
    }

    private fun unlockThenLock() {
        compose.runOnUiThread { services.confidential.toggle() }
        compose.waitUntil(TIMEOUT_MILLIS) { services.confidential.isUnlocked.value }
        // The shell must see the session unlocked before the lock.
        compose.waitForIdle()
        compose.runOnUiThread { services.confidential.relock() }
        compose.waitForIdle()
    }

    @Test
    fun anOpenTimePickerStaysThroughAFoldFromTheDefaultPageAndStoresTheTime() {
        // No clock has this hour, so only a stored time changes it.
        services.preferences.defaultNotifyHour = 99
        val ok = row(R.string.ok) and hasAnyAncestor(isDialog())
        openBesideAFold()

        click(row(R.string.default_reminder_time))
        await(ok)
        foldable.hold(Posture.Closed)

        await(ok)
        compose.onAllNodes(ok).assertCountEquals(1)
        click(ok)

        awaitGone(ok)
        assertEquals(23, services.preferences.defaultNotifyHour)
        await(row(R.string.app_settings))
    }

    @Test
    fun aRefusedNotificationFromTheDefaultPageShowsOnceInThePagesPane() {
        services.preferences.allowNotifications = false
        (services.notificationAuthorization as FakeNotificationAuthorization).current =
            NotificationPermissionStatus.Denied
        app.awaitHome()
        val fold = checkNotNull(foldable.hold(Posture.Upright).fold)
        openSettings()

        click(appSettingsPage)

        showsOnce(R.string.notifications_turned_off)
        val message = bounds(hasText(string(R.string.notifications_turned_off)))
        assertTrue("The message is in the list's pane: $message", message.left >= fold.bounds.right - 1)
    }

    @Test
    fun aTabletShowsOnePaneWithAColumnOfSixHundredDpAtMost() {
        app.awaitHome()
        assumeTrue(compose.activity.resources.configuration.smallestScreenWidthDp >= 600)
        val window = runBlocking {
            WindowInfoTracker.getOrCreate(compose.activity).windowLayoutInfo(compose.activity).first()
        }
        assumeTrue(window.displayFeatures.none { it is FoldingFeature })
        openSettings()
        compose.onNode(appSettingsPage).assertDoesNotExist()

        assertInColumn(row(R.string.collections))

        open(R.string.help, helpPage)

        compose.onNode(row(R.string.collections)).assertDoesNotExist()
        assertInColumn(question)
        click(navigateUp)
        await(row(R.string.collections))
    }

    private fun assertInColumn(matcher: SemanticsMatcher) {
        val area = bounds(hasTestTag("shell-content"))
        val item = bounds(matcher)
        val widest = 600 * compose.activity.resources.displayMetrics.density
        assertTrue("$item is wider than 600 dp", item.width <= widest + 1)
        assertEquals("$item is not centered in $area", area.center.x, item.center.x, 2f)
    }
}
