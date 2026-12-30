package com.multithreadedllc.prayercards.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale

/** True while animations are removed in system settings, which it follows while the app is open. */
@Composable
internal fun animationsRemoved(): Boolean =
    rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
