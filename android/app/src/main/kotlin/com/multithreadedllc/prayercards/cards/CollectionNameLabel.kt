package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/** A collection's name, with a lock on a Locked one. */
@Composable
internal fun CollectionNameLabel(name: String, isLocked: Boolean, modifier: Modifier = Modifier) {
    val lockedDescription = stringResource(R.string.name_locked, name)
    Row(
        // Not merged here, so that the row that holds the label takes the description as its own.
        modifier = modifier.semantics { if (isLocked) contentDescription = lockedDescription },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isLocked) {
            Icon(
                painterResource(R.drawable.ic_lock),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The description holds the name, and Compose would read these words again after it.
        Text(name, if (isLocked) Modifier.semantics { hideFromAccessibility() } else Modifier)
    }
}

@FormFactorPreviews
@Composable
private fun CollectionNameLabelPreview() = PreviewPage {
    CollectionNameLabel("Church", isLocked = false)
    CollectionNameLabel("A collection with a name long enough to wrap onto a second line of a phone", isLocked = true)
}
