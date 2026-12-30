package com.multithreadedllc.prayercards.sharing

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.prayers.ChangeFailure

/** The share sheet for [share], without the app's own share targets. */
private fun shareChooser(context: Context, share: PendingShare): Intent {
    val send = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TITLE, share.title)
    when (share) {
        is PendingShare.Text -> send
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, share.text)
            .putExtra(Intent.EXTRA_SUBJECT, share.title)
        is PendingShare.File -> {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.prayercards", share.file)
            send.setType(PRAYERCARD_TYPE)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // The sheet passes the grant on only for what the clip holds.
            send.clipData = ClipData.newRawUri(null, uri)
        }
    }
    val own = context.packageManager
        .queryIntentActivities(Intent(send).setPackage(context.packageName), PackageManager.ResolveInfoFlags.of(0))
        .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
    return Intent.createChooser(send, null)
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, own.toTypedArray())
}

/** Opens the share sheet for [pending] once, so that a rotation does not open it again. */
@Composable
internal fun ShareSheetEffect(pending: PendingShare?, onOpened: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(pending) {
        if (pending != null) {
            context.startActivity(shareChooser(context, pending))
            onOpened()
        }
    }
}

@Composable
internal fun ShareFailureDialog(failure: ChangeFailure?, onDismiss: () -> Unit) {
    if (failure != null) {
        CollectionErrorDialog(stringResource(R.string.couldnt_share), failure.message, onDismiss)
    }
}
