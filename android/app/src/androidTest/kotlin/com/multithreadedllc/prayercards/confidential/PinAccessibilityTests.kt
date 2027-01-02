package com.multithreadedllc.prayercards.confidential

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Build
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ShortWindow
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.assertUncut
import com.multithreadedllc.prayercards.imeHeight
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptStore
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptTracker
import com.multithreadedllc.prayercards.prayerkit.confidential.PinHasher
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord as PrayerKitPinRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

// Of digits that no name, count or rule on these screens holds.
private const val RIGHT = "789789"
private const val WRONG = "787878"

/**
 * The PIN screens and the lock for a screen reader and at the largest sizes, each test over a PIN store or a
 * database of its own.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PinAccessibilityTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val store = InMemoryPinStore()
    private val record = PrayerKitPinRecord(store)

    @Volatile
    private var uptime = 0.0
    private val tracker = PinAttemptTracker(PinAttemptStore(store), monotonic = { uptime }, bootCount = { 1 })
    private val scope = MainScope()
    private val said = CopyOnWriteArrayList<String>()
    private val flow = PinFallbackFlow(
        record,
        tracker,
        scope,
        words = { id, values -> instrumentation.targetContext.getString(id, *values.toTypedArray()) },
        ioDispatcher = Dispatchers.IO,
        announce = {
            said += it
            HighPriorityAnnouncement.post(it)
        },
    )

    private val appScope = CoroutineScope(SupervisorJob())
    private var services: AppServices? = null
    private var isDark = false
    private var hasKeyboard = false

    private val behind: String
        get() = "Behind ${testName.methodName}"

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("PinAccessibilityTests-${testName.methodName}")

    @Before
    fun readEveryWindow() {
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }

    @After
    fun closeTheScreenAndDeleteTheData() {
        compose.runOnUiThread { flow.cancel() }
        scope.cancel()
        appScope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    // One value for every setContent, because saved state is restored by where the content is set from.
    private val screen: @Composable () -> Unit = { Screen() }

    @Composable
    private fun Screen() {
        val content: @Composable () -> Unit = {
            PracticingPrayerTheme(darkTheme = isDark) {
                Text(behind)
                PinSheetHost(flow)
            }
        }
        if (hasKeyboard) content() else WithoutKeyboard(content)
    }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = screen) }
        compose.waitForIdle()
    }

    /** Opens the screen that the store calls for. */
    private fun ask() {
        scope.launch { flow.run() }
        awaitScreen()
    }

    private fun awaitScreen() {
        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.close)), TIMEOUT_MILLIS)
        val view = view(compose.onNode(hasContentDescription(string(R.string.close))))
        compose.waitUntil(TIMEOUT_MILLIS) { view.hasWindowFocus() }
        compose.waitForIdle()
    }

    private fun openSetPin() {
        show()
        ask()
    }

    private fun openEnterPin() {
        record.write(PinHasher.hash(RIGHT))
        show()
        ask()
    }

    private fun cancel() {
        compose.runOnUiThread { flow.cancel() }
        compose.waitForIdle()
    }

    private fun rebuild() {
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { it.setContent(content = screen) }
        awaitScreen()
    }

    private fun lockOut() = repeat(PinAttemptTracker.lockoutThreshold) { tracker.recordFailure() }

    private fun string(id: Int, vararg values: Any) = instrumentation.targetContext.getString(id, *values)

    private fun view(node: SemanticsNodeInteraction): View =
        (node.fetchSemanticsNode().root as ViewRootForTest).view

    // The field's name, which the count of its digits follows.
    private fun entry() = compose.onNode(
        hasContentDescription("${string(R.string.pin)}, ", substring = true) and hasSetTextAction(),
    )

    private fun setPinField(label: Int) = compose.onNode(hasText(string(label)) and hasSetTextAction())

    private fun save() = compose.onNode(hasText(string(R.string.save)) and hasClickAction())

    private val notLive = SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion)

    private fun awaitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    /** Fails unless these, and only these, were spoken, in this order. */
    private fun assertSaid(vararg expected: String) {
        compose.waitUntil(TIMEOUT_MILLIS) { said.size >= expected.size }
        compose.waitForIdle()
        assertEquals(expected.toList(), said.toList())
    }

    private fun AccessibilityNodeInfoCompat.descendants(): List<AccessibilityNodeInfoCompat> =
        (0 until childCount).mapNotNull { getChild(it) }.flatMap { listOf(it) + it.descendants() }

    /** The elements of every window of the app that a screen reader can reach. */
    private fun elements(): List<AccessibilityNodeInfoCompat> {
        val automation = instrumentation.uiAutomation
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return automation.windows
            .mapNotNull { it.root }
            .filter { it.packageName?.toString() == instrumentation.targetContext.packageName }
            .map { AccessibilityNodeInfoCompat.wrap(it) }
            .flatMap { listOf(it) + it.descendants() }
    }

    /** What the app wrote on an element for a screen reader, apart from its text. */
    private fun AccessibilityNodeInfoCompat.labels(): List<String> =
        listOfNotNull(contentDescription, stateDescription, hintText, tooltipText, paneTitle)
            .plus(actionList.mapNotNull { it.label })
            .map { it.toString() }

    private fun AccessibilityNodeInfoCompat.words(): List<String> = labels() + listOfNotNull(text?.toString())

    private fun awaitRead(isRead: (List<String>) -> Boolean) =
        compose.waitUntil(TIMEOUT_MILLIS) { isRead(elements().flatMap { it.words() }) }

    /** The name of the Enter PIN field with [count] digits in it. */
    private fun pinName(count: Int) =
        string(R.string.label_and_value, string(R.string.pin), string(R.string.pin_digits_entered, count))

    private fun awaitState(count: Int) {
        val name = pinName(count)
        compose.waitUntil(TIMEOUT_MILLIS) {
            elements().filter { it.isPassword }.any { field ->
                (listOf(field) + field.descendants()).any { name in it.words() }
            }
        }
    }

    @Test
    fun enterPinIsReadAsPinWithTheDigitsEnteredAndItsDotsAddNothing() {
        openEnterPin()
        val name = pinName(3)
        awaitState(0)

        entry().performTextInput("789")
        awaitState(3)

        val field = elements().single { it.isPassword }
        val inside = field.descendants()
        assertTrue(name in (listOf(field) + inside).flatMap { it.words() })
        // The one stand-in that Compose adds for the field's name says it, and nothing else is there to find.
        assertEquals(emptyList<String>(), inside.flatMap { it.words() }.filter { it != name })
        assertFalse(inside.any { it.isClickable || it.isFocusable || it.isScreenReaderFocusable })
    }

    @Test
    fun noNameStateOrAnnouncementHoldsATypedDigit() {
        openSetPin()
        setPinField(R.string.pin).performTextInput(RIGHT)
        setPinField(R.string.confirm_pin).performTextInput(WRONG)
        assertSaid(string(R.string.pins_dont_match))

        assertEquals(2, elements().count { it.isPassword })
        assertNoTypedDigit()

        cancel()
        record.write(PinHasher.hash(RIGHT))
        ask()
        entry().performTextInput("78")
        awaitState(2)

        assertEquals(1, elements().count { it.isPassword })
        assertNoTypedDigit()
    }

    private fun assertNoTypedDigit() {
        val written = elements().flatMap { it.labels() } + said
        assertEquals(emptyList<String>(), written.filter { line -> line.any { it in "789" } })
    }

    @Test
    fun theRuleIsPartOfThePinFieldAndEachFailureShowsUnderConfirmPin() {
        val rule = string(R.string.choose_pin_message)
        openSetPin()

        setPinField(R.string.pin).assert(hasText(rule))
        setPinField(R.string.confirm_pin).assert(!hasText(rule))

        setPinField(R.string.pin).performTextInput(RIGHT)
        setPinField(R.string.confirm_pin).performTextInput(WRONG)
        assertUnderConfirmPin(string(R.string.pins_dont_match))
        setPinField(R.string.pin).assert(hasText(rule))

        store.isReadOnly = true
        setPinField(R.string.confirm_pin).performTextReplacement(RIGHT)
        save().performClick()

        assertUnderConfirmPin(string(R.string.couldnt_verify_pin))
        setPinField(R.string.pin).assert(hasText(rule))
        compose.onAllNodes(hasText(rule), useUnmergedTree = true).assertCountEquals(1)
    }

    private fun assertUnderConfirmPin(message: String) {
        awaitText(message)
        val shown = compose.onNode(hasText(message))
        shown.assert(notLive)
        val field = setPinField(R.string.confirm_pin).fetchSemanticsNode()
        assertTrue(shown.fetchSemanticsNode().boundsInRoot.top >= field.boundsInRoot.bottom - 1f)
    }

    @Test
    fun eachWrongPinIsSpokenOnceAndNoneAgainAfterARebuild() {
        openEnterPin()

        entry().performTextInput(WRONG)
        assertSaid(string(R.string.incorrect_pin, 4))
        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.incorrect_pin, 4)), TIMEOUT_MILLIS)
        compose.onNode(hasText(string(R.string.incorrect_pin, 4))).assert(notLive)
        entry().performTextInput(WRONG)
        assertSaid(string(R.string.incorrect_pin, 4), string(R.string.incorrect_pin, 3))

        rebuild()

        assertSaid(string(R.string.incorrect_pin, 4), string(R.string.incorrect_pin, 3))
    }

    @Test
    fun aScreenThatOpensUnableToVerifySaysSoOnce() {
        store.isUnreadable = true
        val failed = string(R.string.couldnt_verify_pin)

        // An unreadable record opens Enter PIN.
        show()
        ask()
        assertSaid(failed)
        compose.waitUntilAtLeastOneExists(hasContentDescription(failed), TIMEOUT_MILLIS)
        rebuild()

        assertSaid(failed)
    }

    @Test
    fun aMismatchAndAFailedSaveAreSpokenEachTimeTheyHappen() {
        val mismatch = string(R.string.pins_dont_match)
        val failed = string(R.string.couldnt_verify_pin)
        openSetPin()
        setPinField(R.string.pin).performTextInput(RIGHT)
        setPinField(R.string.confirm_pin).performTextInput(WRONG)
        assertSaid(mismatch)

        rebuild()
        assertSaid(mismatch)

        setPinField(R.string.confirm_pin).performTextReplacement(RIGHT)
        compose.waitForIdle()
        setPinField(R.string.confirm_pin).performTextReplacement(WRONG)
        assertSaid(mismatch, mismatch)

        store.isReadOnly = true
        setPinField(R.string.confirm_pin).performTextReplacement(RIGHT)
        save().performClick()
        assertSaid(mismatch, mismatch, failed)
        save().performClick()
        assertSaid(mismatch, mismatch, failed, failed)
    }

    @Test
    fun theFifthWrongPinSaysTooManyAttemptsAndNoSecondOfTheCountdown() {
        repeat(PinAttemptTracker.lockoutThreshold - 1) { tracker.recordFailure() }
        openEnterPin()

        entry().performTextInput(WRONG)
        assertSaid(string(R.string.too_many_attempts))
        val countdown = hasText(
            string(R.string.too_many_attempts_wait, "").removeSuffix(".").trim(),
            substring = true,
        )
        compose.onNode(countdown).assert(notLive)
        assertFalse(elements().single { it.isPassword }.isEnabled)
        uptime = 2.0
        awaitText(string(R.string.too_many_attempts_wait, countdownText(28)))
        rebuild()

        assertSaid(string(R.string.too_many_attempts))
    }

    @Test
    fun aScreenThatOpensLockedSpeaksNothingAndItsFieldReadsDisabled() {
        lockOut()

        openEnterPin()

        compose.waitUntil(TIMEOUT_MILLIS) { elements().any { it.isPassword && !it.isEnabled } }
        assertSaid()
    }

    @Test
    fun saveWaitsForTwoMatchingPinsAndEveryControlIsCalledWhatItShows() {
        openSetPin()
        val noOtherName = SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)

        save().assertIsNotEnabled().assert(noOtherName)
        setPinField(R.string.pin).assert(noOtherName).performTextInput(RIGHT)
        save().assertIsNotEnabled()
        setPinField(R.string.confirm_pin).assert(noOtherName).performTextInput(RIGHT.dropLast(1))
        save().assertIsNotEnabled()
        setPinField(R.string.confirm_pin).performTextReplacement(WRONG)
        save().assertIsNotEnabled()
        setPinField(R.string.confirm_pin).performTextReplacement(RIGHT)

        save().assertIsEnabled()
    }

    @Test
    fun nothingBehindAPinScreenIsReached() {
        show()
        awaitRead { behind in it }

        ask()
        awaitRead { string(R.string.close) in it && behind !in it }

        cancel()
        record.write(PinHasher.hash(RIGHT))
        ask()
        awaitRead { string(R.string.close) in it && behind !in it }
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesThePinScreensCutNoTextAndClearTheKeyboard() = assertFitsAtTheLargestSizes(dark = false)

    @Test
    @LargestSizes
    fun atTheLargestSizesTheDarkPinScreensCutNoTextAndClearTheKeyboard() = assertFitsAtTheLargestSizes(dark = true)

    private fun assertFitsAtTheLargestSizes(dark: Boolean) {
        isDark = dark
        hasKeyboard = true
        store.isReadOnly = true
        openSetPin()

        assertNoTextCut()
        assertReachable(compose.onNode(hasText(string(R.string.choose_pin_message)), useUnmergedTree = true))
        listOf(R.string.pin, R.string.confirm_pin).forEach { label ->
            setPinField(label).performScrollTo().performClick()
            assertAboveKeyboard(setPinField(label))
            setPinField(label).performTextInput(RIGHT)
        }
        save().performClick()
        awaitText(string(R.string.couldnt_verify_pin))
        assertReachable(compose.onNode(hasText(string(R.string.couldnt_verify_pin))))
        assertNoTextCut()

        cancel()
        store.isReadOnly = false
        record.write(PinHasher.hash(RIGHT))
        ask()
        entry().performTextInput(WRONG)
        awaitText(string(R.string.incorrect_pin, 4))

        assertAboveKeyboard(entry())
        assertReachable(compose.onNode(hasText(string(R.string.incorrect_pin, 4))))
        assertNoTextCut()
    }

    @Test
    @LargestSizes
    @ShortWindow
    fun atTheLargestTextSizeADarkShortWindowScrollsToTheEnterPinMessage() {
        isDark = true
        openEnterPin()

        entry().performTextInput(WRONG)
        awaitText(string(R.string.incorrect_pin, 4))

        assertReachable(compose.onNode(hasText(string(R.string.incorrect_pin, 4))))
    }

    @Test
    @LargestSizes
    fun atTheLargestSizesEachPinLabelStandsAboveItsFieldBeforeAndAfterTypingAndWithAMessage() {
        store.isReadOnly = true
        openSetPin()
        val labels = listOf(R.string.pin, R.string.confirm_pin)
        labels.forEach(::assertPinLabelAbove)

        labels.forEach { setPinField(it).performScrollTo().performTextInput(RIGHT) }
        labels.forEach(::assertPinLabelAbove)

        save().performClick()
        awaitText(string(R.string.couldnt_verify_pin))
        assertReachable(compose.onNode(hasText(string(R.string.couldnt_verify_pin))))
        labels.forEach(::assertPinLabelAbove)
    }

    private fun assertPinLabelAbove(label: Int) {
        setPinField(label).performScrollTo()
        val box = setPinField(label).fetchSemanticsNode()
        val words = compose.onNode(
            hasText(string(label)) and hasAnyAncestor(hasSetTextAction()),
            useUnmergedTree = true,
        ).fetchSemanticsNode()
        // A label above the field starts 4 dp in, and one on the field's own line 16 dp in.
        val limit = with(box.layoutInfo.density) { 8.dp.toPx() }
        assertTrue(string(label), words.positionInRoot.x - box.positionInRoot.x < limit)
    }

    private fun assertReachable(node: SemanticsNodeInteraction) {
        node.performScrollTo()
        compose.assertOnScreen(node)
    }

    /** The top of [field], as high as an empty field is, is what the keyboard must leave in sight. */
    private fun assertAboveKeyboard(field: SemanticsNodeInteraction) {
        val view = view(field)
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(view) > 0 }
        compose.waitForIdle()
        val top = field.fetchSemanticsNode().boundsInWindow.top
        val height = with(compose.density) { 56.dp.toPx() }
        assertTrue("$top in ${view.height}", top >= 0f && top + height <= view.height - imeHeight(view))
    }

    private fun assertNoTextCut() {
        val drawn = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)
        val texts = compose.onAllNodes(drawn, useUnmergedTree = true)
        repeat(texts.fetchSemanticsNodes().size) { index ->
            val layouts = mutableListOf<TextLayoutResult>()
            texts[index].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
            assertUncut(layouts.single().layoutInput.text.text, layouts.single())
        }
    }

    @Test
    fun aLockTakesEveryProtectedNameFromEveryWindow() {
        val opened = openServices()
        val hidden = named("Hidden box")
        val listed = listOf("Locked card", "Hidden card", "Locked prayer", "Hidden prayer").map(::named)
        val protectedNames = listed + hidden
        fun isNoneRead(words: List<String>) = protectedNames.none { name -> words.any { name in it } }
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent { PracticingPrayerTheme { AppShell(opened) } }
        }
        compose.waitForIdle()

        choose(R.string.cards)
        val show = hasContentDescription(string(R.string.show_confidential_cards))
        compose.waitUntilAtLeastOneExists(show, TIMEOUT_MILLIS)
        compose.onNode(show).performClick()
        awaitRead { words -> words.any { hidden in it } }
        choose(R.string.prayers)
        awaitRead { words -> listed.all { name -> words.any { name in it } } }

        // Posted within the three seconds before the lock, while TalkBack can still find it.
        val posted = "Said ${named("Hidden card")}"
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { HighPriorityAnnouncement.post(posted) }
        compose.mainClock.advanceTimeBy(100)
        compose.onAllNodes(hasContentDescription(posted)).assertCountEquals(1)

        compose.onNode(hasContentDescription(string(R.string.hide_confidential_cards))).performClick()
        compose.mainClock.advanceTimeBy(100)

        compose.onAllNodes(hasContentDescription(posted)).assertCountEquals(0)
        compose.mainClock.autoAdvance = true
        awaitRead { words -> string(R.string.show_confidential_cards) in words && isNoneRead(words) }

        choose(R.string.cards)
        awaitRead { words -> words.any { named("Locked box") in it } && isNoneRead(words) }
    }

    private fun choose(destination: Int) {
        compose.onNode(hasText(string(destination)) and isSelectable()).performClick()
        compose.waitForIdle()
    }

    private fun named(prefix: String) = "$prefix ${testName.methodName.take(8)}"

    /** A database of the test's own, with a card and a prayer of each protection and two collections. */
    private fun openServices(): AppServices {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        val preferences = AppPreferences(MemoryStore())
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = appScope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
            authenticator = StubDeviceOwnerAuthenticator(DeviceOwnerAuthOutcome.Success),
        )
        services = opened
        opened.notificationAuthorization = FakeNotificationAuthorization()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        val database = checkNotNull(opened.database)
        val now = LocalDateTime.now()
        val modes = mapOf("Locked" to CardProtectionMode.LockedVisible, "Hidden" to CardProtectionMode.Hidden)
        modes.forEach { (kind, mode) ->
            val box = CollectionStore(database).create(named("$kind box"), now).id
            CollectionStore(database).setProtection(box, true, mode, now, ownerVerified = false)
            val card = CardMutations(database, preferences)
                .create(CardDraft(named("$kind card"), protectionMode = mode), now)
            PrayerStore(database).create(PrayerDraft(card.id, named("$kind prayer")), now)
        }
        return opened
    }
}
