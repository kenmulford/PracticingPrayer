package com.multithreadedllc.prayercards.prayertime

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DarkMode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.InlineDispatcher
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ShortWindow
import com.multithreadedllc.prayercards.WithFontScale
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.assertUncut
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

private val PHONE = DpSize(412.dp, 915.dp)

/** Too narrow for "Previous" at 200% in half of it. */
private val NARROW = DpSize(220.dp, 915.dp)

private val LANDSCAPE_PHONE = DpSize(891.dp, 411.dp)

/**
 * Prayer Time, its dialogs and its choice sheets at 200% text, each in light and dark, with states that a
 * test names. A dialog or a sheet opens a window of its own, which takes no forced size.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeLargeTextTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private var size by mutableStateOf(PHONE)
    private var fontScale by mutableFloatStateOf(2f)
    private var dark by mutableStateOf(false)
    private var state by mutableStateOf(sampleSessionState())

    @After
    fun cancelScope() = scope.cancel()

    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val snackbar = remember { AppSnackbar() }
        CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content)
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        DeviceConfigurationOverride(
            DeviceConfigurationOverride.ForcedSize(size) then
                DeviceConfigurationOverride.FontScale(fontScale) then
                DeviceConfigurationOverride.DarkMode(dark),
        ) {
            Themed { PracticingPrayerTheme(content = content) }
        }
    }

    private fun showSession() = show {
        PrayerSessionContent(state, PrayerSessionActions(), windowWidth = size.width)
    }

    private fun inLightAndDark(check: () -> Unit) {
        listOf(false, true).forEach {
            dark = it
            compose.waitForIdle()
            check()
        }
    }

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun prayers(count: Int) = compose.activity.resources.getQuantityString(R.plurals.prayer_count, count, count)

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    // Not the copies that the card's height is measured from, which are never placed.
    private fun text(text: String) = compose.onNode(
        hasText(text) and SemanticsMatcher("is placed") { it.layoutInfo.isPlaced },
        useUnmergedTree = true,
    )

    private fun bounds(interaction: SemanticsNodeInteraction) = interaction.fetchSemanticsNode().boundsInRoot

    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        text(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        return layouts.single()
    }

    private fun assertInFull(text: String) = assertUncut(text, layoutOf(text))

    /** All of the button is drawn, and all of its label. */
    private fun assertWhole(label: Int) {
        compose.assertOnScreen(button(label))
        val node = button(label).fetchSemanticsNode()
        assertEquals(node.size.width.toFloat(), node.boundsInRoot.width, 1f)
        assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, 1f)
        assertInFull(string(label))
    }

    private fun assertOneLine(label: Int) {
        assertEquals(1, layoutOf(string(label)).lineCount)
        assertInFull(string(label))
    }

    @Test
    fun previousAndNextShareARowUnderPauseWhileEachWordFitsItsHalf() {
        state = sampleSessionState(faceIndex = 1).copy(isAuto = true)
        showSession()

        inLightAndDark {
            val previous = bounds(button(R.string.previous).assertIsEnabled())
            val next = bounds(button(R.string.next))
            val pause = bounds(button(R.string.pause))
            assertEquals(previous.top, next.top, 1f)
            assertEquals(previous.width, next.width, 1f)
            assertTrue("$previous before $next", previous.right < next.left)
            assertTrue("$pause above $previous", pause.bottom <= previous.top)
            assertEquals(previous.left, pause.left, 1f)
            assertEquals(next.right, pause.right, 1f)
            assertOneLine(R.string.previous)
            assertOneLine(R.string.next)
        }

        state = sampleSessionState()
        compose.waitForIdle()
        button(R.string.previous).assertIsNotEnabled()
        assertEquals(bounds(button(R.string.previous)).top, bounds(button(R.string.next)).top, 1f)
    }

    @Test
    fun previousStandsOverNextEachFullWidthWhereAWordCannotFitHalf() {
        size = NARROW
        state = sampleSessionState(faceIndex = 1).copy(isAuto = true)
        showSession()

        inLightAndDark {
            val pause = bounds(button(R.string.pause))
            val previous = bounds(button(R.string.previous).assertIsEnabled())
            val next = bounds(button(R.string.next))
            assertTrue("$pause above $previous", pause.bottom <= previous.top)
            assertTrue("$previous above $next", previous.bottom <= next.top)
            listOf(previous, next).forEach {
                assertEquals(pause.left, it.left, 1f)
                assertEquals(pause.right, it.right, 1f)
            }
            assertOneLine(R.string.previous)
            assertOneLine(R.string.next)
        }

        state = sampleSessionState()
        compose.waitForIdle()
        button(R.string.pause).assertDoesNotExist()
        button(R.string.previous).assertIsNotEnabled()
        assertTrue(bounds(button(R.string.previous)).bottom <= bounds(button(R.string.next)).top)
    }

    @Test
    fun inLandscapeAllThreeShareARowUnderThePrayerWhileEachWordFitsItsThird() {
        size = LANDSCAPE_PHONE
        state = sampleSessionState(faceIndex = 1).copy(isAuto = true)
        // A landscape window's insets, because ForcedSize keeps those of the screen it is drawn on.
        val density = compose.density.density
        val forced = minOf(density, compose.activity.resources.displayMetrics.widthPixels / LANDSCAPE_PHONE.width.value)
        val top = (24 * forced).roundToInt()
        val side = (48 * forced).roundToInt()
        show {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.WindowInsets(
                    WindowInsetsCompat.Builder()
                        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, top, 0, 0))
                        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, side, top))
                        .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(side, 0, 0, 0))
                        .build(),
                ),
            ) {
                PrayerSessionContent(state, PrayerSessionActions(), windowWidth = size.width)
            }
        }
        val prayer = "Safe travel for the retreat"

        listOf(false to R.string.pause, true to R.string.resume).forEach { (isPaused, middle) ->
            state = state.copy(isPaused = isPaused)
            inLightAndDark {
                val previous = bounds(button(R.string.previous).assertIsEnabled())
                val pause = bounds(button(middle))
                val next = bounds(button(R.string.next))
                assertEquals(previous.top, pause.top, 1f)
                assertEquals(previous.top, next.top, 1f)
                assertTrue("$pause between $previous and $next", previous.right < pause.left && pause.right < next.left)
                listOf(R.string.previous, middle, R.string.next).forEach { assertOneLine(it) }
                text(prayer).assertIsDisplayed()
                assertInFull(prayer)
                assertTrue(bounds(text(prayer)).bottom <= previous.top)
            }
        }

        state = sampleSessionState().copy(isAuto = true)
        compose.waitForIdle()
        button(R.string.previous).assertIsNotEnabled()
        assertEquals(bounds(button(R.string.previous)).top, bounds(button(R.string.pause)).top, 1f)
    }

    @Test
    fun inLandscapePauseTakesItsOwnRowWhereAWordCannotFitAThird() {
        // Wider than tall, and "Previous" at 200% fits half of it and not a third.
        size = DpSize(360.dp, 320.dp)
        state = sampleSessionState(faceIndex = 1).copy(isAuto = true)
        showSession()

        inLightAndDark {
            val pause = bounds(button(R.string.pause))
            val previous = bounds(button(R.string.previous))
            val next = bounds(button(R.string.next))
            assertTrue("$pause above $previous", pause.bottom <= previous.top)
            assertEquals(previous.top, next.top, 1f)
            assertEquals(previous.left, pause.left, 1f)
            assertEquals(next.right, pause.right, 1f)
        }
    }

    private fun session(title: String): PrayerSession {
        val items = (1L..3L).map { samplePrayer(it, "Large text prayer $it", title) }
        return checkNotNull(
            PrayerSession.of(
                items = items,
                cardList = CardList(emptyList(), 0),
                recordPrayed = {},
                markAnswered = {},
                markActive = {},
                reconcile = {},
                scope = scope,
                ioDispatcher = InlineDispatcher,
                keepsOrder = true,
                restoring = null,
            ),
        )
    }

    @Test
    fun theNameWrapsInFullWithTheFaceNumberUnderItAndAFaceHoldsOnePrayer() {
        val title = "Healing for a neighbor who waits on a long test"
        val session = session(title)
        val preferences = AppPreferences(MemoryStore())
        show {
            PrayerSessionView(
                session = session,
                preferences = preferences,
                onClose = {},
                announce = {},
                heldFocus = { null },
                isTouchExploring = { false },
            )
        }

        inLightAndDark {
            val number = string(R.string.position_of_total, 1, 3)
            assertInFull(title)
            assertTrue(bounds(text(number)).top >= bounds(text(title)).bottom - 1)
            text("Large text prayer 1").assertExists()
            text("Large text prayer 2").assertDoesNotExist()
        }
    }

    private fun scrollingName(name: String) =
        compose.onNode(hasText(name) and hasAnyAncestor(hasScrollAction()), useUnmergedTree = true)

    private fun named(title: String): PrayerSessionState {
        val card = sampleSessionState().cards.first()
        return PrayerSessionState(cards = listOf(card.copy(title = title)))
    }

    @Test
    fun theNameScrollsWithThePrayersInAShortWindowAndWhereItTakesHalfTheCard() {
        val short = "Ann"
        val long = "Healing for a neighbor who waits on a long test. ".repeat(6).trim()
        state = named(short)
        showSession()

        inLightAndDark { scrollingName(short).assertDoesNotExist() }

        size = LANDSCAPE_PHONE
        inLightAndDark { scrollingName(short).assertExists() }

        size = PHONE
        state = named(long)
        inLightAndDark {
            scrollingName(long).assertExists()
            assertInFull(long)
        }
    }

    @Test
    fun theEndScreenWrapsAndScrollsWithDoneAndCloseReachable() {
        val sample = sampleSessionState(faceIndex = 3)
        state = sample.copy(shownCardIds = sample.cards.map { it.id }.toSet())
        showSession()
        val sentence = string(R.string.prayed_through_all_cards)

        listOf(PHONE, LANDSCAPE_PHONE).forEach { window ->
            size = window
            inLightAndDark {
                text(sentence).performScrollTo().assertIsDisplayed()
                assertInFull(sentence)
                button(R.string.done).performScrollTo()
                assertWhole(R.string.done)
                compose.assertOnScreen(compose.onNodeWithContentDescription(string(R.string.close_prayer_time)))
            }
        }
    }

    private fun showInDialogWindow(content: @Composable () -> Unit) = compose.setContent {
        WithFontScale(fontScale) {
            Themed { PracticingPrayerTheme(darkTheme = dark, content = content) }
        }
    }

    private val longMessage = "The disk of this large text test is full. ".repeat(40)

    private fun assertScrollsWithItsTitle(title: Int) {
        val scrolling = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val range = compose.onNode(
            scrolling and hasAnyDescendant(hasText(string(title))) and hasAnyDescendant(hasText(longMessage)),
        ).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue("${range.maxValue()}", range.maxValue() > 0f)
        assertEquals(2f, layoutOf(longMessage).layoutInput.density.fontScale)
        assertInFull(longMessage)
        assertInFull(string(title))
    }

    // Lower than this, two buttons of two lines each leave the words no room.
    @Test
    @ShortWindow(heightDp = 360)
    fun theRecordingDialogScrollsItsWordsInAShortWindowWithBothButtonsWhole() {
        state = sampleSessionState(failure = RecordingFailure(longMessage, card = null))
        showInDialogWindow { PrayerSessionContent(state, PrayerSessionActions()) }

        inLightAndDark {
            assertScrollsWithItsTitle(R.string.couldnt_record_prayer)
            assertWhole(R.string.try_again)
            assertWhole(R.string.continue_without_recording)
        }
    }

    @Test
    @ShortWindow
    fun theAnsweredDialogScrollsItsWordsInAShortWindowWithItsButtonWhole() {
        state = sampleSessionState().copy(errorMessage = longMessage)
        showInDialogWindow { PrayerSessionContent(state, PrayerSessionActions()) }

        inLightAndDark {
            assertScrollsWithItsTitle(R.string.couldnt_mark_answered)
            assertWhole(R.string.ok)
        }
    }

    @Test
    @ShortWindow
    fun theStartDialogScrollsItsWordsInAShortWindowWithItsButtonWhole() {
        showInDialogWindow {
            PrayerTimeLauncherContent(
                sheet = null,
                failure = PrayerTimeFailure.ReadFailed(longMessage),
                onStart = {},
                onChooseCards = {},
                eligibleCards = { emptyList() },
                onDismissSheet = {},
                onDismissFailure = {},
            )
        }

        inLightAndDark {
            assertScrollsWithItsTitle(R.string.couldnt_start_prayer_time)
            assertWhole(R.string.ok)
        }
    }

    @Test
    @LargestSizes
    @ShortWindow
    fun theChoiceSheetScrollsToItsTitleAndEveryRowInFull() {
        compose.setContent {
            Themed {
                PracticingPrayerTheme(darkTheme = dark) {
                    PrayerTimeLauncherContent(
                        sheet = PrayerTimeSheet.Choice,
                        failure = null,
                        onStart = {},
                        onChooseCards = {},
                        eligibleCards = { emptyList() },
                        onDismissSheet = {},
                        onDismissFailure = {},
                        rows = PrayerTimeRows(byTags = true, byCollection = true),
                    )
                }
            }
        }
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        inLightAndDark {
            listOf(
                R.string.prayer_time,
                R.string.all_prayers,
                R.string.choose_cards_ellipsis,
                R.string.by_tags_ellipsis,
                R.string.by_collection_ellipsis,
            ).forEach {
                text(string(it)).performScrollTo().assertIsDisplayed()
                assertInFull(string(it))
            }
        }
    }

    private fun card(id: Long, title: String, activePrayers: Int) = CardListItem(
        card = PrayerCardRecord(
            id = id,
            title = title,
            canNotify = false,
            prayerFrequency = PrayerFrequency.Weekly,
            isAnswered = false,
            isFavorite = false,
            isSystem = false,
            isImported = false,
            protectionMode = null,
            boxId = null,
            preArchiveBoxId = null,
            systemKey = null,
            createdAtTicks = 0,
            updatedAtTicks = 0,
        ),
        activePrayerCount = activePrayers,
        previewTitles = emptyList(),
        hasAnsweredPrayers = false,
        isMasked = false,
    )

    // Merged into the row's node, so that TalkBack reads it with the row. A count below the large size is a
    // bare number that is described with its unit.
    private fun reads(count: String) = hasText(count) or hasContentDescription(count)

    private val isColorDescribed = SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription)

    @Test
    fun aChooseCardsRowIsOneItemWithItsNameCountAndCheckAndStartWaitsForOne() {
        val name = "Large text card"
        var checked by mutableStateOf(emptySet<Long>())
        val load = ScopeLoad.Loaded(
            ChooseCards(listOf(PrayerTimeSection(boxId = 0, box = null, cards = listOf(card(1, name, 3))))),
        )
        show {
            ChooseCardsContent(
                load = load,
                searchText = "",
                checkedIds = checked,
                onSearchTextChange = {},
                onCheckedChange = { id, isChecked -> checked = if (isChecked) setOf(id) else emptySet() },
                onStart = {},
                onRetry = {},
                onClose = {},
            )
        }

        listOf(1f, 2f).forEach { scale ->
            fontScale = scale
            inLightAndDark {
                val row = compose.onNode(hasText(name) and isToggleable())
                button(R.string.start).assertIsNotEnabled()
                row.assert(reads(prayers(3))).assertIsOff().performClick().assertIsOn()
                button(R.string.start).assertIsEnabled()
                row.performClick()
            }
        }
    }

    @Test
    fun aTagRowIsOneItemThatDoesNotReadItsDotAndStartWaitsForOne() {
        val name = "Large text tag"
        var selected by mutableStateOf(emptySet<Long>())
        val load = ScopeLoad.Loaded(listOf(PrayerTimeOption(1, name, "#505050", activeCount = 3)))
        show {
            ChooseTagsSheet(
                state = load,
                selected = selected,
                onToggle = { selected = if (it in selected) selected - it else selected + it },
                onRetry = {},
                onStart = {},
                onClose = {},
            )
        }

        listOf(1f, 2f).forEach { scale ->
            fontScale = scale
            inLightAndDark {
                val row = compose.onNode(hasText(name) and isToggleable())
                button(R.string.start).assertIsNotEnabled()
                row.assert(reads(prayers(3))).assertIsOff().performClick().assertIsOn()
                // At the large size the count is text, so a description on the row could only be the dot's.
                if (scale == 2f) row.assert(!isColorDescribed)
                button(R.string.start).assertIsEnabled()
                row.performClick()
            }
        }
    }

    @Test
    fun aLockedCollectionRowReadsItsLockAndNoCountAndStartWaitsForAChoice() {
        val open = "Large text collection"
        val locked = "Large text counseling"
        var selected by mutableStateOf<Long?>(null)
        val load = ScopeLoad.Loaded(
            listOf(
                PrayerTimeOption(1, open, color = null, activeCount = 3),
                PrayerTimeOption(2, locked, color = null, activeCount = 0, isLocked = true),
            ),
        )
        show {
            ChooseCollectionSheet(
                state = load,
                selected = selected,
                onChoose = { selected = it },
                onRetry = {},
                onStart = {},
                onClose = {},
            )
        }

        listOf(1f, 2f).forEach { scale ->
            fontScale = scale
            inLightAndDark {
                selected = null
                compose.waitForIdle()
                button(R.string.start).assertIsNotEnabled()
                compose.onNode(hasText(open) and isSelectable()).assert(reads(prayers(3))).assertIsNotSelected()
                compose.onNode(hasText(locked) and isSelectable())
                    .assert(hasContentDescription(string(R.string.name_locked, locked)))
                    .assert(!reads(prayers(0)))
                    .assertIsNotSelected()
                    .performClick()
                    .assertIsSelected()
                button(R.string.start).assertIsEnabled()
            }
        }
    }

    @Test
    fun byCollectionKeepsItsTitleAndStartWholeAndWrapsALongNameInANarrowWindow() {
        // As wide as the largest display size leaves a phone.
        size = DpSize(320.dp, 711.dp)
        val long = "Friends from the small group that meets on Thursdays"
        val load = ScopeLoad.Loaded(listOf(PrayerTimeOption(1, long, color = null, activeCount = 3)))
        show {
            ChooseCollectionSheet(load, selected = 1, onChoose = {}, onRetry = {}, onStart = {}, onClose = {})
        }

        inLightAndDark {
            val title = layoutOf(string(R.string.by_collection))
            assertTrue(title.lineCount <= 2)
            assertUncut(string(R.string.by_collection), title)
            compose.assertOnScreen(compose.onNodeWithContentDescription(string(R.string.close)))
            assertWhole(R.string.start)
            assertInFull(long)
        }
    }
}
