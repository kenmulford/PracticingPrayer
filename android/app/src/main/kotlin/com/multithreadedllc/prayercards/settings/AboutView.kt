package com.multithreadedllc.prayercards.settings

import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.PageScaffold
import com.multithreadedllc.prayercards.NamesPane
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.sharing.fileSendIntent
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PRIVACY_URL = "https://practicingprayerapp.com/privacy"
private const val WEBSITE_URL = "https://practicingprayerapp.com"

/** The folder of the cache that `res/xml/diagnostic_paths.xml` names. */
private const val SHARED_FOLDER = "diagnostics"

private val ARTWORK_SIZE = 64.dp

/** What the app is and where to read more about it, and the diagnostic log for the person to send. */
@Composable
fun AboutView(
    log: DiagnosticLog,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    showsNavigateUp: Boolean = true,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val shareTitle = stringResource(R.string.diagnostic_log)
    val installed = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    // Saved, so that the send row is there when the scroll position is restored.
    var hasEntries by rememberSaveable { mutableStateOf(false) }

    NamesPane(stringResource(R.string.about))
    LifecycleResumeEffect(log) {
        val check = scope.launch {
            hasEntries = withContext(Dispatchers.IO) {
                log.trim()
                log.hasEntries()
            }
        }
        onPauseOrDispose { check.cancel() }
    }

    AboutContent(
        versionName = installed.versionName.orEmpty(),
        versionCode = PackageInfoCompat.getLongVersionCode(installed),
        showSendDiagnostics = hasEntries,
        onNavigateUp = onNavigateUp,
        onOpenLink = { address ->
            try {
                uriHandler.openUri(address)
            } catch (_: IllegalArgumentException) {
                // Nothing on the device opens it, so the page stays as it is.
            }
        },
        onSendDiagnostics = {
            scope.launch {
                val copy = withContext(Dispatchers.IO) { copyForSharing(log.file, context.cacheDir) }
                if (copy != null) context.startActivity(shareChooser(context, copy, shareTitle))
            }
        },
        modifier = modifier,
        showsNavigateUp = showsNavigateUp,
    )
}

/**
 * A copy, because a provider path names a folder and the folder of the log also holds the database.
 * Null when the log cannot be copied.
 */
private fun copyForSharing(log: File, cacheDir: File): File? = try {
    log.copyTo(cacheDir.resolve(SHARED_FOLDER).resolve(log.name), overwrite = true)
} catch (_: IOException) {
    null
}

private fun shareChooser(context: Context, copy: File, title: String): Intent =
    Intent.createChooser(fileSendIntent(context, "diagnostics", copy, "text/plain", title), title)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AboutContent(
    versionName: String,
    versionCode: Long,
    showSendDiagnostics: Boolean,
    onNavigateUp: () -> Unit,
    onOpenLink: (String) -> Unit,
    onSendDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    showsNavigateUp: Boolean = true,
) {
    PageScaffold(
        modifier = modifier,
        snackbarHost = { AppSnackbarHost() },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.about)) },
                navigationIcon = {
                    if (showsNavigateUp) {
                        IconButton(onClick = onNavigateUp, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                            Icon(
                                painterResource(R.drawable.ic_arrow_back),
                                contentDescription = stringResource(R.string.navigate_up),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding),
            state = rememberLazyListState(),
            contentPadding = innerPadding,
        ) {
            item(key = "header") { Header(versionName, versionCode, Modifier.indexCardWidth()) }
            item(key = "links-divider") { HorizontalDivider(Modifier.indexCardWidth()) }
            item(key = "privacy") {
                AboutRow(
                    title = R.string.privacy_policy,
                    onClick = { onOpenLink(PRIVACY_URL) },
                    modifier = Modifier.indexCardWidth(),
                    trailingContent = { LeavesTheAppArrow() },
                )
            }
            item(key = "website") {
                AboutRow(
                    title = R.string.website,
                    onClick = { onOpenLink(WEBSITE_URL) },
                    modifier = Modifier.indexCardWidth(),
                    trailingContent = { LeavesTheAppArrow() },
                )
            }
            if (showSendDiagnostics) {
                item(key = "send-divider") { HorizontalDivider(Modifier.indexCardWidth()) }
                item(key = "send") {
                    AboutRow(
                        title = R.string.send_diagnostic_info,
                        onClick = onSendDiagnostics,
                        modifier = Modifier.indexCardWidth(),
                    )
                }
            }
        }
    }
}

/** Read by TalkBack as one item, which says nothing for the artwork. */
@Composable
private fun Header(versionName: String, versionCode: Long, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painterResource(R.drawable.app_artwork),
            contentDescription = null,
            modifier = Modifier
                .size(ARTWORK_SIZE)
                .clip(RoundedCornerShape(ARTWORK_SIZE * 22 / 96)),
        )
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.version_and_build, versionName, versionCode.toString()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.about_description),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AboutRow(
    @StringRes title: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    // The width limit goes on a box, because TalkBack's bounds of a ListItem ignore its modifier's.
    Box(modifier) {
        ListItem(
            headlineContent = { Text(stringResource(title)) },
            modifier = Modifier.focusRing(RectangleShape).clickable(role = Role.Button, onClick = onClick),
            trailingContent = trailingContent,
            colors = ListItemDefaults.colors(headlineColor = PracticingPrayerTheme.colors.accentText),
        )
    }
}

@Composable
private fun LeavesTheAppArrow() {
    Icon(painterResource(R.drawable.ic_arrow_outward), contentDescription = null)
}

@Composable
private fun AboutPreviewPage(showSendDiagnostics: Boolean) {
    PracticingPrayerTheme {
        AboutContent(
            versionName = "2.0.0",
            versionCode = 2_000_000,
            showSendDiagnostics = showSendDiagnostics,
            onNavigateUp = {},
            onOpenLink = {},
            onSendDiagnostics = {},
        )
    }
}

@FormFactorPreviews
@Composable
private fun AboutPreview() = AboutPreviewPage(showSendDiagnostics = false)

@FormFactorPreviews
@Composable
private fun AboutWithDiagnosticsPreview() = AboutPreviewPage(showSendDiagnostics = true)
