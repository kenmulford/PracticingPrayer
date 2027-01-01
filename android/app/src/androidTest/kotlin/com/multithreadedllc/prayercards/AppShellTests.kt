package com.multithreadedllc.prayercards

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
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
import androidx.compose.ui.unit.DpRect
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private val DESTINATIONS = listOf("Home", "Cards", "Prayers", "Tags", "Settings")

/** An item of the navigation rail with [onRail], or else of the bar, whose items have the same tags. */
internal fun isNavigationItem(onRail: Boolean): SemanticsMatcher {
    val isTagged = SemanticsMatcher("has a destination's test tag") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("navigation-item-") == true
    }
    val isInRail = hasAnyAncestor(hasTestTag("navigation-rail"))
    return isTagged and if (onRail) isInRail else !isInRail
}

private val PHONE = DpSize(360.dp, 640.dp)

private val TABLET = DpSize(840.dp, 640.dp)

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
                modifier = Modifier.testTag("shell"),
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
        entry<CardsRoute.Collection> { Box(Modifier.fillMaxSize().imePadding().testTag("above-keyboard")) }
        editorEntry<EditorRoute.TagEditor> { Box(Modifier.fillMaxSize()) { Text("Tag editor") } }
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

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    /** The shell's pixels in one dp of the window that [size] forces, at whatever density fits it. */
    private fun pixelsPerDp(size: DpSize) = bounds("shell").width / size.width.value

    private fun assertItems(onRail: Boolean, count: Int) =
        compose.onAllNodes(isNavigationItem(onRail)).assertCountEquals(count)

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
        compose.onNode(destination("Home")).assertDoesNotExist()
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
        compose.onNode(destination("Home")).assertDoesNotExist()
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
        // The bar or rail stays drawn under the overlay, and a screen reader finds nothing of it.
        compose.onNode(destination("Home")).assertDoesNotExist()
        tap(homeX, homeY)
        pressBack()

        compose.runOnIdle { assertEquals(AppTab.Tags, navigator.tab) }
        compose.onNode(isDialog()).assertExists()

        compose.runOnIdle { phase = AppServices.Phase.Open }
        awaitActivityFocus()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNode(destination("Tags")).assertIsSelected()
    }

    /** Each destination's bounds, after checking that it is a tab that names only its label. */
    private fun destinationBounds() = DESTINATIONS.map { label ->
        compose.onNode(destination(label))
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
            .fetchSemanticsNode()
            .boundsInRoot
    }

    @Test
    fun theDestinationsAreTabsInOrderWithDecorativeIcons() {
        setShell(DeviceConfigurationOverride.WindowSize(PHONE))

        val lefts = destinationBounds().map { it.left }

        assertEquals(lefts.sorted(), lefts)
        assertItems(onRail = false, count = 5)
        compose.onNode(destination("Home")).assertIsSelected()
        compose.onNode(destination("Cards")).assertIsNotSelected()
    }

    @Test
    fun theRailsDestinationsAreTheSameTabsFromTheTop() {
        setShell(DeviceConfigurationOverride.WindowSize(TABLET))

        val tops = destinationBounds().map { it.top }

        assertEquals(tops.sorted(), tops)
        assertItems(onRail = true, count = 5)
        assertItems(onRail = false, count = 0)
        compose.onNode(destination("Home")).assertIsSelected()
        compose.onNode(destination("Cards")).assertIsNotSelected()
    }

    private fun navigationAreaOf(height: Int) = DeviceConfigurationOverride.WindowInsets(
        WindowInsetsCompat.Builder()
            .setInsets(
                WindowInsetsCompat.Type.navigationBars(),
                Insets.of(0, 0, 0, with(compose.density) { height.dp.roundToPx() }),
            )
            .build(),
    )

    @Test
    fun theNavigationBarIs64dpAboveTheSystemNavigationArea() {
        // The size last, as in the rail's test below.
        setShell(navigationAreaOf(48) then DeviceConfigurationOverride.WindowSize(PHONE))

        val under = bounds("shell").bottom - bounds("shell-content").bottom

        assertEquals(112f, under / pixelsPerDp(PHONE), 1f)
    }

    @Test
    fun theRailIs80dpAtTheStartAndLeavesTheBottomInsetToTheScreens() {
        // The size last, because the view that the insets come in gives what it holds the real window's size.
        setShell(navigationAreaOf(48) then DeviceConfigurationOverride.WindowSize(TABLET))

        val shell = bounds("shell")
        val content = bounds("shell-content")

        assertEquals(80f, (content.left - shell.left) / pixelsPerDp(TABLET), 1f)
        assertEquals(shell.bottom, content.bottom, 1f)
    }

    @Test
    fun theKeyboardDoesNotAddTheBarsHeightToAScreen() {
        val keyboard = with(compose.density) { 300.dp.roundToPx() }
        val area = with(compose.density) { 48.dp.roundToPx() }
        setShell(
            DeviceConfigurationOverride.WindowSize(PHONE) then DeviceConfigurationOverride.WindowInsets(
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, area))
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
                    .build(),
            ),
        )
        choose("Cards")
        open(CardsRoute.Collection(1))

        val under = bounds("shell").bottom - bounds("above-keyboard").bottom

        assertEquals(300f, under / pixelsPerDp(PHONE), 1f)
    }

    @Test
    fun aShortWindowsRailScrollsToItsLastDestination() {
        setShell(DeviceConfigurationOverride.WindowSize(DpSize(700.dp, 300.dp)))

        compose.onNode(destination("Settings")).performScrollTo().assertIsDisplayed().performClick()

        compose.onNode(destination("Settings")).assertIsSelected()
    }

    @Test
    fun aLevelHalfFoldsRailScrollsInThePartAboveTheFold() {
        val fold = FoldLayout.Fold(
            bounds = DpRect(left = 0.dp, top = 240.dp, right = 840.dp, bottom = 240.dp),
            runsTopToBottom = false,
            isHalfFolded = true,
        )
        compose.setContent {
            PracticingPrayerTheme {
                CompositionLocalProvider(LocalFoldLayout provides FoldLayout(fold = fold, hasRail = true)) {
                    DestinationSuite(selected = AppTab.Home, onSelect = {}) {}
                }
            }
        }

        DESTINATIONS.forEach { label ->
            val bottom = compose.onNode(destination(label))
                .performScrollTo()
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
                .bottom
            assertTrue("$label ends at $bottom", bottom <= 241.dp)
        }
    }

    @Test
    fun onlyTheRailTakesTheSystemsContrastScrim() {
        var size by mutableStateOf(PHONE)
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Shell() }
        }
        compose.runOnIdle { assertFalse(compose.activity.window.isNavigationBarContrastEnforced) }

        compose.runOnIdle { size = TABLET }
        compose.runOnIdle { assertTrue(compose.activity.window.isNavigationBarContrastEnforced) }

        compose.runOnIdle { size = PHONE }
        compose.runOnIdle { assertFalse(compose.activity.window.isNavigationBarContrastEnforced) }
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
    fun theBarsLabelsStopGrowingAndStayOnOneLine() {
        assertLabelsOnOneLine(DpSize(320.dp, 640.dp), onRail = false)
    }

    @Test
    fun theRailsLabelsStopGrowingAndStayOnOneLine() {
        assertLabelsOnOneLine(TABLET, onRail = true)
    }

    private fun assertLabelsOnOneLine(size: DpSize, onRail: Boolean) {
        setShell(DeviceConfigurationOverride.WindowSize(size) then DeviceConfigurationOverride.FontScale(2f))

        DESTINATIONS.forEach { label ->
            val results = mutableListOf<TextLayoutResult>()
            compose.onNode(
                hasText(label) and hasAnyAncestor(isNavigationItem(onRail)),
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
        var size by mutableStateOf(PHONE)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Shell() }
        }
        assertItems(onRail = false, count = 5)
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
        assertItems(onRail = true, count = 5)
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
        compose.onNode(destination("Home")).assertIsDisplayed()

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
