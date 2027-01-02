package com.multithreadedllc.prayercards.backup

import android.text.format.DateFormat
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.deviceFormatted
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.KeptDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.Instant
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface GetBackStep {
    data object Idle : GetBackStep

    data class Confirming(val row: EarlierDataRow) : GetBackStep

    /** From the confirmation to the result, the owner check included. */
    data object Working : GetBackStep
}

/**
 * Getting an earlier database back, from the question to the replacement of the database. Call every function
 * on the main thread. Only a test gives the parameters after [directory].
 */
internal class GetBackFlow(
    private val services: AppServices,
    private val directory: File,
    private val availableBytes: (databaseFolder: File) -> Long = File::getUsableSpace,
    private val closeDatabase: (PrayerDatabase) -> Unit = PrayerDatabase::close,
    private val rename: (File, File) -> Boolean = File::renameTo,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val log: (String) -> Unit = { Log.w("GetBackFlow", it) },
) : ViewModel() {
    private val mutableStep = MutableStateFlow<GetBackStep>(GetBackStep.Idle)
    val step: StateFlow<GetBackStep> = mutableStep.asStateFlow()

    // A process that ended during a read left a copy there with every prayer in it.
    private val cleanUp = viewModelScope.launch(ioDispatcher) { directory.deleteRecursively() }

    /** "Get Back" of a row, which asks first and does nothing while a get-back is under way. */
    fun start(row: EarlierDataRow) {
        if (step.value == GetBackStep.Idle) mutableStep.value = GetBackStep.Confirming(row)
    }

    /** Cancel, system back and a tap outside the question. */
    fun cancel() {
        if (step.value is GetBackStep.Confirming) mutableStep.value = GetBackStep.Idle
    }

    /** "Get Back" of the question. */
    fun confirm() {
        val confirming = step.value as? GetBackStep.Confirming ?: return
        mutableStep.value = GetBackStep.Working
        viewModelScope.launch {
            try {
                if (passesOwnerCheck()) getBack(confirming.row.file)
            } finally {
                mutableStep.value = GetBackStep.Idle
            }
        }
    }

    // Not asked when nothing is protected, because on a device with no screen lock it offers to set a PIN.
    private suspend fun passesOwnerCheck(): Boolean {
        if (services.confidential.isUnlocked.value) return true
        cleanUp.join()
        val isProtected = withContext(ioDispatcher) { mayHoldProtected() }
        return !isProtected || services.confidential.verifyOwner(R.string.get_back_earlier_data)
    }

    // Every kept file counts, because older data can hold a card from before it was protected. One that was not
    // read counts as protected, because nothing is known about it. A damaged one cannot be got back.
    private fun mayHoldProtected(): Boolean {
        if (services.database?.let { KeptDatabase.holdsProtected(it) } == true) return true
        val kept = try {
            readKeptDatabases(File(services.databasePath), directory)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // The class only, because an exception's message can name a path or quote a prayer.
            log("Kept files unreadable: ${error.javaClass.simpleName}")
            return true
        }
        return kept.any { it.holdsProtected || it.reading == KeptDatabase.Reading.Unread }
    }

    private suspend fun getBack(keptFile: File) {
        services.replaceData(
            closeDatabase,
            rename,
            keepCurrent = true,
            invalidSource = RestoreFailure.DamagedEarlierData,
        ) { database ->
            PreparedRestore(
                BackupArchive.prepareKept(keptFile, database, availableBytes(checkNotNull(database.parentFile))),
                RestoreCompletion.EarlierData,
            )
        }?.join()
    }
}

/** When a kept file last changed, as its row, its button and the question about it say it. */
@Composable
internal fun keptDateAndTime(lastChanged: Instant): String {
    val date = deviceFormatted(lastChanged) { context ->
        DateFormat.getMediumDateFormat(context).format(Date.from(lastChanged))
    }
    val time = deviceFormatted(lastChanged) { context ->
        DateFormat.getTimeFormat(context).format(Date.from(lastChanged))
    }
    return stringResource(R.string.date_at_time, date, time)
}

/** The question of [flow]. It stands apart from the page, so that a new activity shows it again. */
@Composable
internal fun GetBackPresentation(flow: GetBackFlow) {
    val step by flow.step.collectAsStateWithLifecycle()
    (step as? GetBackStep.Confirming)?.let {
        GetBackWarning(it.row.lastChanged, onGetBack = flow::confirm, onCancel = flow::cancel)
    }
}

@Composable
private fun GetBackWarning(lastChanged: Instant, onGetBack: () -> Unit, onCancel: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.get_back_this_data),
        confirm = DialogAction(stringResource(R.string.get_back), onGetBack, destructive = true),
        onDismiss = onCancel,
        message = stringResource(R.string.get_back_message, keptDateAndTime(lastChanged)),
    )
}

/** The page is drawn too, because a preview of a dialog alone has no size to render. */
@FormFactorPreviews
@Composable
private fun GetBackWarningPreview() {
    PracticingPrayerTheme {
        Surface(Modifier.fillMaxSize()) {
            GetBackWarning(Instant.parse("2026-12-20T13:14:00Z"), onGetBack = {}, onCancel = {})
        }
    }
}
