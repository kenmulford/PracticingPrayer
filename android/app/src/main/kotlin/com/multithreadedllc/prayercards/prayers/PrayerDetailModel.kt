package com.multithreadedllc.prayercards.prayers

import android.content.Context
import android.icu.text.MessageFormat
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.data.TicksDate
import com.multithreadedllc.prayercards.prayerkit.data.localDateTimeFromTicks
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.tags.TagSummary
import com.multithreadedllc.prayercards.sharing.ShareButton
import com.multithreadedllc.prayercards.sharing.ShareLauncher
import com.multithreadedllc.prayercards.sharing.ShareRequests
import com.multithreadedllc.prayercards.sharing.ShareState
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val OPENED_EDITOR_KEY = "openedEditor"

/** What a change did, for the message the page shows once. */
enum class PrayerResult(@param:StringRes val message: Int) {
    MarkedAnswered(R.string.prayer_marked_answered),
    MarkedActive(R.string.prayer_marked_active),
    Deleted(R.string.prayer_deleted),
}

sealed interface PrayerPage {
    data object Loading : PrayerPage

    data class Loaded(
        val prayer: PrayerRequestRecord,
        val cardTitle: String,
        val tags: List<PrayerTagRecord>,
        val prayedCount: Int,
        val isSessionUnlocked: Boolean = false,
        val shareButton: ShareButton = ShareButton(),
    ) : PrayerPage

    data object NotFound : PrayerPage

    /** A read failed with no prayer on the page. */
    data class Failed(val message: String) : PrayerPage

    /** An editor that the page opened left no prayer to show, so the page closes. */
    data object Closed : PrayerPage
}

data class PrayerDetailState(
    val page: PrayerPage = PrayerPage.Loading,
    /** A mark or a delete runs, or a delete ended and the page is about to close. */
    val isChanging: Boolean = false,
    val result: PrayerResult? = null,
    val error: String? = null,
    val share: ShareState = ShareState(),
)

/** One prayer's page. The calls block, so they run on [dispatcher]. [reconcile] runs after each write. */
class PrayerDetailModel(
    private val prayerId: Long,
    private val session: ConfidentialSession,
    private val readPrayers: (isSessionUnlocked: Boolean, includesArchived: Boolean) -> List<PrayerListItem>,
    private val readTags: (isSessionUnlocked: Boolean) -> List<TagSummary>,
    private val countPrayed: (prayerId: Long) -> Int,
    private val writeAnswered: (id: Long, now: LocalDateTime) -> Unit,
    private val writeActive: (id: Long, now: LocalDateTime) -> Unit,
    private val writeDelete: (id: Long) -> Unit,
    private val reconcile: suspend () -> Unit,
    private val shareLauncher: ShareLauncher,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow(PrayerDetailState())
    val state: StateFlow<PrayerDetailState> = mutableState.asStateFlow()

    private var reading: Job? = null
    private var isDeleting = false
    private var isUnderEditor = false

    private val shareRequests = ShareRequests(
        shareLauncher,
        viewModelScope,
        shown = { state.value.share },
        show = { share -> mutableState.update { it.copy(share = share) } },
        nothingToSend = ::startReading,
    )

    init {
        val first = session.isUnlocked.value
        viewModelScope.launch { session.isUnlocked.dropWhile { it == first }.collect(::sessionChanged) }
    }

    /** Call as the page shows. A lock or unlock reads again by itself. */
    fun load() {
        isUnderEditor = false
        startReading()
    }

    /** Reads again after a read that left the page [PrayerPage.Failed]. */
    fun retry() {
        mutableState.update { it.copy(page = PrayerPage.Loading) }
        load()
    }

    private fun startReading() {
        // A read during a delete could find no prayer and show "Prayer Not Found" as the page closes.
        if (isDeleting) return
        reading?.cancel()
        reading = viewModelScope.launch { read() }
    }

    // A lock drops the prayer here and not in the read, so that nothing read unlocked stays up while the
    // locked read runs or after it fails.
    private fun sessionChanged(isSessionUnlocked: Boolean) {
        mutableState.update {
            val isExposed = (it.page as? PrayerPage.Loaded)?.let { read -> session.isOutdated(read.isSessionUnlocked) } == true
            if (isExposed) it.copy(page = PrayerPage.Loading) else it
        }
        startReading()
    }

    /** Call as the page opens an editor, so that a read which then finds no prayer closes the page. */
    fun onEditorOpened() {
        // A read still running would find the prayer and forget the editor.
        reading?.cancel()
        isUnderEditor = true
        savedState[OPENED_EDITOR_KEY] = true
    }

    fun markAnswered(now: LocalDateTime = LocalDateTime.now()) =
        mark(PrayerResult.MarkedAnswered) { writeAnswered(prayerId, now) }

    fun markActive(now: LocalDateTime = LocalDateTime.now()) =
        mark(PrayerResult.MarkedActive) { writeActive(prayerId, now) }

    fun delete() {
        if (!beginChange()) return
        isDeleting = true
        reading?.cancel()
        viewModelScope.launch {
            val failure = failureOf { writeDelete(prayerId) }
            if (failure == null) {
                mutableState.update { it.copy(result = PrayerResult.Deleted) }
            } else {
                isDeleting = false
                mutableState.update { it.copy(isChanging = false, error = failure) }
                // The prayer is gone when only the rebuild after the delete failed.
                load()
            }
        }
    }

    fun share() = shareRequests.prayer(prayerId)

    fun shareOpened() = shareRequests.opened()

    fun shareFailureShown() = shareRequests.failureShown()

    fun onResultShown() {
        mutableState.update { it.copy(result = null) }
    }

    fun onErrorShown() {
        mutableState.update { it.copy(error = null) }
    }

    private fun beginChange(): Boolean {
        val current = state.value
        if (current.isChanging || current.page !is PrayerPage.Loaded) return false
        mutableState.update { it.copy(isChanging = true) }
        return true
    }

    private fun mark(result: PrayerResult, write: () -> Unit) {
        if (!beginChange()) return
        viewModelScope.launch {
            val failure = failureOf(write)
            load()
            // The buttons stay disabled until the page shows what was written.
            reading?.join()
            mutableState.update {
                it.copy(
                    isChanging = false,
                    result = if (failure == null) result else it.result,
                    error = failure ?: it.error,
                )
            }
        }
    }

    /** The message of the failure of [write] or of the rebuild after it, or null when both worked. */
    private suspend fun failureOf(write: () -> Unit): String? = try {
        // A page that closes meanwhile must still get its alarms set.
        withContext(NonCancellable) {
            withContext(dispatcher) { write() }
            reconcile()
        }
        null
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        error.message.orEmpty()
    }

    private suspend fun read() {
        val isSessionUnlocked = session.isUnlocked.value
        val found = try {
            withContext(dispatcher) { find(isSessionUnlocked) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            val message = error.message.orEmpty()
            mutableState.update {
                if (it.page == PrayerPage.Loading || it.page is PrayerPage.Failed) {
                    it.copy(page = PrayerPage.Failed(message))
                } else {
                    it.copy(error = message)
                }
            }
            return
        }
        // A lock can come between the end of the read and the cancel that it brings.
        if (session.isOutdated(isSessionUnlocked)) return
        val page = when {
            // A read that runs under the editor keeps what tells a delete made there.
            found != null -> found.also { if (!isUnderEditor) savedState[OPENED_EDITOR_KEY] = false }
            savedState.get<Boolean>(OPENED_EDITOR_KEY) == true -> PrayerPage.Closed
            else -> PrayerPage.NotFound
        }
        mutableState.update { it.copy(page = page) }
        (page as? PrayerPage.Loaded)?.shareButton?.failure?.let { failure ->
            mutableState.update { it.copy(share = it.share.copy(failure = failure)) }
        }
    }

    private fun find(isSessionUnlocked: Boolean): PrayerPage.Loaded? {
        // With Archived Cards, so that a prayer on one never counts as deleted or protected.
        val item = readPrayers(isSessionUnlocked, true).firstOrNull { it.record.id == prayerId } ?: return null
        val tags = readTags(isSessionUnlocked).map { it.tag }.filter { it.id in item.tagIds }
        return PrayerPage.Loaded(
            item.record,
            item.cardTitle,
            tags,
            countPrayed(prayerId),
            isSessionUnlocked,
            shareLauncher.prayerButton(item.record),
        )
    }

    companion object {
        /** The Reminder row's words, in [context]'s locale and the device's 12 or 24 hour setting. */
        fun reminderSummary(prayer: PrayerRequestRecord, context: Context): String {
            if (!prayer.canNotify) return context.getString(R.string.off)
            val locale = context.resources.configuration.locales[0]
            // A day with no clock change, so that every hour of it exists.
            val clock = GregorianCalendar(
                2000,
                Calendar.JANUARY,
                1,
                prayer.notifyHour?.toInt() ?: 9,
                prayer.notifyMinute?.toInt() ?: 0,
            )
            val time = DateFormat.getTimeFormat(context).format(clock.time)
            return when (prayer.prayerFrequency) {
                PrayerFrequency.Daily -> context.getString(R.string.daily_at, time)
                PrayerFrequency.Weekly -> {
                    val day = prayer.notifyDayOfWeek
                    // 1.7.2 stores -1 for no day.
                    if (day != null && day in 0L..6L) {
                        val names = DateFormatSymbols.getInstance(locale).weekdays
                        context.getString(R.string.weekly_on_day_at, names[Calendar.SUNDAY + day.toInt()], time)
                    } else {
                        context.getString(R.string.weekly_at, time)
                    }
                }
                PrayerFrequency.Monthly -> {
                    val day = prayer.notifyDayOfMonth
                    if (day != null && day in 1L..31L) {
                        val ordinal = MessageFormat("{0,ordinal}", locale).format(arrayOf<Any>(day))
                        context.getString(R.string.monthly_on_the_day_at, ordinal, time)
                    } else {
                        context.getString(R.string.monthly_at, time)
                    }
                }
                PrayerFrequency.Yearly -> {
                    val pattern = DateFormat.getBestDateTimePattern(locale, "MMMd")
                    val day = dateOf(prayer.notifyDateTicks)?.let { SimpleDateFormat(pattern, locale).format(it) }
                    context.getString(R.string.yearly_on_date_at, day.orEmpty(), time)
                }
                PrayerFrequency.OneTime ->
                    context.getString(R.string.once_on_date_at, mediumDate(prayer.notifyDateTicks, context), time)
            }
        }

        /** The day of [ticks] in the device's medium date format, or nothing where there is no date to read. */
        fun mediumDate(ticks: Long?, context: Context): String =
            dateOf(ticks)?.let { DateFormat.getMediumDateFormat(context).format(it) }.orEmpty()

        private fun dateOf(ticks: Long?): Date? {
            if (ticks == null || ticks !in TicksDate.validTicks) return null
            val local = localDateTimeFromTicks(ticks)
            // Noon, because a clock change can skip a day's midnight.
            return GregorianCalendar(local.year, local.monthValue - 1, local.dayOfMonth, 12, 0).time
        }
    }
}
