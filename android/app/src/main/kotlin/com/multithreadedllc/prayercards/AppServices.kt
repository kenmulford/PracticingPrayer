package com.multithreadedllc.prayercards

import android.util.Log
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.RowCounts
import com.multithreadedllc.prayercards.prayerkit.data.rowCounts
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

    @Synchronized
    fun openIfNeeded(): Job = openJob ?: open()

    @Synchronized
    fun open(): Job {
        // The phase decides, not `Job.isActive`: the job is still active for a moment after it
        // posts `Failed`, and a "Try Again" in that moment has to open.
        openJob?.takeIf { phase.value != Phase.Failed }?.let { return it }
        mutablePhase.value = Phase.Opening
        return scope.launch(ioDispatcher) { mutablePhase.value = openAndCount() }.also { openJob = it }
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
