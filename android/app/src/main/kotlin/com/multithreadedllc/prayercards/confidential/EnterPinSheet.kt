package com.multithreadedllc.prayercards.confidential

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@Composable
internal fun EnterPinSheet(flow: PinFallbackFlow, modifier: Modifier = Modifier) {
    LaunchedEffect(flow) {
        snapshotFlow { flow.entry.text.toString() }.collect { if (PinFallbackFlow.isWhole(it)) flow.submit(it) }
    }
    val secondsLeft = rememberSecondsLeft(flow.lockedUntil, onEnd = flow::refreshLockout)
    val hadFocus = rememberHadWindowFocus()
    EnterPinForm(
        entry = flow.entry,
        message = flow.message.takeIf { hadFocus },
        secondsLeft = secondsLeft,
        onClose = flow::cancel,
        modifier = modifier,
        announcesLock = hadFocus && secondsLeft != null,
    )
}

/**
 * The inside of the screen, apart so that a preview can draw each of its states. A [secondsLeft] that is
 * not null locks the field.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EnterPinForm(
    entry: TextFieldState,
    message: PinFallbackFlow.Message?,
    secondsLeft: Int?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    announcesLock: Boolean = secondsLeft != null,
) {
    val isLocked = secondsLeft != null
    val focus = remember { FocusRequester() }
    val page = MaterialTheme.colorScheme.surface
    Scaffold(
        modifier = modifier,
        containerColor = page,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.enter_pin), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                    }
                },
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = page),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Here, where the field is composed, which the scaffold does later than this function.
            val window = LocalWindowInfo.current
            LaunchedEffect(isLocked) {
                if (isLocked) return@LaunchedEffect
                // A window with no focus shows no keyboard.
                snapshotFlow { window.isWindowFocused }.first { it }
                focus.requestFocus()
            }
            PinEntry(entry, isLocked, Modifier.focusRequester(focus))
            PinStatus(message, secondsLeft, announcesLock)
        }
    }
}

/** A number field whose text is never seen, under six dots that stand for it. */
@Composable
private fun PinEntry(entry: TextFieldState, isLocked: Boolean, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.pin)
    val count = entry.text.length
    val typed = stringResource(R.string.pin_digits_entered, count)
    CompositionLocalProvider(
        // A selection or its handle would draw over the dots.
        LocalTextSelectionColors provides TextSelectionColors(Color.Transparent, Color.Transparent),
    ) {
        BasicSecureTextField(
            state = entry,
            modifier = modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = label
                    stateDescription = typed
                },
            enabled = !isLocked,
            inputTransformation = PinDigits,
            keyboardOptions = pinKeyboardOptions(ImeAction.Done),
            textObfuscationMode = TextObfuscationMode.Hidden,
            cursorBrush = SolidColor(Color.Transparent),
            decorator = { field ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    PinDots(count)
                    // Still laid out, which the field needs to take input.
                    Box(Modifier.matchParentSize().alpha(0f)) { field() }
                }
            },
        )
    }
}

@Composable
private fun PinDots(count: Int) {
    // Sized as text, so that the dots grow with the font scale.
    val size = with(LocalDensity.current) { 16.sp.toDp() }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Two groups, so that six dots that do not fit break into two rows of three.
        (0 until PIN_LENGTH).chunked(PIN_LENGTH / 2).forEach { group ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                group.forEach { index -> PinDot(isFilled = index < count, size = size) }
            }
        }
    }
}

@Composable
private fun PinDot(isFilled: Boolean, size: Dp) {
    val look = if (isFilled) {
        Modifier.background(MaterialTheme.colorScheme.onSurface, CircleShape)
    } else {
        Modifier.border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
    }
    Spacer(Modifier.size(size).then(look).testTag("pin-dot"))
}

/** The message under the dots, or the countdown of a lockout in its place. */
@Composable
private fun PinStatus(message: PinFallbackFlow.Message?, secondsLeft: Int?, announcesLock: Boolean) {
    val said = when (message) {
        is PinFallbackFlow.Message.Incorrect -> stringResource(R.string.incorrect_pin, message.attemptsLeft)
        PinFallbackFlow.Message.VerifyFailed -> stringResource(R.string.couldnt_verify_pin)
        null -> ""
    }
    val locked = stringResource(R.string.too_many_attempts)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        // Kept with no text, and as wide as the screen, so that TalkBack speaks each message that arrives.
        Text(
            text = if (secondsLeft == null) said else "",
            modifier = Modifier
                .fillMaxWidth()
                .testTag("enter-pin-status")
                .semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        if (secondsLeft != null) {
            Text(
                text = stringResource(R.string.too_many_attempts_wait, countdownText(secondsLeft)),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.Center,
            )
        }
        // Its words never change, so TalkBack speaks the lock once and no second of the countdown.
        Spacer(
            Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                if (announcesLock) contentDescription = locked
            },
        )
    }
}

/** The whole seconds until [until], counted down while it is not null, with [onEnd] called at the end. */
@Composable
private fun rememberSecondsLeft(until: Instant?, onEnd: () -> Unit): Int? {
    val end by rememberUpdatedState(onEnd)
    var millis by remember(until) { mutableLongStateOf(until?.let(::millisUntil) ?: 0) }
    LaunchedEffect(until) {
        if (until == null) return@LaunchedEffect
        var left = millisUntil(until)
        while (left > 0) {
            millis = left
            // A delay does not count the time that the device sleeps, so the clock is read each second.
            delay((left - 1) % 1000 + 1)
            left = millisUntil(until)
        }
        millis = 0
        end()
    }
    return until?.let { ((millis.coerceAtLeast(0) + 999) / 1000).toInt() }
}

private fun millisUntil(instant: Instant): Long = Duration.between(Instant.now(), instant).toMillis()

/** Minutes and seconds, as in "1:05". */
internal fun countdownText(seconds: Int): String =
    "%d:%02d".format(Locale.getDefault(), seconds / 60, seconds % 60)

@Composable
private fun EnterPinFormPreview(
    typed: String = "",
    message: PinFallbackFlow.Message? = null,
    secondsLeft: Int? = null,
) {
    PracticingPrayerTheme {
        EnterPinForm(rememberTextFieldState(typed), message, secondsLeft, onClose = {})
    }
}

@FormFactorPreviews
@Composable
private fun EnterPinEmptyPreview() = EnterPinFormPreview()

@FormFactorPreviews
@Composable
private fun EnterPinPartlyTypedPreview() = EnterPinFormPreview("246")

@FormFactorPreviews
@Composable
private fun EnterPinWrongPreview() = EnterPinFormPreview(message = PinFallbackFlow.Message.Incorrect(3))

@FormFactorPreviews
@Composable
private fun EnterPinLockedPreview() = EnterPinFormPreview(secondsLeft = 30)

@FormFactorPreviews
@Composable
private fun EnterPinUnreadablePreview() = EnterPinFormPreview(message = PinFallbackFlow.Message.VerifyFailed)
