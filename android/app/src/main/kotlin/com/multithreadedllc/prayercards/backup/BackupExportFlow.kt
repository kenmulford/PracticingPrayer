package com.multithreadedllc.prayercards.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.text.input.TextFieldState
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.multithreadedllc.prayercards.empty
import com.multithreadedllc.prayercards.prayerkit.backup.BackupExporter
import com.multithreadedllc.prayercards.prayerkit.backup.BackupExporterError
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val AWAITED_FILE = "awaitedFile"
private const val PICKER_OPENED = "pickerOpened"

internal sealed interface BackupPhase {
    data object Idle : BackupPhase

    /** Asking what to do about the protected cards. */
    data object Choosing : BackupPhase

    data object PromptingPassphrase : BackupPhase

    /** Checking for protected cards, exporting, or writing the picked file. */
    data object Exporting : BackupPhase

    /** [file] is written and waits for the place that the person picks. */
    data class Saving(val file: File) : BackupPhase
}

/**
 * Back Up Now, from the check for protected cards to the file in the place that the person picks. Only the
 * awaited file and whether its picker was opened are saved, so that a new process can still write it.
 * The passphrase is held in memory only, never in the saved values, which the system writes to the device.
 * Call every function on the main thread.
 */
internal class BackupExportFlow(
    private val database: () -> PrayerDatabase,
    private val directory: File,
    resolver: ContentResolver,
    private val savedState: SavedStateHandle,
    private val hasConfidentialCards: (PrayerDatabase) -> Boolean = BackupExporter::hasConfidentialCards,
    private val openPicked: (Uri) -> OutputStream? = { resolver.openOutputStream(it, "wt") },
    private val deletePicked: (Uri) -> Unit = { DocumentsContract.deleteDocument(resolver, it) },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val awaited = savedState.get<String>(AWAITED_FILE)?.let(::ownFile)

    init {
        // A refused path is forgotten too, so that the flow is left as one that awaits nothing.
        if (awaited == null) takeAwaited()
    }

    private val mutablePhase = MutableStateFlow(awaited?.let { BackupPhase.Saving(it) } ?: BackupPhase.Idle)
    val phase: StateFlow<BackupPhase> = mutablePhase.asStateFlow()

    private val mutableShowsFailure = MutableStateFlow(false)
    val showsFailure: StateFlow<Boolean> = mutableShowsFailure.asStateFlow()

    /** The text of Protect Backup's field, which is here so that a new activity finds what was typed. */
    val passphrase = TextFieldState()

    // A process that ended with a copy on disk left every prayer in it, and only an awaited copy is wanted.
    private val cleanUp = if (awaited != null) {
        null
    } else {
        viewModelScope.launch(ioDispatcher) { directory.listFiles()?.forEach { it.delete() } }
    }

    fun backUpNow() {
        if (phase.value != BackupPhase.Idle) return
        mutablePhase.value = BackupPhase.Exporting
        viewModelScope.launch {
            val isProtected = try {
                withContext(ioDispatcher) { hasConfidentialCards(database()) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                fail()
                return@launch
            }
            if (isProtected) mutablePhase.value = BackupPhase.Choosing else export()
        }
    }

    fun chooseProtect() {
        if (phase.value == BackupPhase.Choosing) mutablePhase.value = BackupPhase.PromptingPassphrase
    }

    fun continueUnencrypted() {
        if (phase.value != BackupPhase.Choosing) return
        mutablePhase.value = BackupPhase.Exporting
        viewModelScope.launch { export(acknowledgingPlaintext = true) }
    }

    fun confirmPassphrase(entered: String) {
        if (phase.value != BackupPhase.PromptingPassphrase) return
        mutablePhase.value = BackupPhase.Exporting
        passphrase.empty()
        viewModelScope.launch { export(entered) }
    }

    fun cancel() {
        if (phase.value == BackupPhase.Choosing || phase.value == BackupPhase.PromptingPassphrase) {
            passphrase.empty()
            mutablePhase.value = BackupPhase.Idle
        }
    }

    fun dismissFailure() {
        mutableShowsFailure.value = false
    }

    /** The name for the save picker the first time it is asked for, so that one backup opens one picker. */
    fun takePickerName(): String? {
        val saving = phase.value as? BackupPhase.Saving ?: return null
        if (savedState.get<Boolean>(PICKER_OPENED) == true) return null
        savedState[PICKER_OPENED] = true
        return saving.file.name
    }

    fun pickerFailed() {
        val file = takeAwaited() ?: return
        file.delete()
        fail()
    }

    /** [uri] is null when the picker was closed. */
    fun onPickerResult(uri: Uri?) {
        val file = takeAwaited() ?: return
        if (uri == null) {
            file.delete()
            mutablePhase.value = BackupPhase.Idle
            return
        }
        mutablePhase.value = BackupPhase.Exporting
        viewModelScope.launch {
            // A write that stopped half way would leave a file that looks like a backup.
            val isWritten = withContext(NonCancellable + ioDispatcher) { write(file, uri) }
            if (isWritten) mutablePhase.value = BackupPhase.Idle else fail()
        }
    }

    // Forgotten before the write, so that a process ended during it does not wait for a second result.
    private fun takeAwaited(): File? {
        savedState.remove<Boolean>(PICKER_OPENED)
        return savedState.remove<String>(AWAITED_FILE)?.let(::ownFile)
    }

    // The export writes straight into its folder, so a path anywhere else is no copy of this flow's, and
    // writing it out or deleting it could lose the database.
    private fun ownFile(path: String): File? = try {
        File(path).takeIf { it.canonicalFile.parentFile == directory.canonicalFile }
    } catch (_: IOException) {
        null
    }

    private suspend fun export(passphrase: String? = null, acknowledgingPlaintext: Boolean = false) {
        cleanUp?.join()
        try {
            val file = withContext(ioDispatcher) {
                directory.mkdirs()
                BackupExporter.export(
                    database(),
                    passphrase = passphrase,
                    exportDirectory = directory,
                    temporaryDirectory = directory,
                    acknowledgingPlaintext = acknowledgingPlaintext,
                )
            }
            savedState[AWAITED_FILE] = file.path
            mutablePhase.value = BackupPhase.Saving(file)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: BackupExporterError.ConfidentialCardsPresent) {
            // A card was protected after the check.
            mutablePhase.value = BackupPhase.Choosing
        } catch (_: Exception) {
            fail()
        }
    }

    private fun write(file: File, uri: Uri): Boolean = try {
        checkNotNull(openPicked(uri)).use { output -> file.inputStream().use { it.copyTo(output) } }
        true
    } catch (_: Exception) {
        remove(uri)
        false
    } finally {
        file.delete()
    }

    private fun remove(uri: Uri) {
        try {
            deletePicked(uri)
        } catch (_: Exception) {
            // Not every provider allows a removal, and the write's failure is what shows.
        }
    }

    private fun fail() {
        mutableShowsFailure.value = true
        mutablePhase.value = BackupPhase.Idle
    }
}
