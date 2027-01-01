package com.multithreadedllc.prayercards

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDate
import java.time.LocalTime

/**
 * The frame of every editor: a top bar with Close, [title] and [saveLabel] over the caller's fields, which
 * scroll. While [showsProgress], a progress indicator stands in the place of the save button. A caller whose
 * content scrolls itself passes [scrolls] false, and then also sets the padding and the spacing.
 *
 * It opens no window, and [AdaptiveDialog] gives it its form. The host puts it in a dialog with
 * `usePlatformDefaultWidth = false` and `decorFitsSystemWindows = false`, and that dialog's own dismiss request
 * takes system back while [isChanged] is false. [onClose] serves Close and the scrim on an unchanged editor, and
 * "Discard Changes".
 * [snackbarHost] shows messages over the fields and above the keyboard.
 * [title] takes up to [titleLines] lines, and the bar grows to hold them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScaffold(
    title: String,
    isChanged: Boolean,
    saveEnabled: Boolean,
    isSaving: Boolean,
    onSave: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    saveLabel: String = stringResource(R.string.save),
    showsProgress: Boolean = false,
    snackbarHost: @Composable () -> Unit = { AppSnackbarHost() },
    scrolls: Boolean = true,
    titleLines: Int = 1,
    content: @Composable ColumnScope.() -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = isChanged,
        onBackCompleted = { asking = true },
    )
    val close = { if (isChanged) asking = true else onClose() }
    // Or a dialog's own Escape would close a changed form without asking.
    EscapeActsAsBack()
    val page = MaterialTheme.colorScheme.surface
    val titleHeight = with(LocalDensity.current) {
        MaterialTheme.typography.titleLarge.lineHeight.toDp() * titleLines
    }
    AdaptiveDialog(
        title = title,
        onCloseRequest = close,
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = titleLines, overflow = TextOverflow.Ellipsis) },
                expandedHeight = maxOf(TopAppBarDefaults.TopAppBarExpandedHeight, titleHeight),
                navigationIcon = {
                    IconButton(onClick = close, modifier = Modifier.talkBackStop("close").focusRing(CircleShape, TouchTargetMargin)) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                    }
                },
                actions = {
                    if (showsProgress) {
                        AppProgressIndicator(
                            Modifier.padding(horizontal = 12.dp).size(24.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        TextButton(
                            modifier = Modifier.talkBackStop("save").focusRing(CircleShape, 0.dp, TouchTargetMargin),
                            onClick = onSave,
                            enabled = saveEnabled && !isSaving,
                            colors = accentTextButtonColors(),
                        ) {
                            Text(saveLabel)
                        }
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = page),
            )
        },
        snackbarHost = snackbarHost,
    ) {
        Column(
            modifier = if (scrolls) {
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
            } else {
                Modifier
            },
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
    HighPriorityAnnouncementHost()
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            confirmButton = {
                BoundOverlayWindow()
                TextButton(
                    modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin),
                    onClick = {
                        asking = false
                        onClose()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.discard_changes)) }
            },
            dismissButton = {
                TextButton(onClick = { asking = false }, colors = accentTextButtonColors(), modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
                    Text(stringResource(R.string.keep_editing))
                }
            },
        )
    }
}

/**
 * The [form] of an editor, which leaves the composition while [isPageOpen], so that a page composed beside it
 * has its place in the editor's dialog, and TalkBack and the keyboard reach only that page. What [form] saves,
 * such as its scroll position, is kept for its return.
 */
@Composable
internal fun FormUnderPage(isPageOpen: Boolean, form: @Composable () -> Unit) {
    val saved = rememberSaveableStateHolder()
    if (!isPageOpen) saved.SaveableStateProvider("form", form)
}

/** An editor's button that deletes what it shows. */
@Composable
internal fun ColumnScope.DeleteButton(@StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 56.dp).keepsFocus("delete").focusRing(CircleShape),
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Text(stringResource(label), textAlign = TextAlign.Center, style = ButtonTextStyle)
    }
}

/** For a text button in the "Accent as text" color, because `primary` is too faint for small text in light. */
@Composable
internal fun accentTextButtonColors(): ButtonColors =
    ButtonDefaults.textButtonColors(contentColor = PracticingPrayerTheme.colors.accentText)

/**
 * A dialog is its own window, which the activity's system bar icon color does not reach, and it starts
 * with light icons, which would vanish into a light page.
 */
@Composable
internal fun DialogSystemBars(overScrim: Boolean = false) {
    val view = LocalView.current
    val lightPage = !overScrim && MaterialTheme.colorScheme.surface.luminance() > 0.5f
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightPage
            isAppearanceLightNavigationBars = lightPage
        }
    }
}

@FormFactorPreviews
@Composable
private fun EditorScaffoldPreview() {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
    ) {
        PracticingPrayerTheme {
            EditorScaffold(
                title = "New Prayer",
                isChanged = false,
                saveEnabled = true,
                isSaving = false,
                onSave = {},
                onClose = {},
            ) {
                NameField(rememberTextFieldState("Strength for physical therapy"), "Title")
                DateField("Date", LocalDate.of(2026, 3, 9), onDateChange = {})
                TimeField("Time", LocalTime.of(9, 0), onTimeChange = {})
            }
        }
    }
}
