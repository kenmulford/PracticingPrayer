package com.multithreadedllc.prayercards

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.toSize
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A message with the key of the page that sent it, and then the keys under that page on the back stack. */
private class PageMessage(
    override val message: String,
    val pages: List<Any>,
    val isSpoken: Boolean,
) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Short
}

/** A host on screen. [page] is the key of the entry that holds it, and [isDialog] is for one that covers the app. */
private class SnackbarPlace(val page: Any?, val isDialog: Boolean) {
    var left by mutableFloatStateOf(0f)
}

private class SnackbarQueue(val scope: CoroutineScope) {
    val hostState = SnackbarHostState()
    val isLocked = MutableStateFlow(false)

    // In the order they came on screen, so that the last dialog's is the one in front.
    val places = mutableStateListOf<SnackbarPlace>()
}

/** The one queue of result messages, such as "Archived 2 cards", as one page sends to it. */
@Stable
class AppSnackbar private constructor(private val queue: SnackbarQueue, private val pages: List<Any>) {
    // It outlives every screen, so a message sent as a screen closes is still shown.
    constructor(scope: CoroutineScope = MainScope()) : this(SnackbarQueue(scope), emptyList())

    val hostState: SnackbarHostState get() = queue.hostState

    /** The same queue, for the page whose key comes first in [pages], before the keys under it. */
    internal fun from(pages: List<Any>) = AppSnackbar(queue, pages)

    /** Shows [message] and speaks it at once through the announcer, which says it whether or not it shows yet. */
    fun showAndSpeak(message: String) {
        show(message, isSpoken = true)
        HighPriorityAnnouncement.post(message)
    }

    /**
     * Shows [message] after the ones already waiting, and returns at once. A message with [namesHidden]
     * says a name that the lock withholds, so a lock takes it down, or keeps it from ever showing. A message
     * that [isSpoken] by its sender shows with nothing for TalkBack to read, so that it is not said twice.
     */
    fun show(message: String, namesHidden: Boolean = false, isSpoken: Boolean = false) {
        val visuals = PageMessage(message, pages, isSpoken)
        queue.scope.launch {
            if (!namesHidden) {
                hostState.showSnackbar(visuals)
            } else if (!queue.isLocked.value) {
                // Undispatched, so that it takes its place in the queue ahead of a message sent after it.
                val showing = launch(start = CoroutineStart.UNDISPATCHED) { hostState.showSnackbar(visuals) }
                val lock = launch {
                    queue.isLocked.first { it }
                    showing.cancel()
                }
                showing.join()
                lock.cancel()
            }
        }
    }

    fun sessionLocked(locked: Boolean) {
        queue.isLocked.value = locked
    }

    @Composable
    internal fun Host(modifier: Modifier) {
        val page = LocalSnackbarPage.current
        val isDialog = LocalSnackbarInDialog.current
        val place = remember(queue, page, isDialog) { SnackbarPlace(page, isDialog) }
        DisposableEffect(place) {
            queue.places.add(place)
            onDispose { queue.places.remove(place) }
        }
        // A host of a queue that stays empty, so that the scaffold still measures one.
        val silent = remember { SnackbarHostState() }
        val message = hostState.currentSnackbarData?.visuals
        val shown = if (message != null && placeFor(message) === place) hostState else silent
        // Kept while a message fades out, so that TalkBack does not find one that was spoken as it goes.
        val isSpoken = remember { Ref<Boolean>() }
        (shown.currentSnackbarData?.visuals as? PageMessage)?.let { isSpoken.value = it.isSpoken }

        val fold = LocalFoldLayout.current.fold?.takeIf { it.isSeparating }
        val isPane = isInTwoPanes()
        var bounds by remember { mutableStateOf(Rect.Zero) }
        val clearOfFold = if (fold == null) {
            Modifier
        } else {
            with(LocalDensity.current) {
                if (fold.runsTopToBottom) {
                    val start = fold.bounds.left.toPx()
                    val cut = if (bounds.left < start) (bounds.right - start).coerceAtLeast(0f) else 0f
                    Modifier.padding(end = cut.toDp()).wrapContentWidth()
                } else {
                    // A pane of two is already on one side, and its message stays in it.
                    val rise = if (isPane) 0f else (bounds.bottom - fold.bounds.top.toPx()).coerceAtLeast(0f)
                    Modifier.offset { IntOffset(0, -rise.roundToInt()) }
                }
            }
        }
        SnackbarHost(
            hostState = shown,
            modifier = modifier
                // On the host, because the live region is the host's and not the snackbar's.
                .then(if (isSpoken.value == true) Modifier.clearAndSetSemantics {} else Modifier)
                // Over the width of its pane, so that its bounds tell whether the pane spans the fold.
                .then(if (fold?.runsTopToBottom == true) Modifier.fillMaxWidth() else Modifier)
                .onGloballyPositioned {
                    bounds = Rect(it.positionInWindow(), it.size.toSize())
                    place.left = bounds.left
                },
        ) {
            Snackbar(it, clearOfFold)
        }
    }

    /**
     * The first of the message's pages with a host on screen. With none, the dialog in front draws it, and
     * with no dialog the pane at the start.
     */
    private fun placeFor(message: SnackbarVisuals): SnackbarPlace? {
        val from = (message as? PageMessage)?.pages.orEmpty()
        return from.firstNotNullOfOrNull { page -> queue.places.lastOrNull { it.page == page } }
            ?: queue.places.lastOrNull { it.isDialog }
            ?: queue.places.minByOrNull { it.left }
    }
}

/** The app's queue, which a caller outside composition sends to. */
internal val defaultAppSnackbar by lazy { AppSnackbar() }

val LocalAppSnackbar = staticCompositionLocalOf { defaultAppSnackbar }

/** The key of the entry that draws this, or null outside every entry. */
private val LocalSnackbarPage = compositionLocalOf<Any?> { null }

/** True in a window that covers the app, whose host shows a message that no page sent. */
internal val LocalSnackbarInDialog = compositionLocalOf { false }

/** Gives each entry a sender that says which page it is, among [pages] from the bottom of the stack up. */
@Composable
internal fun rememberSnackbarPageDecorator(pages: List<Any>): NavEntryDecorator<NavKey> {
    val stack by rememberUpdatedState(pages)
    return remember {
        NavEntryDecorator { entry ->
            val page = entry.contentKey
            val index = stack.indexOf(page)
            // Kept for a page that has left its stack and still shows as it goes.
            val last = remember { Ref<List<Any>>() }
            if (index >= 0) last.value = stack.subList(0, index + 1).asReversed().toList()
            val from = last.value ?: listOf(page)
            val queue = LocalAppSnackbar.current
            val sender = remember(queue, from) { queue.from(from) }
            CompositionLocalProvider(LocalAppSnackbar provides sender, LocalSnackbarPage provides page) {
                entry.Content()
            }
        }
    }
}

/** [content], which no entry holds, as the page [page], so that its own host shows what it sends. */
@Composable
internal fun SnackbarPage(page: Any, content: @Composable () -> Unit) {
    val queue = LocalAppSnackbar.current
    val sender = remember(queue, page) { queue.from(listOf(page)) }
    CompositionLocalProvider(LocalAppSnackbar provides sender, LocalSnackbarPage provides page, content = content)
}

/** Where a screen draws the messages of [LocalAppSnackbar]: each message shows in one of these hosts. */
@Composable
fun AppSnackbarHost(modifier: Modifier = Modifier) {
    LocalAppSnackbar.current.Host(modifier)
}

@FormFactorPreviews
@Composable
private fun AppSnackbarPreview() = PreviewPage {
    Snackbar { Text(pluralStringResource(R.plurals.archived_cards, 2, 2)) }
    Snackbar { Text("Moved 2 cards to a collection with a name long enough to wrap onto a second line") }
}
