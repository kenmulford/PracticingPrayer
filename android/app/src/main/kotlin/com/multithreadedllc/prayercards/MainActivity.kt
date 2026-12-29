package com.multithreadedllc.prayercards

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val services = (application as PracticingPrayerApplication).services
        services.openIfNeeded()
        setContent {
            val phase by services.phase.collectAsStateWithLifecycle()
            PracticingPrayerTheme {
                DatabaseCountsScreen(
                    phase = phase,
                    onTryAgain = { services.open() },
                    modifier = Modifier.testTag("main-surface"),
                )
            }
        }
    }
}
