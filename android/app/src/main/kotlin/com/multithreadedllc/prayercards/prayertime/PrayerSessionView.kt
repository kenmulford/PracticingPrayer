package com.multithreadedllc.prayercards.prayertime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.cards.IndexCardBorderWidth
import com.multithreadedllc.prayercards.cards.IndexCardStack
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme

/** The width of the close button and its margin, which the collection name keeps clear on both sides. */
private val TitleSidePadding = 56.dp

private val CardSideMargin = 16.dp

/** What a person does on [PrayerSessionContent]. */
internal data class PrayerSessionActions(
    val onClose: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onGoTo: (cardIndex: Int) -> Unit = {},
    val onRegroup: (PrayerSession.FaceMeasurements) -> Unit = {},
    val onTryAgain: () -> Unit = {},
    val onContinueWithoutRecording: () -> Unit = {},
    val onDismissFailure: () -> Unit = {},
)

/** Calls [reload] when Prayer Time closes, because its dialog leaves the page under it resumed. */
@Composable
internal fun AfterPrayerTime(services: AppServices, reload: () -> Unit) {
    val current by rememberUpdatedState(reload)
    LaunchedEffect(services) {
        var wasOpen = false
        services.prayerSession.collect { session ->
            if (wasOpen && session == null) current()
            wasOpen = session != null
        }
    }
}

@Composable
internal fun PrayerSessionView(session: PrayerSession, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val state by session.state.collectAsStateWithLifecycle()
    val close by rememberUpdatedState(onClose)
    val actions = remember(session) {
        PrayerSessionActions(
            onClose = { close() },
            onNext = session::next,
            onPrevious = session::previous,
            onGoTo = session::goTo,
            onRegroup = session::regroup,
            onTryAgain = session::tryAgain,
            onContinueWithoutRecording = session::continueWithoutRecording,
            onDismissFailure = session::dismissRecordingFailure,
        )
    }
    PrayerSessionContent(state, actions, modifier)
}

/** The inside of Prayer Time's window: the face of a card on screen, or the end of the session. */
@Composable
internal fun PrayerSessionContent(
    state: PrayerSessionState,
    actions: PrayerSessionActions,
    modifier: Modifier = Modifier,
) {
    var isChoosing by rememberSaveable { mutableStateOf(false) }
    var measurements by remember { mutableStateOf(PrayerSession.FaceMeasurements()) }
    // Held while the end screen shows, which has no buttons and so no card's height.
    var faceHeight by remember { mutableIntStateOf(0) }
    var buttonsHeight by remember { mutableIntStateOf(0) }
    val border = with(LocalDensity.current) { IndexCardBorderWidth.roundToPx() }
    LaunchedEffect(actions.onRegroup, measurements) { actions.onRegroup(measurements) }
    Surface(
        modifier = modifier.fillMaxSize(),
        color = PracticingPrayerTheme.colors.prayerTimeBackground,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        BoxWithConstraints {
            val isShort = maxHeight < WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND.dp
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                IndexCardRuler(state.cards, faceHeight, CardSideMargin, onMeasured = { measurements = it })
                SessionTopRow(state, actions.onClose, onChoose = { isChoosing = true })
                val isTight = isShort && isLargeText()
                SessionFaces(
                    state = state,
                    actions = actions,
                    buttonsHeight = { buttonsHeight },
                    scrollsName = { face ->
                        val names =
                            if (face.count > 1) measurements.numberedNameHeights else measurements.nameHeights
                        // A name that stayed in place would leave the prayers no room.
                        isTight ||
                            (faceHeight > 0 && (names[state.cards[face.cardIndex].id] ?: 0) > faceHeight / 2)
                    },
                    onFaceHeight = { faceHeight = it - border },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                if (state.card != null) {
                    MoveButtons(
                        isFirst = state.isFirst,
                        actions = actions,
                        modifier = Modifier.onSizeChanged { buttonsHeight = it.height },
                    )
                }
            }
        }
    }
    if (isChoosing && !state.isComplete) {
        SessionCardsSheet(
            state = state,
            onSelect = {
                isChoosing = false
                actions.onGoTo(it)
            },
            onDismiss = { isChoosing = false },
        )
    }
    state.recordingFailure?.let { RecordingFailureDialog(it.message, actions) }
}

/**
 * What shows between the top row and the buttons, where a swipe moves as the buttons do: the face on
 * screen over the edges of those to come, or the end of the session, and during a move the face left.
 */
@Composable
private fun SessionFaces(
    state: PrayerSessionState,
    actions: PrayerSessionActions,
    buttonsHeight: () -> Int,
    scrollsName: (PrayerSession.Face) -> Boolean,
    onFaceHeight: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(actions)
    val onSwipe = remember {
        { swipe: IndexCardSwipe ->
            when (swipe) {
                IndexCardSwipe.Next -> current.onNext()
                IndexCardSwipe.Previous -> current.onPrevious()
            }
        }
    }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val windowWidth = LocalWindowInfo.current.containerSize.width.toFloat()
    val exit = if (isRtl) windowWidth else -windowWidth
    val shown = state.face
    val move = rememberCardMove(state.faceIndex, shown, state.moves)
    val left = move?.left
    Box(modifier.indexCardSwipe(isRtl, onSwipe).testTag("prayer-time-faces")) {
        // Under every face, and as tall as without the buttons while the last face comes back over it.
        val isEndLeft = move != null && left == null
        if (shown == null || isEndLeft) {
            SessionEnd(
                wasEveryCardShown = state.wasEveryCardShown,
                // A face that is left runs no action.
                onDone = { if (shown == null) actions.onClose() },
                modifier = Modifier
                    .fillMaxWidth()
                    .extendedDown { if (shown != null) buttonsHeight() else 0 }
                    .cardMove(move, isLeft = isEndLeft, exit),
            )
        }
        // The later face first, so that the earlier one lies on it.
        val faces = listOfNotNull(shown, left).let { if (move?.isForward == false) it.reversed() else it }
        if (faces.isNotEmpty()) {
            IndexCardStack(
                modifier = Modifier
                    .fillMaxSize()
                    // The last face keeps its size while it leaves, though the buttons are gone.
                    .extendedDown { if (shown == null) -buttonsHeight() else 0 }
                    .padding(start = CardSideMargin, top = 4.dp, end = CardSideMargin, bottom = 12.dp),
                sheets = IndexCardEdge.count(state.faceIndex, state.faces.size),
                room = IndexCardEdge.MOST,
                maxWidth = Dp.Unspecified,
            ) {
                Box {
                    faces.forEach { face ->
                        // A face of its own, so that each one opens at its top.
                        key(face.id) {
                            val measure = if (face == shown) {
                                Modifier.onSizeChanged { onFaceHeight(it.height) }
                            } else {
                                Modifier
                            }
                            IndexCardFace(
                                title = state.cards[face.cardIndex].title,
                                prayers = face.items,
                                number = face.number,
                                count = face.count,
                                scrollsName = scrollsName(face),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .cardMove(move, isLeft = face == left, exit)
                                    .then(measure),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Gives the content [extra] pixels of height more than the space, or fewer, from the top of the space. */
private fun Modifier.extendedDown(extra: () -> Int): Modifier = layout { measurable, constraints ->
    val height = (constraints.maxHeight + extra()).coerceAtLeast(0)
    val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(placeable.width, constraints.maxHeight) { placeable.place(0, 0) }
}

@Composable
private fun SessionTopRow(state: PrayerSessionState, onClose: () -> Unit, onChoose: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp)) {
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterStart)) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close_prayer_time))
        }
        val card = state.card ?: return@Box
        // As far from each side, so that the name centers on the screen and not beside the close button.
        val title = Modifier.align(Alignment.Center).padding(horizontal = TitleSidePadding - 4.dp)
        val name = card.collection?.name ?: stringResource(R.string.loose_cards)
        if (state.cardCount > 1) {
            TextButton(
                onClick = onChoose,
                modifier = title,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) {
                CollectionName(name, Modifier.weight(1f, fill = false))
                Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null)
            }
        } else {
            CollectionName(name, title)
        }
    }
}

@Composable
private fun CollectionName(name: String, modifier: Modifier = Modifier) {
    Text(
        name,
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun MoveButtons(isFirst: Boolean, actions: PrayerSessionActions, modifier: Modifier = Modifier) {
    // Both as tall as the one whose word wraps.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val size = Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp)
        val padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        FilledTonalButton(onClick = actions.onPrevious, modifier = size, enabled = !isFirst, contentPadding = padding) {
            Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = null, Modifier.size(22.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                stringResource(R.string.previous),
                modifier = Modifier.weight(1f, fill = false),
                textAlign = TextAlign.Center,
            )
        }
        Button(onClick = actions.onNext, modifier = size, contentPadding = padding) {
            Text(
                stringResource(R.string.next),
                modifier = Modifier.weight(1f, fill = false),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.width(4.dp))
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, Modifier.size(22.dp))
        }
    }
}

@Composable
private fun SessionEnd(wasEveryCardShown: Boolean, onDone: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(R.drawable.ic_folded_hands),
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = PracticingPrayerTheme.colors.accentText,
        )
        Text(
            stringResource(
                if (wasEveryCardShown) R.string.prayed_through_all_cards else R.string.reached_end_of_cards,
            ),
            modifier = Modifier.semantics { heading() },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.headlineSmall,
        )
        Button(onClick = onDone, modifier = Modifier.widthIn(min = 200.dp).heightIn(min = 56.dp)) {
            Text(stringResource(R.string.done))
        }
    }
}

@Composable
private fun RecordingFailureDialog(message: String?, actions: PrayerSessionActions) {
    AlertDialog(
        onDismissRequest = actions.onDismissFailure,
        confirmButton = {
            TextButton(onClick = actions.onTryAgain, colors = accentTextButtonColors()) {
                Text(stringResource(R.string.try_again))
            }
        },
        dismissButton = {
            TextButton(onClick = actions.onContinueWithoutRecording, colors = accentTextButtonColors()) {
                Text(stringResource(R.string.continue_without_recording))
            }
        },
        title = { Text(stringResource(R.string.couldnt_record_prayer)) },
        text = message?.let {
            { Text(it, Modifier.verticalScroll(rememberScrollState())) }
        },
    )
}

/** A session for a preview: two cards of one collection and one in Loose Cards. */
internal fun sampleSessionState(faceIndex: Int = 0, failure: RecordingFailure? = null): PrayerSessionState {
    val church = CardBoxRecord(
        id = 1,
        name = "Church",
        isSystem = false,
        systemKey = null,
        sortOrder = 0,
        protectAllCards = false,
        cardProtectionMode = CardProtectionMode.Unprotected,
        createdAtTicks = 0,
        updatedAtTicks = 0,
    )
    fun card(id: Long, title: String, collection: CardBoxRecord?, vararg prayers: String) = SessionCard(
        id = id,
        title = title,
        collection = collection,
        prayers = prayers.mapIndexed { index, prayer -> samplePrayer(id * 10 + index, prayer, title) },
    )
    return PrayerSessionState(
        cards = listOf(
            card(1, "Sarah Mitchell", null, "Healing after knee surgery", "Peace for Eli"),
            card(2, "Small Group", church, "Safe travel for the retreat"),
            card(3, "Missionaries", church, "Visas for the Parkers"),
        ),
        faceIndex = faceIndex,
        recordedIds = setOf(10, 11),
        recordingFailure = failure,
    )
}

/** A card on several faces for a preview, which measures nothing and so is split here. */
private fun sampleContinuedState(prayersPerFace: Int): PrayerSessionState {
    val prayers = listOf(
        "New families feeling welcome",
        "Daniel's dad in hospice",
        "A host home for spring",
    ).mapIndexed { index, prayer -> samplePrayer(index + 1L, prayer, "Small Group") }
    val faces = prayers.chunked(prayersPerFace)
    return PrayerSessionState(
        cards = listOf(SessionCard(id = 1, title = "Small Group", collection = null, prayers = prayers)),
        faces = faces.mapIndexed { index, items ->
            PrayerSession.Face(cardIndex = 0, number = index + 1, count = faces.size, items = items)
        },
    )
}

@Composable
private fun SessionPreview(state: PrayerSessionState) {
    PracticingPrayerTheme { PrayerSessionContent(state, PrayerSessionActions()) }
}

@FormFactorPreviews
@Composable
private fun FirstCardPreview() = SessionPreview(sampleSessionState())

/** A phone turned to landscape, which only Prayer Time is. */
@Preview(name = "Phone landscape light", device = "spec:width=891dp,height=411dp,dpi=420")
@Preview(name = "Phone landscape largest text", device = "spec:width=891dp,height=411dp,dpi=420", fontScale = 2f)
@Composable
private fun LandscapeCardPreview() = SessionPreview(sampleSessionState())

@FormFactorPreviews
@Composable
private fun LaterCardPreview() = SessionPreview(sampleSessionState(faceIndex = 1))

@FormFactorPreviews
@Composable
private fun ContinuedCardPreview() = SessionPreview(sampleContinuedState(if (isLargeText()) 1 else 2))

@FormFactorPreviews
@Composable
private fun SessionEndPreview() = SessionPreview(sampleSessionState(faceIndex = 3))

@FormFactorPreviews
@Composable
private fun RecordingFailurePreview() =
    SessionPreview(sampleSessionState(failure = RecordingFailure("The disk is full", card = null)))
