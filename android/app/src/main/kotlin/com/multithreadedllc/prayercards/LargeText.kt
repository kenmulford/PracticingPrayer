package com.multithreadedllc.prayercards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity

/**
 * Whether text is large enough that a row or a group of buttons reflows. iOS switches at its
 * accessibility sizes, and 1.5 falls between its largest standard size and the first of those.
 */
@Composable
@ReadOnlyComposable
fun isLargeText(): Boolean = LocalDensity.current.fontScale >= 1.5f
