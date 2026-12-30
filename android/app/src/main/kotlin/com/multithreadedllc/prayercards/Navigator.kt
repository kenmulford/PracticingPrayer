package com.multithreadedllc.prayercards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.serialization.NavKeySerializer
import java.util.UUID
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Tells apart what this process saved, because the database generation restarts at zero with it. */
private val PROCESS = UUID.randomUUID().toString()

/**
 * The last rise of the database generation that the stacks were cleared for, and the count of those
 * clearings.
 */
@Serializable
internal data class Reset(val process: String = "", val generation: Int = 0, val epoch: Int = 0)

/** One back stack for each destination and the destination that shows, all of which survive process death. */
class Navigator internal constructor(
    private val selected: MutableState<NavKey>,
    private val stacks: Map<AppTab, NavBackStack<NavKey>>,
    private val reset: MutableState<Reset>,
) {
    /** The destination that shows. */
    val tab: AppTab get() = selected.value as AppTab

    /**
     * Changes when the database is replaced. It is part of each entry's content key, so the state
     * that a screen saved before the change is dropped.
     */
    internal val epoch: Int get() = reset.value.epoch

    private var pendingTop by mutableStateOf<AppTab?>(null)

    internal fun stack(destination: AppTab): List<NavKey> = stacks.getValue(destination)

    /** Whether an editor is on top of the destination that shows. */
    internal val showsEditor: Boolean get() = stacks.getValue(tab).lastOrNull() is EditorRoute

    /** Opens a page or an editor over the screens of the destination that shows. */
    fun open(key: NavKey) {
        // A second tap can arrive before the screen that the first one opened covers its row.
        val stack = stacks.getValue(tab)
        if (stack.lastOrNull() != key) stack.add(key)
    }

    /** Shows [destination], or returns it to the top of its first screen when it already shows. */
    fun select(destination: AppTab) {
        if (destination != tab) {
            selected.value = destination
            return
        }
        cutToFirstScreen(destination)
        pendingTop = destination
    }

    /** Takes [key]'s page off its destination, wherever it sits, because a screen can be on top of it by then. */
    fun close(key: NavKey) {
        stacks.values.forEach { stack -> stack.removeAll { it == key } }
    }

    /** Goes up one screen, or from another destination's first screen to Home. */
    fun goBack() {
        val stack = stacks.getValue(tab)
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else selected.value = AppTab.Home
    }

    /** Goes up from [from]'s page, and does nothing once it left the top, as after a second tap. */
    fun goBack(from: NavKey) {
        if (stacks.getValue(tab).lastOrNull() == from) goBack()
    }

    internal fun isScrollToTopPending(destination: AppTab) = pendingTop == destination

    internal fun scrollToTopStarted() {
        pendingTop = null
    }

    /** Whether the stacks are cleared for [generation], so that no screen made before it can still show. */
    internal fun isClearedFor(generation: Int): Boolean {
        val last = reset.value
        return generation <= if (last.process == PROCESS) last.generation else 0
    }

    /** Clears every stack when [generation] rose in this process since the last clearing. */
    internal fun onDatabaseGeneration(generation: Int) {
        if (isClearedFor(generation)) return
        AppTab.entries.forEach(::cutToFirstScreen)
        selected.value = AppTab.Home
        pendingTop = null
        reset.value = Reset(PROCESS, generation, reset.value.epoch + 1)
    }

    private fun cutToFirstScreen(destination: AppTab) {
        val stack = stacks.getValue(destination)
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
}

@Composable
internal fun rememberNavigator(): Navigator {
    val selected = rememberSerializable(stateSerializer = NavKeySerializer<NavKey>()) {
        mutableStateOf<NavKey>(AppTab.Home)
    }
    val stacks = AppTab.entries.associateWith { rememberNavBackStack(it) }
    val reset = rememberSerializable(stateSerializer = Reset.serializer()) { mutableStateOf(Reset()) }
    return remember(selected, reset) { Navigator(selected, stacks, reset) }
}

/**
 * Runs [scrollToTop] once after [destination] was tapped again, also when the screen composes after
 * the tap. A destination's first screen calls it with the action that shows its first item and
 * expands its top bar.
 */
@Composable
fun ScrollToTopEffect(navigator: Navigator, destination: AppTab, scrollToTop: suspend () -> Unit) {
    val latest by rememberUpdatedState(scrollToTop)
    LaunchedEffect(navigator, destination) {
        snapshotFlow { navigator.isScrollToTopPending(destination) }.filter { it }.collect {
            navigator.scrollToTopStarted()
            // Apart from the collection, because a touch that stops the scroll cancels its coroutine.
            launch { latest() }
        }
    }
}
