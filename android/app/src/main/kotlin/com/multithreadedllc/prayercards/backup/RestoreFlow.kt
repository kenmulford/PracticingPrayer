package com.multithreadedllc.prayercards.backup

import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialExportPayload
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import java.io.File
import kotlinx.coroutines.Job

/** What a restore came to, which shows until the person closes it. */
internal sealed interface RestoreResult

internal enum class RestoreFailure : RestoreResult { General, InsufficientStorage, InvalidBackup }

internal enum class RestoreCompletion : RestoreResult { Everything, ProtectedCardsLeftOut, ProtectedCardsNotAdded }

/** A checked copy beside the database, and what to say once it has taken the database's place. */
internal class PreparedRestore(val copy: File, val completion: RestoreCompletion)

/**
 * The last step of a restore, which replaces the database with a staged backup's data. Only a test gives
 * the parameters after [services], to make one part fail.
 */
internal class RestoreFlow(
    private val services: AppServices,
    private val availableBytes: (databaseFolder: File) -> Long = File::getUsableSpace,
    private val closeDatabase: (PrayerDatabase) -> Unit = PrayerDatabase::close,
    private val rename: (File, File) -> Boolean = File::renameTo,
) {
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
}
