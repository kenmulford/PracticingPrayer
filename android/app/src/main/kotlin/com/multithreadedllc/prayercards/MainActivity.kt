package com.multithreadedllc.prayercards

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val services = (application as PracticingPrayerApplication).services
        services.openIfNeeded()
        setContent {
            val phase by services.phase.collectAsStateWithLifecycle()
            SystemColorTheme {
                DatabaseCountsScreen(
                    phase = phase,
                    onTryAgain = { services.open() },
                    modifier = Modifier.testTag("main-surface"),
                )
            }
        }
    }
}

@Composable
internal fun SystemColorTheme(content: @Composable () -> Unit) {
    // enableEdgeToEdge() picks the system bar icon color from the system theme, so the colors
    // follow it too or the icons vanish into the background in dark mode.
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors, content = content)
}
