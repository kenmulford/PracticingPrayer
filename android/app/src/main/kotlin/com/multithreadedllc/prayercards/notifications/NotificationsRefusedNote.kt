package com.multithreadedllc.prayercards.notifications

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.focusRing

/** Says that Android refuses the app's notifications, with the way to the setting. */
@Composable
internal fun NotificationsRefusedNote(onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            text = stringResource(R.string.notifications_turned_off),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(
            onClick = onOpenSettings,
            modifier = Modifier.heightIn(min = 48.dp).focusRing(CircleShape),
            colors = accentTextButtonColors(),
        ) {
            Text(stringResource(R.string.open_settings))
        }
    }
}
