package com.multithreadedllc.prayercards.onboarding

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** The content and the buttons, each centered and no wider than this on a large window. */
private val ColumnWidth = Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 24.dp)

/** The first screen of the tour, whose two buttons stay on screen while the words above them scroll. */
@Composable
fun WelcomeSheet(getStarted: () -> Unit, skip: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Introduction()
        }
        Column(
            modifier = ColumnWidth.padding(top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Button(onClick = getStarted, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRing(CircleShape)) {
                ButtonLabel(R.string.get_started)
            }
            TextButton(
                onClick = skip,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).focusRing(CircleShape),
                colors = accentTextButtonColors(),
            ) {
                ButtonLabel(R.string.skip_tour)
            }
        }
    }
}

@Composable
private fun Introduction() {
    // Smaller with very large text, so that the words get the room.
    val large = isLargeText()
    val iconSide = if (large) 64.dp else 96.dp
    Column(
        modifier = ColumnWidth.padding(top = if (large) 24.dp else 72.dp),
        verticalArrangement = Arrangement.spacedBy(if (large) 16.dp else 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painterResource(R.drawable.app_artwork),
            contentDescription = null,
            modifier = Modifier
                .size(iconSide)
                .clip(RoundedCornerShape(if (large) 14.dp else 21.dp)),
        )
        Text(
            text = stringResource(R.string.welcome),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            WelcomeRow(R.string.set_up_first_card, R.drawable.ic_cards_stack)
            WelcomeRow(R.string.shared_prayer_tap_again, R.drawable.ic_link)
        }
    }
}

@Composable
private fun WelcomeRow(@StringRes message: Int, @DrawableRes icon: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 12 dp around the 24 dp symbol makes its 48 dp circle.
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                .padding(12.dp),
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Text(
            text = stringResource(message),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun ButtonLabel(@StringRes label: Int) {
    Text(
        text = stringResource(label),
        style = ButtonTextStyle,
        textAlign = TextAlign.Center,
    )
}

@FormFactorPreviews
@Composable
private fun WelcomeSheetPreview() {
    PracticingPrayerTheme { Surface { WelcomeSheet(getStarted = {}, skip = {}) } }
}
