package com.multithreadedllc.prayercards.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.multithreadedllc.prayercards.BoundOverlayWindow
import com.multithreadedllc.prayercards.overlayRegion
import kotlinx.coroutines.launch

/**
 * A [ModalBottomSheet] that keeps to one side of a separating fold, with all of the screen dark behind it, and
 * that a held back gesture does not shrink while animations are removed. Back then leaves the sheet as its own
 * Back does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The sheet's window reads its properties only as it is made, so a change of the setting is for the next
    // sheet. A later answer would leave this one with no Back or with two.
    val isRemoved = animationsRemoved()
    val opensStill = remember { isRemoved }
    val scope = rememberCoroutineScope()
    val scrim = BottomSheetDefaults.ScrimColor
    // Material's scrim ends where the sheet's window does, which beside a fold is short of the screen, so there
    // the system's dim behind that window stands in for it.
    val isBesideFold = overlayRegion() != null
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        containerColor = containerColor,
        scrimColor = if (isBesideFold) Color.Transparent else scrim,
        // A tap on Material's handle closes the sheet, and the handle is only 32 dp wide.
        dragHandle = { BottomSheetDefaults.DragHandle(Modifier.minimumInteractiveComponentSize()) },
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !opensStill),
    ) {
        BoundOverlayWindow(margin = 0.dp, dimAmount = scrim.alpha)
        if (opensStill) {
            // Ahead of the content, whose own Back handlers then go before this one.
            NavigationBackHandler(
                state = rememberNavigationEventState(NavigationEventInfo.None),
                onBackCompleted = {
                    if (sheetState.currentValue == SheetValue.Expanded && sheetState.hasPartiallyExpandedState) {
                        scope.launch { sheetState.partialExpand() }
                    } else {
                        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismissRequest() }
                    }
                },
            )
        }
        content()
    }
}
