package com.multithreadedllc.prayercards

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.prayerkit.data.RowCounts

@Composable
fun DatabaseCountsScreen(
    phase: AppServices.Phase,
    onTryAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (phase) {
                AppServices.Phase.Opening -> CircularProgressIndicator()
                is AppServices.Phase.Open -> Counts(phase.counts)
                AppServices.Phase.Failed -> {
                    Text(
                        text = stringResource(R.string.cant_open_title),
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                    )
                    Button(onClick = onTryAgain) {
                        Text(stringResource(R.string.try_again))
                    }
                }
            }
        }
    }
}

@Composable
private fun Counts(counts: RowCounts) {
    listOf(
        R.plurals.card_count to counts.cards,
        R.plurals.prayer_count to counts.prayers,
        R.plurals.tag_count to counts.tags,
        R.plurals.collection_count to counts.collections,
    ).forEach { (unit, count) ->
        Text(
            text = pluralStringResource(unit, count, count),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Preview(name = "Phone light", device = Devices.PHONE)
@Preview(name = "Phone dark", device = Devices.PHONE, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Phone largest text", device = Devices.PHONE, fontScale = 2f)
@Preview(name = "Foldable light", device = Devices.FOLDABLE)
@Preview(name = "Foldable dark", device = Devices.FOLDABLE, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Foldable largest text", device = Devices.FOLDABLE, fontScale = 2f)
@Preview(name = "Tablet light", device = Devices.TABLET)
@Preview(name = "Tablet dark", device = Devices.TABLET, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Tablet largest text", device = Devices.TABLET, fontScale = 2f)
private annotation class ScreenPreviews

@Composable
private fun ScreenPreview(phase: AppServices.Phase) {
    SystemColorTheme { DatabaseCountsScreen(phase = phase, onTryAgain = {}) }
}

@ScreenPreviews
@Composable
private fun OpeningPreview() = ScreenPreview(AppServices.Phase.Opening)

@ScreenPreviews
@Composable
private fun OpenPreview() =
    ScreenPreview(AppServices.Phase.Open(RowCounts(cards = 4, prayers = 7, tags = 1, collections = 2)))

@ScreenPreviews
@Composable
private fun FailedPreview() = ScreenPreview(AppServices.Phase.Failed)
