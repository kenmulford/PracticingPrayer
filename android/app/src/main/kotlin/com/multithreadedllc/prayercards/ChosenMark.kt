package com.multithreadedllc.prayercards

import android.app.UiModeManager
import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A contrast setting in place of the system's, which only a test gives, so that it can change it. */
internal val LocalContrast = compositionLocalOf<Float?> { null }

private val ChosenOutlineWidth = 2.dp

/**
 * Whether a chosen item takes an outline beside its fill: below Android 14, which has no contrast setting, and
 * from there on with the setting raised.
 */
internal fun showsChosenBorder(isChosen: Boolean, apiLevel: Int, contrast: Float): Boolean =
    isChosen && (apiLevel < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || contrast > 0f)

/**
 * The width of the outline of the item whose page the other pane shows, when [isChosen], and zero where it takes
 * none. A focus ring on the item stays this far in, so that both show.
 */
@Composable
internal fun chosenOutlineWidth(isChosen: Boolean): Dp {
    if (!isChosen) return 0.dp
    val contrast = LocalContrast.current ?: systemContrast()
    return if (showsChosenBorder(isChosen, Build.VERSION.SDK_INT, contrast)) ChosenOutlineWidth else 0.dp
}

/** The outline of a chosen item, [width] wide, as [chosenOutlineWidth] gives it. */
@Composable
internal fun Modifier.chosenOutline(width: Dp, shape: Shape): Modifier =
    // A border of no width still draws a hairline.
    if (width > 0.dp) border(width, MaterialTheme.colorScheme.primary, shape) else this

@Composable
private fun systemContrast(): Float {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return 0f
    val context = LocalContext.current
    // Null in a preview, which has no such service.
    val manager: UiModeManager? = remember(context) { context.getSystemService(UiModeManager::class.java) }
    var contrast by remember(manager) { mutableFloatStateOf(manager?.contrast ?: 0f) }
    DisposableEffect(manager) {
        val listener = UiModeManager.ContrastChangeListener { contrast = it }
        manager?.addContrastChangeListener(context.mainExecutor, listener)
        onDispose { manager?.removeContrastChangeListener(listener) }
    }
    return contrast
}
