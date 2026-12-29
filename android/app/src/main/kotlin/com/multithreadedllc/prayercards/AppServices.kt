package com.multithreadedllc.prayercards

import android.util.Log
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.RowCounts
import com.multithreadedllc.prayercards.prayerkit.data.prayerIds
import com.multithreadedllc.prayercards.prayerkit.data.rowCounts
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderScheduler
import com.multithreadedllc.prayercards.reminders.ReminderReconciler
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AppServices(
    private val databasePath: String,
    private val scope: CoroutineScope,
    private val preferences: AppPreferences,
    val diagnosticLog: DiagnosticLog,
    reminderCenter: (prayerIds: () -> List<Long>) -> ReminderCenter,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val openDatabase: (String) -> PrayerDatabase = ::PrayerDatabase,
) {
    sealed interface Phase {
        data object Opening : Phase
        data class Open(val counts: RowCounts) : Phase
        data object Failed : Phase
    }

    private val mutablePhase = MutableStateFlow<Phase>(Phase.Opening)
    val phase: StateFlow<Phase> = mutablePhase.asStateFlow()

    /** Set by a successful open and left open for as long as the process lives. */
    @Volatile
    var database: PrayerDatabase? = null
        private set

    private var openJob: Job? = null

    private val center = reminderCenter { checkNotNull(database).prayerIds() }

    private val reconciler = ReminderReconciler {
        ReminderScheduler(checkNotNull(database), preferences, center)
    }

    @Synchronized
    fun openIfNeeded(): Job = openJob ?: open()

    @Synchronized
    fun open(): Job {
        // The phase decides, not `Job.isActive`: the job is still active for a moment after it
        // posts `Failed`, and a "Try Again" in that moment has to open.
        openJob?.takeIf { phase.value != Phase.Failed }?.let { return it }
        mutablePhase.value = Phase.Opening
        return scope.launch(ioDispatcher) {
            mutablePhase.value = openAndCount()
            // Waited for, so that a rebuild asked for after this job runs after this one. Otherwise
            // this one could still be replacing the alarms when the update's receiver finishes.
            reconcileReminders().join()
        }.also { openJob = it }
    }

    /**
     * Sets the alarms again from the database, and does nothing until it is open. The caller can
     * wait for the returned job, and cancelling the caller leaves the rebuild running.
     */
    fun reconcileReminders(): Job = scope.launch(ioDispatcher) {
        if (phase.value !is Phase.Open) return@launch
        try {
            reconciler.reconcile()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // The class only, because an exception's message can quote a prayer.
            Log.e("AppServices", "The reminder rebuild failed: ${error.javaClass.simpleName}")
        }
    }

    /** Opens the database and rebuilds, then calls [finished], whether or not that worked. */
    fun rebuildRemindersAfterUpdate(finished: () -> Unit): Job = scope.launch(ioDispatcher) {
        try {
            openIfNeeded().join()
            reconcileReminders().join()
        } finally {
            finished()
        }
    }

    private fun openAndCount(): Phase = try {
        val opened = openDatabase(databasePath)
        try {
            Phase.Open(opened.rowCounts()).also { database = opened }
        } catch (error: Throwable) {
            opened.close()
            throw error
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w("AppServices", "Could not open the database", error)
        Phase.Failed
    }
}
