package com.multithreadedllc.prayercards.prayers

import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cards.FormCardPicker
import com.multithreadedllc.prayercards.confidential.CloseMarker
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.SavedValuesKey
import com.multithreadedllc.prayercards.confidential.onEachLock
import com.multithreadedllc.prayercards.confidential.provideSavedValues
import com.multithreadedllc.prayercards.confidential.savedValues
import com.multithreadedllc.prayercards.empty
import com.multithreadedllc.prayercards.fill
import com.multithreadedllc.prayercards.prayerkit.cards.listedCard
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.TicksDateError
import com.multithreadedllc.prayercards.prayerkit.data.localDateTimeFromTicks
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPermissionStatus
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderTrigger
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import kotlin.coroutines.cancellation.CancellationException
import com.multithreadedllc.prayercards.trimmed
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The prayer editor's calls into the database. Every function blocks. */
interface PrayerEditorStore {
    /** Null when no prayer has the id, or the session is locked and it is on a Locked or Hidden card. */
    fun prayer(id: Long, isSessionUnlocked: Boolean): PrayerListItem?

    /** The card's name as the session may show it, or null when it lists no such card. */
    fun cardName(id: Long, isSessionUnlocked: Boolean): String?

    fun tags(isSessionUnlocked: Boolean): List<PrayerTagRecord>

    fun create(draft: PrayerDraft, now: LocalDateTime): Long

    fun update(id: Long, draft: PrayerDraft, now: LocalDateTime)

    fun markAnswered(id: Long, answeredDate: LocalDateTime, now: LocalDateTime)

    fun markActive(id: Long, now: LocalDateTime)

    fun delete(id: Long)
}

class DatabasePrayerEditorStore(private val database: PrayerDatabase) : PrayerEditorStore {
    private val prayers = PrayerStore(database)

    // A prayer on an archived card is not gone and not protected, so it opens.
    override fun prayer(id: Long, isSessionUnlocked: Boolean): PrayerListItem? = prayers
        .prayers(PrayerSegment.All, isSessionUnlocked = isSessionUnlocked, includesArchived = true)
        .firstOrNull { it.record.id == id }

    override fun cardName(id: Long, isSessionUnlocked: Boolean): String? =
        database.listedCard(id, isSessionUnlocked)?.card?.title

    override fun tags(isSessionUnlocked: Boolean): List<PrayerTagRecord> =
        TagStore(database).tags(isSessionUnlocked).map { it.tag }

    override fun create(draft: PrayerDraft, now: LocalDateTime): Long = prayers.create(draft, now)

    override fun update(id: Long, draft: PrayerDraft, now: LocalDateTime) = prayers.update(id, draft, now)

    override fun markAnswered(id: Long, answeredDate: LocalDateTime, now: LocalDateTime) =
        prayers.markAnswered(id, answeredDate, now)

    override fun markActive(id: Long, now: LocalDateTime) = prayers.markActive(id, now)

    override fun delete(id: Long) = prayers.delete(id)
}

enum class PrayerEditorPhase {
    /** The first read of an existing prayer has not returned. */
    Loading,
    Ready,

    /** The existing prayer is gone, protected or could not be read. */
    NotFound,
}

/** The reminder fields. The time is a minute of the day and the date an epoch day, so that both can be saved. */
@Serializable
data class ReminderValues(
    val isOn: Boolean = false,
    val frequency: PrayerFrequency = PrayerFrequency.OneTime,
    val minuteOfDay: Int = 0,
    val epochDay: Long = 0,
    /** From 0, Sunday, to 6, as stored. */
    val weekday: Int = 0,
    val dayOfMonth: Int = 1,
) {
    val time: LocalTime get() = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
    val date: LocalDate get() = LocalDate.ofEpochDay(epochDay)
}

/** The values a person can change. */
@Serializable
data class PrayerEditorValues(
    val cardId: Long? = null,
    val title: String = "",
    val details: String = "",
    val isAnswered: Boolean = false,
    /** The Answered On day as an epoch day. */
    val answeredDay: Long = 0,
    val tagIds: Set<Long> = emptySet(),
    val reminder: ReminderValues = ReminderValues(),
)

/** What the editor shows, apart from the title and details, which their text fields hold. */
data class PrayerEditorState(
    val answeredOn: LocalDate,
    val phase: PrayerEditorPhase = PrayerEditorPhase.Ready,
    val cardId: Long? = null,
    val cardName: String? = null,
    val isAnswered: Boolean = false,
    val tagIds: Set<Long> = emptySet(),
    val tags: List<PrayerTagRecord> = emptyList(),
    val reminder: ReminderValues = ReminderValues(),
    val today: LocalDate = answeredOn,
    /** A save was stopped because its Never reminder is not in the future. */
    val isRefused: Boolean = false,
    /** The system's notification dialog is up for Remind Me. */
    val isAuthorizing: Boolean = false,
    /** What the editor opened with, which the fields are compared with. */
    val opened: PrayerEditorValues = PrayerEditorValues(answeredDay = answeredOn.toEpochDay()),
    /** A save or a delete is running. */
    val isBusy: Boolean = false,
    /** A save or a delete ended well, or a lock hides what is edited, so the editor closes. */
    val isFinished: Boolean = false,
    val failure: ChangeFailure? = null,
    /** How often "Save and Add Another" emptied the fields. */
    val clearings: Int = 0,
) {
    val tagNames: List<String> get() = tags.filter { it.id in tagIds }.map { it.name }

    /** Today, or the stored date of a Never reminder that opened with an earlier one. */
    val firstReminderDay: LocalDate
        get() = opened.reminder.let {
            if (it.isOn && it.frequency == PrayerFrequency.OneTime) minOf(it.date, today) else today
        }

    fun values(title: CharSequence, details: CharSequence) = PrayerEditorValues(
        cardId = cardId,
        title = title.toString(),
        details = details.toString(),
        isAnswered = isAnswered,
        answeredDay = answeredOn.toEpochDay(),
        tagIds = tagIds,
        reminder = reminder,
    )

    fun isChanged(title: CharSequence, details: CharSequence): Boolean =
        phase == PrayerEditorPhase.Ready && values(title, details) != opened

    fun canSave(title: CharSequence): Boolean =
        phase == PrayerEditorPhase.Ready && title.toString().trimmed().isNotEmpty() && cardId != null &&
            !isBusy && !isFinished
}

/** What has to survive process death, beside the two text fields. A card's name is read again instead. */
@Serializable
private data class Kept(
    val cardId: Long?,
    val isAnswered: Boolean,
    val answeredDay: Long,
    val tagIds: Set<Long>,
    val opened: PrayerEditorValues,
    val clearings: Int,
    val isLoaded: Boolean,
    val isCardResolved: Boolean,
    val createdId: Long?,
    val originalAnswered: Boolean,
    val reminder: ReminderValues,
    val isRefused: Boolean,
    val sentReminder: Boolean,
    val isAuthorizing: Boolean,
)

private const val KEPT_KEY = "editor"
private const val TITLE_KEY = "title"
private const val DETAILS_KEY = "details"

private data class TagsAndPrayer(
    val tags: List<PrayerTagRecord>,
    val prayer: PrayerListItem?,
    val passedCardName: String?,
    val keptCardName: String?,
)

/** Null for ticks that hold no date, whose field then keeps today's value. */
private fun <T> readable(read: () -> T): T? = try {
    read()
} catch (_: TicksDateError) {
    null
}

/**
 * The editor of a new prayer, or of the prayer [prayerId]. [cardId] is the card a new prayer starts
 * on. The calls of [store] block, so they run on [ioDispatcher]. [announce] shows a result message.
 * A new reminder starts at the default time of [preferences]. [reconcile] sets the alarms again after
 * a write, and its failure shows as the write's own would. [removeShownReminder] takes a saved prayer's
 * shown notification away.
 */
class PrayerEditorModel(
    private val prayerId: Long?,
    private val cardId: Long?,
    private val store: PrayerEditorStore,
    private val session: ConfidentialSession,
    private val hidesCard: (id: Long) -> Boolean,
    private val hidesPrayer: (id: Long) -> Boolean,
    private val savedState: SavedStateHandle,
    private val announce: (message: Int) -> Unit,
    private val preferences: AppPreferences,
    private val reconcile: suspend () -> Unit,
    private val removeShownReminder: suspend (id: Long) -> Unit,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val today = LocalDate.now(clock)

    private val saved = savedState.savedValues()

    /** The ended process saved only that this editor closes. */
    private val wasClosed = saved == CloseMarker

    val title = TextFieldState(saved?.get(TITLE_KEY) as String? ?: "")
    val details = TextFieldState(saved?.get(DETAILS_KEY) as String? ?: "")

    private val restored: Kept? = (saved?.get(KEPT_KEY) as String?)?.let { Json.decodeFromString<Kept>(it) }

    // What the lock judges this editor by. A restored one was saved as unprotected, until its read.
    private var isPrayerProtected = prayerId != null && saved == null
    private var isCardProtected = prayerId == null && cardId != null && saved == null

    /** Whether the lock would close this editor, whose text must then stay out of the saved state. */
    val isProtected: Boolean get() = isPrayerProtected || isCardProtected

    private var isLoaded = restored?.isLoaded ?: false
    private var isCardResolved = restored?.isCardResolved ?: false

    /** The prayer a save created, which a retry updates. */
    private var createdId = restored?.createdId

    /** Whether the stored prayer is answered, so that a save with Answered off has to make it active. */
    private var originalAnswered = restored?.originalAnswered ?: false

    /**
     * Whether a save has sent a reminder. The stored columns may then hold its values, so every later
     * save sends what the editor shows.
     */
    private var sentReminder = restored?.sentReminder ?: false

    /** A restored prayer may be one that a locked session must not show, so it is read again. */
    private val needsRecheck = prayerId != null && restored?.isLoaded == true && !session.isUnlocked.value

    /** A restored new prayer can be written for a protected card, so its card is checked the same way. */
    private val isDraftUnchecked = prayerId == null && restored?.cardId != null && !session.isUnlocked.value

    private val mutableState = MutableStateFlow(initialState())
    val state: StateFlow<PrayerEditorState> = mutableState.asStateFlow()

    private var isStarted = false
    private var reading: Job? = null

    internal val picker = FormCardPicker(
        savedState = savedState,
        scope = viewModelScope,
        session = session,
        readTitle = { store.cardName(it, isSessionUnlocked = true) },
        onPick = ::selectCard,
        ioDispatcher = ioDispatcher,
        onUnlock = { announce(R.string.confidential_cards_unlocked) },
    )

    init {
        if (wasClosed) savedState.remove<Any>(SavedValuesKey)
        savedState.provideSavedValues(::savedValues)
        onEachLock(session) {
            val picked = state.value.cardId
            val isHidden = withContext(ioDispatcher) {
                prayerId?.let(hidesPrayer) == true || picked?.let(hidesCard) == true
            }
            // Closes as a finished editor does, with nothing written and nothing asked.
            if (isHidden) mutableState.update { it.copy(isFinished = true) }
        }
    }

    /**
     * Reads the tags, and the prayer or the passed card, once, so that a later lock or unlock writes over
     * no edit.
     */
    fun load() {
        if (isStarted || wasClosed) return
        isStarted = true
        val needsPrayer = prayerId != null && (!isLoaded || needsRecheck)
        val needsCard = prayerId == null && cardId != null && !isCardResolved
        val keptCardId = restored?.cardId
        reading = viewModelScope.launch {
            // Before anything fills, so that no protected text is ever saved as open text.
            judgeProtection(startCard = keptCardId ?: cardId.takeIf { needsCard })
            if (isDraftUnchecked) {
                if (withContext(ioDispatcher) { hidesCard(checkNotNull(keptCardId)) }) {
                    dropDraft()
                    return@launch
                }
                mutableState.update { it.copy(phase = PrayerEditorPhase.Ready) }
            }
            try {
                val read = readInSession { isSessionUnlocked ->
                    TagsAndPrayer(
                        tags = store.tags(isSessionUnlocked),
                        prayer = if (needsPrayer) store.prayer(checkNotNull(prayerId), isSessionUnlocked) else null,
                        passedCardName = if (needsCard) {
                            store.cardName(checkNotNull(cardId), isSessionUnlocked)
                        } else {
                            null
                        },
                        keptCardName = keptCardId?.let { store.cardName(it, isSessionUnlocked) },
                    )
                }
                if (needsRecheck) recheck(read.prayer) else if (needsPrayer) show(read.prayer)
                if (needsCard) preselect(read.passedCardName)
                if (keptCardId != null) nameKeptCard(keptCardId, read.keptCardName)
                mutableState.update { it.copy(tags = read.tags) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // A restored prayer that cannot be checked may be a protected one.
                if (needsRecheck) dropRestored()
                if (keptCardId != null) nameKeptCard(keptCardId, name = null)
                mutableState.update {
                    it.copy(
                        phase = if (needsPrayer) PrayerEditorPhase.NotFound else it.phase,
                        failure = ChangeFailure(error.localizedMessage),
                    )
                }
            }
        }
    }

    private suspend fun judgeProtection(startCard: Long?) {
        val (isHiddenPrayer, isHiddenCard) = withContext(ioDispatcher) {
            (prayerId?.let(hidesPrayer) == true) to (startCard?.let(hidesCard) == true)
        }
        isPrayerProtected = isHiddenPrayer
        // A card picked while this ran is judged by its own read.
        if (state.value.cardId.let { it == null || it == startCard }) isCardProtected = isHiddenCard
    }

    // A read that a lock or unlock overtook is of the other session state, so it is made again.
    private suspend fun <T> readInSession(read: (isSessionUnlocked: Boolean) -> T): T {
        while (true) {
            val isSessionUnlocked = session.isUnlocked.value
            val result = try {
                Result.success(withContext(ioDispatcher) { read(isSessionUnlocked) })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
            if (isSessionUnlocked == session.isUnlocked.value) return result.getOrThrow()
        }
    }

    fun selectCard(id: Long, name: String) {
        // Protected until the read answers.
        isCardProtected = true
        change { it.copy(cardId = id, cardName = name) }
        viewModelScope.launch {
            val isHidden = withContext(ioDispatcher) { hidesCard(id) }
            if (state.value.cardId == id) isCardProtected = isHidden
        }
    }

    /** Takes the chosen set of the tag picker, and reads the tags again, because it can create one. */
    fun selectTags(ids: Set<Long>) {
        change { it.copy(tagIds = ids) }
        val earlier = reading
        reading = viewModelScope.launch {
            // Waits, because cancelling would drop the first read and ending first would show an older list.
            earlier?.join()
            try {
                val tags = readInSession(store::tags)
                mutableState.update { it.copy(tags = tags) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                fail(error)
            }
        }
    }

    fun setAnswered(isAnswered: Boolean) = change { it.copy(isAnswered = isAnswered) }

    fun setAnsweredOn(day: LocalDate) = change { it.copy(answeredOn = day) }

    fun dismissFailure() = mutableState.update { it.copy(failure = null) }

    fun setReminder(reminder: ReminderValues) = change {
        it.copy(reminder = movedFromYearly(reminder, before = it.reminder, opened = it.opened.reminder))
    }

    /**
     * A passed yearly date moves to its next coming one as Repeat becomes Never, so that it can be saved.
     * A Never reminder that was on keeps the date it opened with.
     */
    private fun movedFromYearly(after: ReminderValues, before: ReminderValues, opened: ReminderValues): ReminderValues {
        if (after.frequency != PrayerFrequency.OneTime || before.frequency == PrayerFrequency.OneTime) return after
        val isOpenedDate = opened.epochDay == after.epochDay
        if (isOpenedDate && opened.isOn && opened.frequency == PrayerFrequency.OneTime) return after
        // Daily, Weekly and Monthly use no date, so passing through one leaves the yearly date in place.
        val isYearlyDate = before.frequency == PrayerFrequency.Yearly ||
            isOpenedDate && opened.frequency == PrayerFrequency.Yearly
        if (!isYearlyDate || isAhead(after.date, after.time)) return after
        val year = LocalDate.now(clock).year
        // `atYear` gives February 28 for February 29 in a year that has none.
        val anniversary = MonthDay.from(after.date)
        val next = anniversary.atYear(year).takeIf { isAhead(it, after.time) } ?: anniversary.atYear(year + 1)
        return after.copy(epochDay = next.toEpochDay())
    }

    /** When a Never reminder of [date] fires, or with no date its first fire from now. */
    private fun oneTimeFire(date: LocalDate?, time: LocalTime): Instant = ReminderTrigger.oneTimeFire(
        notifyDate = date?.atStartOfDay(),
        createdAt = LocalDateTime.now(clock),
        hour = time.hour,
        minute = time.minute,
        zone = clock.zone,
    )

    private fun isAhead(date: LocalDate, time: LocalTime): Boolean = oneTimeFire(date, time) > clock.instant()

    /**
     * The Remind Me switch. It is true when the system's dialog has to answer first, which
     * [answerNotificationRequest] then takes.
     */
    fun setRemindMe(isOn: Boolean, status: NotificationPermissionStatus): Boolean {
        // With Allow Notifications off nothing is posted, so there is no permission to ask about.
        val needsPermission = isOn && preferences.allowNotifications
        val asks = needsPermission && status == NotificationPermissionStatus.NotDetermined
        val isDenied = needsPermission && status == NotificationPermissionStatus.Denied
        change { it.copy(reminder = it.reminder.copy(isOn = isOn && !isDenied), isAuthorizing = asks) }
        return asks
    }

    /** Counts only while [setRemindMe] still waits for it. */
    fun answerNotificationRequest(granted: Boolean) {
        if (!state.value.isAuthorizing) return
        change { it.copy(reminder = it.reminder.copy(isOn = granted), isAuthorizing = false) }
    }

    fun dismissRefusal() = change { it.copy(isRefused = false) }

    fun save() {
        if (!state.value.canSave(title.text) || refusesReminder()) return
        val entry = entry()
        perform {
            write(entry)
            announce(entry.message)
            mutableState.update { it.copy(isFinished = true) }
        }
    }

    /** Saves a new prayer and empties the fields for the next one, on the same card. */
    fun saveAndAddAnother() {
        if (prayerId != null || !state.value.canSave(title.text) || refusesReminder()) return
        val entry = entry()
        val typedTitle = title.text.toString()
        val typedDetails = details.text.toString()
        perform {
            write(entry)
            announce(entry.message)
            createdId = null
            originalAnswered = false
            sentReminder = false
            // Text typed while the save ran belongs to the next prayer.
            if (title.text.toString() == typedTitle) title.empty()
            if (details.text.toString() == typedDetails) details.empty()
            change {
                val cleared = it.copy(
                    isAnswered = false,
                    answeredOn = today,
                    tagIds = emptySet(),
                    reminder = newReminder(),
                    clearings = it.clearings + 1,
                )
                cleared.copy(opened = cleared.values(title = "", details = ""))
            }
        }
    }

    fun delete() {
        val id = prayerId ?: return
        val current = state.value
        if (current.phase != PrayerEditorPhase.Ready || current.isBusy || current.isFinished) return
        perform {
            withContext(ioDispatcher) { store.delete(id) }
            reconcile()
            announce(R.string.prayer_deleted)
            mutableState.update { it.copy(isFinished = true) }
        }
    }

    /** A Never reminder that is not in the future stops a save, unless it is as the editor opened with it. */
    private fun refusesReminder(): Boolean {
        val shown = state.value.reminder
        val opened = state.value.opened.reminder
        if (!shown.isOn || shown.frequency != PrayerFrequency.OneTime) return false
        // Not the weekday or the day of month, which a Never reminder does not use.
        val isAsOpened = opened.isOn && opened.frequency == shown.frequency &&
            opened.minuteOfDay == shown.minuteOfDay && opened.epochDay == shown.epochDay
        if (isAsOpened || isAhead(shown.date, shown.time)) return false
        change { it.copy(isRefused = true) }
        return true
    }

    private class Entry(val draft: PrayerDraft, val answeredOn: LocalDateTime?, val message: Int)

    /** The values at the moment of the tap, which every call of one save writes. */
    private fun entry(): Entry {
        val current = state.value
        val typedDetails = details.text.toString()
        val isReminderChanged = current.reminder != current.opened.reminder
        // An unchanged reminder is left out, so that stored columns stay as they are and a new prayer is
        // stored as one that was never given a reminder.
        sentReminder = sentReminder || isReminderChanged
        return Entry(
            draft = PrayerDraft(
                prayerCardId = checkNotNull(current.cardId),
                title = title.text.toString().trimmed(),
                details = typedDetails.takeIf { it.trimmed().isNotEmpty() },
                tagIds = current.tagIds.sorted(),
                reminder = if (sentReminder) draft(current.reminder) else null,
            ),
            answeredOn = if (current.isAnswered) current.answeredOn.atStartOfDay() else null,
            message = when {
                !isReminderChanged -> R.string.prayer_saved
                current.reminder.isOn -> R.string.prayer_saved_reminder_on
                else -> R.string.prayer_saved_reminder_off
            },
        )
    }

    /** A value the repeat does not use is null, which the store leaves alone or writes as none. */
    private fun draft(reminder: ReminderValues): PrayerReminder {
        val frequency = reminder.frequency
        val usesDate = frequency == PrayerFrequency.OneTime || frequency == PrayerFrequency.Yearly
        return PrayerReminder(
            canNotify = reminder.isOn,
            frequency = frequency,
            hour = reminder.time.hour.toLong(),
            minute = reminder.time.minute.toLong(),
            dayOfWeek = reminder.weekday.toLong().takeIf { frequency == PrayerFrequency.Weekly },
            dayOfMonth = reminder.dayOfMonth.toLong().takeIf { frequency == PrayerFrequency.Monthly },
            dateTicks = if (usesDate) reminder.date.atStartOfDay().ticks else null,
        )
    }

    private fun newReminder() = ReminderValues(
        minuteOfDay = preferences.defaultNotifyHour.coerceIn(0, 23) * 60 +
            preferences.defaultNotifyMinute.coerceIn(0, 59),
        epochDay = today.toEpochDay(),
        weekday = today.dayOfWeek.value % 7,
        dayOfMonth = today.dayOfMonth,
    )

    /**
     * A reminder that is off fills the fields too, so that turning it on brings it back. A day it does
     * not store is the one it fires on.
     */
    private fun storedReminder(record: PrayerRequestRecord): ReminderValues {
        val fresh = newReminder()
        val frequency = record.prayerFrequency
        val storedWeekday = record.notifyDayOfWeek?.takeIf { it in 0L..6L }?.toInt()
        val storedDayOfMonth = record.notifyDayOfMonth?.takeIf { it > 0 }?.coerceAtMost(31)?.toInt()
        val storedTicks = record.notifyDateTicks
        // How a prayer given no reminder is stored, whatever time its columns hold.
        val isNeverSet = !record.canNotify && frequency == PrayerFrequency.Weekly &&
            storedWeekday == null && storedDayOfMonth == null && storedTicks == null
        if (isNeverSet) return fresh
        val hour = record.notifyHour?.coerceIn(0, 23)?.toInt() ?: fresh.time.hour
        val minute = record.notifyMinute?.coerceIn(0, 59)?.toInt() ?: fresh.time.minute
        val nextDay by lazy {
            readable {
                ReminderTrigger.nextFire(record, hour, minute, clock.instant(), clock.zone)
                    ?.atZone(clock.zone)
                    ?.toLocalDate()
            }
        }
        val createdDay by lazy { readable { localDateTimeFromTicks(record.createdAtTicks).dayOfMonth } }
        var date = when {
            storedTicks != null -> readable { localDateTimeFromTicks(storedTicks).toLocalDate() }
            frequency == PrayerFrequency.Yearly -> nextDay
            else -> null
        }
        // A passed Never reminder that is off would only be refused once it is turned on.
        if (!record.canNotify && frequency == PrayerFrequency.OneTime) {
            val time = LocalTime.of(hour, minute)
            if (date?.let { isAhead(it, time) } != true) {
                date = oneTimeFire(date = null, time).atZone(clock.zone).toLocalDate()
            }
        }
        val weekday = storedWeekday
            ?: if (frequency == PrayerFrequency.Weekly) nextDay?.let { it.dayOfWeek.value % 7 } else null
        val dayOfMonth = storedDayOfMonth
            ?: if (frequency == PrayerFrequency.Monthly) createdDay else null
        return ReminderValues(
            isOn = record.canNotify,
            frequency = frequency,
            minuteOfDay = hour * 60 + minute,
            epochDay = date?.toEpochDay() ?: fresh.epochDay,
            weekday = weekday ?: fresh.weekday,
            dayOfMonth = dayOfMonth ?: fresh.dayOfMonth,
        )
    }

    private suspend fun write(entry: Entry) {
        val now = LocalDateTime.now(clock)
        val storedId = prayerId ?: createdId
        val id = if (storedId != null) {
            withContext(ioDispatcher) { store.update(storedId, entry.draft, now) }
            storedId
        } else {
            // Kept before any later step can fail, so that a retry never creates a second prayer.
            withContext(ioDispatcher) { store.create(entry.draft, now) }.also { createdId = it }
        }
        if (entry.answeredOn != null) {
            withContext(ioDispatcher) { store.markAnswered(id, entry.answeredOn, now) }
            originalAnswered = true
        } else if (originalAnswered) {
            withContext(ioDispatcher) { store.markActive(id, now) }
            originalAnswered = false
        }
        // The rebuild keeps a notification whose text still matches, and a save takes that one away too.
        if (storedId != null) removeShownReminder(storedId)
        reconcile()
    }

    private fun perform(work: suspend () -> Unit) {
        mutableState.update { it.copy(isBusy = true, failure = null) }
        viewModelScope.launch {
            // Closing the editor must not split a create from its mark or drop the result message.
            withContext(NonCancellable) {
                try {
                    work()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    fail(error)
                }
                mutableState.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun fail(error: Exception) {
        mutableState.update { it.copy(failure = ChangeFailure(error.localizedMessage)) }
    }

    private fun show(item: PrayerListItem?) {
        if (item == null) {
            mutableState.update { it.copy(phase = PrayerEditorPhase.NotFound) }
            return
        }
        val record = item.record
        title.fill(record.title)
        details.fill(record.details.orEmpty())
        isLoaded = true
        originalAnswered = record.isAnswered
        change {
            val shown = it.copy(
                phase = PrayerEditorPhase.Ready,
                cardId = record.prayerCardId,
                cardName = item.cardTitle,
                isAnswered = record.isAnswered,
                answeredOn = record.answeredAtTicks?.let { ticks -> localDateTimeFromTicks(ticks).toLocalDate() }
                    ?: today,
                tagIds = item.tagIds.toSet(),
                reminder = storedReminder(record),
            )
            shown.copy(opened = shown.values(title.text, details.text))
        }
    }

    /** Keeps the restored edits of a prayer that may still be shown, and drops them of one that may not. */
    private fun recheck(item: PrayerListItem?) {
        if (item == null) dropRestored() else mutableState.update { it.copy(phase = PrayerEditorPhase.Ready) }
    }

    private fun dropRestored() {
        title.empty()
        details.empty()
        isLoaded = false
        picker.close()
        change {
            val reminder = newReminder()
            PrayerEditorState(
                answeredOn = today,
                phase = PrayerEditorPhase.NotFound,
                tags = it.tags,
                reminder = reminder,
                opened = PrayerEditorValues(answeredDay = today.toEpochDay(), reminder = reminder),
            )
        }
    }

    /** Closes as the lock would have, with nothing of the draft kept or shown. */
    private fun dropDraft() {
        title.empty()
        details.empty()
        picker.close()
        mutableState.update { it.copy(isFinished = true) }
    }

    private fun nameKeptCard(id: Long, name: String?) = mutableState.update {
        // A card picked while the read ran has its name already.
        if (it.cardId == id) it.copy(cardName = name ?: ProtectionPolicy.maskedTitle) else it
    }

    /** A passed card counts as no change, and a pick made before this read stays. */
    private fun preselect(name: String?) {
        isCardResolved = true
        change {
            when {
                name == null -> it
                it.cardId == null -> it.copy(cardId = cardId, cardName = name, opened = it.opened.copy(cardId = cardId))
                else -> it.copy(opened = it.opened.copy(cardId = cardId))
            }
        }
    }

    private fun initialState(): PrayerEditorState {
        val isUnread = isDraftUnchecked || prayerId != null && (!isLoaded || needsRecheck)
        val phase = if (isUnread || wasClosed) PrayerEditorPhase.Loading else PrayerEditorPhase.Ready
        val kept = restored
        if (kept == null) {
            val reminder = newReminder()
            return PrayerEditorState(
                answeredOn = today,
                phase = phase,
                reminder = reminder,
                opened = PrayerEditorValues(answeredDay = today.toEpochDay(), reminder = reminder),
                isFinished = wasClosed,
            )
        }
        return PrayerEditorState(
            answeredOn = LocalDate.ofEpochDay(kept.answeredDay),
            phase = phase,
            cardId = kept.cardId,
            isAnswered = kept.isAnswered,
            tagIds = kept.tagIds,
            reminder = kept.reminder,
            today = today,
            isRefused = kept.isRefused,
            isAuthorizing = kept.isAuthorizing,
            opened = kept.opened,
            clearings = kept.clearings,
        )
    }

    private fun change(change: (PrayerEditorState) -> PrayerEditorState) = mutableState.update(change)

    /** What the saved state holds when the system asks for it, whether or not a lock has run by then. */
    internal fun savedValues(): Map<String, Any?> {
        val current = state.value
        if (isProtected || current.isBusy || current.isFinished) return CloseMarker
        val kept = Kept(
            cardId = current.cardId,
            isAnswered = current.isAnswered,
            answeredDay = current.answeredOn.toEpochDay(),
            tagIds = current.tagIds,
            opened = current.opened,
            clearings = current.clearings,
            isLoaded = isLoaded,
            isCardResolved = isCardResolved,
            createdId = createdId,
            originalAnswered = originalAnswered,
            reminder = current.reminder,
            isRefused = current.isRefused,
            sentReminder = sentReminder,
            isAuthorizing = current.isAuthorizing,
        )
        return mapOf(
            KEPT_KEY to Json.encodeToString(kept),
            TITLE_KEY to title.text.toString(),
            DETAILS_KEY to details.text.toString(),
        )
    }
}
