package com.multithreadedllc.prayercards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay

/** How long a result stands before it is spoken, so that typing is not spoken over. */
private const val WAIT_MILLIS = 1_000L

/** What TalkBack says for a narrowed list. It counts and never names a card, so a masked card stays unnamed. */
object ResultAnnouncement {
    /**
     * Null when the list is not narrowed, so there is nothing to say. [filteredBy] is the line that names the
     * chosen tags, or null with none.
     */
    fun text(isNarrowed: Boolean, count: Int, countText: String, emptyTitle: String, filteredBy: String?): String? {
        if (!isNarrowed) return null
        val result = if (count == 0) emptyTitle else countText
        return if (filteredBy == null) result else "$result. $filteredBy"
    }
}

/**
 * Announces [text] a second after [isNarrowed], [search] or [text] last changed, and never the same pair of
 * [search] and [text] twice in a row. A null [text] is a list that is still loading, which keeps the last pair,
 * and a list that is not narrowed forgets it. It goes on a screen's root and never on a pane, because a change
 * of panes must keep what was said.
 */
@Composable
fun AnnounceResult(
    isNarrowed: Boolean,
    search: String,
    text: String?,
    announce: (message: String) -> Unit = HighPriorityAnnouncement::post,
) {
    var spoken by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    val post by rememberUpdatedState(announce)
    // A screen that is left stays composed while it moves away, below resumed.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val isResumed = lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(isNarrowed, search, text, isResumed) {
        if (!isNarrowed) {
            spoken = null
            return@LaunchedEffect
        }
        if (text == null || !isResumed) return@LaunchedEffect
        val result = search to text
        if (result == spoken) return@LaunchedEffect
        delay(WAIT_MILLIS)
        spoken = result
        post(text)
    }
}
