package com.multithreadedllc.prayercards.cards

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** The top bar of a page while its cards are being selected. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CardSelectionBar(
    selection: CardSelectionState,
    onClose: () -> Unit,
    onMoveTo: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onMerge: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = selection.selectedIds.size
    val content = MaterialTheme.colorScheme.onSecondaryContainer
    TopAppBar(
        title = {
            Text(
                if (count == 0) {
                    stringResource(R.string.none_selected)
                } else {
                    stringResource(R.string.selected_count, count)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        modifier = modifier,
        navigationIcon = {
            BarAction(R.drawable.ic_close, R.string.close, !selection.isWorking, onClose)
        },
        actions = {
            BarAction(R.drawable.ic_drive_file_move, R.string.move_to, selection.canMove, onMoveTo)
            BarAction(R.drawable.ic_archive, R.string.archive, selection.canChange, onArchive)
            BarAction(R.drawable.ic_delete, R.string.delete, selection.canChange, onDelete)
            MoreMenu(selection.canMerge, onMerge)
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            navigationIconContentColor = content,
            titleContentColor = content,
            actionIconContentColor = content,
        ),
    )
}

@Composable
private fun BarAction(@DrawableRes icon: Int, @StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.keepsFocus("bar-$label").focusRing(CircleShape, TouchTargetMargin),
    ) {
        Icon(painterResource(icon), contentDescription = stringResource(label))
    }
}

// The button stays enabled, so that the menu can show "Merge…" as disabled.
@Composable
private fun MoreMenu(canMerge: Boolean, onMerge: () -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { isOpen = true }, modifier = Modifier.keepsFocus("selection-more").focusRing(CircleShape, TouchTargetMargin)) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more_options))
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            SecureMenuWindow()
            DropdownMenuItem(
                modifier = Modifier.focusRing(RectangleShape),
                text = { Text(stringResource(R.string.merge_ellipsis)) },
                onClick = {
                    isOpen = false
                    onMerge()
                },
                enabled = canMerge,
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun CardSelectionBarPreview() {
    PracticingPrayerTheme {
        CardSelectionBar(CardSelectionState(isSelecting = true), {}, {}, {}, {}, {})
    }
}
