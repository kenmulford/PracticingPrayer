package com.multithreadedllc.prayercards.sharing

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import java.io.File

/**
 * An intent that sends [file] of the app's provider [authority], named after the package, and grants the
 * receiver read access to it.
 */
internal fun fileSendIntent(context: Context, authority: String, file: File, type: String, title: String): Intent {
    val address = FileProvider.getUriForFile(context, "${context.packageName}.$authority", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType(type)
        .putExtra(Intent.EXTRA_STREAM, address)
        .putExtra(Intent.EXTRA_TITLE, title)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The chooser passes the read grant on only for what the clip data holds.
    send.clipData = ClipData.newRawUri(title, address)
    return send
}

/** [since] from API 33, which added the queries that take their flags as an object, and [before] below it. */
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU, lambda = 0)
internal inline fun <T> fromApi33(since: () -> T, before: () -> T): T =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) since() else before()

private fun PackageManager.activitiesFor(intent: Intent): List<ResolveInfo> = fromApi33(
    since = { queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0)) },
    before = { queryIntentActivities(intent, 0) },
)

/** The share sheet for [share], without the app's own share targets. */
private fun shareChooser(context: Context, share: PendingShare): Intent {
    val send = when (share) {
        is PendingShare.Text -> Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TITLE, share.title)
            .putExtra(Intent.EXTRA_TEXT, share.text)
            .putExtra(Intent.EXTRA_SUBJECT, share.title)
        is PendingShare.File ->
            fileSendIntent(context, "prayercards", share.file, PRAYERCARD_TYPE, share.title)
    }
    val own = context.packageManager
        .activitiesFor(Intent(send).setPackage(context.packageName))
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
