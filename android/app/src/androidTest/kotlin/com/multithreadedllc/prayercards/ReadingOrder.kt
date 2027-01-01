package com.multithreadedllc.prayercards

import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule

/**
 * The nodes of the active window as a screen reader is given them. Compose gives its reading order and its focus
 * only to a service that the system lists as enabled, which UiAutomation is not, so each window is first made to
 * answer it.
 */
internal fun ComposeTestRule.screenNodes(): List<AccessibilityNodeInfo> {
    val windows = onAllNodes(isRoot()).fetchSemanticsNodes().mapNotNull { it.root }
    runOnUiThread { windows.forEach { it.forceAccessibilityForTesting(true) } }
    val automation = instrumentation.uiAutomation
    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
    return automation.rootInActiveWindow?.subtree().orEmpty()
}

internal fun AccessibilityNodeInfo.subtree(): List<AccessibilityNodeInfo> =
    listOf(this) + (0 until childCount).flatMap { getChild(it)?.subtree().orEmpty() }

/** What a screen reader says for the node itself. */
internal val AccessibilityNodeInfo.words: String get() = (contentDescription ?: text)?.toString().orEmpty()

/**
 * What a screen reader says as it stops on the node: its own words, or else those of the parts below it that it
 * does not stop on, where a description replaces their text.
 */
internal val AccessibilityNodeInfo.spokenWords: String
    get() = words.ifEmpty {
        val parts = parts()
        parts.firstOrNull { it.contentDescription != null }?.words
            ?: parts.map { it.words }.filter { it.isNotEmpty() }.joinToString(", ")
    }

private fun AccessibilityNodeInfo.parts(): List<AccessibilityNodeInfo> =
    (0 until childCount).mapNotNull { getChild(it) }
        .filterNot { it.isScreenReaderFocusable }
        .flatMap { listOf(it) + it.parts() }

/** These nodes in the order that a screen reader moves through them, which Compose gives by naming the next one. */
internal fun List<AccessibilityNodeInfo>.inReadingOrder(): List<AccessibilityNodeInfo> {
    val following = mapNotNull { it.traversalBefore }.toSet()
    var node = firstOrNull { it.traversalBefore != null && it !in following }
    val read = LinkedHashSet<AccessibilityNodeInfo>()
    while (node != null && read.add(node)) node = node.traversalBefore
    return read.toList()
}
