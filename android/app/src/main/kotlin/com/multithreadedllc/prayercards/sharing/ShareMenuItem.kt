package com.multithreadedllc.prayercards.sharing

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.keepsFocus

/** The Share item of a row's menu. */
@Composable
internal fun ShareMenuItem(onClick: () -> Unit) {
    DropdownMenuItem(
        modifier = Modifier.focusRing(RectangleShape),
        text = { Text(stringResource(R.string.share)) },
        onClick = onClick,
        leadingIcon = { Icon(painterResource(R.drawable.ic_share), contentDescription = null) },
    )
}

/** Share in a page's top bar. */
@Composable
internal fun ShareIconButton(onClick: () -> Unit, enabled: Boolean) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.keepsFocus("share").focusRing(CircleShape, TouchTargetMargin)) {
        Icon(painterResource(R.drawable.ic_share), contentDescription = stringResource(R.string.share))
    }
}
