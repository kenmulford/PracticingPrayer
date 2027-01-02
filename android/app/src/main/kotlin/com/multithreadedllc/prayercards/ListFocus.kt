package com.multithreadedllc.prayercards

import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay

/** The name of the words of an empty, no-results or error state. */
internal const val STATE_WORDS = "state-words"

// Unlike across kinds, because two panes put the rows of two lists in one window.
internal fun prayerStop(id: Long): String = "prayer-$id"

internal fun cardStop(id: Long): String = "card-$id"

internal fun collectionStop(id: Long): String = "collection-$id"

internal fun tagStop(id: Long): String = "tag-$id"

// Compose tells TalkBack of a focus change only on a node that it has already reported, and it can leave 100 ms
// between its looks at what moved on screen.
internal const val SEEN_MILLIS = 150L

private const val LANDED_MILLIS = 2 * SEEN_MILLIS

// A control that has not appeared by then is gone, and must not take focus when it comes back later.
private const val REQUEST_MILLIS = 1_000L

/**
 * Where focus goes for the row at [focused] as a list changes from [before] to [after]: the row itself while
 * [after] has it, else the first later row of [before] that is left, else the last earlier one, else [none].
 * Null when [focused] is no row of either.
 */
internal fun replacementFocus(before: List<String>, after: List<String>, focused: String, none: String): String? {
    if (focused in after) return focused
    val at = before.indexOf(focused)
    if (at < 0) return null
    val kept = after.toSet()
    return neighbor(before, at) { it in kept } ?: none
}

/** What takes the place of the item at [at]: the first later one of [items] that [isLeft], else the last earlier one. */
internal fun <T> neighbor(items: List<T>, at: Int, isLeft: (T) -> Boolean): T? =
    items.drop(at + 1).firstOrNull(isLeft) ?: items.take(at).lastOrNull(isLeft)

/**
 * A list as TalkBack's focus follows it. [items] has the name of each row in order, and null for each other item
 * of [list], and is null while the list is not read. [none] is where focus goes when no row is left. [open]
 * names the row whose page shows beside the list.
 */
data class ListRows(
    val items: List<String?>?,
    val list: LazyListState? = null,
    val none: String = STATE_WORDS,
    val open: String? = null,
) {
    val names: List<String>? = items?.filterNotNull()
}

/** What TalkBack is doing, which a UI test stands in for. */
internal interface ScreenReader {
    val isOn: Boolean

    /** The name of what has TalkBack's focus in this window, "" for a thing with no name, null for nothing. */
    fun focusedName(): String?
}

internal val LocalScreenReader = staticCompositionLocalOf<ScreenReader?> { null }

@Composable
internal fun screenReader(): ScreenReader {
    val given = LocalScreenReader.current
    val view = LocalView.current
    return remember(given, view) { given ?: ViewScreenReader(view) }
}

private class ViewScreenReader(private val view: View) : ScreenReader {
    private val manager = view.context.getSystemService(AccessibilityManager::class.java)

    override val isOn: Boolean
        get() = manager?.isTouchExplorationEnabled == true

    override fun focusedName(): String? {
        val node = view.accessibilityNodeProvider?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) ?: return null
        return node.viewIdResourceName.orEmpty()
    }
}

private class FocusRequest(val name: String) {
    var isDone = false
}

/**
 * TalkBack's place on one page or dialog. As the page is covered it notes what has focus, and it puts focus back
 * there, or on the row that took its place, when the page is uncovered or its rows change.
 */
@Stable
internal class TalkBackPage(
    // The focused name and then the rows shown with it.
    private val saved: MutableState<ArrayList<String>?>,
    val reader: ScreenReader,
) {
    private val stops = mutableMapOf<String, Int>()
    private var rows by mutableStateOf<ListRows?>(null)
    private var isUncovered by mutableStateOf(false)
    private var request by mutableStateOf<FocusRequest?>(null)
    private var shown: List<String>? = null

    // The row that focus was on, or is on its way to, while the rows are read again.
    private var waiting: String? = null

    /** True once a page is taking this one's place, which takes this one out of the composition. */
    var isLeaving = false
        private set

    fun requestFor(name: String): Any? = request?.takeIf { it.name == name && reader.isOn }

    fun isDone(asked: Any): Boolean = (asked as FocusRequest).isDone

    fun done(asked: Any) {
        (asked as FocusRequest).isDone = true
    }

    fun add(name: String) {
        stops[name] = (stops[name] ?: 0) + 1
    }

    fun remove(name: String) {
        val left = (stops[name] ?: return) - 1
        if (left == 0) stops.remove(name) else stops[name] = left
    }

    /** Takes focus to [name], or to its replacement among the rows [before] that name was one of. */
    fun returnTo(name: String, before: List<String>) {
        if (reader.isOn) saved.value = ArrayList(listOf(name) + before)
    }

    /** Notes [name] as what opened a page that takes this one's place, for focus to come back to. */
    fun leaveFrom(name: String) {
        isLeaving = true
        returnTo(name, emptyList())
    }

    /** Drops a return that is due, for a choice that puts focus somewhere itself. */
    fun forget() {
        saved.value = null
    }

    // Nothing focused keeps a return that is still due, because another window may hold TalkBack already. A page
    // that is covered keeps its note, because its rows leave the screen before it is disposed, and TalkBack is
    // on the page above by then. So does one that is leaving, whose stops are gone by the time it is disposed.
    private fun cover() {
        if (!reader.isOn || !isUncovered || isLeaving) return
        val name = reader.focusedName() ?: return
        saved.value = if (name in stops) ArrayList(listOf(name) + shown.orEmpty()) else null
    }

    private suspend fun comeBack() {
        val record = saved.value ?: return
        if (!isUncovered || !reader.isOn) return
        val before = record.drop(1)
        val now = rows
        val names = now?.names
        if (before.isNotEmpty() && names == null) return
        val name = record.first()
        val target = if (now == null || names == null) name else replacementFocus(before, names, name, now.none) ?: name
        delay(SEEN_MILLIS)
        focus(target)
        // Kept until the focus has landed, so that a row that leaves or a window that opens meanwhile starts
        // over from it.
        delay(LANDED_MILLIS)
        saved.value = null
    }

    private suspend fun read(now: ListRows, focused: String?) {
        val names = now.names
        if (names == null) {
            if (focused != null && shown?.contains(focused) == true) waiting = focused
            return
        }
        val before = shown
        // Nothing has focus while the focus that was last asked for is on its way.
        val row = waiting ?: focused ?: request?.takeIf { !it.isDone }?.name
        shown = names
        // A first read moves nothing, and a return that is due places focus by itself.
        val moves = before != null && isUncovered && saved.value == null && reader.isOn
        val target = if (moves && row != null) replacementFocus(before.orEmpty(), names, row, now.none) else null
        waiting = target
        if (target == null) return
        delay(SEEN_MILLIS)
        focus(target)
        waiting = null
    }

    private suspend fun focus(name: String) {
        if (reader.focusedName() == name) return
        val at = rows?.items?.indexOf(name) ?: -1
        val list = rows?.list
        if (list != null && at >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == at }) list.scrollToItem(at)
        request = FocusRequest(name)
    }

    // The list follows its first row by key, which would scroll it along with a row that moved in the order.
    private fun keepScrollPlace(now: ListRows) {
        val list = now.list ?: return
        val old = rows?.names ?: return
        val new = now.names ?: return
        if (!reader.isOn || old == new) return
        val kept = new.toSet()
        val had = old.toSet()
        if (old.filter { it in kept } != new.filter { it in had }) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
    }

    @Composable
    fun Rows(now: ListRows?) {
        if (now == null) return
        val names = now.names
        // Read in composition, which is before the old rows leave.
        val focused = remember(names) {
            Snapshot.withoutReadObservation { if (reader.isOn) reader.focusedName() else null }
        }
        SideEffect {
            Snapshot.withoutReadObservation {
                keepScrollPlace(now)
                rows = now
            }
        }
        LaunchedEffect(this, names) { read(now, focused) }
        // A page beside the list closes without covering it.
        var opened by remember { mutableStateOf(now.open) }
        LaunchedEffect(this, now.open) {
            val was = opened
            opened = now.open
            if (was != null && now.open == null && isUncovered) returnTo(was, shown.orEmpty())
        }
    }

    @Composable
    fun Watch() {
        val view = LocalView.current
        val window = LocalWindowInfo.current
        var isResumed by remember { mutableStateOf(false) }
        LifecycleResumeEffect(this) {
            isResumed = true
            onPauseOrDispose {
                isResumed = false
                cover()
            }
        }
        // The listener runs before TalkBack follows the new window, which the state read below does not.
        DisposableEffect(view, this) {
            val listener = ViewTreeObserver.OnWindowFocusChangeListener { if (!it) cover() }
            view.viewTreeObserver.addOnWindowFocusChangeListener(listener)
            onDispose { view.viewTreeObserver.removeOnWindowFocusChangeListener(listener) }
        }
        val uncovered = isResumed && window.isWindowFocused
        SideEffect { isUncovered = uncovered }
        LaunchedEffect(this, isUncovered, saved.value, rows?.names) { comeBack() }
        LaunchedEffect(request) {
            val asked = request ?: return@LaunchedEffect
            delay(REQUEST_MILLIS)
            if (!asked.isDone) request = null
        }
    }
}

internal val LocalTalkBackPage = compositionLocalOf<TalkBackPage?> { null }

@Composable
internal fun rememberTalkBackPage(): TalkBackPage {
    val reader = screenReader()
    val saved = rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    val page = remember(reader) { TalkBackPage(saved, reader) }
    page.Watch()
    return page
}

/**
 * Makes a control or row one that TalkBack can be brought back to by [name]. It goes on the node that TalkBack
 * focuses, ahead of that node's click.
 */
internal fun Modifier.talkBackStop(name: String): Modifier = composed {
    val page = LocalTalkBackPage.current ?: return@composed Modifier
    DisposableEffect(page, name) {
        page.add(name)
        onDispose { page.remove(name) }
    }
    val tag = Modifier.testTag(name)
    val asked = page.requestFor(name) ?: return@composed tag
    val requester = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(asked) {
        if (page.isDone(asked)) return@LaunchedEffect
        delay(SEEN_MILLIS)
        // Asking for focus that it already has says nothing to TalkBack.
        if (hasFocus) focusManager.clearFocus()
        requester.requestFocus()
        page.done(asked)
    }
    tag.focusRequester(requester).onFocusChanged { hasFocus = it.hasFocus }.focusable()
}
