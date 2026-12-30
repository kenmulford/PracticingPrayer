package com.multithreadedllc.prayercards

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private val DESTINATIONS = listOf("Home", "Cards", "Prayers", "Tags", "Settings")

/** Home and Cards have a long first screen here, and the other destinations register none. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AppShellTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private var phase by mutableStateOf<AppServices.Phase>(AppServices.Phase.Open)
    private var generation by mutableIntStateOf(0)
    private var retries = 0
    private lateinit var navigator: Navigator

    @Composable
    private fun Shell() {
        PracticingPrayerTheme {
            AppShell(
                phase = phase,
                databaseGeneration = generation,
                onTryAgain = { retries++ },
                entries = { current ->
                    navigator = current
                    screens(current)
                },
            )
        }
    }

    private fun EntryProviderScope<NavKey>.screens(navigator: Navigator) {
        entry(AppTab.Home) { Root(navigator, it) }
        entry(AppTab.Cards) { Root(navigator, it) }
        entry<CardsRoute.Card> { Text("Card page ${it.id}") }
        editorEntry<EditorRoute.TagEditor> { Text("Tag editor") }
    }

    @Composable
    private fun Root(navigator: Navigator, destination: AppTab) {
        val list = rememberLazyListState()
        ScrollToTopEffect(navigator, destination) { list.scrollToItem(0) }
        LazyColumn(Modifier.fillMaxSize().testTag("list-$destination"), state = list) {
            items(100) { Text("$destination row $it", Modifier.height(56.dp)) }
        }
    }

    private fun setShell(override: DeviceConfigurationOverride? = null) = compose.setContent {
        if (override == null) Shell() else DeviceConfigurationOverride(override) { Shell() }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun destination(label: String) = hasText(label) and isSelectable()

    private fun choose(label: String) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    private fun open(key: NavKey) {
        compose.runOnIdle { navigator.open(key) }
        compose.waitForIdle()
    }

    private fun scrollTo(destination: AppTab, row: Int) {
        compose.onNodeWithTag("list-$destination").performScrollToIndex(row)
        compose.onNodeWithText("$destination row $row").assertIsDisplayed()
    }

    private fun assertShown(text: String) = compose.onNodeWithText(text).assertIsDisplayed()

    private fun pressBack() {
        compose.waitForIdle()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }

    /** A dialog takes keys only once its window has the focus. */
    private fun awaitDialogFocus() = compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }

    private fun awaitActivityFocus() = compose.waitUntil(TIMEOUT_MILLIS) { compose.activity.hasWindowFocus() }

    /** A touch that the system delivers, which unlike `performClick` stops at a window above the node. */
    private fun tap(x: Float, y: Float) {
        val downTime = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        compose.waitForIdle()
    }

    private fun positionOnScreen(label: String): Pair<Float, Float> {
        val center = compose.onNode(destination(label)).fetchSemanticsNode().boundsInWindow.center
        val window = IntArray(2)
        compose.runOnIdle { compose.activity.window.decorView.getLocationOnScreen(window) }
        return center.x + window[0] to center.y + window[1]
    }

    @Test
    fun anOpeningDatabaseShowsACenteredProgressIndicator() {
        phase = AppServices.Phase.Opening
        setShell()

        val indicator = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))

        indicator.assertIsDisplayed()
        val window = compose.activity.window.decorView
        val center = indicator.fetchSemanticsNode().boundsInRoot.center
        assertEquals(window.width / 2f, center.x, 2f)
        assertEquals(window.height / 2f, center.y, window.height / 8f)
        compose.onNodeWithTag("navigation-bar").assertDoesNotExist()
    }

    @Test
    fun aFailedOpenOffersToTryAgainAtTheLargestTextInAShortWindow() {
        phase = AppServices.Phase.Failed
        setShell(
            DeviceConfigurationOverride.ForcedSize(DpSize(640.dp, 320.dp)) then
                DeviceConfigurationOverride.FontScale(2f),
        )

        compose.onNodeWithText(string(R.string.cant_open_title)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(string(R.string.try_again))
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(56.dp)
            .performClick()

        assertEquals(1, retries)
        compose.onNodeWithTag("navigation-bar").assertDoesNotExist()
    }

    @Test
    fun aRestoreStopsTouchAndSystemBack() {
        setShell()
        val (homeX, homeY) = positionOnScreen("Home")
        val (tagsX, tagsY) = positionOnScreen("Tags")
        // Without the overlay the same touch changes the destination.
        tap(tagsX, tagsY)
        compose.onNode(destination("Tags")).assertIsSelected()

        compose.runOnIdle { phase = AppServices.Phase.Restoring }
        awaitDialogFocus()
        compose.onNode(hasText(string(R.string.restoring_ellipsis)) and hasAnyAncestor(isDialog()))
            .assertIsDisplayed()
        tap(homeX, homeY)
        pressBack()

        compose.runOnIdle { assertEquals(AppTab.Tags, navigator.tab) }
        compose.onNode(isDialog()).assertExists()

        compose.runOnIdle { phase = AppServices.Phase.Open }
        awaitActivityFocus()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNode(destination("Tags")).assertIsSelected()
    }

    @Test
    fun theDestinationsAreTabsInOrderWithDecorativeIcons() {
        setShell()

        val lefts = DESTINATIONS.map { label ->
            compose.onNode(destination(label))
                .assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                .fetchSemanticsNode()
                .boundsInRoot
                .left
        }

        assertEquals(lefts.sorted(), lefts)
        compose.onNode(destination("Home")).assertIsSelected()
        compose.onNode(destination("Cards")).assertIsNotSelected()
    }

    @Test
    fun theNavigationBarIs64dpAboveTheSystemNavigationArea() {
        val area = with(compose.density) { 48.dp.roundToPx() }
        setShell(
            DeviceConfigurationOverride.WindowInsets(
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, area))
                    .build(),
            ),
        )

        compose.onNodeWithTag("navigation-bar").assertHeightIsEqualTo(112.dp)
    }

    @Test
    fun aSideCutoutIsKeptClear() {
        val cutout = with(compose.density) { 60.dp.roundToPx() }
        setShell(
            DeviceConfigurationOverride.WindowInsets(
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(cutout, 0, 0, 0))
                    .build(),
            ),
        )

        val screen = compose.onNodeWithTag("list-Home").fetchSemanticsNode().boundsInRoot
        assertTrue("screen at ${screen.left}", screen.left >= cutout)
        val home = compose.onNode(destination("Home")).fetchSemanticsNode().boundsInRoot
        assertTrue("destination at ${home.left}", home.left >= cutout)
    }

    @Test
    fun theLabelsStopGrowingAndStayOnOneLine() {
        setShell(
            DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                DeviceConfigurationOverride.FontScale(2f),
        )

        DESTINATIONS.forEach { label ->
            val results = mutableListOf<TextLayoutResult>()
            compose.onNode(
                hasText(label) and hasAnyAncestor(hasTestTag("navigation-bar")),
                useUnmergedTree = true,
            ).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }

            val layout = results.single()
            assertEquals(label, 1.3f, layout.layoutInput.density.fontScale, 0.001f)
            assertEquals(label, 1, layout.lineCount)
            // Not `hasVisualOverflow`, which compares the node with the width it was offered.
            val line = layout.getLineRight(0) - layout.getLineLeft(0)
            assertTrue("$label: $line px of text in ${layout.size.width}", line <= layout.size.width + 1f)
        }
    }

    @Test
    fun eachDestinationKeepsItsScreensAndScrollThroughChangesAndRestoration() {
        var size by mutableStateOf(DpSize(360.dp, 640.dp))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) { Shell() }
        }
        scrollTo(AppTab.Home, 40)
        choose("Cards")
        scrollTo(AppTab.Cards, 60)
        open(CardsRoute.Card(1))

        choose("Home")
        assertShown("Home row 40")
        choose("Cards")
        assertShown("Card page 1")

        compose.runOnIdle { size = DpSize(700.dp, 500.dp) }
        compose.waitForIdle()
        assertShown("Card page 1")

        restoration.emulateSavedInstanceStateRestore()
        compose.onNode(destination("Cards")).assertIsSelected()
        assertShown("Card page 1")
        pressBack()
        assertShown("Cards row 60")
        choose("Home")
        assertShown("Home row 40")
    }

    @Test
    fun tappingTheChosenDestinationShowsItsFirstScreenFromTheTop() {
        setShell()
        choose("Cards")
        scrollTo(AppTab.Cards, 60)
        open(CardsRoute.Card(1))

        choose("Cards")
        assertShown("Cards row 0")

        scrollTo(AppTab.Cards, 60)
        choose("Cards")
        assertShown("Cards row 0")
    }

    @Test
    fun systemBackClosesAnEditorThenGoesUpThenHomeThenLeaves() {
        setShell()
        scrollTo(AppTab.Home, 40)
        choose("Cards")
        scrollTo(AppTab.Cards, 60)
        open(CardsRoute.Card(1))
        open(EditorRoute.TagEditor(null))
        awaitDialogFocus()
        compose.onNode(hasText("Tag editor") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        val window = compose.activity.window.decorView
        assertEquals(IntSize(window.width, window.height), compose.onNode(isDialog()).fetchSemanticsNode().size)

        pressBack()
        awaitActivityFocus()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertShown("Card page 1")

        pressBack()
        assertShown("Cards row 60")

        pressBack()
        compose.onNode(destination("Home")).assertIsSelected()
        assertShown("Home row 40")
        choose("Cards")
        assertShown("Cards row 60")
        pressBack()

        pressBack()
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.activityRule.scenario.state != Lifecycle.State.RESUMED
        }
    }

    @Test
    fun aCancelledPredictiveBackChangesNothing() {
        setShell()
        choose("Cards")
        open(CardsRoute.Card(1))
        val input = DirectNavigationEventInput()
        compose.runOnUiThread { compose.activity.navigationEventDispatcher.addInput(input) }

        compose.runOnUiThread {
            input.backStarted(NavigationEvent(progress = 0f))
            input.backProgressed(NavigationEvent(progress = 0.6f))
        }
        compose.waitForIdle()
        compose.runOnUiThread { input.backCancelled() }
        compose.waitForIdle()

        assertShown("Card page 1")
        compose.onNode(destination("Cards")).assertIsSelected()

        // The same input does go back once its gesture completes.
        compose.runOnUiThread {
            input.backStarted(NavigationEvent(progress = 0f))
            input.backCompleted()
        }
        compose.waitForIdle()
        assertShown("Cards row 0")
    }

    @Test
    fun aKeyThatNoScreenRegisteredShowsAnEmptyScreen() {
        setShell()
        val title = hasText("Prayers") and !isSelectable()

        choose("Prayers")
        compose.onNode(title).assertIsDisplayed()

        open(PrayersRoute.Prayer(1))
        compose.onNode(title).assertDoesNotExist()
        compose.onNodeWithTag("navigation-bar").assertIsDisplayed()

        open(EditorRoute.QuickAdd)
        awaitDialogFocus()
        compose.onNode(isDialog()).assertExists()
        pressBack()
        awaitActivityFocus()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun aReplacedDatabaseStartsEveryDestinationAfresh() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Shell() }
        scrollTo(AppTab.Home, 40)
        choose("Cards")
        scrollTo(AppTab.Cards, 60)
        open(CardsRoute.Card(1))
        choose("Settings")

        compose.runOnIdle { generation = 1 }
        compose.waitForIdle()

        compose.onNode(destination("Home")).assertIsSelected()
        assertShown("Home row 0")
        choose("Cards")
        assertShown("Cards row 0")

        // A restoration is not another replacement.
        open(CardsRoute.Card(2))
        restoration.emulateSavedInstanceStateRestore()
        assertShown("Card page 2")
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
