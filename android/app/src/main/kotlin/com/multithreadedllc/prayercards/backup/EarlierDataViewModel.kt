package com.multithreadedllc.prayercards.backup

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.KeptDatabase
import java.io.File
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A kept file as the page draws it, which holds no name that is in the file. [counts] is null when unknown. */
internal data class EarlierDataRow(val file: File, val lastChanged: Instant, val counts: KeptDatabase.Counts?)

/** The kept files beside [databaseFile], read through [workDirectory], which is emptied first. */
internal fun readKeptDatabases(databaseFile: File, workDirectory: File): List<KeptDatabase> {
    // A process that ended during a read left a copy there with every prayer in it.
    workDirectory.deleteRecursively()
    return BackupArchive.keptDatabases(databaseFile, workDirectory)
}

/** The "Earlier data found" rows, none until every file is read. [read] blocks, so it runs on [dispatcher]. */
internal class EarlierDataViewModel(
    private val session: ConfidentialSession,
    private val read: () -> List<KeptDatabase>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val log: (String) -> Unit = { Log.w("EarlierData", it) },
) : ViewModel() {
    private val mutableRows = MutableStateFlow(emptyList<EarlierDataRow>())
    val rows: StateFlow<List<EarlierDataRow>> = mutableRows.asStateFlow()

    init {
        viewModelScope.launch {
            val files = readFiles()
            // Counted again at each change, so that a lock takes the unlocked counts down.
            session.isUnlocked.collect { isUnlocked ->
                mutableRows.value = files.map { EarlierDataRow(it.file, it.lastChanged, it.counts(isUnlocked)) }
            }
        }
    }

    private suspend fun readFiles(): List<KeptDatabase> = try {
        withContext(dispatcher) { read() }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        // The class only, because an exception's message can name a path or quote a prayer.
        log("Kept files unreadable: ${error.javaClass.simpleName}")
        emptyList()
    }
}
