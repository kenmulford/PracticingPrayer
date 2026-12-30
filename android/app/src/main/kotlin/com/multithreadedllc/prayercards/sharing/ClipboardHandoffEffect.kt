package com.multithreadedllc.prayercards.sharing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import com.multithreadedllc.prayercards.AppServices
import kotlinx.coroutines.flow.first

/**
 * Runs the clipboard check once the database's open has ended and the window has focus, without which
 * Android gives the app no clipboard. A recreation during either wait starts them again.
 */
@Composable
internal fun ClipboardHandoffEffect(services: AppServices) {
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(services, windowInfo) {
        services.phase.first { it != AppServices.Phase.Opening }
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        services.clipboardHandoff.run(
            isEligible = services.phase.value == AppServices.Phase.Open &&
                services.onboarding.showsWelcome &&
                !services.inboundShare.isDeepLinkSession.value,
        )
    }
}
