package com.multithreadedllc.prayercards.prayers

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.collections.endedProcess
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private val ZONE = ZoneId.of("America/Chicago")

/** A Monday. */
private val TODAY = LocalDate.of(2026, 3, 9)

private val PAST = LocalDate.of(2020, 1, 2)

private const val PRAYER = 7L
private const val CARD = 2L

/** A tick count that holds no date. */
private const val UNREADABLE = -1L

/** The store's calls for one stored prayer and the ones a test creates. */
private class ReminderStore : PrayerEditorStore {
    var stored: PrayerRequestRecord? = null
    val calls = mutableListOf<String>()
    val drafts = mutableListOf<PrayerDraft>()
    var markFailure: Exception? = null

    override fun prayer(id: Long, isSessionUnlocked: Boolean): PrayerListItem? =
        stored?.let { PrayerListItem(it, "Sarah Mitchell", emptyList()) }

    override fun cardName(id: Long, isSessionUnlocked: Boolean): String = "Sarah Mitchell"

    override fun tags(isSessionUnlocked: Boolean): List<PrayerTagRecord> = emptyList()

    override fun create(draft: PrayerDraft, now: LocalDateTime): Long {
        calls += "create"
        drafts += draft
        return 100
    }

    override fun update(id: Long, draft: PrayerDraft, now: LocalDateTime) {
        calls += "update"
        drafts += draft
    }

    override fun markAnswered(id: Long, answeredDate: LocalDateTime, now: LocalDateTime) {
        calls += "markAnswered"
        markFailure?.let { throw it }
    }

    override fun markActive(id: Long, now: LocalDateTime) {
        calls += "markActive"
    }

    override fun delete(id: Long) {
        calls += "delete"
    }
}

private fun record(
    canNotify: Boolean = true,
    frequency: PrayerFrequency = PrayerFrequency.Weekly,
    hour: Long? = 9,
    minute: Long? = 0,
    weekday: Long? = -1,
    dayOfMonth: Long? = -1,
    date: LocalDate? = null,
    dateTicks: Long? = date?.atStartOfDay()?.ticks,
    createdAtTicks: Long = LocalDateTime.of(2026, 3, 5, 8, 0).ticks,
) = PrayerRequestRecord(
    id = PRAYER,
    prayerCardId = CARD,
    title = "Stored",
    details = null,
    canNotify = canNotify,
    prayerFrequency = frequency,
    isAnswered = false,
    answeredAtTicks = null,
    notifyHour = hour,
    notifyMinute = minute,
    notifyDayOfWeek = weekday,
    notifyDayOfMonth = dayOfMonth,
    notifyDateTicks = dateTicks,
    isImported = false,
    createdAtTicks = createdAtTicks,
    updatedAtTicks = createdAtTicks,
)

private fun values(
    isOn: Boolean,
    frequency: PrayerFrequency = PrayerFrequency.OneTime,
    time: LocalTime = LocalTime.of(9, 0),
    date: LocalDate = TODAY,
    weekday: Int = 1,
    dayOfMonth: Int = 9,
) = ReminderValues(
    isOn = isOn,
    frequency = frequency,
    minuteOfDay = time.hour * 60 + time.minute,
    epochDay = date.toEpochDay(),
    weekday = weekday,
    dayOfMonth = dayOfMonth,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ReminderEditorModelTests {
    private val dispatcher = StandardTestDispatcher()
    private val store = ReminderStore()
    private val settings = MemoryKeyValueStore()
    private val preferences = AppPreferences(settings)
    private val announced = mutableListOf<Int>()
    private var rebuilds = 0

    @Before
    fun replaceTheMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun restoreTheMainDispatcher() = Dispatchers.resetMain()

    private fun clockAt(time: LocalTime) =
        Clock.fixed(LocalDateTime.of(TODAY, time).atZone(ZONE).toInstant(), ZONE)

    private fun editor(
        prayerId: Long? = null,
        savedState: SavedStateHandle = SavedStateHandle(),
        now: LocalTime = LocalTime.of(10, 0),
    ) = PrayerEditorModel(
        prayerId = prayerId,
        cardId = CARD,
        store = store,
        session = ConfidentialSession({ DeviceOwnerAuthOutcome.Success }, CoroutineScope(dispatcher), announce = {}),
        hidesCard = { false },
        hidesPrayer = { false },
        savedState = savedState,
        announce = { announced += it },
        preferences = preferences,
        reconcile = { rebuilds++ },
        removeShownReminder = {},
        clock = clockAt(now),
        ioDispatcher = dispatcher,
    ).also {
        it.load()
        settle()
        if (prayerId == null) it.title.setTextAndPlaceCursorAtEnd("Typed")
    }

    private fun opened(record: PrayerRequestRecord): PrayerEditorModel {
        store.stored = record
        return editor(prayerId = PRAYER)
    }

    private fun settle() = dispatcher.scheduler.advanceUntilIdle()

    private val PrayerEditorModel.reminder get() = state.value.reminder

    private val PrayerEditorModel.isChanged get() = state.value.isChanged(title.text, details.text)

    private fun PrayerEditorModel.change(change: (ReminderValues) -> ReminderValues) =
        setReminder(change(reminder))

    private fun PrayerEditorModel.saveAndSettle(addingAnother: Boolean = false) {
        if (addingAnother) saveAndAddAnother() else save()
        settle()
    }

    private val sent: PrayerReminder? get() = store.drafts.last().reminder

    @Test
    fun aNewReminderIsOffAtNeverWithTheDefaultTimeAndToday() {
        preferences.defaultNotifyHour = 18
        preferences.defaultNotifyMinute = 30

        val model = editor()

        assertEquals(values(isOn = false, time = LocalTime.of(18, 30)), model.reminder)
        assertEquals(model.reminder, model.state.value.opened.reminder)
    }

    @Test
    fun aStoredReminderOpensWithItsValuesAndIsUnchanged() {
        val model = opened(
            record(hour = 7, minute = 15, weekday = 2, dayOfMonth = 20, date = LocalDate.of(2026, 4, 2)),
        )

        assertEquals(
            values(
                isOn = true,
                frequency = PrayerFrequency.Weekly,
                time = LocalTime.of(7, 15),
                date = LocalDate.of(2026, 4, 2),
                weekday = 2,
                dayOfMonth = 20,
            ),
            model.reminder,
        )
        assertFalse(model.isChanged)
    }

    @Test
    fun aTurnedOffReminderOpensWithItsValuesAndTurningItOnBringsThemBack() {
        val seven = LocalTime.of(7, 15)
        listOf(
            record(canNotify = false, frequency = PrayerFrequency.Daily, hour = 7, minute = 15) to
                values(isOn = false, frequency = PrayerFrequency.Daily, time = seven),
            record(canNotify = false, hour = 7, minute = 15, weekday = 0) to
                values(isOn = false, frequency = PrayerFrequency.Weekly, time = seven, weekday = 0),
            record(canNotify = false, frequency = PrayerFrequency.Monthly, dayOfMonth = 20) to
                values(isOn = false, frequency = PrayerFrequency.Monthly, dayOfMonth = 20),
            record(canNotify = false, frequency = PrayerFrequency.Yearly, date = PAST) to
                values(isOn = false, frequency = PrayerFrequency.Yearly, date = PAST),
            // Weekly with no weekday, which its day of month or its date tells from a never-set one.
            record(canNotify = false, dayOfMonth = 20) to
                values(isOn = false, frequency = PrayerFrequency.Weekly, weekday = 4, dayOfMonth = 20),
            record(canNotify = false, date = PAST) to
                values(isOn = false, frequency = PrayerFrequency.Weekly, date = PAST, weekday = 4),
        ).forEach { (stored, expected) ->
            val model = opened(stored)

            assertEquals(expected, model.reminder)
            assertFalse(model.isChanged)

            model.setRemindMe(true, NotificationPermissionStatus.Authorized)

            assertEquals(expected.copy(isOn = true), model.reminder)
        }
    }

    @Test
    fun aStoredReminderThatWasNeverSetOpensAsANewOneWhateverItsTime() {
        preferences.defaultNotifyHour = 18
        preferences.defaultNotifyMinute = 30
        listOf(null, -1L, 7L).forEach { weekday ->
            listOf(null, -1L, 0L).forEach { day ->
                val model = opened(
                    record(canNotify = false, hour = 7, minute = 15, weekday = weekday, dayOfMonth = day),
                )

                assertEquals(values(isOn = false, time = LocalTime.of(18, 30)), model.reminder)
                assertFalse(model.isChanged)
            }
        }
    }

    @Test
    fun savingOtherEditsLeavesATurnedOffReminderAsStored() {
        val model = opened(record(canNotify = false, frequency = PrayerFrequency.Daily))
        model.title.setTextAndPlaceCursorAtEnd("Edited")

        model.saveAndSettle()

        assertNull(sent)
        assertEquals(listOf(R.string.prayer_saved), announced)
    }

    @Test
    fun whileRefusedATurnedOffReminderStaysOffAndAsStored() {
        val model = opened(record(canNotify = false, frequency = PrayerFrequency.Daily))

        model.setRemindMe(true, NotificationPermissionStatus.Denied)
        assertFalse(model.reminder.isOn)
        model.saveAndSettle()

        assertNull(sent)
    }

    @Test
    fun aPassedNeverReminderThatIsOffShowsTheNextDayItsTimeIsAhead() {
        listOf(
            Triple(PAST, 11L, TODAY),
            Triple(PAST, 10L, TODAY.plusDays(1)),
            Triple(TODAY, 8L, TODAY.plusDays(1)),
            Triple(null, 8L, TODAY.plusDays(1)),
            // Still ahead, so the date stays.
            Triple(TODAY, 11L, TODAY),
            Triple(TODAY.plusDays(4), 8L, TODAY.plusDays(4)),
        ).forEach { (stored, hour, shown) ->
            val model = opened(
                record(canNotify = false, frequency = PrayerFrequency.OneTime, hour = hour, date = stored),
            )
            assertFalse(model.isChanged)

            model.setRemindMe(true, NotificationPermissionStatus.Authorized)
            model.saveAndSettle()

            assertFalse(model.state.value.isRefused)
            assertEquals(LocalTime.of(hour.toInt(), 0), model.reminder.time)
            assertEquals(shown, model.reminder.date)
        }
    }

    @Test
    fun aTurnedOffReminderWhoseDateCannotBeReadShowsTheDefaultDate() {
        listOf(
            Triple(PrayerFrequency.OneTime, 11L, TODAY),
            Triple(PrayerFrequency.OneTime, 8L, TODAY.plusDays(1)),
            Triple(PrayerFrequency.Yearly, 8L, TODAY),
            Triple(PrayerFrequency.Weekly, 8L, TODAY),
        ).forEach { (frequency, hour, shown) ->
            val model = opened(
                record(canNotify = false, frequency = frequency, hour = hour, dateTicks = UNREADABLE),
            )

            assertEquals(shown, model.reminder.date)
            assertNull(model.state.value.failure)
        }
    }

    private fun yearly(date: LocalDate, hour: Long = 9) =
        record(frequency = PrayerFrequency.Yearly, hour = hour, date = date)

    private fun PrayerEditorModel.repeat(frequency: PrayerFrequency) = change { it.copy(frequency = frequency) }

    @Test
    fun yearlyToNeverMovesAPassedDateToItsNextComingOne() {
        listOf(
            Triple(LocalDate.of(2020, 1, 2), 9L, LocalDate.of(2027, 1, 2)),
            Triple(LocalDate.of(2020, 6, 15), 9L, LocalDate.of(2026, 6, 15)),
            Triple(LocalDate.of(2020, 3, 9), 9L, LocalDate.of(2027, 3, 9)),
            Triple(LocalDate.of(2020, 3, 9), 11L, TODAY),
            Triple(LocalDate.of(2024, 2, 29), 9L, LocalDate.of(2027, 2, 28)),
        ).forEach { (stored, hour, moved) ->
            val model = opened(yearly(stored, hour))

            model.repeat(PrayerFrequency.OneTime)
            model.saveAndSettle()

            assertEquals(moved, model.reminder.date)
            assertFalse(model.state.value.isRefused)
            assertEquals(moved.atStartOfDay().ticks, sent?.dateTicks)
        }
    }

    @Test
    fun aDatePickedWhileYearlyMovesAsRepeatBecomesNever() {
        val model = editor()
        model.change { it.copy(isOn = true, frequency = PrayerFrequency.Yearly, epochDay = PAST.toEpochDay()) }

        model.repeat(PrayerFrequency.OneTime)

        assertEquals(LocalDate.of(2027, 1, 2), model.reminder.date)
    }

    @Test
    fun aReminderOpenedAsYearlyMovesWhenRepeatReachesNeverThroughAnother() {
        listOf(PrayerFrequency.Daily, PrayerFrequency.Weekly, PrayerFrequency.Monthly).forEach { between ->
            val model = opened(yearly(PAST))

            model.repeat(between)
            assertEquals(PAST, model.reminder.date)
            model.repeat(PrayerFrequency.OneTime)

            assertEquals(LocalDate.of(2027, 1, 2), model.reminder.date)
        }
    }

    @Test
    fun changingToNeverKeepsAComingDate() {
        val model = opened(yearly(TODAY.plusDays(4)))

        model.repeat(PrayerFrequency.OneTime)

        assertEquals(TODAY.plusDays(4), model.reminder.date)
    }

    @Test
    fun aNeverReminderThatWasOnKeepsItsDateThroughYearlyAndBack() {
        val model = opened(record(frequency = PrayerFrequency.OneTime, date = PAST))

        model.repeat(PrayerFrequency.Yearly)
        model.repeat(PrayerFrequency.OneTime)

        assertEquals(PAST, model.reminder.date)
        assertFalse(model.isChanged)
    }

    @Test
    fun aPassedDatePickedForANeverReminderStaysAndIsRefused() {
        val model = opened(yearly(PAST))
        model.repeat(PrayerFrequency.OneTime)

        model.change { it.copy(epochDay = PAST.toEpochDay()) }
        model.saveAndSettle()

        assertEquals(PAST, model.reminder.date)
        assertTrue(model.state.value.isRefused)
        assertEquals(emptyList<String>(), store.calls)
    }

    @Test
    fun aMissingHourOrMinuteKeepsTheDefault() {
        preferences.defaultNotifyHour = 11
        preferences.defaultNotifyMinute = 45

        assertEquals(LocalTime.of(11, 20), opened(record(hour = null, minute = 20)).reminder.time)
        assertEquals(LocalTime.of(6, 45), opened(record(hour = 6, minute = null)).reminder.time)
    }

    @Test
    fun aWeeklyReminderWithNoStoredWeekdayShowsTheDayItFires() {
        // Created on Thursday the 5th: at 8 the reminder of 9 first fires that day, and at 10 on Friday.
        listOf(null, -1L, 7L).forEach { weekday ->
            assertEquals(4, opened(record(weekday = weekday)).reminder.weekday)
            val later = LocalDateTime.of(2026, 3, 5, 10, 0).ticks
            assertEquals(5, opened(record(weekday = weekday, createdAtTicks = later)).reminder.weekday)
        }
    }

    @Test
    fun aMonthlyReminderWithNoStoredDayShowsTheDayThePrayerWasCreated() {
        listOf(null, 0L, -1L).forEach { day ->
            val model = opened(record(frequency = PrayerFrequency.Monthly, dayOfMonth = day))

            assertEquals(5, model.reminder.dayOfMonth)
            assertFalse(model.isChanged)
        }
        assertEquals(31, opened(record(frequency = PrayerFrequency.Monthly, dayOfMonth = 40)).reminder.dayOfMonth)
    }

    @Test
    fun aYearlyReminderWithNoStoredDateShowsItsNextFire() {
        val model = opened(
            record(frequency = PrayerFrequency.Yearly, createdAtTicks = LocalDateTime.of(2025, 6, 1, 8, 0).ticks),
        )

        assertEquals(LocalDate.of(2026, 6, 1), model.reminder.date)
    }

    @Test
    fun aOneTimeReminderWithNoStoredDateShowsToday() {
        assertEquals(TODAY, opened(record(frequency = PrayerFrequency.OneTime)).reminder.date)
    }

    @Test
    fun aDateThatCannotBeReadLeavesTodaysValue() {
        listOf(PrayerFrequency.OneTime, PrayerFrequency.Yearly).forEach { frequency ->
            assertEquals(TODAY, opened(record(frequency = frequency, dateTicks = UNREADABLE)).reminder.date)
        }
        assertEquals(1, opened(record(createdAtTicks = UNREADABLE)).reminder.weekday)
        val monthly = record(frequency = PrayerFrequency.Monthly, createdAtTicks = UNREADABLE)
        assertEquals(9, opened(monthly).reminder.dayOfMonth)
        val yearly = record(frequency = PrayerFrequency.Yearly, createdAtTicks = UNREADABLE)
        assertEquals(TODAY, opened(yearly).reminder.date)
    }

    @Test
    fun theFirstDayOfANeverReminderIsTodayOrItsEarlierStoredDate() {
        assertEquals(TODAY, editor().state.value.firstReminderDay)
        val later = record(frequency = PrayerFrequency.OneTime, date = TODAY.plusDays(4))
        assertEquals(TODAY, opened(later).state.value.firstReminderDay)
        val daily = record(frequency = PrayerFrequency.Daily, date = PAST)
        assertEquals(TODAY, opened(daily).state.value.firstReminderDay)

        val past = opened(record(frequency = PrayerFrequency.OneTime, date = PAST))
        past.change { it.copy(epochDay = TODAY.plusDays(1).toEpochDay()) }

        assertEquals(PAST, past.state.value.firstReminderDay)
    }

    @Test
    fun aNewPrayerStoresTheFieldsItsRepeatUses() {
        val date = TODAY.plusDays(3)
        val time = LocalTime.of(14, 5)
        val dateTicks = date.atStartOfDay().ticks
        listOf(
            PrayerReminder(true, PrayerFrequency.OneTime, 14, 5, dateTicks = dateTicks),
            PrayerReminder(true, PrayerFrequency.Daily, 14, 5),
            PrayerReminder(true, PrayerFrequency.Weekly, 14, 5, dayOfWeek = 6),
            PrayerReminder(true, PrayerFrequency.Monthly, 14, 5, dayOfMonth = 31),
            PrayerReminder(true, PrayerFrequency.Yearly, 14, 5, dateTicks = dateTicks),
            PrayerReminder(false, PrayerFrequency.Weekly, 14, 5, dayOfWeek = 6),
        ).forEach { expected ->
            val model = editor()
            model.change { values(expected.canNotify, expected.frequency, time, date, weekday = 6, dayOfMonth = 31) }

            model.saveAndSettle()

            assertEquals(expected, sent)
        }
    }

    @Test
    fun aNewPrayerLeftAloneSendsNoReminder() {
        editor().saveAndSettle()

        assertNull(sent)
        assertEquals(listOf(R.string.prayer_saved), announced)
    }

    @Test
    fun anUnchangedReminderIsNotWritten() {
        val model = opened(record(weekday = -1))
        model.title.setTextAndPlaceCursorAtEnd("Edited")

        model.saveAndSettle()

        assertNull(sent)
        assertEquals(listOf(R.string.prayer_saved), announced)
    }

    @Test
    fun aChangedReminderSaysThatItIsOnOrOff() {
        val on = opened(record())
        on.change { it.copy(weekday = 3) }
        on.saveAndSettle()
        assertEquals(PrayerReminder(true, PrayerFrequency.Weekly, 9, 0, dayOfWeek = 3), sent)

        val off = opened(record())
        off.change { it.copy(isOn = false) }
        off.saveAndSettle()
        assertEquals(false, sent?.canNotify)

        assertEquals(listOf(R.string.prayer_saved_reminder_on, R.string.prayer_saved_reminder_off), announced)
    }

    @Test
    fun aReminderChangeIsAnUnsavedChangeUntilItIsSetBack() {
        val model = opened(record(weekday = 2))

        model.change { it.copy(weekday = 3) }
        assertTrue(model.isChanged)
        model.change { it.copy(weekday = 2) }
        assertFalse(model.isChanged)
    }

    @Test
    fun aNeverReminderAtTheCurrentMinuteIsRefusedAndNothingIsWritten() {
        listOf(LocalTime.of(10, 0), LocalTime.of(10, 0, 30)).forEach { now ->
            listOf(false, true).forEach { addingAnother ->
                val model = editor(now = now)
                model.change { it.copy(isOn = true, minuteOfDay = 10 * 60) }

                model.saveAndSettle(addingAnother)

                assertTrue(model.state.value.isRefused)
                assertEquals(emptyList<String>(), store.calls)
                assertEquals(0, rebuilds)
                assertEquals(emptyList<Int>(), announced)
                assertNull(model.state.value.failure)
                assertEquals("Typed", model.title.text.toString())
                assertEquals(LocalTime.of(10, 0), model.reminder.time)
                assertTrue(model.reminder.isOn)

                model.dismissRefusal()
                assertFalse(model.state.value.isRefused)
            }
        }
    }

    @Test
    fun aNeverReminderOfTheNextMinuteSaves() {
        listOf(false, true).forEach { addingAnother ->
            val model = editor()
            model.change { it.copy(isOn = true, minuteOfDay = 10 * 60 + 1) }

            model.saveAndSettle(addingAnother)

            assertFalse(model.state.value.isRefused)
            assertEquals(true, sent?.canNotify)
        }
    }

    @Test
    fun aPastNeverReminderLeftAloneSavesWithTheOtherEdits() {
        val model = opened(record(frequency = PrayerFrequency.OneTime, date = PAST))
        model.title.setTextAndPlaceCursorAtEnd("Edited")
        // Neither day is part of a Never reminder.
        model.change { it.copy(weekday = 5, dayOfMonth = 22) }
        model.change { it.copy(weekday = 1, dayOfMonth = 9) }

        model.saveAndSettle()

        assertFalse(model.state.value.isRefused)
        assertEquals("Edited", store.drafts.single().title)
        assertNull(sent)
    }

    @Test
    fun aChangeThatLeavesANeverReminderInThePastIsRefused() {
        val past = record(frequency = PrayerFrequency.OneTime, date = PAST)
        listOf<Pair<PrayerRequestRecord, (ReminderValues) -> ReminderValues>>(
            past to { it.copy(minuteOfDay = 8 * 60) },
            past to { it.copy(epochDay = PAST.plusDays(1).toEpochDay()) },
            record(canNotify = false) to { it.copy(isOn = true) },
            record(frequency = PrayerFrequency.Daily) to { it.copy(frequency = PrayerFrequency.OneTime) },
        ).forEach { (stored, change) ->
            val model = opened(stored)
            model.change(change)

            model.saveAndSettle()

            assertTrue(model.state.value.isRefused)
            assertEquals(emptyList<String>(), store.calls)
        }
    }

    @Test
    fun aReminderThatIsOffOrRepeatsSavesWithNoRefusal() {
        val early = LocalTime.of(0, 0)
        val choices = PrayerFrequency.entries.filter { it != PrayerFrequency.OneTime }
            .map { values(isOn = true, frequency = it, time = early, date = PAST) } +
            values(isOn = false, time = early, date = PAST)
        choices.forEach { choice ->
            val model = editor()
            model.change { choice }

            model.saveAndSettle()

            assertFalse(model.state.value.isRefused)
            assertTrue(model.state.value.isFinished)
        }
    }

    @Test
    fun aRetryWritesTheReminderAsShownEvenWhenItIsSetBack() {
        val model = opened(record(weekday = -1))
        val opening = model.reminder
        model.setAnswered(true)
        model.change { it.copy(frequency = PrayerFrequency.Daily) }
        store.markFailure = IOException("The disk is full")
        model.saveAndSettle()
        assertEquals(opening.copy(frequency = PrayerFrequency.Daily), model.reminder)

        store.markFailure = null
        model.change { opening }
        model.saveAndSettle()

        assertEquals(PrayerReminder(true, PrayerFrequency.Weekly, 9, 0, dayOfWeek = 4), sent)
        assertFalse("create" in store.calls)
    }

    @Test
    fun aRetryOfACreatedPrayerAlwaysSendsTheReminderAndMakesNoSecondOne() {
        val model = editor()
        model.setAnswered(true)
        model.change { it.copy(isOn = true, frequency = PrayerFrequency.Daily) }
        store.markFailure = IOException()
        model.saveAndSettle()

        store.markFailure = null
        model.change { it.copy(isOn = false, frequency = PrayerFrequency.OneTime) }
        model.saveAndSettle()

        assertEquals(listOf("create", "markAnswered", "update", "markAnswered"), store.calls)
        assertEquals(false, sent?.canNotify)
    }

    @Test
    fun aRetryAfterProcessDeathStillSendsTheReminder() {
        store.stored = record(weekday = 2)
        val model = editor(prayerId = PRAYER)
        model.setAnswered(true)
        model.change { it.copy(weekday = 3) }
        store.markFailure = IOException()
        model.saveAndSettle()

        store.markFailure = null
        val restored = editor(prayerId = PRAYER, savedState = endedProcess(model.savedValues()))
        restored.change { it.copy(weekday = 2) }
        restored.saveAndSettle()

        assertEquals(PrayerReminder(true, PrayerFrequency.Weekly, 9, 0, dayOfWeek = 2), sent)
    }

    @Test
    fun theReminderItsOpenedValuesAndTheRefusalSurviveProcessDeath() {
        val model = editor()
        val opening = model.reminder
        model.change { it.copy(isOn = true, dayOfMonth = 20) }
        model.saveAndSettle()
        assertTrue(model.state.value.isRefused)

        val restored = editor(savedState = endedProcess(model.savedValues()))

        assertEquals(opening.copy(isOn = true, dayOfMonth = 20), restored.reminder)
        assertEquals(opening, restored.state.value.opened.reminder)
        assertTrue(restored.state.value.isRefused)
    }

    private val PrayerEditorModel.isAuthorizing get() = state.value.isAuthorizing

    @Test
    fun theFirstTurnOnAsksAndAllowingLeavesANeverReminderOn() {
        val model = editor()

        assertTrue(model.setRemindMe(true, NotificationPermissionStatus.NotDetermined))
        assertTrue(model.isAuthorizing)
        assertTrue(model.reminder.isOn)
        model.answerNotificationRequest(granted = true)

        assertFalse(model.isAuthorizing)
        assertTrue(model.reminder.isOn)
        assertEquals(PrayerFrequency.OneTime, model.reminder.frequency)
    }

    @Test
    fun aRefusedRequestTurnsRemindMeBackOffAndKeepsTheTypedText() {
        val model = editor()
        model.setRemindMe(true, NotificationPermissionStatus.NotDetermined)

        model.answerNotificationRequest(granted = false)

        assertFalse(model.isAuthorizing)
        assertFalse(model.reminder.isOn)
        assertEquals("Typed", model.title.text.toString())
    }

    @Test
    fun whileRefusedRemindMeStaysOffWithNoRequest() {
        val model = editor()

        assertFalse(model.setRemindMe(true, NotificationPermissionStatus.Denied))

        assertFalse(model.reminder.isOn)
        assertFalse(model.isAuthorizing)
    }

    @Test
    fun withNotificationsAllowedOrAllowNotificationsOffRemindMeTurnsOnWithNoRequest() {
        val allowed = editor()
        assertFalse(allowed.setRemindMe(true, NotificationPermissionStatus.Authorized))
        assertTrue(allowed.reminder.isOn)

        preferences.allowNotifications = false
        listOf(NotificationPermissionStatus.NotDetermined, NotificationPermissionStatus.Denied).forEach {
            val model = editor()

            assertFalse(model.setRemindMe(true, it))

            assertTrue(model.reminder.isOn)
        }
    }

    @Test
    fun turningRemindMeOffNeverAsks() {
        NotificationPermissionStatus.entries.forEach {
            val model = opened(record())

            assertFalse(model.setRemindMe(false, it))

            assertFalse(model.reminder.isOn)
            assertFalse(model.isAuthorizing)
        }
    }

    @Test
    fun anAnswerThatArrivesAfterTheSwitchWentOffChangesNothing() {
        val model = editor()
        model.setRemindMe(true, NotificationPermissionStatus.NotDetermined)
        model.setRemindMe(false, NotificationPermissionStatus.NotDetermined)

        model.answerNotificationRequest(granted = true)

        assertFalse(model.reminder.isOn)
    }

    @Test
    fun aPendingRequestSurvivesProcessDeathAndItsAnswerAppliesOnce() {
        val model = editor()
        model.setRemindMe(true, NotificationPermissionStatus.NotDetermined)

        val restored = editor(savedState = endedProcess(model.savedValues()))
        assertTrue(restored.isAuthorizing)
        restored.answerNotificationRequest(granted = false)
        restored.answerNotificationRequest(granted = true)

        assertFalse(restored.reminder.isOn)
    }

    @Test
    fun saveAndAddAnotherStartsTheNextReminderAsNew() {
        preferences.defaultNotifyHour = 8
        val model = editor()
        val opening = model.reminder
        model.change { it.copy(isOn = true, frequency = PrayerFrequency.Monthly, minuteOfDay = 21 * 60) }

        model.saveAndSettle(addingAnother = true)

        assertEquals(opening, model.reminder)
        assertFalse(model.isChanged)
        assertEquals(listOf(R.string.prayer_saved_reminder_on), announced)
    }
}
