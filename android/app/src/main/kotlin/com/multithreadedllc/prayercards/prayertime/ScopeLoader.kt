package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListDialog
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.topBarHeight
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** What a Choose screen has of its options. */
internal sealed interface ScopeLoad<out T> {
    data object Loading : ScopeLoad<Nothing>

    data class Loaded<T>(val value: T) : ScopeLoad<T>

    data class Failed(val message: String?) : ScopeLoad<Nothing>
}

/** Loads the options of a Choose screen. [state] keeps what it last had until the next load ends. */
internal class ScopeLoader<T> {
    var state by mutableStateOf<ScopeLoad<T>>(ScopeLoad.Loading)
        private set

    /** Runs [work], which blocks, on [dispatcher]. A load that was canceled changes nothing. */
    suspend fun load(dispatcher: CoroutineDispatcher, work: () -> T) {
        state = try {
            ScopeLoad.Loaded(withContext(dispatcher) { work() })
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            ScopeLoad.Failed(error.localizedMessage)
        }
    }
}

/**
 * The frame of a screen that chooses a scope: a top bar with Close, [title] and Start, over [header] and
 * [list], or over what stands in for the list. [loaded] says what shows for a load that ended.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> ScopeScaffold(
    title: String,
    state: ScopeLoad<T>,
    loaded: @Composable (T) -> ListContentState,
    canStart: Boolean,
    onStart: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {},
    list: @Composable (contentPadding: PaddingValues) -> Unit,
) {
    val content = when (state) {
        ScopeLoad.Loading -> ListContentState.Loading
        is ScopeLoad.Failed -> ListContentState.Error(
            message = stringResource(R.string.unable_to_load),
            onRetry = onRetry,
            description = state.message,
        )
        is ScopeLoad.Loaded -> loaded(state.value)
    }
    val large = isLargeText()
    ListDialog(
        title = title,
        state = content,
        onCloseRequest = onClose,
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        title,
                        modifier = Modifier.semantics { heading() },
                        maxLines = if (large) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose, modifier = Modifier.focusRing(CircleShape, TouchTargetMargin)) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                    }
                },
                actions = {
                    TextButton(onClick = onStart, enabled = canStart, colors = accentTextButtonColors(), modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
                        Text(stringResource(R.string.start))
                    }
                },
                expandedHeight = topBarHeight(large),
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
        },
        header = { header() },
        list = list,
    )
}

/** [ScopeScaffold] over a list of options, with [emptyTitle] for none. Start also needs one to show. */
@Composable
internal fun <T> ScopeScaffold(
    title: String,
    state: ScopeLoad<List<T>>,
    emptyTitle: String,
    canStart: Boolean,
    onStart: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    list: @Composable (items: List<T>, contentPadding: PaddingValues) -> Unit,
) {
    val items = (state as? ScopeLoad.Loaded)?.value.orEmpty()
    ScopeScaffold(
        title = title,
        state = state,
        loaded = { if (it.isEmpty()) ListContentState.Empty(emptyTitle) else ListContentState.Content },
        canStart = canStart && items.isNotEmpty(),
        onStart = onStart,
        onRetry = onRetry,
        onClose = onClose,
        modifier = modifier,
    ) { contentPadding ->
        list(items, contentPadding)
    }
}
