package com.multithreadedllc.prayercards.ui

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.Dp
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/** How much of the ring the still indicator draws, which leaves it open. */
private const val STILL_PROGRESS = 0.75f

/** An indeterminate circular indicator, which is a still open ring while animations are removed. */
@Composable
internal fun AppProgressIndicator(
    modifier: Modifier = Modifier,
    strokeWidth: Dp = ProgressIndicatorDefaults.CircularStrokeWidth,
) {
    if (animationsRemoved()) {
        StillProgressIndicator(modifier, strokeWidth)
    } else {
        CircularProgressIndicator(modifier, strokeWidth = strokeWidth)
    }
}

// Not Compose's indeterminate indicator at a scale of 0, whose infinite transition skips to the end of its cycle
// and stops there. Material Components draws a still ring for a disabled animator too.
@Composable
private fun StillProgressIndicator(modifier: Modifier, strokeWidth: Dp) {
    CircularProgressIndicator(
        progress = { STILL_PROGRESS },
        // Or TalkBack would read the ring's length as how far the work is.
        modifier = modifier.clearAndSetSemantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate },
        strokeWidth = strokeWidth,
        trackColor = Color.Transparent,
    )
}

@FormFactorPreviews
@Composable
private fun StillProgressPreview() = PreviewPage {
    StillProgressIndicator(Modifier, ProgressIndicatorDefaults.CircularStrokeWidth)
}
