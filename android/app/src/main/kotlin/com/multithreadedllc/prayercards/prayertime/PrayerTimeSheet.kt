package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import kotlinx.coroutines.launch

/** The sheet that Home's Prayer Time button has open. */
internal enum class PrayerTimeSheet {
    /** The list of what to pray. */
    Choice,
}

/** Home's Prayer Time button. */
@Composable
internal fun PrayerTimeButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Icon(painterResource(R.drawable.ic_folded_hands), contentDescription = null, Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.prayer_time), textAlign = TextAlign.Center)
    }
}

/**
 * The sheet and the dialog of the Prayer Time button, which take no place on the page. The caller holds
 * whether each shows.
 */
@Composable
internal fun PrayerTimeLauncherContent(
    sheet: PrayerTimeSheet?,
    failure: PrayerTimeFailure?,
    onStart: (PrayerTimeScope) -> Unit,
    onDismissSheet: () -> Unit,
    onDismissFailure: () -> Unit,
) {
    if (sheet == PrayerTimeSheet.Choice) {
        PrayerTimeChoiceSheet(onStart, onDismissSheet)
    }
    failure?.let {
        CollectionErrorDialog(
            title = stringResource(R.string.couldnt_start_prayer_time),
            message = when (it) {
                is PrayerTimeFailure.NothingToPray -> stringResource(R.string.no_active_prayers_to_pray)
                is PrayerTimeFailure.ReadFailed -> it.message
            },
            onDismiss = onDismissFailure,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrayerTimeChoiceSheet(onChoose: (PrayerTimeScope) -> Unit, onDismiss: () -> Unit) {
    // With a half-open step, one back or one swipe would stop there and not close the sheet.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        PrayerTimeChoices(
            onChoose = { chosen ->
                // Gone before the choice is made, so that Prayer Time's dialog never opens under the sheet.
                coroutineScope.launch { sheetState.hide() }.invokeOnCompletion {
                    if (!sheetState.isVisible) onChoose(chosen)
                }
            },
        )
    }
}

/** The inside of the sheet, apart so that a preview can draw it, which has no window for a sheet. */
@Composable
private fun PrayerTimeChoices(onChoose: (PrayerTimeScope) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(
            stringResource(R.string.prayer_time),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .semantics { heading() },
        )
        ListItem(
            headlineContent = { Text(stringResource(R.string.all_prayers)) },
            modifier = Modifier.clickable(role = Role.Button) { onChoose(PrayerTimeScope.All) },
            leadingContent = { Icon(painterResource(R.drawable.ic_folded_hands), contentDescription = null) },
            // The sheet's own color shows through.
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@FormFactorPreviews
@Composable
private fun PrayerTimeChoicesPreview() = PreviewPage {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        PrayerTimeChoices(onChoose = {})
    }
}

@FormFactorPreviews
@Composable
private fun NothingToPrayPreview() = PracticingPrayerTheme {
    // The page is drawn too, because a preview of a dialog alone has no size to render.
    Surface(Modifier.fillMaxSize()) {
        PrayerTimeLauncherContent(
            sheet = null,
            failure = PrayerTimeFailure.NothingToPray,
            onStart = {},
            onDismissSheet = {},
            onDismissFailure = {},
        )
    }
}
