package com.multithreadedllc.prayercards.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/**
 * What a menu passes as its container color, because Material's own is `surfaceContainer`, which the app
 * gives to the navigation bar and rail.
 */
internal val menuContainerColor: Color
    @Composable @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.surfaceContainerHigh
