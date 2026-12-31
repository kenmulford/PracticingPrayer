package com.multithreadedllc.prayercards.prayertime

import android.app.Activity
import androidx.window.layout.WindowMetricsCalculator

/**
 * The smaller side of the whole display in dp. Not the configuration's smallest width, which a free-form
 * window takes from its own bounds.
 */
internal fun displaySmallestWidthDp(activity: Activity): Int {
    val display = WindowMetricsCalculator.getOrCreate().computeMaximumWindowMetrics(activity)
    return minOf(display.widthDp, display.heightDp).toInt()
}
