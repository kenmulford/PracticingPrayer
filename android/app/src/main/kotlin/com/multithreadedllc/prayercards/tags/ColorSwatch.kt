package com.multithreadedllc.prayercards.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.secondaryClick
import com.multithreadedllc.prayercards.talkBackStop
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/**
 * One color of a choice of one, spoken by [name] and tagged with [colorHex] for tests. A swatch with
 * [onDelete] offers "Delete Color" from a long press.
 */
@Composable
internal fun ColorSwatch(
    colorHex: String,
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDelete: (() -> Unit)? = null,
) {
    var isMenuOpen by rememberSaveable { mutableStateOf(false) }
    val deleteLabel = stringResource(R.string.delete_color)
    Box(modifier) {
        val press = if (onDelete == null) {
            Modifier.secondaryClick(null).focusRing(CircleShape).selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
        } else {
            Modifier
                .secondaryClick { isMenuOpen = true }
                .focusRing(CircleShape)
                .combinedClickable(
                    role = Role.RadioButton,
                    onLongClickLabel = deleteLabel,
                    onLongClick = { isMenuOpen = true },
                    onClick = onClick,
                )
                .semantics {
                    this.selected = selected
                    customActions = listOf(
                        CustomAccessibilityAction(deleteLabel) {
                            onDelete()
                            true
                        },
                    )
                }
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .testTag(colorHex)
                .talkBackStop(colorHex)
                .clip(CircleShape)
                .then(press)
                .semantics { contentDescription = name },
            contentAlignment = Alignment.Center,
        ) {
            SwatchFace(colorHex, selected)
        }
        if (onDelete != null) {
            DropdownMenu(
                expanded = isMenuOpen,
                onDismissRequest = { isMenuOpen = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                SecureMenuWindow()
                DropdownMenuItem(
                    modifier = Modifier.focusRing(RectangleShape),
                    text = { Text(deleteLabel) },
                    onClick = {
                        isMenuOpen = false
                        onDelete()
                    },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
                )
            }
        }
    }
}

/**
 * The control that opens the custom color dialog. [colorHex] is the chosen color while no swatch has
 * it, which the control then shows as chosen, and null otherwise.
 */
@Composable
internal fun CustomColorSwatch(colorHex: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val name = stringResource(R.string.custom)
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .keepsFocus("custom-color").focusRing(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = name
                selected = colorHex != null
            },
        contentAlignment = Alignment.Center,
    ) {
        if (colorHex != null) {
            SwatchFace(colorHex, selected = true)
        } else {
            val ink = MaterialTheme.colorScheme.onSurfaceVariant
            Box(Modifier.size(44.dp).border(1.dp, ink, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = ink)
            }
        }
    }
}

@Composable
private fun SwatchFace(colorHex: String, selected: Boolean) {
    val ring = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .size(44.dp)
            .background(tagColor(colorHex), CircleShape)
            .border(if (selected) 3.dp else 1.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = tagMarkColor(colorHex))
        }
    }
}

@FormFactorPreviews
@Composable
private fun ColorSwatchPreview() = PreviewPage {
    UserColorStore.defaultPaletteHexValues.take(2).forEachIndexed { index, hex ->
        ColorSwatch(hex, name = hex, selected = index == 0, onClick = {})
    }
    ColorSwatch("#FFE27A", name = "Light Yellow", selected = true, onClick = {}, onDelete = {})
    CustomColorSwatch(colorHex = null, onClick = {})
    CustomColorSwatch(colorHex = "#1F6E8C", onClick = {})
}
