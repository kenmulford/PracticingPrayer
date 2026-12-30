package com.multithreadedllc.prayercards

import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.MotionEvent
import android.os.SystemClock
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDate
import java.time.LocalTime
import java.util.GregorianCalendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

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

        listOf<() -> Unit>({ compose.onNodeWithText("Cancel").performClick() }, ::pressBack, ::tapAtTheTop)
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

        listOf<() -> Unit>({ compose.onNodeWithText("Cancel").performClick() }, ::pressBack, ::tapAtTheTop)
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
        compose.assertOnScreen(compose.onNodeWithText("OK"))
        compose.assertOnScreen(compose.onNodeWithText("Cancel"))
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
    fun thePickersButtonsCanBeReachedAtTheLargestSizes() {
        show()

        dayField().performClick()
        compose.assertOnScreen(compose.onNodeWithText("Cancel"))
        compose.assertOnScreen(compose.onNodeWithText("OK"))
        compose.onNodeWithText("Cancel").performClick()

        timeField().performClick()
        compose.assertOnScreen(toggle())
        compose.assertOnScreen(compose.onNodeWithText("Cancel"))
        compose.assertOnScreen(compose.onNodeWithText("OK"))
    }

    private fun show(firstDay: LocalDate? = null, lastDay: LocalDate? = null, enabled: Boolean = true) =
        compose.setContent { Fields(firstDay, lastDay, enabled) }

    @Composable
    private fun Fields(firstDay: LocalDate? = null, lastDay: LocalDate? = null, enabled: Boolean = true) {
        val host = LocalView.current
        SideEffect { view = host }
        var chosenDay by rememberSaveable { mutableStateOf(day) }
        var chosenTime by rememberSaveable { mutableStateOf(time) }
        PracticingPrayerTheme {
            Surface {
                Column {
                    DateField(
                        label = DAY_LABEL,
                        value = chosenDay,
                        onDateChange = {
                            chosenDay = it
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
                            chosenTime = it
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

    /** Outside any dialog, and below the status bar. */
    private fun tapAtTheTop() {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        val screen = compose.activity.windowManager.maximumWindowMetrics.bounds
        val down = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, screen.width() / 2f, screen.height() / 16f, 0)
            instrumentation.sendPointerSync(event)
            event.recycle()
        }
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
