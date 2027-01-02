package com.multithreadedllc.prayercards

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.os.Build
import android.view.Gravity
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

private val DialogMaxWidth = 560.dp

internal val DialogMargin = 16.dp

private const val SCRIM_ALPHA = 0.5f

/** The name of the field with the focus in a dialog, which outlives a rebuilt activity. */
internal val LocalKeptFocus = compositionLocalOf<MutableState<String?>?> { null }

/**
 * The one container of the screens that cover the app: full screen below 600 dp, and from 600 dp a dialog
 * centered over a scrim, as [LocalFoldLayout] says. It opens no window, so the caller's dialog has to cover the
 * screen. Both forms are one tree with other modifiers, so that a change between them keeps all that [content]
 * remembers.
 *
 * TalkBack announces [title]. [onCloseRequest] is what Close does, which a tap on the scrim does too.
 */
@Composable
internal fun AdaptiveDialog(
    title: String,
    onCloseRequest: () -> Unit,
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = { AppSnackbarHost() },
    content: @Composable () -> Unit,
) {
    val layout = LocalFoldLayout.current
    val isCentered = layout.hasRail
    val keptFocus = rememberSaveable { mutableStateOf<String?>(null) }
    // A window of its own has its own place for TalkBack.
    val talkBack = rememberTalkBackPage()
    val close by rememberUpdatedState(onCloseRequest)
    DialogSystemBars(overScrim = isCentered)
    FoldFocusWindow()
    // The scrim is drawn here, so that it can be tapped and each form has the same one.
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect { window?.setDimAmount(0f) }

    val dialogFold = dialogFold()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize().then(dialogFold.placement)) {
        val insets = WindowInsets.safeDrawing
        val direction = LocalLayoutDirection.current
        val edges = with(density) {
            WindowEdges(
                left = insets.getLeft(this, direction).toDp(),
                top = insets.getTop(this).toDp(),
                right = insets.getRight(this, direction).toDp(),
                bottom = insets.getBottom(this).toDp(),
            )
        }
        val size = DpSize(maxWidth, maxHeight)
        val region = DialogRegion.pick(
            window = size,
            edges = edges,
            fold = dialogFold.fold,
            isCentered = isCentered,
            isRightToLeft = direction == LayoutDirection.Rtl,
        )
        val page = MaterialTheme.colorScheme.background
        val scrim = MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA)
        val keyboard = WindowInsets.ime.getBottom(density).toFloat()
        Box(
            if (isCentered) {
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(page, Offset(0f, this.size.height - keyboard), Size(this.size.width, keyboard))
                        drawRect(scrim)
                    }
                    // No semantics, so that TalkBack finds nothing here.
                    .pointerInput(Unit) { detectTapGestures { close() } }
            } else {
                Modifier.placed(region.paint, size).background(page)
            },
        )
        Box(
            Modifier
                .placed(region.content, size)
                .consumeWindowInsets(insets)
                .padding(if (isCentered) DialogMargin else 0.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = if (isCentered) {
                    Modifier.widthIn(max = DialogMaxWidth).fillMaxWidth()
                } else {
                    Modifier.fillMaxSize()
                }.semantics {
                    paneTitle = title
                    testTagsAsResourceId = true
                },
                shape = if (isCentered) MaterialTheme.shapes.extraLarge else RectangleShape,
                color = page,
            ) {
                CompositionLocalProvider(
                    LocalKeptFocus provides keptFocus,
                    LocalTalkBackPage provides talkBack,
                    LocalSnackbarInDialog provides true,
                ) {
                    Column {
                        topBar()
                        Box(
                            Modifier.weight(1f, fill = !isCentered).fillMaxWidth(),
                            propagateMinConstraints = true,
                        ) {
                            content()
                        }
                        snackbarHost()
                    }
                }
            }
        }
    }
}

/** The window's fold in the coordinates of content in a dialog. That content takes [placement]. */
internal class DialogFold(val fold: FoldLayout.Fold?, val placement: Modifier)

/**
 * The fold of [LocalFoldLayout] as a dialog sees it. It is in the app window's coordinates, and a dialog has a
 * window of its own, so the shift between the two is read where [DialogFold.placement] lands.
 */
@Composable
internal fun dialogFold(): DialogFold {
    var shift by remember { mutableStateOf(DpOffset.Zero) }
    val appView = LocalActivity.current?.window?.decorView
    val density = LocalDensity.current
    val placement = Modifier.onGloballyPositioned {
        if (appView == null) return@onGloballyPositioned
        val onScreen = IntArray(2).also(appView::getLocationOnScreen)
        val own = it.positionOnScreen()
        shift = with(density) { DpOffset((onScreen[0] - own.x).toDp(), (onScreen[1] - own.y).toDp()) }
    }
    return DialogFold(LocalFoldLayout.current.fold?.shifted(shift), placement)
}

private fun Modifier.placed(rect: DpRect, window: DpSize): Modifier = fillMaxSize().absolutePadding(
    left = rect.left,
    top = rect.top,
    right = window.width - rect.right,
    bottom = window.height - rect.bottom,
)

private fun FoldLayout.Fold.shifted(by: DpOffset): FoldLayout.Fold = copy(
    bounds = DpRect(bounds.left + by.x, bounds.top + by.y, bounds.right + by.x, bounds.bottom + by.y),
)

/**
 * [keptAfterRebuild], on a control that TalkBack can also be brought back to by [name], as after a dialog that it
 * opened.
 */
internal fun Modifier.keepsFocus(name: String): Modifier = keptAfterRebuild(name).talkBackStop(name)

/**
 * The click of a control whose [open] puts a page in the place of its [AdaptiveDialog], which takes that
 * dialog's content out of the composition. TalkBack and the keyboard come back to the control's [name] as
 * the content returns.
 */
@Composable
internal fun opensPage(name: String, open: () -> Unit): () -> Unit {
    val kept = LocalKeptFocus.current
    val talkBack = LocalTalkBackPage.current
    return {
        // A touch moves no focus, so without this the text field that had it would take it back, and scroll to itself.
        kept?.value = name
        talkBack?.leaveFrom(name)
        open()
    }
}

/**
 * Gives a text field the focus again when it had it before the activity was rebuilt. [name] tells the fields of
 * one [AdaptiveDialog] apart. Outside one it does nothing.
 */
internal fun Modifier.keptAfterRebuild(name: String): Modifier = composed {
    val kept = LocalKeptFocus.current ?: return@composed Modifier
    val requester = remember { FocusRequester() }
    var hadFocus by remember { mutableStateOf(false) }
    val activity = LocalActivity.current
    val page = LocalTalkBackPage.current
    LaunchedEffect(Unit) {
        if (kept.value == name) requester.requestFocus()
    }
    Modifier.focusRequester(requester).onFocusChanged {
        // A field reports that it has no focus as it appears, which must not drop the saved name.
        if (it.hasFocus) {
            hadFocus = true
            kept.value = name
        } else if (hadFocus) {
            hadFocus = false
            // Nor may the takedown of the old screen in a rebuild, or of content that a page takes the place of,
            // because what comes next reads this very state.
            val isReadAgain = activity?.isChangingConfigurations == true || page?.isLeaving == true
            if (kept.value == name && !isReadAgain) kept.value = null
        }
    }
}

/** The side of a separating fold that dialogs and sheets keep to, or null where no fold separates the screen. */
@Composable
internal fun overlayRegion(): DpRect? {
    val fold = LocalFoldLayout.current.fold?.takeIf { it.isSeparating } ?: return null
    val app = LocalActivity.current?.window?.decorView ?: return null
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val bars = ViewCompat.getRootWindowInsets(app)
        ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        ?: Insets.NONE
    return with(density) {
        DialogRegion.pick(
            window = DpSize(app.width.toDp(), app.height.toDp()),
            edges = WindowEdges(bars.left.toDp(), bars.top.toDp(), bars.right.toDp(), bars.bottom.toDp()),
            fold = fold,
            isCentered = false,
            isRightToLeft = direction == LayoutDirection.Rtl,
        ).content
    }
}

/**
 * Goes in the content of every dialog and sheet that has a window of its own, and keeps that window to
 * [overlayRegion], [margin] inside it. With a [dimAmount] the system darkens all of the screen behind the
 * window, for a window that draws its scrim inside itself. It does nothing where no fold separates the screen.
 */
// The region is in the window's own coordinates, so its left is left in a right-to-left locale too.
@SuppressLint("RtlHardcoded")
@Composable
internal fun BoundOverlayWindow(margin: Dp = DialogMargin, dimAmount: Float? = null) {
    EscapeActsAsBack()
    FoldFocusWindow()
    val region = overlayRegion() ?: return
    val view = LocalView.current
    val window = generateSequence(view.parent) { it.parent }
        .filterIsInstance<DialogWindowProvider>()
        .firstOrNull()?.window ?: return
    val bounds = with(LocalDensity.current) {
        IntRect(
            (region.left + margin).roundToPx(),
            (region.top + margin).roundToPx(),
            (region.right - margin).roundToPx(),
            (region.bottom - margin).roundToPx(),
        )
    }
    DisposableEffect(window, bounds, dimAmount) {
        val before = WindowManager.LayoutParams().apply { copyFrom(window.attributes) }
        fun bind() {
            if (dimAmount != null) {
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setDimAmount(dimAmount)
            }
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            window.attributes = window.attributes.apply {
                gravity = Gravity.TOP or Gravity.LEFT
                x = bounds.left
                y = bounds.top
                width = bounds.width
                height = bounds.height
                // The region already leaves the system bars out, and only the keyboard may still shorten it.
                if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = android.view.WindowInsets.Type.ime()
            }
        }
        // A dialog sets its own size again as it recomposes.
        val keep = ViewTreeObserver.OnGlobalLayoutListener {
            val now = window.attributes
            if (now.width != bounds.width || now.height != bounds.height) bind()
        }
        bind()
        view.viewTreeObserver.addOnGlobalLayoutListener(keep)
        onDispose {
            view.viewTreeObserver.removeOnGlobalLayoutListener(keep)
            // Onto the attributes of now, because the other flags may have changed since the copy, such as
            // FLAG_SECURE, which writing the whole copy back would undo.
            window.attributes = window.attributes.apply {
                gravity = before.gravity
                x = before.x
                y = before.y
                width = before.width
                height = before.height
                if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = before.fitInsetsTypes
                this.dimAmount = before.dimAmount
                val bound = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND
                flags = (flags and bound.inv()) or (before.flags and bound)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdaptiveDialogPreviewPage(isCentered: Boolean) {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
        LocalFoldLayout provides FoldLayout(hasRail = isCentered),
    ) {
        PracticingPrayerTheme {
            AdaptiveDialog(
                title = "New Prayer",
                onCloseRequest = {},
                topBar = { TopAppBar(title = { Text("New Prayer") }) },
            ) {
                NameField(
                    rememberTextFieldState("Strength for physical therapy"),
                    "Title",
                    Modifier.padding(16.dp),
                )
            }
        }
    }
}

@Preview(name = "Full screen light", widthDp = 411, heightDp = 891)
@Preview(name = "Full screen dark", widthDp = 411, heightDp = 891, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Full screen large text", widthDp = 411, heightDp = 891, fontScale = 2f)
@Composable
private fun FullScreenDialogPreview() = AdaptiveDialogPreviewPage(isCentered = false)

@Preview(name = "Centered light", widthDp = 1280, heightDp = 800)
@Preview(name = "Centered dark", widthDp = 1280, heightDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Centered large text", widthDp = 673, heightDp = 841, fontScale = 2f)
@Composable
private fun CenteredDialogPreview() = AdaptiveDialogPreviewPage(isCentered = true)
