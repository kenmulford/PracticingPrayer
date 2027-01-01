package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.editorFieldColors
import com.multithreadedllc.prayercards.fieldKeys
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.talkBackStop
import com.multithreadedllc.prayercards.ui.menuContainerColor
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/** An item of a [CollectionField]'s menu. One that is not enabled shows where a card is now. */
data class CollectionChoice(
    val id: Long,
    val name: String,
    val isLocked: Boolean = false,
    val isEnabled: Boolean = true,
)

/** The "Collection" field and its menu. It is blank when no choice has [selectedId]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionField(
    choices: List<CollectionChoice>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    labelPosition: TextFieldLabelPosition = TextFieldLabelPosition.Attached(),
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.id == selectedId }
    val name = selected?.name.orEmpty()
    // Only text state takes a label position, and a choice is no edit of the text, so each name gets its own.
    val text = remember(name) { TextFieldState(name) }
    val label = stringResource(R.string.collection)
    val spokenWhenLocked = selected?.takeIf { it.isLocked }?.let {
        stringResource(R.string.label_and_value, label, stringResource(R.string.name_locked, it.name))
    }
    ExposedDropdownMenuBox(expanded = isOpen, onExpandedChange = { isOpen = it }, modifier = modifier) {
        OutlinedTextField(
            state = text,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
                .fieldKeys()
                .testTag("collection-field")
                .talkBackStop("collection-field")
                .semantics { spokenWhenLocked?.let { contentDescription = it } },
            enabled = enabled,
            readOnly = true,
            labelPosition = labelPosition,
            label = { Text(label) },
            leadingIcon = if (selected?.isLocked == true) {
                { LockIcon() }
            } else {
                null
            },
            trailingIcon = { Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null) },
            colors = editorFieldColors(),
        )
        ExposedDropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            containerColor = menuContainerColor,
        ) {
            SecureMenuWindow()
            choices.forEach { choice ->
                ChoiceItem(
                    choice = choice,
                    onClick = {
                        isOpen = false
                        onSelect(choice.id)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceItem(choice: CollectionChoice, onClick: () -> Unit) {
    val spoken = stringResource(R.string.name_locked, choice.name)
    DropdownMenuItem(
        modifier = Modifier.focusRing(RectangleShape),
        text = {
            Text(
                text = choice.name,
                modifier = if (choice.isLocked) {
                    Modifier.clearAndSetSemantics { contentDescription = spoken }
                } else {
                    Modifier
                },
            )
        },
        onClick = onClick,
        leadingIcon = if (choice.isLocked) {
            { LockIcon() }
        } else {
            null
        },
        enabled = choice.isEnabled,
        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
    )
}

// What is locked is said in words beside it.
@Composable
private fun LockIcon() = Icon(painterResource(R.drawable.ic_lock), contentDescription = null)

@FormFactorPreviews
@Composable
private fun CollectionFieldPreview() = PreviewPage {
    val choices = listOf(
        CollectionChoice(0, "Loose Cards"),
        CollectionChoice(1, "Unreached people groups of the world and the teams that serve among them"),
        CollectionChoice(2, "Family", isLocked = true),
    )
    CollectionField(choices, selectedId = 1, onSelect = {})
    CollectionField(choices, selectedId = 2, onSelect = {})
    CollectionField(choices, selectedId = null, onSelect = {})
}
