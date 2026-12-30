package com.multithreadedllc.prayercards.sharing

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.multithreadedllc.prayercards.R

/** The Share item of a row's menu, which has no icon. */
@Composable
internal fun ShareMenuItem(onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, onClick = onClick)
}

/** Share in a page's top bar. */
@Composable
internal fun ShareIconButton(onClick: () -> Unit, enabled: Boolean) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(R.drawable.ic_share), contentDescription = stringResource(R.string.share))
    }
}
