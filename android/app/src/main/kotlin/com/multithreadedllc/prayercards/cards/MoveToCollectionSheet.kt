package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/**
 * Asks where to move: Loose Cards, then each of [choices]. [onSelect] gets the collection's id, 0 for
 * Loose Cards, also for the one of [currentCollectionId], which is checked. It is null to check none, as
 * for several cards. The caller holds whether the sheet shows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoveToCollectionSheet(
    choices: List<ListedCollection>,
    currentCollectionId: Long?,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        // With a half-open step, one back or one swipe would stop there and not close the sheet.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        MoveToCollectionContent(choices, currentCollectionId, onSelect)
    }
}

/** The inside of the sheet, apart so that a preview can draw it, which has no window for a sheet. */
@Composable
private fun MoveToCollectionContent(
    choices: List<ListedCollection>,
    currentCollectionId: Long?,
    onSelect: (Long) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.move_to),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .semantics { heading() },
        )
        LazyColumn {
            item(key = LOOSE_CARDS_ID) {
                CollectionChoice(
                    name = stringResource(R.string.loose_cards),
                    isLocked = false,
                    isCurrent = currentCollectionId == LOOSE_CARDS_ID,
                    onClick = { onSelect(LOOSE_CARDS_ID) },
                )
            }
            items(choices, key = { it.id }) { choice ->
                CollectionChoice(
                    name = choice.name,
                    isLocked = choice.isLocked,
                    isCurrent = choice.id == currentCollectionId,
                    onClick = { onSelect(choice.id) },
                )
            }
        }
    }
}

@Composable
private fun CollectionChoice(name: String, isLocked: Boolean, isCurrent: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { CollectionNameLabel(name, isLocked) },
        modifier = Modifier.selectable(selected = isCurrent, onClick = onClick),
        trailingContent = if (isCurrent) {
            {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            null
        },
        // The sheet's own color shows through.
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

private fun sampleChoice(id: Long, name: String, isLocked: Boolean = false) = ListedCollection(
    CardBoxRecord(
        id = id,
        name = name,
        isSystem = false,
        systemKey = null,
        sortOrder = 0,
        protectAllCards = isLocked,
        cardProtectionMode = if (isLocked) CardProtectionMode.LockedVisible else CardProtectionMode.Unprotected,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    ),
    isLocked = isLocked,
)

@FormFactorPreviews
@Composable
private fun MoveToCollectionLockedPreview() = PreviewPage {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        MoveToCollectionContent(
            choices = listOf(
                sampleChoice(1, "Church"),
                sampleChoice(2, "Counseling", isLocked = true),
                sampleChoice(3, "Everyone we have promised to pray for since the retreat"),
            ),
            currentCollectionId = 1,
            onSelect = {},
        )
    }
}

@FormFactorPreviews
@Composable
private fun MoveToCollectionUnlockedPreview() = PreviewPage {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        // "Hidden surprise" is a Hidden collection, which only an unlocked session lists.
        MoveToCollectionContent(
            choices = listOf(
                sampleChoice(1, "Church"),
                sampleChoice(2, "Counseling"),
                sampleChoice(4, "Hidden surprise"),
            ),
            currentCollectionId = 1,
            onSelect = {},
        )
    }
}
