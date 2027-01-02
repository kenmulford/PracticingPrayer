package com.multithreadedllc.prayercards

import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.ui.theme.DarkColorScheme
import com.multithreadedllc.prayercards.ui.theme.LightColorScheme
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import org.junit.Assert.assertTrue
import java.time.LocalDate
import java.time.LocalTime
import java.util.GregorianCalendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class DateTimeFieldsTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    private var day = TUESDAY
    private var time = AFTERNOON
    private var dayChanges = 0
    private var timeChanges = 0
    private lateinit var view: View

    // Each is read as the test runs, so that a test can change it while a picker is open.
    private var isNarrow by mutableStateOf(false)
    private var isDark by mutableStateOf(false)

    @Test
    fun theFieldsShowTheDayAndTimeInTheDevicesFormats() {
        show()

        dayField().assertTextContains(shown(TUESDAY))
        timeField().assertTextContains(shown(AFTERNOON))
    }

    @Test
    fun eachFieldIsOneButtonWithItsLabelAndValueAndTakesNoText() {
        show()

        listOf(dayField() to (DAY_LABEL to shown(TUESDAY)), timeField() to (TIME_LABEL to shown(AFTERNOON)))
            .forEach { (field, texts) ->
                field.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                    .assertTextContains(texts.first)
                    .assertTextContains(texts.second)
                    .assertHeightIsAtLeast(48.dp)
            }
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)

        dayField().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, imeHeight(view))
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
    }

    @Test
    fun okSetsTheDayChosenInThePicker() {
        show()

        dayField().performClick()
        dayCell("March 10, 2026").assert(isSelected())
        dayCell("March 17, 2026").performClick()
        compose.onNodeWithText("OK").performClick()

        dayField().assertTextContains(shown(LocalDate.of(2026, 3, 17)))
        compose.runOnIdle {
            assertEquals(LocalDate.of(2026, 3, 17), day)
            assertEquals(1, dayChanges)
        }
    }

    @Test
    fun cancelBackAndATapOutsideKeepTheOldDay() {
        show()

        listOf<() -> Unit>({ compose.onNodeWithText("Cancel").performClick() }, ::pressBack, ::tapBesideTheDialog)
            .forEach { leave ->
                dayField().performClick()
                dayCell("March 17, 2026").performClick()
                leave()
                compose.waitUntil(TIMEOUT_MILLIS) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
            }

        dayField().assertTextContains(shown(TUESDAY))
        compose.runOnIdle { assertEquals(0, dayChanges) }
    }

    @Test
    fun thePickerRefusesDaysOutsideTheFirstAndLastAllowed() {
        show(firstDay = LocalDate.of(2026, 3, 5), lastDay = LocalDate.of(2026, 3, 20))

        dayField().performClick()

        dayCell("March 4, 2026").assertIsNotEnabled()
        dayCell("March 5, 2026").assertIsEnabled()
        dayCell("March 20, 2026").assertIsEnabled()
        dayCell("March 21, 2026").assertIsNotEnabled()
    }

    @Test
    fun aDayOutsideTheBoundsStaysUntilAnotherIsChosen() {
        day = LocalDate.of(2026, 3, 25)
        show(firstDay = LocalDate.of(2026, 3, 5), lastDay = LocalDate.of(2026, 3, 20))
        dayField().assertTextContains(shown(day))

        dayField().performClick()
        compose.onNodeWithText("OK").performClick()
        dayField().assertTextContains(shown(LocalDate.of(2026, 3, 25)))

        dayField().performClick()
        dayCell("March 12, 2026").performClick()
        compose.onNodeWithText("OK").performClick()
        compose.runOnIdle { assertEquals(LocalDate.of(2026, 3, 12), day) }
    }

    @Test
    fun aDayBeforeThePickersOwnYearsOpensAndStays() {
        day = LocalDate.of(1850, 5, 4)
        show()

        dayField().performClick()
        compose.onNodeWithText("OK").performClick()

        compose.runOnIdle { assertEquals(LocalDate.of(1850, 5, 4), day) }
    }

    @Test
    fun theChosenDayIsTheDayShownAndReportedInEveryTimeZone() {
        val zone = TimeZone.getDefault()
        try {
            show()
            listOf("Pacific/Kiritimati" to 17, "Pacific/Pago_Pago" to 18).forEach { (id, chosen) ->
                TimeZone.setDefault(TimeZone.getTimeZone(id))

                dayField().performClick()
                dayCell("March $chosen, 2026").performClick()
                compose.onNodeWithText("OK").performClick()

                dayField().assertTextContains(shown(LocalDate.of(2026, 3, chosen)))
                compose.runOnIdle { assertEquals(LocalDate.of(2026, 3, chosen), day) }
            }
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    @Test
    fun okSetsTheTimeChosenOnTheClock() {
        show()

        timeField().performClick()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        val hour = if (DateFormat.is24HourFormat(compose.activity)) "15 hours" else "3 o'clock"
        compose.onNodeWithContentDescription(hour).performClick()
        compose.waitForIdle()
        // A click through accessibility sets the hour and stays on the hours.
        compose.onNodeWithContentDescription("Select minutes").performClick()
        compose.onNodeWithContentDescription("15 minutes").performClick()
        compose.onNodeWithText("OK").performClick()

        compose.runOnIdle {
            assertEquals(LocalTime.of(15, 15), time)
            assertEquals(1, timeChanges)
        }
        timeField().assertTextContains(shown(LocalTime.of(15, 15)))
    }

    @Test
    fun theToggleSwitchesBetweenTheClockAndTypedInput() {
        show()

        timeField().performClick()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        toggle().performClick()

        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
        toggle().performClick()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
    }

    @Test
    fun cancelBackAndATapOutsideKeepTheOldTime() {
        show()

        listOf<() -> Unit>({ compose.onNodeWithText("Cancel").performClick() }, ::pressBack, ::tapBesideTheDialog)
            .forEach { leave ->
                timeField().performClick()
                leave()
                compose.waitUntil(TIMEOUT_MILLIS) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
            }

        compose.runOnIdle { assertEquals(0, timeChanges) }
    }

    @ShortWindow
    @Test
    fun theTimeDialogOpensAsTypedInputInAShortWindow() {
        show()

        timeField().performClick()

        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
        toggle().assertDoesNotExist()
        compose.assertOnScreen(compose.onNodeWithText("OK"))
        compose.assertOnScreen(compose.onNodeWithText("Cancel"))
    }

    @ShortWindow
    @Test
    fun theDateDialogOpensAsTypedInputInAShortWindow() {
        show()

        dayField().performClick()

        compose.onNode(hasSetTextAction()).assertExists()
        calendarToggle().assertDoesNotExist()
        compose.assertOnScreen(compose.onNodeWithText("OK"))
        compose.assertOnScreen(compose.onNodeWithText("Cancel"))
    }

    @Test
    fun aCalendarThatLosesItsRoomTurnsToTypedEntryAndKeepsThePick() {
        show()
        dayField().performClick()
        dayCell("March 17, 2026").performClick()
        calendarToggle().assertExists()

        isNarrow = true

        compose.onNode(hasSetTextAction()).assertExists()
        calendarToggle().assertDoesNotExist()
        compose.onNodeWithText("OK").performClick()
        dayField().assertTextContains(shown(LocalDate.of(2026, 3, 17)))
    }

    @Test
    fun aClockThatLosesItsRoomTurnsToTypedEntryAndKeepsThePick() {
        show()
        timeField().performClick()
        val hour = if (DateFormat.is24HourFormat(compose.activity)) "15 hours" else "3 o'clock"
        compose.onNodeWithContentDescription(hour).performClick()
        compose.waitForIdle()

        isNarrow = true

        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
        toggle().assertDoesNotExist()
        compose.onNodeWithText("OK").performClick()
        compose.runOnIdle { assertEquals(LocalTime.of(15, 30), time) }
    }

    @Test
    fun aDayAndATimeTypedWhereThePickersDoNotFitAreTheOnesChosen() {
        isNarrow = true
        show()

        dayField().performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("03172026")
        compose.onNodeWithText("OK").performClick()

        timeField().performClick()
        val hour = if (DateFormat.is24HourFormat(compose.activity)) "15" else "3"
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement(hour)
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("15")
        compose.onNodeWithText("OK").performClick()

        compose.runOnIdle {
            assertEquals(LocalDate.of(2026, 3, 17), day)
            assertEquals(LocalTime.of(15, 15), time)
        }
    }

    @Test
    fun theFieldFollowsAClockFormatChangedInTheBackground() {
        val format = shell("settings get system time_12_24").trim()
        try {
            shell("settings put system time_12_24 12")
            show()
            timeField().assertTextContains(shown(AFTERNOON))
            val twelve = shown(AFTERNOON)

            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            shell("settings put system time_12_24 24")
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

            timeField().assertTextContains("14:30")
            assert(twelve != "14:30")
        } finally {
            shell(
                if (format == "null") "settings delete system time_12_24"
                else "settings put system time_12_24 $format",
            )
        }
    }

    @Test
    fun aDisabledFieldShowsItsValueAndOpensNothing() {
        show(enabled = false)

        dayField().assertIsNotEnabled().assertTextContains(shown(TUESDAY)).performClick()
        timeField().assertIsNotEnabled().assertTextContains(shown(AFTERNOON)).performClick()

        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test
    fun anOpenPickerAndItsPickSurviveProcessDeath() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Fields() }

        dayField().performClick()
        dayCell("March 17, 2026").performClick()
        restoration.emulateSavedInstanceStateRestore()

        dayCell("March 17, 2026").assert(isSelected())
        compose.onNodeWithText("OK").performClick()
        dayField().assertTextContains(shown(LocalDate.of(2026, 3, 17)))

        timeField().performClick()
        toggle().performClick()
        restoration.emulateSavedInstanceStateRestore()

        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
    }

    @LargestSizes
    @Test
    fun thePickersShowEveryControlAtTheLargestSizesInLightAndDark() {
        show()

        listOf(false, true).forEach { dark ->
            isDark = dark

            dayField().performClick()
            calendarToggle().assertDoesNotExist()
            compose.assertOnScreen(compose.onNode(hasSetTextAction()))
            compose.assertOnScreen(compose.onNodeWithText("Cancel"))
            compose.assertOnScreen(compose.onNodeWithText("OK"))
            compose.onNodeWithText("Cancel").performClick()

            timeField().performClick()
            // The toggle comes only with the clock, which the size of the screen decides.
            val inputs = compose.onAllNodes(hasSetTextAction())
            if (inputs.fetchSemanticsNodes().isEmpty()) {
                compose.assertOnScreen(toggle())
                // The number at the foot of the dial, which is what a short window cuts off.
                val foot = if (DateFormat.is24HourFormat(compose.activity)) "6 hours" else "6 o'clock"
                compose.assertOnScreen(compose.onNodeWithContentDescription(foot))
            } else {
                toggle().assertDoesNotExist()
                inputs.assertCountEquals(2)
                compose.assertOnScreen(inputs[0])
                compose.assertOnScreen(inputs[1])
            }
            compose.assertOnScreen(compose.onNodeWithText("Cancel"))
            compose.assertOnScreen(compose.onNodeWithText("OK"))
            compose.onNodeWithText("Cancel").performClick()
        }
    }

    @Test
    fun theTimeDialogHasTheDialogColorAndItsDialAndBoxesStandOutInLightAndDark() {
        show()

        listOf(false to LightColorScheme, true to DarkColorScheme).forEach { (dark, colors) ->
            isDark = dark
            timeField().performClick()

            val title = compose.onNodeWithText("Select Time").captureToImage().toPixelMap()
            assertColor(colors.surfaceContainerHigh, title[1, title.height - 2])
            assertColor(colors.surface, boxColor(compose.onNodeWithContentDescription("Select minutes")))
            // A number's side towards the middle of the dial, which the hand to 2 o'clock does not cross.
            val nine = if (DateFormat.is24HourFormat(compose.activity)) "9 hours" else "9 o'clock"
            val number = compose.onNodeWithContentDescription(nine).captureToImage().toPixelMap()
            assertColor(colors.surface, number[number.width - 3, number.height / 2])

            toggle().performClick()
            assertColor(colors.surface, boxColor(compose.onNodeWithContentDescription("Select minutes")))
            compose.onNodeWithText("Cancel").performClick()
        }
    }

    @WideWindow
    @Test
    fun theTimeDialogOnAWideWindowIsNoTallerThanWhatItHolds() {
        show()

        timeField().performClick()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        assertHeightFromTitleToButtons("Select Time")
        val foot = if (DateFormat.is24HourFormat(compose.activity)) "6 hours" else "6 o'clock"
        compose.assertOnScreen(compose.onNodeWithContentDescription(foot))

        toggle().performClick()
        assertHeightFromTitleToButtons("Enter Time")
        compose.assertOnScreen(compose.onNodeWithText("OK"))
        compose.assertOnScreen(compose.onNodeWithText("Cancel"))
    }

    @Test
    fun atTwoHundredPercentEachPickerFieldHasItsLabelAboveAndIsStillOneButton() {
        compose.setContent { WithFontScale(2f) { Fields() } }

        listOf(dayField() to (DAY_LABEL to shown(TUESDAY)), timeField() to (TIME_LABEL to shown(AFTERNOON)))
            .forEach { (field, texts) ->
                field.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                    .assertTextContains(texts.first)
                    .assertTextContains(texts.second)
                val label = compose.onNodeWithText(texts.first, useUnmergedTree = true).fetchSemanticsNode()
                val value = compose.onNodeWithText(texts.second, useUnmergedTree = true).fetchSemanticsNode()
                val box = field.fetchSemanticsNode()
                assertTrue(texts.first, label.boundsInRoot.bottom <= value.boundsInRoot.top)
                // A label above the field starts 4 dp in, and one on the outline 16 dp in.
                val limit = with(box.layoutInfo.density) { 8.dp.toPx() }
                assertTrue(texts.first, label.boundsInRoot.left - box.boundsInRoot.left < limit)
            }
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
    }

    @Test
    fun atTwoHundredPercentADisabledFieldKeepsItsLabelAboveAndOpensNothing() {
        compose.setContent { WithFontScale(2f) { Fields(enabled = false) } }

        dayField().assertIsNotEnabled().performClick()

        compose.onAllNodes(isDialog()).assertCountEquals(0)
        val label = compose.onNodeWithText(DAY_LABEL, useUnmergedTree = true).fetchSemanticsNode()
        val value = compose.onNodeWithText(shown(TUESDAY), useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(label.boundsInRoot.bottom <= value.boundsInRoot.top)
    }

    /** The color inside the upper edge of a box, clear of its corners and its digits. */
    private fun boxColor(box: SemanticsNodeInteraction): Color =
        box.captureToImage().toPixelMap().let { it[it.width / 2, it.height / 10] }

    private fun assertColor(expected: Color, actual: Color) {
        val off = listOf(actual.red - expected.red, actual.green - expected.green, actual.blue - expected.blue)
        assertTrue("$actual is not $expected", off.all { abs(it) <= 2f / 255f })
    }

    /** The dialog around a dial is 332 dp, some 300 dp from the title to the buttons, and this window is 800 dp tall. */
    private fun assertHeightFromTitleToButtons(title: String) {
        val top = compose.onNodeWithText(title).fetchSemanticsNode()
        val bottom = compose.onNodeWithText("OK").fetchSemanticsNode().boundsInRoot.bottom
        val height = with(top.layoutInfo.density) { (bottom - top.boundsInRoot.top).toDp() }
        assertTrue("$title: $height", height <= 320.dp)
    }

    private fun show(firstDay: LocalDate? = null, lastDay: LocalDate? = null, enabled: Boolean = true) =
        compose.setContent { Fields(firstDay, lastDay, enabled) }

    @Composable
    private fun Fields(firstDay: LocalDate? = null, lastDay: LocalDate? = null, enabled: Boolean = true) {
        val host = LocalView.current
        SideEffect { view = host }
        var chosenDay by rememberSaveable { mutableStateOf(day) }
        var chosenTime by rememberSaveable { mutableStateOf(time) }
        val density = LocalDensity.current
        // A density that leaves the window less wide than either picker needs. The dialogs keep the device's.
        val narrow = Density(LocalWindowInfo.current.containerSize.width / 270f, density.fontScale)
        CompositionLocalProvider(LocalDensity provides if (isNarrow) narrow else density) {
            Page(chosenDay, chosenTime, firstDay, lastDay, enabled, { chosenDay = it }, { chosenTime = it })
        }
    }

    @Composable
    private fun Page(
        chosenDay: LocalDate,
        chosenTime: LocalTime,
        firstDay: LocalDate?,
        lastDay: LocalDate?,
        enabled: Boolean,
        onDay: (LocalDate) -> Unit,
        onTime: (LocalTime) -> Unit,
    ) {
        PracticingPrayerTheme(darkTheme = isDark) {
            Surface {
                Column {
                    DateField(
                        label = DAY_LABEL,
                        value = chosenDay,
                        onDateChange = {
                            onDay(it)
                            day = it
                            dayChanges++
                        },
                        firstDay = firstDay,
                        lastDay = lastDay,
                        enabled = enabled,
                    )
                    TimeField(
                        label = TIME_LABEL,
                        value = chosenTime,
                        onTimeChange = {
                            onTime(it)
                            time = it
                            timeChanges++
                        },
                        enabled = enabled,
                    )
                }
            }
        }
    }

    /** By either name, because material3 1.4.0 gives each state of the toggle the other one's. */
    private fun toggle() = compose.onNode(
        hasContentDescription("Switch to text input mode for the time input") or
            hasContentDescription("Switch to clock mode for the time input"),
    )

    private fun calendarToggle() = compose.onNode(
        hasContentDescription("Switch to calendar input mode") or hasContentDescription("Switch to text input mode"),
    )

    private fun dayField() = compose.onNodeWithText(DAY_LABEL)

    private fun timeField() = compose.onNodeWithText(TIME_LABEL)

    /** A day of the calendar, which reads its whole date. The headline above abbreviates the month. */
    private fun dayCell(date: String) = compose.onNode(hasText(date, substring = true))

    private fun shown(day: LocalDate): String = DateFormat.getDateFormat(compose.activity)
        .format(GregorianCalendar(day.year, day.monthValue - 1, day.dayOfMonth).time)

    private fun shown(time: LocalTime): String = DateFormat.getTimeFormat(compose.activity)
        .format(GregorianCalendar(2026, 0, 1, time.hour, time.minute).time)

    private fun pressBack() {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
    }

    /**
     * Once the dialog's window has the focus, without which a tap beside it can be lost. At the side of the
     * screen, because the clock of a tablet fills most of the height.
     */
    private fun tapBesideTheDialog() {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.tapOutside(widthFraction = 0.03f)
    }

    private companion object {
        const val DAY_LABEL = "Picker test day"
        const val TIME_LABEL = "Picker test time"
        const val SETTLE_MILLIS = 300L
        const val TIMEOUT_MILLIS = 10_000L
        val TUESDAY: LocalDate = LocalDate.of(2026, 3, 10)
        val AFTERNOON: LocalTime = LocalTime.of(14, 30)
    }
}
