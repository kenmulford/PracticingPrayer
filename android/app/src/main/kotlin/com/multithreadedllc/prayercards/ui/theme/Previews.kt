package com.multithreadedllc.prayercards.ui.theme

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

@Preview(name = "Phone light", device = Devices.PHONE)
@Preview(name = "Phone dark", device = Devices.PHONE, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Phone largest text", device = Devices.PHONE, fontScale = 2f)
@Preview(name = "Foldable light", device = Devices.FOLDABLE)
@Preview(name = "Foldable dark", device = Devices.FOLDABLE, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Foldable largest text", device = Devices.FOLDABLE, fontScale = 2f)
@Preview(name = "Tablet light", device = Devices.TABLET)
@Preview(name = "Tablet dark", device = Devices.TABLET, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Tablet largest text", device = Devices.TABLET, fontScale = 2f)
internal annotation class FormFactorPreviews

/** The page a component preview is drawn on. */
@Composable
internal fun PreviewPage(content: @Composable () -> Unit) {
    PracticingPrayerTheme {
        Surface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                content()
            }
        }
    }
}
