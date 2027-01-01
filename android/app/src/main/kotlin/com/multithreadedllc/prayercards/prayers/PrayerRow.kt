package com.multithreadedllc.prayercards.prayers

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.MarkedRowShape
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.chosenOutlineWidth
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.markedRow
import com.multithreadedllc.prayercards.prayerStop
import com.multithreadedllc.prayercards.talkBackStop
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.secondaryClick
import com.multithreadedllc.prayercards.ui.menuContainerColor
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PreviewPage
import java.time.LocalDate
import kotlinx.coroutines.launch

/** The names of the [PrayerRow]s that these rows put in a list, null while the rows are not read. */
internal fun PrayerRows.talkBackNames(): List<String>? = when (this) {
    PrayerRows.Loading -> null
    PrayerRows.Failed -> emptyList()
    is PrayerRows.Loaded -> items.map { prayerStop(it.record.id) }
}

/**
 * A prayer's row with its actions. A tap opens the prayer, a swipe toward the end marks it, a swipe
 * toward the start asks to delete it, and a long press and a screen reader offer the same in words.
 * The row never removes itself, so the caller reads its list again after a change.
 *
 * [onSetAnswered] takes the state to set. [onDelete] asks first, with [DeletePrayerDialog]. With no
 * [onEdit] the menu and the screen reader's actions leave "Edit" out. With [onPray] the menu offers
 * "Pray" first, which an answered prayer cannot take, and a screen reader offers it on an active one.
 * With [onShare] both offer "Share" before the mark.
 * [form] says where the row sits. [secondLine] takes the card name's place under the title of a row in
 * a list. [isMarked] marks the row whose page the other pane shows.
 */
@Composable
fun PrayerRow(
    item: PrayerListItem,
    onOpen: () -> Unit,
    onSetAnswered: (Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    form: PrayerRowForm = PrayerRowForm.InList,
    secondLine: String? = null,
    onPray: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    isMarked: Boolean = false,
) {
    val isAnswered = item.record.isAnswered
    val markLabel = stringResource(if (isAnswered) R.string.mark_active else R.string.mark_answered)
    val markIcon = if (isAnswered) R.drawable.ic_undo else R.drawable.ic_check_circle
    val deleteLabel = stringResource(R.string.delete)
    val mark = { onSetAnswered(!isAnswered) }
    val choices = listOfNotNull(
        onPray?.let {
            RowChoice(stringResource(R.string.pray), R.drawable.ic_folded_hands, it, isEnabled = !isAnswered)
        },
        onShare?.let { RowChoice(stringResource(R.string.share), R.drawable.ic_share, it) },
        RowChoice(markLabel, markIcon, mark),
        onEdit?.let { RowChoice(stringResource(R.string.edit), R.drawable.ic_edit, it) },
        RowChoice(deleteLabel, R.drawable.ic_delete, onDelete),
    )
    val background = when (form) {
        PrayerRowForm.InList -> MaterialTheme.colorScheme.surface
        PrayerRowForm.OnCard -> PracticingPrayerTheme.colors.paper
    }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val outline = chosenOutlineWidth(isMarked)
    val marked = markedRow(isMarked, outline)

    val density = LocalDensity.current
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    // Not the saveable state, which would bring a row back swiped after it had left the list.
    val swipe = remember(density) { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, threshold) }
    val scope = rememberCoroutineScope()
    val latestMark by rememberUpdatedState(mark)
    val latestDelete by rememberUpdatedState(onDelete)
    // One instance for as long as the state lives, because the box calls a new one again while it is
    // still swiped, which would mark the prayer twice.
    val onSwiped = remember(swipe) {
        { direction: SwipeToDismissBoxValue ->
            if (direction == SwipeToDismissBoxValue.StartToEnd) latestMark() else latestDelete()
            scope.launch { swipe.reset() }
            Unit
        }
    }

    SwipeToDismissBox(
        state = swipe,
        backgroundContent = { SwipeSide(swipe, markIcon, markLabel, deleteLabel) },
        modifier = modifier,
        onDismiss = onSwiped,
    ) {
        Box(Modifier.fillMaxWidth()) {
            PrayerListRow(
                item,
                form = form,
                secondLine = secondLine,
                isMarked = isMarked,
                modifier = Modifier
                    .background(background)
                    .then(marked)
                    .secondaryClick { menuOpen = true }
                    // Inside a marked row's outline, so that both show.
                    .focusRing(if (isMarked) MarkedRowShape else RectangleShape, outline)
                    .talkBackStop(prayerStop(item.record.id))
                    .combinedClickable(onClick = onOpen, onLongClick = { menuOpen = true })
                    .semantics {
                        customActions = choices.filter { it.isEnabled }.map { choice ->
                            CustomAccessibilityAction(choice.label) {
                                choice.run()
                                true
                            }
                        }
                    },
            )
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = menuContainerColor,
            ) {
                SecureMenuWindow()
                choices.forEach { choice ->
                    MenuItem(choice.label, choice.icon, choice.isEnabled) {
                        menuOpen = false
                        choice.run()
                    }
                }
            }
        }
    }
}

/** Asks before a prayer is deleted. */
@Composable
fun DeletePrayerDialog(title: String, onDelete: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.delete_named, title),
        confirm = DialogAction(stringResource(R.string.delete_prayer), onDelete, destructive = true),
        onDismiss = onDismiss,
    )
}

/** One thing a row offers. The menu and the screen reader's actions are built from the same ones. */
private class RowChoice(
    val label: String,
    @DrawableRes val icon: Int,
    val run: () -> Unit,
    val isEnabled: Boolean = true,
)

@Composable
private fun MenuItem(label: String, @DrawableRes icon: Int, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(
        modifier = Modifier.focusRing(RectangleShape),
        text = { Text(label) },
        onClick = onClick,
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        enabled = enabled,
    )
}

/** What shows behind a row on the side that a swipe uncovers. */
@Composable
private fun SwipeSide(
    swipe: SwipeToDismissBoxState,
    @DrawableRes markIcon: Int,
    markLabel: String,
    deleteLabel: String,
) {
    // The offset changes with every frame of a swipe, and the direction only once.
    val direction by remember(swipe) { derivedStateOf { swipe.dismissDirection } }
    val colors = MaterialTheme.colorScheme
    when (direction) {
        SwipeToDismissBoxValue.StartToEnd ->
            SwipeAction(markIcon, markLabel, colors.primary, colors.onPrimary, Alignment.Start)
        SwipeToDismissBoxValue.EndToStart ->
            SwipeAction(R.drawable.ic_delete, deleteLabel, colors.error, colors.onError, Alignment.End)
        SwipeToDismissBoxValue.Settled -> Unit
    }
}

@Composable
private fun SwipeAction(
    @DrawableRes icon: Int,
    label: String,
    containerColor: Color,
    contentColor: Color,
    side: Alignment.Horizontal,
) {
    Row(
        modifier = Modifier.fillMaxSize().background(containerColor).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, side),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = contentColor)
        // The row offers this as an action, so a screen reader stops once on each prayer.
        Text(
            label,
            modifier = Modifier.semantics { hideFromAccessibility() },
            color = contentColor,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@FormFactorPreviews
@Composable
private fun PrayerRowPreview() = PreviewPage {
    PrayerRow(samplePrayer(1, "Peace for Eli", "Sarah Mitchell"), onOpen = {}, onSetAnswered = {}, onDelete = {})
    PrayerRow(
        samplePrayer(2, "Healing after knee surgery", "Sarah Mitchell", LocalDate.of(2026, 12, 3)),
        onOpen = {},
        onSetAnswered = {},
        onDelete = {},
    )
    PrayerRow(
        samplePrayer(3, "Wisdom about the job offer", "Sarah Mitchell", LocalDate.of(2026, 11, 28)),
        onOpen = {},
        onSetAnswered = {},
        onDelete = {},
        form = PrayerRowForm.OnCard,
    )
}
