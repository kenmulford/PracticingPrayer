package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

/** Shows or hides confidential cards. Its lock is closed while they are locked. */
@Composable
internal fun ConfidentialButton(isSessionUnlocked: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onToggle,
        modifier = modifier.keepsFocus("confidential").focusRing(CircleShape, TouchTargetMargin),
    ) {
        Icon(
            painterResource(if (isSessionUnlocked) R.drawable.ic_lock_open else R.drawable.ic_lock),
            contentDescription = stringResource(
                if (isSessionUnlocked) R.string.hide_confidential_cards else R.string.show_confidential_cards,
            ),
        )
    }
}

@FormFactorPreviews
@Composable
private fun ConfidentialButtonPreview() = PreviewPage {
    ConfidentialButton(isSessionUnlocked = false, onToggle = {})
    ConfidentialButton(isSessionUnlocked = true, onToggle = {})
}
