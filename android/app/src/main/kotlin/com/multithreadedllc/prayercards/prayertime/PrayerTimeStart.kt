package com.multithreadedllc.prayercards.prayertime

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PrayBarFade = 28.dp

/** Starts Prayer Time from the controls of one screen. Both calls block, so they run on [dispatcher]. */
internal class PrayerTimeStartModel(
    private val items: (scope: PrayerTimeScope, isSessionUnlocked: Boolean) -> List<PrayerListItem>,
    private val startSession: (items: List<PrayerListItem>, keepsOrder: Boolean) -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableFailure = MutableStateFlow<String?>(null)

    /** Why Prayer Time did not start: empty for an error with no message, and null when nothing failed. */
    val failure: StateFlow<String?> = mutableFailure.asStateFlow()

    private var starting: Job? = null

    /** Ignored while an earlier start still reads. */
    fun start(scope: PrayerTimeScope) {
        if (starting?.isActive == true) return
        starting = viewModelScope.launch {
            try {
                withContext(dispatcher) {
                    val read = items(scope, false)
                    if (read.isNotEmpty()) startSession(read, scope is PrayerTimeScope.Overdue)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableFailure.value = error.localizedMessage.orEmpty()
            }
        }
    }

    fun dismissFailure() {
        mutableFailure.value = null
    }
}

/** The model of the screen's own back stack entry. */
@Composable
internal fun prayerTimeStartModel(services: AppServices): PrayerTimeStartModel = viewModel {
    PrayerTimeStartModel(
        // Asked for on each call, so that a database that replaced the open one is the one used.
        items = { scope, isSessionUnlocked ->
            PrayerTimeLauncher(checkNotNull(services.database)).items(scope, isSessionUnlocked)
        },
        startSession = { items, keepsOrder -> services.showPrayerTime(items, keepsOrder = keepsOrder) },
    )
}

/** Says why Prayer Time did not start, until it is dismissed. */
@Composable
internal fun PrayerTimeStartDialog(model: PrayerTimeStartModel) {
    val failure by model.failure.collectAsStateWithLifecycle()
    failure?.let { message ->
        CollectionErrorDialog(
            stringResource(R.string.couldnt_start_prayer_time),
            message.ifEmpty { null },
            model::dismissFailure,
        )
    }
}

/** The praying hands of a top bar. */
@Composable
internal fun PrayIconButton(@StringRes description: Int, onClick: () -> Unit, enabled: Boolean) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(R.drawable.ic_folded_hands), contentDescription = stringResource(description))
    }
}

/** A page's Pray button, over a fade that the page scrolls under. */
@Composable
internal fun PrayBar(enabled: Boolean, onPray: () -> Unit) {
    val page = MaterialTheme.colorScheme.background
    val fade = with(LocalDensity.current) { PrayBarFade.toPx() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(page.copy(alpha = 0f), page), endY = fade))
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            )
            .padding(start = 16.dp, top = PrayBarFade, end = 16.dp, bottom = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Button(
            onClick = onPray,
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().heightIn(min = 56.dp),
            enabled = enabled,
        ) {
            Icon(painterResource(R.drawable.ic_folded_hands), contentDescription = null, Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.pray))
        }
    }
}
