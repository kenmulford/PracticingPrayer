package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.cards.CollectionNameLabel
import com.multithreadedllc.prayercards.groupedCount
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.tags.TagDot
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/**
 * A choice on By Tags or By Collection, with its count of active prayers. At large text the count goes
 * under the name with its unit. A locked one shows a lock and no count. [modifier] makes the whole row
 * checkable or selectable, so [control] takes no click of its own.
 */
@Composable
internal fun ScopeOptionRow(
    name: String,
    activeCount: Int,
    modifier: Modifier = Modifier,
    isLocked: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    control: @Composable () -> Unit,
) {
    val large = isLargeText()
    val countWithUnit = pluralStringResource(R.plurals.prayer_count, activeCount, activeCount)
    val secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant
    val secondaryStyle = MaterialTheme.typography.bodyMedium

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (large) 64.dp else 56.dp)
            .padding(start = 16.dp, top = 8.dp, end = 20.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            ProvideTextStyle(MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)) {
                CollectionNameLabel(name, isLocked)
            }
            if (large && !isLocked) {
                Text(countWithUnit, color = secondaryColor, style = secondaryStyle)
            }
        }
        if (!large && !isLocked) {
            Text(
                text = groupedCount(activeCount, LocalConfiguration.current.locales[0]),
                // A screen reader hears the unit that the eye gets from the screen.
                modifier = Modifier.semantics { contentDescription = countWithUnit },
                color = secondaryColor,
                style = secondaryStyle,
            )
        }
        control()
    }
}

@FormFactorPreviews
@Composable
private fun ScopeOptionRowPreview() = PreviewPage {
    ScopeOptionRow(
        name = "Recently Notified",
        activeCount = 1,
        modifier = Modifier.toggleable(value = true, role = Role.Checkbox, onValueChange = {}),
        leading = { TagDot("#505050") },
    ) {
        Checkbox(checked = true, onCheckedChange = null)
    }
    ScopeOptionRow(
        name = "A collection with a name long enough to wrap onto a second line of a phone",
        activeCount = 12,
        modifier = Modifier.selectable(selected = false, role = Role.RadioButton, onClick = {}),
    ) {
        RadioButton(selected = false, onClick = null)
    }
    ScopeOptionRow(
        name = "Counseling",
        activeCount = 0,
        modifier = Modifier.selectable(selected = true, role = Role.RadioButton, onClick = {}),
        isLocked = true,
    ) {
        RadioButton(selected = true, onClick = null)
    }
}
