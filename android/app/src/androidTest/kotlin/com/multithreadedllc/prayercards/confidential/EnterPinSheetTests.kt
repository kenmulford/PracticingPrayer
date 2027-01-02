package com.multithreadedllc.prayercards.confidential

import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ShortWindow
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.imeHeight
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptStore
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptTracker
import com.multithreadedllc.prayercards.prayerkit.confidential.PinHasher
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord as PrayerKitPinRecord
import com.multithreadedllc.prayercards.prayerkit.confidential.SecItemResult
import com.multithreadedllc.prayercards.prayerkit.confidential.SecItemStore
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val RIGHT = "123456"
private const val WRONG = "000000"

internal class InMemoryPinStore : SecItemStore {
    private val items = mutableMapOf<String, ByteArray>()

    @Volatile
    var isUnreadable = false

    @Volatile
    var isReadOnly = false

    @Volatile
    var reads = 0
        private set

    private fun failure() = SecItemResult.Failed(IllegalStateException("No storage"))

    @Synchronized
    override fun copyData(service: String, account: String): SecItemResult {
        reads++
        if (isUnreadable) return failure()
        return items[account]?.let { SecItemResult.Found(it) } ?: SecItemResult.NotFound
    }

    @Synchronized
    override fun update(service: String, account: String, data: ByteArray): SecItemResult =
        if (account in items) add(service, account, data) else SecItemResult.NotFound

    @Synchronized
    override fun add(service: String, account: String, data: ByteArray): SecItemResult {
        if (isUnreadable || isReadOnly) return failure()
        items[account] = data
        return SecItemResult.Found(null)
    }
}

/** The PIN screens in their window, over a flow and a store of the test's own. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class EnterPinSheetTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    private val store = InMemoryPinStore()

    @Volatile
    private var uptime = 0.0

    @Volatile
    private var timeOfDay = Instant.now()
    private val record = PrayerKitPinRecord(store)
    private val tracker = PinAttemptTracker(
        PinAttemptStore(store),
        monotonic = { uptime },
        bootCount = { 1 },
        now = { timeOfDay },
    )
    private val scope = MainScope()
    private val flow = PinFallbackFlow(
        record,
        tracker,
        scope,
        words = { id, values -> instrumentation.targetContext.getString(id, *values.toTypedArray()) },
        ioDispatcher = Dispatchers.IO,
    )

    @After
    fun closeTheScreen() {
        compose.runOnUiThread { flow.cancel() }
        scope.cancel()
    }

    private fun string(id: Int, vararg values: Any) = compose.activity.getString(id, *values)

    // The field's name, which the count of its digits follows.
    private fun isPinField() = hasContentDescription("${string(R.string.pin)}, ", substring = true)

    private fun field() = compose.onNode(isPinField())

    private fun status() = compose.onNodeWithTag("enter-pin-status")

    private fun countdown() = hasText(
        string(R.string.too_many_attempts_wait, "").removeSuffix(".").trim(),
        substring = true,
    )

    private fun setPinField(label: Int) = compose.onNode(hasText(string(label)) and hasSetTextAction())

    private val notLive = SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion)

    private fun digitsEntered(count: Int) = hasContentDescription(
        string(R.string.label_and_value, string(R.string.pin), string(R.string.pin_digits_entered, count)),
    )

    @Composable
    private fun Screen(hasKeyboard: Boolean) {
        val screen: @Composable () -> Unit = { PracticingPrayerTheme { PinSheetHost(flow) } }
        if (hasKeyboard) screen() else WithoutKeyboard(screen)
    }

    private fun open(hasKeyboard: Boolean = false) {
        compose.setContent { Screen(hasKeyboard) }
        scope.async { flow.run() }
        compose.waitUntilAtLeastOneExists(hasContentDescription(string(R.string.close)), TIMEOUT_MILLIS)
    }

    private fun openEnterPin(hasKeyboard: Boolean = false) {
        record.write(PinHasher.hash(RIGHT))
        open(hasKeyboard)
    }

    private fun lock() {
        repeat(PinAttemptTracker.lockoutThreshold) { tracker.recordFailure() }
    }

    private fun awaitText(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MILLIS)

    private fun assertScrolls() {
        val scrolls = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val range = compose.onNode(scrolls).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue(range.maxValue() > 0f)
    }

    private fun assertReachable(node: SemanticsNodeInteraction) {
        node.performScrollTo()
        compose.assertOnScreen(node)
    }

    @Test
    @LargestSizes
    @ShortWindow
    fun atTheLargestTextSizeAShortWindowScrollsTheWrongPinStatus() {
        openEnterPin()
        field().performTextInput(WRONG)
        awaitText(string(R.string.incorrect_pin, 4))

        assertScrolls()
        assertReachable(status())
    }

    @Test
    @LargestSizes
    @ShortWindow
    fun atTheLargestTextSizeAShortWindowScrollsTheLockoutStatus() {
        lock()
        openEnterPin()
        compose.waitUntilAtLeastOneExists(countdown(), TIMEOUT_MILLIS)

        assertScrolls()
        assertReachable(compose.onNode(countdown()))
    }

    @Test
    fun aTallWindowCentersTheDotsAndKeepsTypedDigitsThroughARebuild() {
        openEnterPin()

        val scrolls = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val viewport = compose.onNode(scrolls).fetchSemanticsNode()
        assertEquals(0f, viewport.config[SemanticsProperties.VerticalScrollAxisRange].maxValue())
        val top = field().fetchSemanticsNode().boundsInRoot.top
        val bottom = status().fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(abs((top + bottom) / 2 - viewport.boundsInRoot.center.y) < 2f)

        field().performTextInput("12")
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { it.setContent { Screen(hasKeyboard = false) } }
        compose.waitUntilAtLeastOneExists(isPinField(), TIMEOUT_MILLIS)

        field().assert(digitsEntered(2))
    }

    @Test
    fun theFieldTakesTheFocusAndStaysAboveTheKeyboard() {
        openEnterPin(hasKeyboard = true)
        compose.waitUntilAtLeastOneExists(isPinField() and isFocused(), TIMEOUT_MILLIS)

        val view: View = (field().fetchSemanticsNode().root as ViewRootForTest).view
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(view) > 0 }
        compose.waitForIdle()

        val bottom = field().fetchSemanticsNode().boundsInWindow.bottom
        assertTrue("$bottom in ${view.height}", bottom <= view.height - imeHeight(view))
    }

    @Test
    fun talkBackHasTheFieldsNameAndCountAndNoTextSpeaksForItself() {
        openEnterPin()

        field().assert(digitsEntered(0))
        compose.onNodeWithContentDescription(string(R.string.close)).assert(hasClickAction())
        status().assert(notLive)

        field().performTextInput(WRONG)
        awaitText(string(R.string.incorrect_pin, 4))

        status().assert(notLive).assertTextEquals(string(R.string.incorrect_pin, 4))
    }

    @Test
    fun anUnreadableRecordSaysItCouldNotVerify() {
        store.isUnreadable = true

        open()

        awaitText(string(R.string.couldnt_verify_pin))
        status().assertTextEquals(string(R.string.couldnt_verify_pin))
    }

    @Test
    fun aLockedFieldReadsDisabledOverACountdownThatIsNotSpoken() {
        lock()

        openEnterPin()

        compose.waitUntilAtLeastOneExists(countdown(), TIMEOUT_MILLIS)
        compose.onNode(countdown()).assert(notLive)
        field().assertIsNotEnabled()
    }

    @Test
    fun theFieldIsOpenedAndTakesTheFocusWhenTheLockoutEnds() {
        lock()
        uptime = 28.0
        openEnterPin()
        field().assertIsNotEnabled()

        uptime = 31.0

        val ready = isPinField() and isEnabled() and isFocused()
        compose.waitUntilAtLeastOneExists(ready, TIMEOUT_MILLIS)
        compose.onNode(countdown()).assertDoesNotExist()
    }

    @Test
    fun theCountdownFollowsTheBootClockWhenTheTimeOfDayIsSetBackOrForward() {
        fun awaitCountdown(seconds: Int) =
            awaitText(string(R.string.too_many_attempts_wait, countdownText(seconds)))
        lock()
        // Three more wrong PINs make a lock of four minutes, too long to count down by a real clock here.
        repeat(3) { tracker.recordFailure() }
        openEnterPin()
        awaitCountdown(240)

        timeOfDay = timeOfDay.minus(Duration.ofDays(1))
        uptime = 100.0
        awaitCountdown(140)

        timeOfDay = timeOfDay.plus(Duration.ofDays(366))
        uptime = 200.0
        awaitCountdown(40)
        field().assertIsNotEnabled()

        uptime = 241.0
        compose.waitUntilAtLeastOneExists(isPinField() and isEnabled() and isFocused(), TIMEOUT_MILLIS)
        compose.onNode(countdown()).assertDoesNotExist()
    }

    @Test
    fun withNoLockoutTheAttemptRecordIsNotReadEachSecond() {
        openEnterPin()
        compose.waitUntilAtLeastOneExists(isPinField() and isFocused(), TIMEOUT_MILLIS)
        val reads = store.reads

        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()

        assertEquals(reads, store.reads)
        compose.onNode(countdown()).assertDoesNotExist()
        field().assertIsEnabled()
    }

    @Test
    fun aFailedSaveKeepsSetPinOpenAndSaysSo() {
        store.isReadOnly = true
        open()
        setPinField(R.string.pin).performTextInput(RIGHT)
        setPinField(R.string.confirm_pin).performTextInput(RIGHT)

        compose.onNode(hasText(string(R.string.save)) and hasClickAction()).performClick()

        awaitText(string(R.string.couldnt_verify_pin))
        setPinField(R.string.confirm_pin).assert(isEnabled())
    }

    @Test
    fun sixDotsThatDoNotFitShowAsTwoRowsOfThree() {
        var width by mutableStateOf(360.dp)
        compose.setContent {
            PracticingPrayerTheme {
                Box(Modifier.width(width)) { EnterPinForm(rememberTextFieldState(), null, null, onClose = {}) }
            }
        }
        fun rows() = compose.onAllNodesWithTag("pin-dot", useUnmergedTree = true)
            .fetchSemanticsNodes()
            .groupBy { it.boundsInRoot.top }
            .values
            .map { it.size }

        assertEquals(listOf(6), rows())
        compose.runOnIdle { width = 140.dp }
        compose.waitForIdle()

        assertEquals(listOf(3, 3), rows())
    }
}
