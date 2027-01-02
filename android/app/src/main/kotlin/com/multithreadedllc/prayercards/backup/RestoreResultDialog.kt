package com.multithreadedllc.prayercards.backup

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** What a restore came to. "OK", system back and a tap outside each run [onDismiss]. */
@Composable
internal fun RestoreResultDialog(result: RestoreResult, onDismiss: () -> Unit) {
    val title = when (result) {
        is RestoreFailure -> R.string.restore_failed
        is RestoreCompletion -> R.string.restore_complete
    }
    val message = when (result) {
        RestoreFailure.General -> R.string.restart_and_try_again
        RestoreFailure.InsufficientStorage -> R.string.free_up_storage
        RestoreFailure.InvalidBackup -> R.string.invalid_backup_file
        RestoreFailure.DamagedEarlierData -> R.string.earlier_data_damaged
        RestoreCompletion.Everything -> R.string.everything_restored
        RestoreCompletion.ProtectedCardsLeftOut -> R.string.protected_cards_not_restored
        RestoreCompletion.ProtectedCardsNotAdded -> R.string.protected_cards_restore_failed
        RestoreCompletion.EarlierData -> R.string.earlier_data_is_back
    }
    CollectionErrorDialog(stringResource(title), stringResource(message), onDismiss)
}

/** The page is drawn too, because a preview of a dialog alone has no size to render. */
@Composable
private fun ResultPreview(result: RestoreResult) {
    PracticingPrayerTheme {
        Surface(Modifier.fillMaxSize()) { RestoreResultDialog(result, onDismiss = {}) }
    }
}

@FormFactorPreviews
@Composable
private fun GeneralFailurePreview() = ResultPreview(RestoreFailure.General)

@FormFactorPreviews
@Composable
private fun InsufficientStoragePreview() = ResultPreview(RestoreFailure.InsufficientStorage)

@FormFactorPreviews
@Composable
private fun InvalidBackupPreview() = ResultPreview(RestoreFailure.InvalidBackup)

@FormFactorPreviews
@Composable
private fun EverythingPreview() = ResultPreview(RestoreCompletion.Everything)

@FormFactorPreviews
@Composable
private fun ProtectedCardsLeftOutPreview() = ResultPreview(RestoreCompletion.ProtectedCardsLeftOut)

@FormFactorPreviews
@Composable
private fun ProtectedCardsNotAddedPreview() = ResultPreview(RestoreCompletion.ProtectedCardsNotAdded)

@FormFactorPreviews
@Composable
private fun DamagedEarlierDataPreview() = ResultPreview(RestoreFailure.DamagedEarlierData)

@FormFactorPreviews
@Composable
private fun EarlierDataBackPreview() = ResultPreview(RestoreCompletion.EarlierData)
