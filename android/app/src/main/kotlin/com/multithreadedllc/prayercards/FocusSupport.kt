package com.multithreadedllc.prayercards

import android.view.KeyEvent
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Material's Scaffold, with the top bar composed above the content in its body. Focus follows the order that
 * things are placed in, and Scaffold places its own top bar after its body.
 */
@Composable
internal fun PageScaffold(
    modifier: Modifier = Modifier,
    topBar: (@Composable () -> Unit)? = null,
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    /** The page's list, whose rows TalkBack's focus follows. */
    talkBackRows: ListRows? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val keptFocus = rememberSaveable { mutableStateOf<String?>(null) }
    val host = System.identityHashCode(LocalActivity.current)
    var keptIn by rememberSaveable { mutableIntStateOf(host) }
    // Only a recreation puts focus back. A return to the page would raise the keyboard of a search left open.
    val restored = remember {
        if (keptIn == host) keptFocus.value = null
        keptIn = host
        keptFocus
    }
    // A page that holds another, such as a screen with its list, keeps one place between them.
    val talkBack = LocalTalkBackPage.current ?: rememberTalkBackPage()
    talkBack.Rows(talkBackRows)
    CompositionLocalProvider(LocalKeptFocus provides restored, LocalTalkBackPage provides talkBack) {
        Scaffold(
            // TalkBack's focused node is read back by its test tag.
            modifier = modifier.semantics { testTagsAsResourceId = true },
            bottomBar = bottomBar,
            snackbarHost = snackbarHost,
            floatingActionButton = floatingActionButton,
            // A top bar pads for the status bar itself.
            contentWindowInsets = if (topBar == null) {
                contentWindowInsets
            } else {
                contentWindowInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
            },
        ) { padding ->
            if (topBar == null) {
                content(padding)
            } else {
                Column {
                    topBar()
                    val padded = contentWindowInsets.only(WindowInsetsSides.Top)
                    Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(padded)) { content(padding) }
                }
            }
        }
    }
}

/**
 * Tab and Shift+Tab move to the next and the previous control, so that a text field takes no tab character.
 * [onEnter], where it is given, is all that Enter does.
 */
@Composable
internal fun Modifier.fieldKeys(onEnter: (() -> Unit)? = null): Modifier {
    val focus = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        when {
            event.key == Key.Tab -> {
                if (event.type == KeyEventType.KeyDown) {
                    focus.moveFocus(if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
                }
                true
            }
            onEnter != null && (event.key == Key.Enter || event.key == Key.NumPadEnter) -> {
                if (event.type == KeyEventType.KeyUp) onEnter()
                true
            }
            else -> false
        }
    }
}

/** Keeps focus in a list as its rows come and go. Rows are known by their keys, never held by node. */
@Stable
internal class ListFocus {
    private val requesters = mutableMapOf<Any, FocusRequester>()
    private var focused: Any? = null

    // The row that has focus now, which [focused] still names after a reload took that row's node.
    private var present: Any? = null
    private var settled = emptyList<Any>()

    // Set during composition, so that a row on its way out can tell that it is leaving.
    var keys = emptyList<Any>()

    /** For the screen's floating button, which takes focus when the list empties. */
    val fallback = FocusRequester()

    fun requester(key: Any): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun onRowFocus(key: Any, hasFocus: Boolean) {
        if (hasFocus) {
            focused = key
            present = key
        } else {
            onRowGone(key)
            if (focused == key && key in keys) focused = null
        }
    }

    fun onRowGone(key: Any) {
        if (present == key) present = null
    }

    fun settle(rows: List<Any>, focusManager: FocusManager, moves: Boolean = true) {
        val before = settled
        settled = rows
        if (!moves) return
        val held = focused ?: return
        if (held in rows) {
            // Asking a row that has focus would move it to the row's first control, away from a later field.
            if (held != present) requester(held).requestFocus(FocusDirection.Enter)
            return
        }
        focused = null
        val at = before.indexOf(held)
        if (at < 0) return
        val neighbor = before.drop(at + 1).firstOrNull { it in rows } ?: before.take(at).lastOrNull { it in rows }
        if (neighbor != null && requester(neighbor).requestFocus(FocusDirection.Enter)) return
        if (!fallback.requestFocus(FocusDirection.Enter)) focusManager.moveFocus(FocusDirection.Next)
    }
}

/** [keys] name the list's rows in order, and are null while the list loads. */
@Composable
internal fun rememberListFocus(keys: List<Any>?): ListFocus {
    val list = remember { ListFocus() }
    val focusManager = LocalFocusManager.current
    val reader = screenReader()
    list.keys = keys ?: emptyList()
    LaunchedEffect(keys) {
        // TalkBack's own place moves the input focus where it is on, and the two would pull apart.
        if (keys != null) list.settle(keys, focusManager, moves = !reader.isOn)
    }
    return list
}

/**
 * For the outermost modifier of one row. [keepsFocus] is false for a row whose fields keep their own focus
 * through a rebuilt activity, which the row's name would replace.
 */
@Composable
internal fun ListFocus.row(key: Any, keepsFocus: Boolean = true): Modifier {
    DisposableEffect(this, key) { onDispose { onRowGone(key) } }
    val row = Modifier.focusRequester(requester(key)).onFocusChanged { onRowFocus(key, it.hasFocus) }
    // A row's TalkBack stop goes on the node that takes its click, which is inside this one.
    return if (keepsFocus) row.keptAfterRebuild("row-$key") else row
}

/**
 * The modifiers of a Previous and a Next button. Focus that is on Previous when the first step disables it
 * moves to Next.
 */
@Composable
internal fun stepFocus(isFirst: Boolean): Pair<Modifier, Modifier> {
    val next = remember { FocusRequester() }
    var wasOnPrevious by remember { mutableStateOf(false) }
    LaunchedEffect(isFirst) {
        if (isFirst && wasOnPrevious) {
            wasOnPrevious = false
            next.requestFocus()
        }
    }
    val previous = Modifier.onFocusChanged {
        // Focus that a disabled button drops is not focus that the person moved.
        if (it.isFocused) wasOnPrevious = true else if (!isFirst) wasOnPrevious = false
    }
    return previous to Modifier.focusRequester(next)
}

/**
 * Makes Escape do what system back does in the dialog or sheet window that this is composed in. A dialog's own
 * Escape goes to its dismiss request past every back handler, and a bottom sheet ignores it.
 */
@Composable
internal fun EscapeActsAsBack() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        val original = window?.callback
        if (window == null || original == null) return@DisposableEffect onDispose {}
        val callback = object : Window.Callback by original {
            private var isDown = false

            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode != KeyEvent.KEYCODE_ESCAPE) return original.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    isDown = true
                } else if (event.action == KeyEvent.ACTION_UP && isDown) {
                    // A press that began in another window, as in a menu that it closed, does nothing here.
                    isDown = false
                    if (!event.isCanceled) {
                        view.findViewTreeOnBackPressedDispatcherOwner()?.onBackPressedDispatcher?.onBackPressed()
                    }
                }
                return true
            }
        }
        window.callback = callback
        onDispose { if (window.callback === callback) window.callback = original }
    }
}
