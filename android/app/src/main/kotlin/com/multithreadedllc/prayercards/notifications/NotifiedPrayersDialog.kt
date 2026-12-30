package com.multithreadedllc.prayercards.notifications

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** Asks whether to pray for what was recently notified. [onCancel] runs for system back and a tap outside too. */
@Composable
internal fun NotifiedPrayersDialog(onPrayNow: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    ConfirmDialog(
        title = stringResource(R.string.prayer_time),
        confirm = DialogAction(stringResource(R.string.pray_now), onPrayNow),
        onDismiss = onCancel,
        modifier = modifier,
        message = stringResource(R.string.pray_notified_prayers),
    )
}

// The page is drawn too, because a preview of a dialog alone has no size to render.
@FormFactorPreviews
@Composable
private fun NotifiedPrayersDialogPreview() {
    PracticingPrayerTheme {
        Surface(Modifier.fillMaxSize()) { NotifiedPrayersDialog(onPrayNow = {}, onCancel = {}) }
    }
}
