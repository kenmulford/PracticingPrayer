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
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.InlineDispatcher
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private val PHONE = DpSize(400.dp, 800.dp)

/**
 * What Prayer Time says and where it sends TalkBack's focus, over a session of the test's own whose cards
 * and prayers carry the test's name. The messages are recorded in place of being spoken, and the test says
 * where focus is. Card N's one prayer has the id N * 10 + 1, which is also its face's.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PrayerTimeAccessibilityTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    // A write is done as its move returns.
    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val appScope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val said = mutableListOf<String>()
    private var held: PrayerCardFocus? = null
    private var isTouchExploring = true
    private var writeFails = false
    private var windowSize by mutableStateOf(PHONE)
    private var fontScale by mutableFloatStateOf(1f)
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PrayerTimeAccessibilityTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        scope.cancel()
        appScope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    private fun title(card: Int) = "Card $card ${testName.methodName}"

    private fun prayer(card: Int) = "Prayer $card ${testName.methodName}"

    private fun name(card: Int) = PrayerCardFocus.Name(card * 10L + 1)

    private fun item(id: Long, card: Int, words: String = prayer(card)): PrayerListItem {
        val item = samplePrayer(id, words, title(card))
        return item.copy(record = item.record.copy(prayerCardId = card.toLong()))
    }

    private fun session(cards: Int = 3, restoring: PrayerSessionSnapshot? = null) = checkNotNull(
        PrayerSession.of(
            items = (1..cards).map { item(it * 10L + 1, it) },
            cardList = CardList(emptyList(), 0),
            recordPrayed = { check(!writeFails) { "The disk is full" } },
            markAnswered = {},
            markActive = {},
            reconcile = {},
            scope = scope,
            ioDispatcher = InlineDispatcher,
            keepsOrder = true,
            restoring = restoring,
        ),
    )

    @Composable
    private fun Window(content: @Composable () -> Unit) {
        DeviceConfigurationOverride(
            DeviceConfigurationOverride.ForcedSize(windowSize) then DeviceConfigurationOverride.FontScale(fontScale),
        ) {
            val snackbar = remember { AppSnackbar() }
            PracticingPrayerTheme {
                CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content)
            }
        }
    }

    @Composable
    private fun Session(session: PrayerSession) {
        Window {
            PrayerSessionView(
                session = session,
                preferences = preferences,
                onClose = {},
                announce = { said += it },
                heldFocus = { held },
                isTouchExploring = { isTouchExploring },
            )
        }
    }

    private fun show(session: PrayerSession = session()): PrayerSession {
        compose.setContent { Session(session) }
        compose.waitForIdle()
        return session
    }

    private fun show(state: PrayerSessionState, actions: PrayerSessionActions = PrayerSessionActions()) {
        compose.setContent { Window { PrayerSessionContent(state, actions, announce = { said += it }) } }
        compose.waitForIdle()
    }

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun position(card: Int, cards: Int = 3) =
        string(R.string.card_position_description, card, cards, title(card))

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun node(at: PrayerCardFocus) = compose.onNodeWithTag(at.tag)

    private fun autoButton() = compose.onNodeWithContentDescription(string(R.string.auto_advance_description))

    private fun chooseFromAutoMenu(words: Int) {
        autoButton().performClick()
        compose.onNodeWithText(string(words)).performClick()
    }

    private fun swipe(isNext: Boolean) = compose.onNodeWithTag("prayer-time-faces")
        .performTouchInput { if (isNext) swipeLeft() else swipeRight() }

    private fun actionsOf(at: PrayerCardFocus) =
        node(at).fetchSemanticsNode().config.getOrElse(SemanticsActions.CustomActions) { emptyList() }

    private fun act(at: PrayerCardFocus, label: Int) {
        val action = actionsOf(at).single { it.label == string(label) }
        compose.runOnUiThread { action.action() }
    }

    // Long enough for a message and the focus to come, so that one that should not is seen.
    private fun settle() {
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
    }

    private fun assertSaid(vararg messages: String) {
        compose.waitUntil(TIMEOUT_MILLIS) { said.size >= messages.size }
        settle()
        assertEquals(messages.toList(), said.toList())
        said.clear()
    }

    private fun assertSilent() {
        settle()
        assertEquals(emptyList<String>(), said.toList())
    }

    private fun assertFocused(at: PrayerCardFocus) {
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.onAllNodes(hasTestTag(at.tag) and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        node(at).assertIsFocused()
    }

    private fun assertNoTabStop(at: PrayerCardFocus) {
        node(at).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused))
    }

    @Test
    fun inTheAppAMoveIsSpokenInPrayerTimesWindowAndWithoutTalkBackTakesNoFocus() {
        directory.deleteRecursively()
        directory.mkdirs()
        val services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = appScope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            ioDispatcher = InlineDispatcher,
            isOnboardingSuppressed = true,
        ).also { this.services = it }
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        val database = checkNotNull(services.database)
        val ids = (1..2).map { card ->
            val id = CardMutations(database, preferences).create(CardDraft(title(card)), LocalDateTime.now()).id
            PrayerStore(database).create(PrayerDraft(id, prayer(card)), LocalDateTime.now())
            id
        }
        compose.setContent {
            val snackbar = remember { AppSnackbar() }
            PracticingPrayerTheme {
                CompositionLocalProvider(LocalAppSnackbar provides snackbar) { AppShell(services) }
            }
        }
        compose.onNode(hasText(string(R.string.home)) and isSelectable()).assertIsSelected()
        services.showPrayerTime(PrayerTimeLauncher(database).items(PrayerTimeScope.Cards(ids.toSet())))
        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.close_prayer_time)), TIMEOUT_MILLIS)
        compose.waitUntilAtLeastOneExists(hasText(title(1)), TIMEOUT_MILLIS)

        button(R.string.next).performClick()

        compose.waitUntilAtLeastOneExists(hasContentDescription(position(2, cards = 2)), TIMEOUT_MILLIS)
        val face = checkNotNull(checkNotNull(services.prayerSession.value).state.value.face)
        assertNoTabStop(PrayerCardFocus.Name(face.id))
    }

    @Test
    fun theButtonsASwipeAndTheCardsActionsEachSayTheNewPlaceOnce() {
        show()
        assertSilent()

        button(R.string.next).performClick()
        assertSaid(position(2))
        button(R.string.previous).performClick()
        assertSaid(position(1))
        swipe(isNext = true)
        assertSaid(position(2))
        swipe(isNext = false)
        assertSaid(position(1))
        act(name(1), R.string.next)
        assertSaid(position(2))
        act(PrayerCardFocus.Title(21), R.string.previous)
        assertSaid(position(1))
    }

    @Test
    fun theTimersMoveSaysTheNewPlaceAndLeavesFocusOnPause() {
        held = PrayerCardFocus.PauseResume
        show()
        chooseFromAutoMenu(R.string.auto_advance)
        assertSaid(string(R.string.auto_advance_started))

        compose.mainClock.advanceTimeBy(31_000)

        assertSaid(position(2))
        assertNoTabStop(name(2))
    }

    @Test
    fun theEndIsSaidAndItsPreviousGoesBackToTheLastCard() {
        show()
        button(R.string.next).performClick()
        assertSaid(position(2))
        button(R.string.next).performClick()
        assertSaid(position(3))

        held = PrayerCardFocus.Next
        button(R.string.next).performClick()

        assertSaid(string(R.string.prayer_session_complete))
        assertFocused(PrayerCardFocus.CompletionTitle)
        assertEquals(
            listOf(string(R.string.previous)),
            actionsOf(PrayerCardFocus.CompletionTitle).map { it.label },
        )

        act(PrayerCardFocus.CompletionTitle, R.string.previous)

        assertSaid(position(3))
        assertFocused(name(3))
    }

    @Test
    fun openingRestoringAndEveryChangeOfSizeSayNothing() {
        val restoration = StateRestorationTester(compose)
        val session = session()
        restoration.setContent { Session(session) }
        assertSilent()
        button(R.string.next).performClick()
        assertSaid(position(2))

        restoration.emulateSavedInstanceStateRestore()
        assertSilent()
        windowSize = DpSize(800.dp, 400.dp)
        assertSilent()
        fontScale = 2f
        assertSilent()
        windowSize = PHONE
        assertSilent()
    }

    @Test
    fun aSessionOpenedAsItWasLeftSaysNothing() {
        val first = session()
        first.next()

        show(session(restoring = first.snapshot()))

        compose.onNodeWithText(title(2)).assertIsDisplayed()
        assertSilent()
    }

    private fun failAMoveFromTheName() {
        writeFails = true
        held = name(1)
        show()

        button(R.string.next).performClick()

        compose.onNodeWithText(string(R.string.couldnt_record_prayer)).assertIsDisplayed()
        assertSilent()
        // Focus is in the dialog by now, and what counts is where it was as the move was asked for.
        held = null
    }

    @Test
    fun tryAgainSaysTheMoveAndPutsFocusAsItWasFirstAskedFor() {
        failAMoveFromTheName()
        writeFails = false

        button(R.string.try_again).performClick()

        assertSaid(position(2))
        assertFocused(name(2))
    }

    @Test
    fun continueWithoutRecordingSaysTheMoveAndPutsFocusAsItWasFirstAskedFor() {
        failAMoveFromTheName()

        button(R.string.continue_without_recording).performClick()

        assertSaid(position(2))
        assertFocused(name(2))
    }

    @Test
    fun autoAdvanceSaysThatAPersonStartedPausedAndResumedItAndNothingElse() {
        val session = show()
        autoButton().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        val on = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(R.string.on))

        chooseFromAutoMenu(R.string.auto_advance)
        assertSaid(string(R.string.auto_advance_started))
        autoButton().assert(on)
        button(R.string.pause).performClick()
        assertSaid(string(R.string.paused))
        autoButton().assert(on)
        button(R.string.resume).performClick()
        assertSaid(string(R.string.resumed))
        chooseFromAutoMenu(R.string.one_minute)
        assertSilent()
        // As when the app stops.
        compose.runOnUiThread { session.pause() }
        assertSilent()
        chooseFromAutoMenu(R.string.auto_advance)
        assertSilent()
        autoButton().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }

    @Test
    fun aRestoredSessionThatWasAdvancingSaysNothing() {
        val first = session()
        first.setAuto(true)

        show(session(restoring = first.snapshot()))

        assertSilent()
    }

    @Test
    fun aMoveFromTheCardPutsFocusOnTheNewName() {
        show()
        assertNoTabStop(name(1))

        held = PrayerCardFocus.Checkbox(11)
        button(R.string.next).performClick()
        assertFocused(name(2))

        held = name(2)
        swipe(isNext = true)
        assertFocused(name(3))
    }

    @Test
    fun aMoveFromAButtonOrFromNowhereTakesNoFocus() {
        show()

        listOf(PrayerCardFocus.Next, PrayerCardFocus.AutoAdvance, null).forEachIndexed { index, from ->
            held = from
            button(if (index % 2 == 0) R.string.next else R.string.previous).performClick()
            val card = if (index % 2 == 0) 2 else 1
            assertSaid(position(card))
            assertNoTabStop(name(card))
        }
    }

    @Test
    fun aCardChosenFromTheSheetIsSaidOnceAndItsNameTakesFocus() {
        show()
        val collections = button(R.string.loose_cards)
        assertEquals(
            string(R.string.show_cards_by_collection),
            collections.fetchSemanticsNode().config[SemanticsActions.OnClick].label,
        )

        collections.performClick()
        compose.onNode(
            hasText(string(R.string.loose_cards)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
        ).assertIsDisplayed()
        compose.onNode(hasText(title(3)) and isSelectable()).performClick()

        assertSaid(position(3))
        assertFocused(name(3))
    }

    @Test
    fun withoutTalkBackACardChosenFromTheSheetTakesNoFocus() {
        isTouchExploring = false
        show()

        button(R.string.loose_cards).performClick()
        compose.onNode(hasText(title(3)) and isSelectable()).performClick()

        assertSaid(position(3))
        assertNoTabStop(name(3))
    }

    @Test
    fun theSmallAndTheLargeButtonsHandOnWhereFocusIs() {
        val handed = mutableListOf<PrayerCardFocus?>()
        val actions = PrayerSessionActions(onNext = { handed += it }, onPrevious = { handed += it })
        var layout by mutableStateOf(PrayerTimeLayout.Flat)
        val state = session().also { it.next() }.state.value
        compose.setContent {
            Window {
                PrayerSessionContent(
                    state = state,
                    actions = actions,
                    layout = layout,
                    fold = DpRect(left = 0.dp, top = 400.dp, right = PHONE.width, bottom = 400.dp),
                    heldFocus = { held },
                )
            }
        }

        listOf(PrayerTimeLayout.Flat, PrayerTimeLayout.HalfFoldedTall).forEach {
            layout = it
            compose.waitForIdle()
            held = PrayerCardFocus.Next
            button(R.string.next).performClick()
            held = PrayerCardFocus.Previous
            button(R.string.previous).performClick()
        }

        val each = listOf(PrayerCardFocus.Next, PrayerCardFocus.Previous)
        assertEquals(each + each, handed)
    }

    /** One card on two faces, the first with everything a face can show. */
    private fun twoFaces(faceIndex: Int): PrayerSessionState {
        val first = item(11, 1).let { it.copy(record = it.record.copy(details = "Surgery is on Tuesday.")) }
        val prayers = listOf(first, item(12, 1, "Second ${prayer(1)}"), item(13, 1, "Third ${prayer(1)}"))
        return PrayerSessionState(
            cards = listOf(SessionCard(id = 1, title = title(1), collection = null, prayers = prayers)),
            faces = listOf(
                PrayerSession.Face(cardIndex = 0, number = 1, count = 2, items = prayers.take(2)),
                PrayerSession.Face(cardIndex = 0, number = 2, count = 2, items = prayers.drop(2)),
            ),
            faceIndex = faceIndex,
            checkedIds = setOf(11),
            answeredIds = setOf(11),
        )
    }

    private val firstFace = listOf(
        PrayerCardFocus.Name(11), PrayerCardFocus.FaceNumber(11), PrayerCardFocus.Title(11),
        PrayerCardFocus.AnsweredMark(11), PrayerCardFocus.Details(11), PrayerCardFocus.More(11),
        PrayerCardFocus.Checkbox(11), PrayerCardFocus.Title(12), PrayerCardFocus.More(12),
        PrayerCardFocus.Checkbox(12), PrayerCardFocus.CheckedLine(11),
    )

    @Test
    fun everyElementOfAFirstFaceOffersNextAloneAndTheNameIsAHeading() {
        show(twoFaces(faceIndex = 0))

        firstFace.forEach { at ->
            assertEquals("$at", listOf(string(R.string.next)), actionsOf(at).map { it.label })
        }
        node(PrayerCardFocus.Name(11)).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        listOf(PrayerCardFocus.Checkbox(11), PrayerCardFocus.More(11)).forEach {
            // The room the control takes, which is wider than the shape that it draws.
            val layout = node(it).fetchSemanticsNode().layoutInfo
            val least = with(layout.density) { 48.dp.roundToPx() }
            assertTrue("$it: ${layout.width} by ${layout.height}", layout.width >= least && layout.height >= least)
        }
    }

    @Test
    fun everyElementOfALaterFaceOffersNextAndPrevious() {
        show(twoFaces(faceIndex = 1))
        val both = listOf(string(R.string.next), string(R.string.previous))

        listOf(
            PrayerCardFocus.Name(13), PrayerCardFocus.FaceNumber(13), PrayerCardFocus.Title(13),
            PrayerCardFocus.More(13), PrayerCardFocus.Checkbox(13),
        ).forEach { assertEquals("$it", both, actionsOf(it).map { action -> action.label }) }
    }

    @Test
    fun theSentenceAtTheEndIsAHeading() {
        show(twoFaces(faceIndex = 2))

        node(PrayerCardFocus.CompletionTitle).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun whileAFaceSlidesOnlyTheOneArrivingCanBeReached() {
        show()
        compose.onNodeWithText(prayer(2)).assertDoesNotExist()
        compose.mainClock.autoAdvance = false

        button(R.string.next).performClick()
        compose.mainClock.advanceTimeBy(100)

        compose.onNodeWithTag("prayer-time-left").assertExists()
        node(name(2)).assertExists()
        node(name(1)).assertDoesNotExist()
        compose.onNodeWithText(title(1)).assertDoesNotExist()
        compose.onNodeWithText(prayer(1)).assertDoesNotExist()
        compose.onNodeWithText(prayer(3)).assertDoesNotExist()
    }
}
