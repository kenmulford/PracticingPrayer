package com.multithreadedllc.prayercards.sharing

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

/** Share in a page's top bar. */
@Composable
internal fun ShareIconButton(onClick: () -> Unit, enabled: Boolean) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.keepsFocus("share").focusRing(CircleShape, TouchTargetMargin)) {
        Icon(painterResource(R.drawable.ic_share), contentDescription = stringResource(R.string.share))
    }
}
