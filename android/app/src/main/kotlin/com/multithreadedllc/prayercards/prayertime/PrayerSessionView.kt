package com.multithreadedllc.prayercards.prayertime

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppSnackbarHost
import com.multithreadedllc.prayercards.BoundOverlayWindow
import com.multithreadedllc.prayercards.DialogWords
import com.multithreadedllc.prayercards.FoldFocusWindow
import com.multithreadedllc.prayercards.HighPriorityAnnouncement
import com.multithreadedllc.prayercards.HighPriorityAnnouncementHost
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.LocalFoldLayout
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SEEN_MILLIS
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.cards.IndexCardBorderWidth
import com.multithreadedllc.prayercards.cards.IndexCardStack
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.confidential.SecureMenuWindow
import com.multithreadedllc.prayercards.dialogFold
import com.multithreadedllc.prayercards.fitOnOneLine
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.isLargeText
import com.multithreadedllc.prayercards.keepsFocus
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.screenReader
import com.multithreadedllc.prayercards.stepFocus
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The width of the close button and its margin, which the collection name keeps clear on both sides. */
private val TitleSidePadding = 56.dp

/** The room above and under the card inside its place. */
private val CardPlaceTop = 4.dp
private val CardPlaceBottom = 12.dp

/** Between two of the buttons under the card, and at both sides of the label in one. */
private val MoveButtonGap = 8.dp
private val MoveButtonPadding = 8.dp

/** The longest that a sheet, a menu or a dialog that closed takes to give the window its focus back. */
private const val WINDOW_FOCUS_MILLIS = 1_000L

/** What a face that has been left adds to its elements. */
private val NoPart: (PrayerCardFocus) -> Modifier = { Modifier }

/** The words of [PrayerSession.AUTO_INTERVALS], in its order. */
private val IntervalWords = listOf(R.string.thirty_seconds, R.string.one_minute, R.string.two_minutes)

/**
 * What a person does on [PrayerSessionContent]. A move takes where TalkBack's focus was as it was asked
 * for.
 */
internal data class PrayerSessionActions(
    val onClose: () -> Unit = {},
    val onNext: (held: PrayerCardFocus?) -> Unit = {},
    val onPrevious: (held: PrayerCardFocus?) -> Unit = {},
    val onGoTo: (cardIndex: Int, held: PrayerCardFocus?) -> Unit = { _, _ -> },
    val onRegroup: (PrayerSession.FaceMeasurements) -> Unit = {},
    val onTryAgain: () -> Unit = {},
    val onContinueWithoutRecording: () -> Unit = {},
    val onDismissFailure: () -> Unit = {},
    val onAutoChange: (isOn: Boolean) -> Unit = {},
    val onInterval: (seconds: Int) -> Unit = {},
    val onPause: () -> Unit = {},
    val onResume: () -> Unit = {},
    val onCheckedChange: (prayerId: Long, checked: Boolean) -> Unit = { _, _ -> },
    val onToggleAnswered: (PrayerListItem) -> Unit = {},
    val onDismissError: () -> Unit = {},
    val onResultShown: () -> Unit = {},
    val onMoveShown: () -> Unit = {},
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
internal fun PrayerSessionView(
    session: PrayerSession,
    preferences: AppPreferences,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    announce: (message: String) -> Unit = HighPriorityAnnouncement::post,
    heldFocus: () -> PrayerCardFocus? = rememberHeldFocus(),
    isTouchExploring: () -> Boolean = rememberTouchExploration(),
) {
    val state by session.state.collectAsStateWithLifecycle()
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(session, preferences) {
        session.setInterval(PrayerSession.autoInterval(preferences.autoModeIntervalSeconds))
    }
    // Not ON_PAUSE, because the app can lose the focus while it stays in sight. A rotation, a fold or a
    // resize stops the activity too, with the app in sight all along.
    val activity = LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (activity?.isChangingConfigurations != true) session.pause()
    }
    val actions = remember(session, preferences) {
        PrayerSessionActions(
            onClose = { close() },
            onNext = session::next,
            onPrevious = session::previous,
            onGoTo = session::goTo,
            onRegroup = session::regroup,
            onTryAgain = session::tryAgain,
            onContinueWithoutRecording = session::continueWithoutRecording,
            onDismissFailure = session::dismissRecordingFailure,
            onAutoChange = session::setAuto,
            onInterval = {
                preferences.autoModeIntervalSeconds = it
                session.setInterval(it)
            },
            onPause = session::pause,
            onResume = session::resume,
            onCheckedChange = session::setChecked,
            onToggleAnswered = session::toggleAnswered,
            onDismissError = session::dismissError,
            onResultShown = session::onResultShown,
            onMoveShown = session::onMoveShown,
        )
    }
    FoldFocusWindow()
    val window = LocalFoldLayout.current
    val dialogFold = dialogFold()
    PrayerSessionContent(
        state = state,
        actions = actions,
        modifier = modifier.then(dialogFold.placement),
        countDown = session::countDown,
        layout = PrayerTimeLayout.pick(window.fold),
        windowWidth = window.width,
        fold = dialogFold.fold?.bounds,
        announce = announce,
        heldFocus = heldFocus,
        isTouchExploring = isTouchExploring,
    )
    // Prayer Time's dialog is a window of its own, and so needs a place of its own to speak in.
    HighPriorityAnnouncementHost()
}

/**
 * The inside of Prayer Time's window: the face of a card on screen, or the end of the session.
 * [countDown] runs while auto advance does, from the start again after each move and each new interval.
 * [layout] and [windowWidth], the whole window's, give the measures, and a width of 0 gives a phone's.
 * [fold] is in this content's coordinates, and only the half-folded layouts read it.
 * [PrayerTimeLayout.HalfFoldedWide] lays its two sides out as a book's pages. [heldFocus] gives where
 * TalkBack's focus is as a move is asked for, [isTouchExploring] whether TalkBack is on, and [announce]
 * speaks what has no text on screen.
 */
@Composable
internal fun PrayerSessionContent(
    state: PrayerSessionState,
    actions: PrayerSessionActions,
    modifier: Modifier = Modifier,
    countDown: suspend (heldFocus: () -> PrayerCardFocus?) -> Unit = {},
    layout: PrayerTimeLayout = PrayerTimeLayout.Flat,
    windowWidth: Dp = 0.dp,
    fold: DpRect? = null,
    announce: (message: String) -> Unit = HighPriorityAnnouncement::post,
    heldFocus: () -> PrayerCardFocus? = rememberHeldFocus(),
    isTouchExploring: () -> Boolean = rememberTouchExploration(),
) {
    var isChoosing by rememberSaveable { mutableStateOf(false) }
    var measurements by remember { mutableStateOf(PrayerSession.FaceMeasurements()) }
    var slot by remember { mutableStateOf(PrayerCardSlot()) }
    var buttonsHeight by remember { mutableIntStateOf(0) }
    var topRowHeight by remember { mutableIntStateOf(0) }
    var underFoldHeight by remember { mutableIntStateOf(0) }
    val tabletopFold = fold?.takeIf { layout == PrayerTimeLayout.HalfFoldedTall }
    val halves = tabletopFold?.let { PrayerTimeHalves.around(it.top, it.bottom) }
    val border = with(LocalDensity.current) { IndexCardBorderWidth.roundToPx() }
    // A height measured in another layout would split the cards once more on the way to the new one.
    val faceHeight = if (slot.layout == layout && slot.height > 0) slot.height - border else 0
    val cardMargin = layout.cardMargin(windowWidth)
    LaunchedEffect(actions.onRegroup, measurements) { actions.onRegroup(measurements) }
    // Held while the sheet of cards or a failed mark's dialog is open, so that nothing moves or is
    // recorded behind it.
    val isCountingDown = state.isCountingDown && !isChoosing && state.errorMessage == null
    LaunchedEffect(isCountingDown, state.moves, state.interval) {
        if (isCountingDown) countDown(heldFocus)
    }
    MarkResultEffect(state.markResult, actions.onResultShown)
    val moveFocus = remember { MoveFocus() }
    val currentAnnounce by rememberUpdatedState(announce)
    MoveResultEffect(state, moveFocus, currentAnnounce, actions.onMoveShown)
    val windowInfo = LocalWindowInfo.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    fun say(@StringRes words: Int) {
        scope.launch {
            // The auto advance menu is a window over this one until it has gone.
            windowInfo.awaitFocus()
            currentAnnounce(resources.getString(words))
        }
    }
    // The controls of auto advance, which say what a person did. A pause that the session makes says nothing.
    val spoken = actions.copy(
        onAutoChange = { isOn ->
            actions.onAutoChange(isOn)
            if (isOn) say(R.string.auto_advance_started)
        },
        onPause = {
            actions.onPause()
            say(R.string.paused)
        },
        onResume = {
            actions.onResume()
            say(R.string.resumed)
        },
    )
    val nextWords = stringResource(R.string.next)
    val previousWords = stringResource(R.string.previous)
    // For each element of the shown face, and the end sentence, that TalkBack can focus.
    val part = { at: PrayerCardFocus ->
        Modifier
            .testTag(at.tag)
            .semantics {
                customActions = listOfNotNull(
                    CustomAccessibilityAction(nextWords) {
                        actions.onNext(at)
                        true
                    }.takeUnless { state.isComplete },
                    CustomAccessibilityAction(previousWords) {
                        actions.onPrevious(at)
                        true
                    }.takeUnless { state.isFirst },
                )
            }
            .takesFocus(moveFocus, at)
    }
    val bookFold = fold?.takeIf { layout == PrayerTimeLayout.HalfFoldedWide }
    Scaffold(
        // Each test tag is its node's resource name, by which [rememberHeldFocus] knows the element.
        modifier = modifier.fillMaxSize().semantics { testTagsAsResourceId = true },
        // Lifted by the buttons' height, so that a message covers neither. The book layout draws its
        // messages itself, because this slot would center one on the fold.
        snackbarHost = {
            if (bookFold == null) {
                val lift = with(LocalDensity.current) {
                    when {
                        // Above the fold, which a message must not cross.
                        halves != null ->
                            (underFoldHeight - WindowInsets.safeDrawing.getBottom(this)).coerceAtLeast(0)
                        state.card != null -> buttonsHeight
                        else -> 0
                    }.toDp()
                }
                AppSnackbarHost(Modifier.padding(bottom = lift))
            }
        },
        containerColor = PracticingPrayerTheme.colors.prayerTimeBackground,
        contentColor = MaterialTheme.colorScheme.onSurface,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        BoxWithConstraints {
            // From the content's own shape, so that a wide tablet or a resized window counts as a turned phone.
            val isLandscape = maxWidth > maxHeight
            val direction = LocalLayoutDirection.current
            val book = bookFold?.let {
                PrayerTimeBook.of(
                    fold = it,
                    windowWidth = maxWidth,
                    isRtl = direction == LayoutDirection.Rtl,
                    startInset = innerPadding.calculateStartPadding(direction),
                    endInset = innerPadding.calculateEndPadding(direction),
                )
            }
            // The book's halves take the side insets themselves, because they meet at the fold.
            val around = if (book == null) {
                innerPadding
            } else {
                PaddingValues(
                    top = innerPadding.calculateTopPadding(),
                    bottom = innerPadding.calculateBottomPadding(),
                )
            }
            val startSide = if (book == null) Modifier else Modifier.startHalf(book)
            val cardStartMargin = if (book == null) cardMargin else BookMargin
            val cardEndMargin = book?.foldMargin ?: cardMargin
            val upperEnd = halves?.upperEnd?.coerceIn(0.dp, maxHeight)
            Column(Modifier.fillMaxSize()) {
                // Half-folded on a table, the bottom inset is the lower half's, under the fold.
                val above = if (upperEnd == null) {
                    Modifier.weight(1f).padding(around).consumeWindowInsets(innerPadding)
                } else {
                    Modifier
                        .height(upperEnd)
                        // Read whole before the controls under the fold.
                        .semantics { isTraversalGroup = true }
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        )
                }
                Column(above.fillMaxWidth()) {
                    IndexCardRuler(
                        cards = state.cards,
                        faceHeight = faceHeight,
                        cardStartMargin = cardStartMargin,
                        cardEndMargin = cardEndMargin,
                        onMeasured = { measurements = it },
                        modifier = startSide,
                    )
                    // The auto advance menu opens under the top row, and stops at the fold.
                    val menuMaxHeight = upperEnd?.let {
                        val rowEnd = with(LocalDensity.current) {
                            (WindowInsets.safeDrawing.getTop(this) + topRowHeight).toDp()
                        }
                        (it - rowEnd).coerceAtLeast(48.dp)
                    } ?: Dp.Unspecified
                    Box(Modifier.fillMaxWidth()) {
                        SessionTopRow(
                            state = state,
                            actions = spoken,
                            onChoose = { isChoosing = true },
                            endMargin = book?.foldMargin ?: 4.dp,
                            menuMaxHeight = menuMaxHeight,
                            modifier = startSide.onSizeChanged { topRowHeight = it.height },
                        )
                        if (book != null && state.nextFace != null) {
                            Text(
                                stringResource(R.string.next),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = book.startWidth + book.foldMargin + 4.dp, bottom = 8.dp)
                                    .clearAndSetSemantics {},
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    // Half-folded on a table, the card has the upper half only.
                    val isTight = (upperEnd ?: this@BoxWithConstraints.maxHeight) <
                        WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND.dp && isLargeText()
                    SessionFaces(
                        state = state,
                        actions = actions,
                        buttonsHeight = { if (halves == null) buttonsHeight else 0 },
                        scrollsName = { face ->
                            val names =
                                if (face.count > 1) measurements.numberedNameHeights else measurements.nameHeights
                            // A name that stayed in place would leave the prayers no room.
                            isTight ||
                                (faceHeight > 0 && (names[state.cards[face.cardIndex].id] ?: 0) > faceHeight / 2)
                        },
                        layout = layout,
                        book = book,
                        cardStartMargin = cardStartMargin,
                        cardEndMargin = cardEndMargin,
                        showsDone = halves == null,
                        part = part,
                        heldFocus = heldFocus,
                        onSliding = { moveFocus.isSliding = it },
                        onSlotHeight = { slot = slot.taking(PrayerCardSlot(layout, it), state.isComplete) },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    if (halves == null && state.card != null) {
                        MoveButtons(
                            state = state,
                            actions = spoken,
                            heldFocus = heldFocus,
                            isLandscape = isLandscape,
                            maxWidth = layout.maxButtonsWidth(windowWidth),
                            startPadding = if (book == null) 16.dp else BookMargin,
                            endPadding = book?.foldMargin ?: 16.dp,
                            modifier = startSide.onSizeChanged { buttonsHeight = it.height },
                        )
                    }
                }
                if (tabletopFold != null && halves != null && upperEnd != null) {
                    UnderFold(
                        state = state,
                        actions = spoken,
                        heldFocus = heldFocus,
                        foldHeight = (tabletopFold.bottom - upperEnd).coerceAtLeast(0.dp),
                        clearance = (halves.lowerStart - tabletopFold.bottom).coerceAtLeast(0.dp),
                        windowWidth = windowWidth,
                        modifier = Modifier.weight(1f).fillMaxWidth().onSizeChanged { underFoldHeight = it.height },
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
                // The sheet was a window of its own, so focus was on nothing of this one. The move goes on
                // as from the card's name, and only with TalkBack on, because without it no move takes focus.
                val held = state.face?.id?.takeIf { isTouchExploring() }?.let(PrayerCardFocus::Name)
                actions.onGoTo(it, held)
            },
            onDismiss = { isChoosing = false },
        )
    }
    state.recordingFailure?.let { RecordingFailureDialog(it.message, actions) }
    state.errorMessage?.let {
        CollectionErrorDialog(
            title = stringResource(R.string.couldnt_mark_answered),
            message = it.ifEmpty { null },
            onDismiss = actions.onDismissError,
        )
    }
}

/**
 * What shows under a level fold: nothing for [foldHeight], and then a panel to the window's side and bottom
 * edges with the large buttons, or with Done at the end, which start [clearance] or more down it.
 */
@Composable
private fun UnderFold(
    state: PrayerSessionState,
    actions: PrayerSessionActions,
    heldFocus: () -> PrayerCardFocus?,
    foldHeight: Dp,
    clearance: Dp,
    windowWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val side = if (windowWidth >= WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp) 32.dp else 16.dp
    val bottomInset = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    Column(modifier.semantics { isTraversalGroup = true }) {
        Spacer(Modifier.height(foldHeight))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PracticingPrayerTheme.colors.cardsUnderneath)
                .testTag("prayer-time-panel")
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(top = clearance, bottom = maxOf(clearance, bottomInset))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = side),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.card != null) {
                PrayerTimeLargeControls(state, actions, heldFocus)
            } else {
                DoneButton(actions.onClose)
            }
        }
    }
}

/** Tells of a mark once, with a success haptic for an answered prayer. */
@Composable
private fun MarkResultEffect(result: MarkResult?, onShown: () -> Unit) {
    val snackbar = LocalAppSnackbar.current
    val resources = LocalResources.current
    val view = LocalView.current
    LaunchedEffect(result) {
        if (result == null) return@LaunchedEffect
        if (result.isAnswered) {
            // The view's own, which needs no vibrate permission. CONFIRM is new in API 30.
            view.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= 30) {
                    HapticFeedbackConstants.CONFIRM
                } else {
                    HapticFeedbackConstants.VIRTUAL_KEY
                },
            )
        }
        val message = if (result.isAnswered) R.string.name_marked_answered else R.string.name_marked_active
        snackbar.show(resources.getString(message, result.title), namesHidden = result.isProtected)
        onShown()
    }
}

/** What the screen holds to put TalkBack's focus on another element after a move. */
@Stable
private class MoveFocus {
    var target by mutableStateOf<PrayerCardFocus?>(null)
    var isSliding by mutableStateOf(false)
    val requester = FocusRequester()
}

/** Only the element a move sends focus to is focusable, so that without TalkBack the card adds no tab stop. */
private fun Modifier.takesFocus(focus: MoveFocus, at: PrayerCardFocus): Modifier =
    if (at == focus.target) focusRequester(focus.requester).focusable() else this

/** Waits for a sheet, a menu or a dialog over this window to go, which would take a message and the focus. */
private suspend fun WindowInfo.awaitFocus() {
    withTimeoutOrNull(WINDOW_FOCUS_MILLIS) { snapshotFlow { isWindowFocused }.first { it } }
}

/**
 * Puts TalkBack's focus where [PrayerSessionState.focus] has it after a move, and then speaks the position,
 * each once. A move is told of until then, so that a screen built again neither loses nor repeats it.
 */
@Composable
private fun MoveResultEffect(
    state: PrayerSessionState,
    moveFocus: MoveFocus,
    announce: (String) -> Unit,
    onShown: () -> Unit,
) {
    // A change of size can split the faces again while this waits.
    val current by rememberUpdatedState(state)
    val windowInfo = LocalWindowInfo.current
    val resources = LocalResources.current
    LaunchedEffect(state.moveResult) {
        val move = state.moveResult ?: return@LaunchedEffect
        windowInfo.awaitFocus()
        val target = current.focus(afterMoveFrom = move.held)
        moveFocus.target = target
        if (target != null) {
            // The new face is laid out at the next frame, which tells of its slide.
            withFrameNanos {}
            snapshotFlow { moveFocus.isSliding }.first { !it }
            // Compose sends TalkBack the focus of a node only if it has looked at the node without it.
            delay(SEEN_MILLIS)
            moveFocus.requester.requestFocus()
        }
        val words = current.positionAnnouncement
        announce(resources.getString(words.text, *words.args.toTypedArray()))
        onShown()
    }
}

/** The element of this window that TalkBack's focus is on, or null without TalkBack and on any other one. */
@Composable
private fun rememberHeldFocus(): () -> PrayerCardFocus? {
    val reader = screenReader()
    return remember(reader) { { PrayerCardFocus.of(reader.focusedName()) } }
}

@Composable
private fun rememberTouchExploration(): () -> Boolean {
    val reader = screenReader()
    return remember(reader) { { reader.isOn } }
}

/**
 * What shows between the top row and the buttons, where a swipe moves as the buttons do: the face on
 * screen over the edges of those to come, or the end of the session, and during a move the face left.
 * A [book] has all that on its start half, with no edges, and the next card on the other.
 */
@Composable
private fun SessionFaces(
    state: PrayerSessionState,
    actions: PrayerSessionActions,
    buttonsHeight: () -> Int,
    scrollsName: (PrayerSession.Face) -> Boolean,
    layout: PrayerTimeLayout,
    book: PrayerTimeBook?,
    cardStartMargin: Dp,
    cardEndMargin: Dp,
    showsDone: Boolean,
    part: (PrayerCardFocus) -> Modifier,
    heldFocus: () -> PrayerCardFocus?,
    onSliding: (Boolean) -> Unit,
    onSlotHeight: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(actions)
    val held by rememberUpdatedState(heldFocus)
    val onSwipe = remember {
        { swipe: IndexCardSwipe ->
            when (swipe) {
                IndexCardSwipe.Next -> current.onNext(held())
                IndexCardSwipe.Previous -> current.onPrevious(held())
            }
        }
    }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val windowWidth = LocalWindowInfo.current.containerSize.width.toFloat()
    // A book's start half is at the window's start edge, so its width takes a card off the window.
    val distance = book?.let { with(LocalDensity.current) { it.startWidth.toPx() } } ?: windowWidth
    val exit = if (isRtl) distance else -distance
    val shown = state.face
    val move = rememberCardMove(state.faceIndex, shown, state.moves)
    SideEffect { onSliding(move != null) }
    val left = move?.left
    val cardPlace = Modifier
        .fillMaxSize()
        // The last face keeps its size while it leaves, though the buttons are gone.
        .extendedDown { if (shown == null) -buttonsHeight() else 0 }
        .padding(start = cardStartMargin, top = CardPlaceTop, end = cardEndMargin, bottom = CardPlaceBottom)
    Box(modifier.indexCardSwipe(isRtl, onSwipe).testTag("prayer-time-faces")) {
        Box(if (book == null) Modifier.fillMaxSize() else Modifier.startHalf(book).fillMaxHeight()) {
            // Draws nothing, and measures the card's place on the end screen too. A new layout measures it
            // again, even at the same size.
            key(layout) {
                IndexCardStack(cardPlace, sheets = 0, room = IndexCardEdge.MOST, maxWidth = Dp.Unspecified) {
                    Spacer(Modifier.fillMaxSize().onSizeChanged { onSlotHeight(it.height) })
                }
            }
            // Under every face, and as tall as without the buttons while the last face comes back over it.
            val isEndLeft = move != null && left == null
            if (shown == null || isEndLeft) {
                SessionEnd(
                    wasEveryCardShown = state.wasEveryCardShown,
                    // A face that is left runs no action.
                    onDone = { if (shown == null) actions.onClose() },
                    showsDone = showsDone,
                    foldMargin = book?.foldMargin ?: 0.dp,
                    sentenceModifier = if (shown == null) part(PrayerCardFocus.CompletionTitle) else Modifier,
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
                    modifier = cardPlace,
                    sheets = if (book == null) IndexCardEdge.count(state.faceIndex, state.faces.size) else 0,
                    room = IndexCardEdge.MOST,
                    maxWidth = Dp.Unspecified,
                ) {
                    Box {
                        faces.forEach { face ->
                            // A face of its own, so that each one opens at its top.
                            key(face.id) {
                                IndexCardFace(
                                    title = state.cards[face.cardIndex].title,
                                    prayers = face.items,
                                    number = face.number,
                                    count = face.count,
                                    scrollsName = scrollsName(face),
                                    checkedIds = state.checkedIds,
                                    answeredIds = state.answeredIds,
                                    onCheckedChange = actions.onCheckedChange,
                                    onToggleAnswered = actions.onToggleAnswered,
                                    part = if (face == left) NoPart else part,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .cardMove(move, isLeft = face == left, exit),
                                )
                            }
                        }
                    }
                }
            }
        }
        if (book != null) {
            NextCard(
                state = state,
                move = move,
                maxWidth = book.cardWidth,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .width(book.otherWidth)
                    .fillMaxHeight()
                    .padding(
                        start = book.foldMargin,
                        top = CardPlaceTop,
                        end = BookMargin + book.endInset,
                        bottom = CardPlaceBottom,
                    ),
            )
            Box(Modifier.align(Alignment.BottomStart).startHalf(book)) {
                // The message has 12 dp of its own around it.
                AppSnackbarHost(Modifier.align(Alignment.BottomCenter).padding(end = book.foldMargin - 12.dp))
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

/** Close, the card's collection and auto advance, with [endMargin] after auto advance. */
@Composable
private fun SessionTopRow(
    state: PrayerSessionState,
    actions: PrayerSessionActions,
    onChoose: () -> Unit,
    endMargin: Dp,
    menuMaxHeight: Dp,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        IconButton(onClick = actions.onClose, modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp).focusRing(CircleShape, TouchTargetMargin)) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close_prayer_time))
        }
        val card = state.card ?: return@Box
        val showCards = stringResource(R.string.show_cards_by_collection)
        // As far from each side, so that the name centers on the row and not between the two buttons.
        val title = Modifier.align(Alignment.Center).padding(horizontal = TitleSidePadding - 4.dp + endMargin)
        val name = card.collection?.name ?: stringResource(R.string.loose_cards)
        if (state.cardCount > 1) {
            TextButton(
                onClick = onChoose,
                modifier = title
                    .semantics { onClick(label = showCards, action = null) }
                    .keepsFocus("collection")
                    .focusRing(CircleShape, 0.dp, TouchTargetMargin),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) {
                CollectionName(name, Modifier.weight(1f, fill = false))
                Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null)
            }
        } else {
            CollectionName(name, title)
        }
        AutoAdvanceMenu(
            isAuto = state.isAuto,
            interval = state.interval,
            onAutoChange = actions.onAutoChange,
            onInterval = actions.onInterval,
            menuMaxHeight = menuMaxHeight,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = endMargin),
        )
    }
}

/** The auto advance button and its menu. */
@Composable
private fun AutoAdvanceMenu(
    isAuto: Boolean,
    interval: Int,
    onAutoChange: (Boolean) -> Unit,
    onInterval: (Int) -> Unit,
    menuMaxHeight: Dp,
    modifier: Modifier = Modifier,
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    // A box of its own, so that the menu opens at the button.
    Box(modifier) {
        val on = stringResource(R.string.on)
        IconButton(
            onClick = { isOpen = true },
            modifier = Modifier
                .testTag(PrayerCardFocus.AutoAdvance.tag)
                .semantics { if (isAuto) stateDescription = on }
                .keepsFocus("auto-advance")
                .focusRing(CircleShape, TouchTargetMargin),
        ) {
            Icon(
                painterResource(R.drawable.ic_timer),
                contentDescription = stringResource(R.string.auto_advance_description),
                tint = if (isAuto) PracticingPrayerTheme.colors.accentText else LocalContentColor.current,
            )
        }
        EndAlignedDropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            modifier = Modifier.heightIn(max = menuMaxHeight),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            SecureMenuWindow()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.auto_advance)) },
                onClick = {
                    isOpen = false
                    onAutoChange(!isAuto)
                },
                modifier = Modifier.semantics {
                    role = Role.Switch
                    toggleableState = ToggleableState(isAuto)
                }.focusRing(RectangleShape),
                trailingIcon = { Switch(checked = isAuto, onCheckedChange = null) },
            )
            PrayerSession.AUTO_INTERVALS.zip(IntervalWords).forEach { (seconds, words) ->
                val isChosen = seconds == interval
                DropdownMenuItem(
                    text = { Text(stringResource(words)) },
                    onClick = {
                        isOpen = false
                        onInterval(seconds)
                    },
                    modifier = Modifier.semantics {
                        role = Role.RadioButton
                        selected = isChosen
                    }.focusRing(RectangleShape),
                    // Every row keeps the room, so that the intervals line up.
                    leadingIcon = {
                        if (isChosen) {
                            Icon(painterResource(R.drawable.ic_check), contentDescription = null)
                        } else {
                            Spacer(Modifier.size(24.dp))
                        }
                    },
                )
            }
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
private fun MoveButtons(
    state: PrayerSessionState,
    actions: PrayerSessionActions,
    heldFocus: () -> PrayerCardFocus?,
    isLandscape: Boolean,
    maxWidth: Dp,
    startPadding: Dp,
    endPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val hasPause = PrayerSession.BarControl.PauseResume in state.barControls(state.isAuto)
    val words = listOf(
        stringResource(R.string.previous),
        stringResource(if (state.isPaused) R.string.resume else R.string.pause),
        stringResource(R.string.next),
    )
    val padding = PaddingValues(horizontal = MoveButtonPadding, vertical = 8.dp)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .padding(start = startPadding, end = endPadding, bottom = 16.dp)
            .wrapContentWidth()
            .widthIn(max = maxWidth)
            .fillMaxWidth(),
    ) {
        // A row of its own where a third of the width cannot hold a word whole, and at large text too,
        // except in landscape, where a second row would leave no height to read the prayer.
        val fits = fitOnOneLine(words, constraints.maxWidth, MoveButtonGap, MoveButtonPadding, ButtonTextStyle)
        val isPauseAbove = !fits || (isLargeText() && !isLandscape)
        // By fit alone, because at the largest display size half the width can be too narrow for a word.
        val moveWords = listOf(words.first(), words.last())
        val isSideBySide =
            fitOnOneLine(moveWords, constraints.maxWidth, MoveButtonGap, MoveButtonPadding, ButtonTextStyle)
        val (previousFocus, nextFocus) = stepFocus(state.isFirst)
        val onPrevious = { actions.onPrevious(heldFocus()) }
        val onNext = { actions.onNext(heldFocus()) }
        val fullWidth = Modifier.fillMaxWidth().heightIn(min = 56.dp)
        Column(verticalArrangement = Arrangement.spacedBy(MoveButtonGap)) {
            if (hasPause && isPauseAbove) PauseResumeButton(state.isPaused, actions, padding, fullWidth)
            if (isSideBySide) {
                // All as tall as the one whose symbol and word take two lines.
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(MoveButtonGap),
                ) {
                    val size = Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp)
                    PreviousButton(state.isFirst, onPrevious, padding, size.then(previousFocus))
                    if (hasPause && !isPauseAbove) PauseResumeButton(state.isPaused, actions, padding, size)
                    NextButton(onNext, padding, size.then(nextFocus))
                }
            } else {
                PreviousButton(state.isFirst, onPrevious, padding, fullWidth.then(previousFocus))
                NextButton(onNext, padding, fullWidth.then(nextFocus))
            }
        }
    }
}

@Composable
private fun PreviousButton(
    isFirst: Boolean,
    onClick: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.focusRing(CircleShape).testTag(PrayerCardFocus.Previous.tag),
        enabled = !isFirst,
        contentPadding = contentPadding,
    ) {
        ButtonLabel(R.drawable.ic_chevron_left, R.string.previous)
    }
}

@Composable
private fun NextButton(onClick: () -> Unit, contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.focusRing(CircleShape).testTag(PrayerCardFocus.Next.tag),
        contentPadding = contentPadding,
    ) {
        ButtonLabel(R.drawable.ic_chevron_right, R.string.next, isSymbolLast = true)
    }
}

@Composable
internal fun PauseResumeButton(
    isPaused: Boolean,
    actions: PrayerSessionActions,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    shape: Shape = ButtonDefaults.outlinedShape,
    label: @Composable () -> Unit = {
        ButtonLabel(
            if (isPaused) R.drawable.ic_play_arrow else R.drawable.ic_pause,
            if (isPaused) R.string.resume else R.string.pause,
        )
    },
) {
    OutlinedButton(
        onClick = if (isPaused) actions.onResume else actions.onPause,
        modifier = modifier.focusRing(shape).testTag(PrayerCardFocus.PauseResume.tag),
        shape = shape,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = PracticingPrayerTheme.colors.accentText),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        contentPadding = contentPadding,
    ) {
        label()
    }
}

/** A button's symbol and word, on two lines where one cannot hold both, so that no word is broken. */
@Composable
private fun ButtonLabel(@DrawableRes symbol: Int, @StringRes word: Int, isSymbolLast: Boolean = false) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val icon: @Composable () -> Unit = {
            Icon(painterResource(symbol), contentDescription = null, Modifier.size(22.dp))
        }
        if (!isSymbolLast) icon()
        Text(stringResource(word), textAlign = TextAlign.Center, style = ButtonTextStyle)
        if (isSymbolLast) icon()
    }
}

/** The end of the session. [foldMargin] is the room it keeps from the middle of a fold at its end side. */
@Composable
private fun SessionEnd(
    wasEveryCardShown: Boolean,
    onDone: () -> Unit,
    showsDone: Boolean,
    foldMargin: Dp,
    modifier: Modifier = Modifier,
    sentenceModifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 32.dp, top = 16.dp, end = max(32.dp, foldMargin), bottom = 16.dp),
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
            modifier = sentenceModifier.semantics { heading() },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.headlineSmall,
        )
        if (showsDone) DoneButton(onDone)
    }
}

@Composable
private fun DoneButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier
            .widthIn(min = 200.dp)
            .heightIn(min = 56.dp)
            .focusRing(CircleShape)
            .testTag(PrayerCardFocus.Done.tag),
    ) {
        Text(stringResource(R.string.done), style = ButtonTextStyle)
    }
}

@Composable
private fun RecordingFailureDialog(message: String?, actions: PrayerSessionActions) {
    AlertDialog(
        onDismissRequest = actions.onDismissFailure,
        // Both buttons in one column, because Material places a second row of buttons by the first one's height,
        // so the two-line one would hang below the dialog.
        confirmButton = {
            BoundOverlayWindow()
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = actions.onTryAgain, colors = accentTextButtonColors(), modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
                    Text(stringResource(R.string.try_again))
                }
                TextButton(onClick = actions.onContinueWithoutRecording, colors = accentTextButtonColors(), modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
                    Text(stringResource(R.string.continue_without_recording))
                }
            }
        },
        text = { DialogWords(stringResource(R.string.couldnt_record_prayer), message) },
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

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun SessionPreview(state: PrayerSessionState) {
    PracticingPrayerTheme {
        PrayerSessionContent(state, PrayerSessionActions(), windowWidth = currentWindowDpSize().width)
    }
}

/** The window half-folded on a table, with the fold across its middle. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun TabletopPreview(state: PrayerSessionState) {
    val window = currentWindowDpSize()
    val middle = window.height / 2
    PracticingPrayerTheme {
        PrayerSessionContent(
            state = state,
            actions = PrayerSessionActions(),
            layout = PrayerTimeLayout.HalfFoldedTall,
            windowWidth = window.width,
            fold = DpRect(left = 0.dp, top = middle, right = window.width, bottom = middle),
        )
    }
}

@FormFactorPreviews
@Composable
private fun TabletopCardPreview() = TabletopPreview(sampleSessionState(faceIndex = 1))

@FormFactorPreviews
@Composable
private fun TabletopAutoAdvancePreview() = TabletopPreview(sampleSessionState(faceIndex = 1).copy(isAuto = true))

@FormFactorPreviews
@Composable
private fun TabletopEndPreview() = TabletopPreview(sampleSessionState(faceIndex = 3))

@FormFactorPreviews
@Composable
private fun FirstCardPreview() = SessionPreview(sampleSessionState())

/** A phone turned to landscape, which only Prayer Time is. */
@Preview(name = "Phone landscape light", device = "spec:width=891dp,height=411dp,dpi=420")
@Preview(name = "Phone landscape largest text", device = "spec:width=891dp,height=411dp,dpi=420", fontScale = 2f)
@Composable
private fun LandscapeCardPreview() = SessionPreview(sampleSessionState())

@Preview(name = "Phone landscape light", device = "spec:width=891dp,height=411dp,dpi=420")
@Preview(name = "Phone landscape largest text", device = "spec:width=891dp,height=411dp,dpi=420", fontScale = 2f)
@Composable
private fun LandscapeAutoAdvancePreview() =
    SessionPreview(sampleSessionState(faceIndex = 1).copy(isAuto = true))

@FormFactorPreviews
@Composable
private fun LaterCardPreview() = SessionPreview(sampleSessionState(faceIndex = 1))

@FormFactorPreviews
@Composable
private fun ContinuedCardPreview() = SessionPreview(sampleContinuedState(if (isLargeText()) 1 else 2))

@FormFactorPreviews
@Composable
private fun AutoAdvancePreview() = SessionPreview(sampleSessionState(faceIndex = 1).copy(isAuto = true))

@FormFactorPreviews
@Composable
private fun SessionEndPreview() = SessionPreview(sampleSessionState(faceIndex = 3))

@FormFactorPreviews
@Composable
private fun CheckedSessionPreview() =
    SessionPreview(sampleSessionState().copy(checkedIds = setOf(10), answeredIds = setOf(11)))

@FormFactorPreviews
@Composable
private fun RecordingFailurePreview() =
    SessionPreview(sampleSessionState(failure = RecordingFailure("The disk is full", card = null)))
