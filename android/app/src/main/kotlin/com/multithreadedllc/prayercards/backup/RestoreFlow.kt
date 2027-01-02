package com.multithreadedllc.prayercards.backup

import android.content.ContentResolver
import android.content.res.Resources
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.empty
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialBackupError
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialBackupImporter
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialExportPayload
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a restore came to, which shows until the person closes it. */
internal sealed interface RestoreResult

internal enum class RestoreFailure : RestoreResult { General, InsufficientStorage, InvalidBackup, DamagedEarlierData }

internal enum class RestoreCompletion : RestoreResult {
    Everything,
    ProtectedCardsLeftOut,
    ProtectedCardsNotAdded,
    EarlierData,
}

/** A checked copy beside the database, and what to say once it has taken the database's place. */
internal class PreparedRestore(val copy: File, val completion: RestoreCompletion)

private const val AWAITED_PICK = "awaitedPick"
private const val COPY_NAME = "restore-import.pcrd"

internal enum class RestoreStep { Idle, Confirming, Picking, Checking, PromptingPassphrase, Restoring }

/**
 * Where the check of the typed passphrase stands. [refusals] counts the wrong ones, so that the dialog takes
 * the focus back after each.
 */
internal data class PassphraseCheck(
    val isRunning: Boolean = false,
    val isWrong: Boolean = false,
    val refusals: Int = 0,
)

/**
 * A restore, from the warning to the replacement of the database. Only that a picker result is awaited is
 * saved, so that a new process still checks the picked file. The passphrase is held in memory only.
 * [announce] speaks each wrong passphrase, with its words from [resources], which are the application's. Call
 * every function but [restore] on the main thread. Only a test gives the parameters after [savedState].
 */
internal class RestoreFlow(
    private val services: AppServices,
    private val directory: File,
    resolver: ContentResolver,
    private val resources: Resources,
    private val savedState: SavedStateHandle,
    private val availableBytes: (databaseFolder: File) -> Long = File::getUsableSpace,
    private val closeDatabase: (PrayerDatabase) -> Unit = PrayerDatabase::close,
    private val rename: (File, File) -> Boolean = File::renameTo,
    private val openPicked: (Uri) -> InputStream? = resolver::openInputStream,
    private val checkDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val announce: (message: String) -> Unit = HighPriorityAnnouncement::post,
) : ViewModel() {
    private val mutableStep = MutableStateFlow(
        if (savedState.contains(AWAITED_PICK)) RestoreStep.Picking else RestoreStep.Idle,
    )
    val step: StateFlow<RestoreStep> = mutableStep.asStateFlow()

    private val mutablePassphraseCheck = MutableStateFlow(PassphraseCheck())
    val passphraseCheck: StateFlow<PassphraseCheck> = mutablePassphraseCheck.asStateFlow()

    /** The text of Enter Passphrase's field, which is here so that a new activity finds what was typed. */
    val passphrase = TextFieldState()

    private val copy = directory.resolve(COPY_NAME)
    private var protectedPart: ByteArray? = null
    private var checking: Job? = null

    // A process that ended with a copy on disk left every prayer in it. A running restore reads its own.
    private val cleanUp = if (services.phase.value == AppServices.Phase.Restoring) {
        null
    } else {
        viewModelScope.launch(Dispatchers.IO) { directory.listFiles()?.forEach { it.delete() } }
    }

    /** "Restore from Backup…", which asks first and does nothing while a restore is under way. */
    fun start() {
        if (step.value == RestoreStep.Idle) mutableStep.value = RestoreStep.Confirming
    }

    /** "Restore" of the warning. True when the file picker is to open. */
    fun confirm(): Boolean {
        if (step.value != RestoreStep.Confirming) return false
        savedState[AWAITED_PICK] = true
        mutableStep.value = RestoreStep.Picking
        return true
    }

    /** Cancel, Close and system back, which stop the restore with nothing replaced. */
    fun cancel() {
        if (step.value == RestoreStep.Confirming || step.value == RestoreStep.PromptingPassphrase) stop()
    }

    fun pickerFailed() {
        if (takeAwaited()) refuse()
    }

    /** [uri] is null when the picker was closed. */
    fun onPickerResult(uri: Uri?) {
        if (!takeAwaited()) return
        if (uri == null) {
            mutableStep.value = RestoreStep.Idle
            return
        }
        mutableStep.value = RestoreStep.Checking
        viewModelScope.launch { stage(uri) }
    }

    /** Only decodes the protected part, so nothing is replaced whatever the passphrase is. */
    fun checkPassphrase(entered: String) {
        val blob = protectedPart
        if (step.value != RestoreStep.PromptingPassphrase || checking != null || blob == null) return
        mutablePassphraseCheck.update { it.copy(isRunning = true, isWrong = false) }
        checking = viewModelScope.launch {
            val cards = try {
                // Cancelled with the job, so that the result of a closed dialog's check is never seen.
                withContext(checkDispatcher) { ConfidentialBackupImporter.decode(blob, entered) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: ConfidentialBackupError.AuthenticationFailed) {
                // A failure of the check arrives even after the job is cancelled, unlike its result.
                ensureActive()
                checking = null
                passphrase.empty()
                mutablePassphraseCheck.update { PassphraseCheck(isWrong = true, refusals = it.refusals + 1) }
                announce(resources.getString(R.string.wrong_passphrase))
                return@launch
            } catch (error: Exception) {
                ensureActive()
                // The class only, because a message can quote the decrypted text.
                Log.w("RestoreFlow", "The protected part could not be read: ${error.javaClass.simpleName}")
                refuse()
                return@launch
            }
            checking = null
            handOver(cards, hasProtectedPart = true)
        }
    }

    fun restoreWithoutProtected() {
        if (step.value != RestoreStep.PromptingPassphrase || checking != null) return
        viewModelScope.launch { handOver(confidential = null, hasProtectedPart = true) }
    }

    /**
     * The app shows "Restoring…" once this returns, and [stagedArchive] is deleted however the restore
     * ends. Null, with nothing changed or deleted, while the database is not open or another restore runs.
     * [confidential] is the decoded protected part, and null when the backup holds none or it was left out.
     */
    fun restore(
        stagedArchive: File,
        confidential: ConfidentialExportPayload?,
        hasProtectedPart: Boolean,
    ): Job? = services.replaceData(closeDatabase, rename) { database ->
        try {
            val prepared = BackupArchive.prepare(
                archiveURL = stagedArchive,
                databaseURL = database,
                confidential = confidential,
                availableBytes = availableBytes(checkNotNull(database.parentFile)),
            )
            val completion = when {
                prepared.protectedCardsLeftOut -> RestoreCompletion.ProtectedCardsNotAdded
                hasProtectedPart && confidential == null -> RestoreCompletion.ProtectedCardsLeftOut
                else -> RestoreCompletion.Everything
            }
            PreparedRestore(prepared.copyURL, completion)
        } finally {
            // The copy holds all that the swap needs.
            stagedArchive.delete()
        }
    }

    private suspend fun stage(uri: Uri) {
        cleanUp?.join()
        val blob = try {
            withContext(Dispatchers.IO) {
                directory.mkdirs()
                checkNotNull(openPicked(uri)).use { picked -> copy.outputStream().use { picked.copyTo(it) } }
                BackupArchive.inspect(copy).confidentialPayload
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.w("RestoreFlow", "The picked file was refused: ${error.javaClass.simpleName}")
            refuse()
            return
        }
        protectedPart = blob
        if (blob == null) {
            handOver(confidential = null, hasProtectedPart = false)
        } else {
            mutableStep.value = RestoreStep.PromptingPassphrase
        }
    }

    /** Replaces the database once it is open, and drops the restore when it fails to open. */
    private suspend fun handOver(confidential: ConfidentialExportPayload?, hasProtectedPart: Boolean) {
        mutableStep.value = RestoreStep.Restoring
        passphrase.empty()
        val phase = services.phase.first { it == AppServices.Phase.Open || it == AppServices.Phase.Failed }
        if (phase == AppServices.Phase.Open) restore(copy, confidential, hasProtectedPart)?.join()
        stop()
    }

    // Forgotten as the result arrives, so that a process that ends later does not wait for a second one.
    private fun takeAwaited(): Boolean = savedState.remove<Boolean>(AWAITED_PICK) != null

    /** Ends the restore, with its copy and the passphrase forgotten. */
    private fun stop() {
        checking?.cancel()
        checking = null
        protectedPart = null
        passphrase.empty()
        mutablePassphraseCheck.value = PassphraseCheck()
        copy.delete()
        mutableStep.value = RestoreStep.Idle
    }

    private fun refuse() {
        stop()
        services.showRestoreResult(RestoreFailure.InvalidBackup)
    }
}
