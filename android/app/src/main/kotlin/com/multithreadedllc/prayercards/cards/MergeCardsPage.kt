package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.EditorScaffold
import com.multithreadedllc.prayercards.NameField
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.fieldLabelPosition
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.trimmed
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/**
 * The page that names the card a merge makes, in the editor frame. The host puts it in the dialog that
 * [EditorScaffold] asks for. [addedProtection] is what the new card adds over a prayer that has none now.
 */
@Composable
internal fun MergeCardsContent(
    name: TextFieldState,
    startingName: String,
    cardCount: Int,
    cardNames: List<String>,
    addedProtection: CardProtectionMode?,
    isMerging: Boolean,
    onMerge: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canMerge by remember(name) { derivedStateOf { name.text.toString().trimmed().isNotEmpty() } }
    val isChanged by remember(name, startingName) { derivedStateOf { name.text.toString() != startingName } }

    EditorScaffold(
        title = pluralStringResource(R.plurals.merge_cards, cardCount, cardCount),
        isChanged = isChanged,
        saveEnabled = canMerge,
        isSaving = isMerging,
        onSave = onMerge,
        onClose = onClose,
        modifier = modifier,
        saveLabel = stringResource(R.string.merge),
        snackbarHost = { AppSnackbarHost() },
        titleLines = if (isLargeText()) 2 else 1,
    ) {
        NameField(
            name,
            stringResource(R.string.name),
            enabled = !isMerging,
            imeAction = ImeAction.Done,
            labelPosition = fieldLabelPosition(),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cardNames.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Note(stringResource(R.string.merge_cards_message))
            when (addedProtection) {
                CardProtectionMode.LockedVisible -> Note(stringResource(R.string.new_card_will_be_locked))
                CardProtectionMode.Hidden -> Note(stringResource(R.string.new_card_will_be_hidden))
                CardProtectionMode.Unprotected, null -> Unit
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@FormFactorPreviews
@Composable
private fun MergeCardsPreview() {
    // A preview has no window that hands out back events.
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
    ) {
        PracticingPrayerTheme {
            MergeCardsContent(
                name = rememberTextFieldState("Sarah Mitchell"),
                startingName = "Sarah Mitchell",
                cardCount = 3,
                cardNames = listOf(
                    "Sarah Mitchell",
                    "Aunt Rosa",
                    "Unreached people groups of the world and the teams that serve among them",
                ),
                addedProtection = CardProtectionMode.LockedVisible,
                isMerging = false,
                onMerge = {},
                onClose = {},
            )
        }
    }
}
