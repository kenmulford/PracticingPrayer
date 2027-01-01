package com.multithreadedllc.prayercards

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModel
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Starts the test tag of each page, which tells apart equal elements of two pages. */
internal const val PAGE_TAG_PREFIX = "page-"

// A page that the new layout builds draws its rows after its first frame, and a screen reader focuses an element
// of its own as a window appears.
private const val FOCUS_SETTLE_MILLIS = 500L

/**
 * What finds an element again in another layout, which gives it another node. [index] tells apart the elements
 * that are alike in all else.
 */
internal data class FoldFocusName(
    val tag: String?,
    val words: List<String>,
    val isClickable: Boolean,
    val isHeading: Boolean,
    val isField: Boolean,
    val page: String?,
    val index: Int = 0,
)

/** The activity's, so that the name outlives an activity that a fold builds again, and never saved. */
internal class FoldFocusMemory : ViewModel() {
    private var focused: FoldFocusName? = null

    /** The element that gets the screen reader's focus back. */
    var target by mutableStateOf<FoldFocusName?>(null)
        private set

    fun focused(name: FoldFocusName?) {
        focused = name
    }

    // The first name held stays, because a screen reader focuses something of its own in a new layout.
    fun hold() {
        if (target == null) target = focused
    }

    fun release() {
        target = null
    }
}

internal val LocalFoldFocus = staticCompositionLocalOf<FoldFocusMemory?> { null }

/**
 * Holds the focused element as [layout] changes or a fold builds the activity again, and lets it go once
 * [isReady] screens have had time to draw it.
 */
@Composable
internal fun HoldFoldFocus(memory: FoldFocusMemory, layout: FoldLayout, isReady: Boolean) {
    val activity = LocalActivity.current ?: return
    val shown = remember { arrayOf(layout) }
    SideEffect {
        if (shown[0] != layout) {
            shown[0] = layout
            memory.hold()
        }
    }
    // A fold that builds the activity again composes this afresh, with the memory of the old one. Not as the
    // old one stops, because a fold can stop it for the screen going off before it is built again.
    DisposableEffect(memory) {
        memory.hold()
        onDispose {}
    }
    val target = memory.target
    LaunchedEffect(target, isReady) {
        if (target == null || !isReady) return@LaunchedEffect
        // A new activity is told of a hinge after its first frame.
        withTimeoutOrNull(HINGE_WAIT_MILLIS) {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).first()
        }
        delay(FOCUS_SETTLE_MILLIS)
        memory.release()
    }
}

/**
 * Goes in each window that a fold can rearrange. It records the element that a screen reader focuses, and
 * puts that focus back on the element that is held. It gives no input focus, so it raises no keyboard.
 */
@Composable
internal fun FoldFocusWindow() {
    val memory = LocalFoldFocus.current ?: return
    val view = LocalView.current
    DisposableEffect(view, memory) {
        val host = view.parent as? ViewGroup
        host?.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
            override fun onRequestSendAccessibilityEvent(
                host: ViewGroup,
                child: View,
                event: AccessibilityEvent,
            ): Boolean {
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) {
                    memory.focused(view.focusedName())
                }
                return super.onRequestSendAccessibilityEvent(host, child, event)
            }
        })
        onDispose { host?.setAccessibilityDelegate(null) }
    }
    val target = memory.target
    LaunchedEffect(view, target) {
        if (target == null) return@LaunchedEffect
        if (view.context.getSystemService(AccessibilityManager::class.java)?.isEnabled != true) return@LaunchedEffect
        // Every frame until the name is let go, because the new layout can still move the element to another node.
        while (true) {
            withFrameNanos {}
            // Only in the top window, because this would move the focus to under a dialog.
            if (!view.hasWindowFocus()) continue
            val id = view.foldElements().firstOrNull { it.second == target }?.first ?: continue
            view.accessibilityNodeProvider?.performAction(id, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        }
    }
}

private fun View.focusedName(): FoldFocusName? {
    val provider = accessibilityNodeProvider ?: return null
    val focused = provider.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) ?: return null
    return foldElements().firstOrNull { provider.createAccessibilityNodeInfo(it.first) == focused }?.second
}

// Each element that a screen reader can name, with the id of its node.
private fun View.foldElements(): List<Pair<Int, FoldFocusName>> {
    val owner = (this as? RootForTest)?.semanticsOwner ?: return emptyList()
    val seen = mutableMapOf<FoldFocusName, Int>()
    return owner.getAllSemanticsNodes(mergingEnabled = true).mapNotNull { node ->
        val config = node.config
        val tag = config.getOrNull(SemanticsProperties.TestTag)
        // Not what is typed in a field, which its label and place name without it.
        val words = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        val isField = SemanticsActions.SetText in config
        if (tag == null && words.isEmpty() && !isField) return@mapNotNull null
        val name = FoldFocusName(
            tag = tag,
            words = words,
            isClickable = SemanticsActions.OnClick in config,
            isHeading = SemanticsProperties.Heading in config,
            isField = isField,
            page = node.page(),
        )
        val index = seen[name] ?: 0
        seen[name] = index + 1
        node.id to name.copy(index = index)
    }
}

private fun SemanticsNode.page(): String? = generateSequence(this) { it.parent }
    .firstNotNullOfOrNull { node ->
        node.config.getOrNull(SemanticsProperties.TestTag)?.takeIf { it.startsWith(PAGE_TAG_PREFIX) }
    }
