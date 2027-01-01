package com.multithreadedllc.prayercards.backup

import android.content.ActivityNotFoundException
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.BoundOverlayWindow
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.PageScaffold
import com.multithreadedllc.prayercards.NamesPane
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.detailPaneMetadata
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isInTwoPanes
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.topBarHeight
import com.multithreadedllc.prayercards.ui.AppModalBottomSheet
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import java.io.File

internal fun EntryProviderScope<NavKey>.backupEntry(
    services: AppServices,
    flow: BackupExportFlow,
    restore: RestoreFlow,
    getBack: GetBackFlow,
    navigator: Navigator,
) {
    entry<SettingsRoute.Backup>(metadata = detailPaneMetadata(AppTab.Settings)) { key ->
        val context = LocalContext.current.applicationContext
        // Owned by the page's entry, so that each visit reads once and a rotation or a fold keeps the list.
        val earlierData = viewModel {
            EarlierDataViewModel(
                services.confidential,
                read = { readKeptDatabases(File(services.databasePath), context.cacheDir.resolve("Kept")) },
            )
        }
        BackupRestoreView(
            flow,
            restore,
            getBack,
            earlierData,
            onNavigateUp = { navigator.goBack(key) },
            showsNavigateUp = !isInTwoPanes(),
        )
    }
}

@Composable
internal fun BackupRestoreView(
    flow: BackupExportFlow,
    restore: RestoreFlow,
    getBack: GetBackFlow,
    earlierData: EarlierDataViewModel,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    showsNavigateUp: Boolean = true,
) {
    val phase by flow.phase.collectAsStateWithLifecycle()
    val restoreStep by restore.step.collectAsStateWithLifecycle()
    val getBackStep by getBack.step.collectAsStateWithLifecycle()
    // Not while its question only asks, so that keyboard focus can return to the row's button at Cancel.
    val isGettingBack = getBackStep == GetBackStep.Working
    BackupRestoreContent(
        isBusy = phase != BackupPhase.Idle || isGettingBack,
        isRunning = phase == BackupPhase.Exporting,
        onBackUpNow = flow::backUpNow,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
        showsNavigateUp = showsNavigateUp,
        restoreGroup = { RestoreSection(restore, isDisabled = isGettingBack) },
        earlierData = {
            EarlierDataSection(
                earlierData,
                isBusy = phase != BackupPhase.Idle || restoreStep != RestoreStep.Idle || isGettingBack,
                onGetBack = getBack::start,
            )
        },
    )
}

/** [restoreGroup] stands under the Backup group, and [earlierData] under that. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupRestoreContent(
    isBusy: Boolean,
    isRunning: Boolean,
    onBackUpNow: () -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
    showsNavigateUp: Boolean = true,
    restoreGroup: @Composable () -> Unit = {},
    earlierData: @Composable () -> Unit = {},
) {
    val isLarge = isLargeText()
    NamesPane(stringResource(R.string.backup_and_restore))
    PageScaffold(
        modifier = modifier,
        snackbarHost = { AppSnackbarHost() },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.backup_and_restore),
                        maxLines = if (isLarge) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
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
                expandedHeight = topBarHeight(isLarge),
            )
        },
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .indexCardWidth(),
        ) {
            GroupHeading(R.string.backup)
            BackUpButton(isBusy, isRunning, onBackUpNow)
            GroupNote(R.string.export_data_description)
            restoreGroup()
            earlierData()
        }
    }
}

@Composable
internal fun GroupHeading(@StringRes label: Int) {
    Text(
        stringResource(label),
        modifier = Modifier
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp)
            .semantics { heading() },
        color = PracticingPrayerTheme.colors.accentText,
        style = MaterialTheme.typography.titleSmall,
    )
}

/** The words under a group, which say what its button does. */
@Composable
internal fun GroupNote(@StringRes text: Int) {
    Text(
        stringResource(text),
        modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun BackUpButton(isBusy: Boolean, isRunning: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = !isBusy,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .heightIn(min = 56.dp)
            // On the button and not the indicator, so that a screen reader finds one node.
            .semantics {
                if (isRunning) progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            }.keepsFocus("back-up").focusRing(CircleShape),
    ) {
        if (isRunning) {
            AppProgressIndicator(
                Modifier.size(ButtonDefaults.IconSize).clearAndSetSemantics {},
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                painterResource(R.drawable.ic_upload_file),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
        }
        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.back_up_now), textAlign = TextAlign.Center, style = ButtonTextStyle)
    }
}

/**
 * The sheet, the passphrase dialog, the failure dialog and the save picker of [flow]. It stands apart from
 * the page, so that the picker's launcher is registered again in a new activity, whichever page shows then.
 */
@Composable
internal fun BackupPresentation(flow: BackupExportFlow) {
    // The system keeps the unknown .pcrd extension only under this type, and adds no second one.
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
        flow::onPickerResult,
    )
    val phase by flow.phase.collectAsStateWithLifecycle()
    val showsFailure by flow.showsFailure.collectAsStateWithLifecycle()

    // Only while resumed, because the system can drop a start from the background without an error.
    LifecycleResumeEffect(flow, phase) {
        flow.takePickerName()?.let { name ->
            try {
                picker.launch(name)
            } catch (_: ActivityNotFoundException) {
                flow.pickerFailed()
            }
        }
        onPauseOrDispose {}
    }

    if (phase == BackupPhase.Choosing) {
        BackupChoiceSheet(
            onProtect = flow::chooseProtect,
            onContinueUnencrypted = flow::continueUnencrypted,
            onCancel = flow::cancel,
        )
    }
    if (phase == BackupPhase.PromptingPassphrase) {
        PassphraseSheet(Use.ProtectBackup, flow.passphrase, onConfirm = flow::confirmPassphrase, onClose = flow::cancel)
    }
    if (showsFailure) BackupFailedDialog(flow::dismissFailure)
}

@Composable
private fun BackupFailedDialog(onDismiss: () -> Unit) {
    CollectionErrorDialog(title = stringResource(R.string.backup_failed), message = null, onDismiss = onDismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupChoiceSheet(onProtect: () -> Unit, onContinueUnencrypted: () -> Unit, onCancel: () -> Unit) {
    AppModalBottomSheet(
        onDismissRequest = onCancel,
        // With a half-open step, one back or one swipe would stop there and not close the sheet.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        BoundOverlayWindow()
        BackupChoiceContent(onProtect, onContinueUnencrypted, onCancel)
    }
}

/** The inside of the sheet, apart so that a preview can draw it, which has no window for a sheet. */
@Composable
private fun BackupChoiceContent(onProtect: () -> Unit, onContinueUnencrypted: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(
            stringResource(R.string.backup_includes_confidential_cards),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .semantics { heading() },
        )
        SheetRow(R.string.protect_with_passphrase, onProtect)
        SheetRow(R.string.continue_unencrypted, onContinueUnencrypted)
        SheetRow(R.string.cancel, onCancel)
    }
}

@Composable
private fun SheetRow(label: Int, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        modifier = Modifier.focusRing(RectangleShape).clickable(role = Role.Button, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun PagePreview(isBackingUp: Boolean = false, isChecking: Boolean = false) {
    PracticingPrayerTheme {
        BackupRestoreContent(
            isBusy = isBackingUp,
            isRunning = isBackingUp,
            onBackUpNow = {},
            onNavigateUp = {},
            restoreGroup = { RestoreGroup(isBusy = isChecking, isChecking = isChecking, onRestore = {}) },
        )
    }
}

@FormFactorPreviews
@Composable
private fun BackupRestorePreview() = PagePreview()

@FormFactorPreviews
@Composable
private fun BackupRestoreRunningPreview() = PagePreview(isBackingUp = true)

@FormFactorPreviews
@Composable
private fun BackupRestoreCheckingPreview() = PagePreview(isChecking = true)

@FormFactorPreviews
@Composable
private fun BackupChoicePreview() {
    PreviewPage {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            BackupChoiceContent({}, {}, {})
        }
    }
}

@FormFactorPreviews
@Composable
private fun BackupFailedPreview() {
    PracticingPrayerTheme {
        Surface(Modifier.fillMaxSize()) {
            BackupFailedDialog {}
        }
    }
}
