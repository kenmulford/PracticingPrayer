package com.multithreadedllc.prayercards

import android.os.Build
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.DialogSceneStrategy
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.defaultPredictivePopTransitionSpec
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.multithreadedllc.prayercards.backup.BackupExportFlow
import com.multithreadedllc.prayercards.backup.BackupPresentation
import com.multithreadedllc.prayercards.backup.GetBackFlow
import com.multithreadedllc.prayercards.backup.GetBackPresentation
import com.multithreadedllc.prayercards.backup.RestoreFlow
import com.multithreadedllc.prayercards.backup.RestorePresentation
import com.multithreadedllc.prayercards.backup.RestoreResultDialog
import com.multithreadedllc.prayercards.backup.backupEntry
import com.multithreadedllc.prayercards.cards.CardsPanes
import com.multithreadedllc.prayercards.cards.CardsPlace
import com.multithreadedllc.prayercards.cards.CardsPlaceholder
import com.multithreadedllc.prayercards.cards.CollectionProtection
import com.multithreadedllc.prayercards.cards.UpperCardsPlaceholder
import com.multithreadedllc.prayercards.cards.cardDetailEntries
import com.multithreadedllc.prayercards.cards.cardEditorEntry
import com.multithreadedllc.prayercards.cards.cardsEntry
import com.multithreadedllc.prayercards.cards.cardsPanes
import com.multithreadedllc.prayercards.cards.collectionCardsEntry
import com.multithreadedllc.prayercards.cards.indexCardWidth
import com.multithreadedllc.prayercards.collections.CollectionErrorDialog
import com.multithreadedllc.prayercards.collections.collectionEditorEntry
import com.multithreadedllc.prayercards.collections.collectionsEntry
import com.multithreadedllc.prayercards.confidential.PinSheetHost
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.confidential.closeSavedPages
import com.multithreadedllc.prayercards.confidential.pagesHidden
import com.multithreadedllc.prayercards.home.homeEntry
import com.multithreadedllc.prayercards.home.homeListEntries
import com.multithreadedllc.prayercards.notifications.NotifiedPrayersDialog
import com.multithreadedllc.prayercards.notifications.answerLaunchAsk
import com.multithreadedllc.prayercards.notifications.isClearForLaunchAsk
import com.multithreadedllc.prayercards.notifications.rememberNotificationRequest
import com.multithreadedllc.prayercards.`import`.confirmImportEntry
import com.multithreadedllc.prayercards.onboarding.WelcomeSheet
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.cards.effectiveProtectionMode
import com.multithreadedllc.prayercards.prayerkit.reminders.NotificationPromptPolicy
import com.multithreadedllc.prayercards.prayers.prayerDetailEntries
import com.multithreadedllc.prayercards.prayers.prayerEditorEntry
import com.multithreadedllc.prayercards.prayers.prayersEntry
import com.multithreadedllc.prayercards.prayers.quickAddEntry
import com.multithreadedllc.prayercards.prayertime.AfterPrayerTime
import com.multithreadedllc.prayercards.prayertime.PrayerSession
import com.multithreadedllc.prayercards.prayertime.PrayerSessionSnapshot
import com.multithreadedllc.prayercards.prayertime.PrayerSessionView
import com.multithreadedllc.prayercards.settings.AboutView
import com.multithreadedllc.prayercards.settings.AppSettingsHeld
import com.multithreadedllc.prayercards.settings.AppSettingsPresentation
import com.multithreadedllc.prayercards.settings.AppSettingsView
import com.multithreadedllc.prayercards.settings.SettingsLayout
import com.multithreadedllc.prayercards.settings.SettingsPane
import com.multithreadedllc.prayercards.settings.appSettingsEntry
import com.multithreadedllc.prayercards.settings.helpEntry
import com.multithreadedllc.prayercards.settings.rememberAppSettingsHeld
import com.multithreadedllc.prayercards.settings.settingsEntry
import com.multithreadedllc.prayercards.sharing.ClipboardHandoffDialogs
import com.multithreadedllc.prayercards.sharing.ClipboardHandoffEffect
import com.multithreadedllc.prayercards.sharing.InboundShareHandler
import com.multithreadedllc.prayercards.tags.tagEditorEntry
import com.multithreadedllc.prayercards.tags.tagPrayersEntries
import com.multithreadedllc.prayercards.tags.tagsEntry
import com.multithreadedllc.prayercards.ui.AppProgressIndicator
import com.multithreadedllc.prayercards.ui.animationsRemoved
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How long [CardsFold] and [HoldFoldFocus] wait to be told of a hinge. */
internal const val HINGE_WAIT_MILLIS = 500L

/** Above this the labels of the navigation bar and rail no longer fit on one line. */
private const val MAX_LABEL_FONT_SCALE = 1.3f

/** The window of an editor's dialog, which covers the screen. */
internal val EditorWindowProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

internal val EditorWindowMetadata = DialogSceneStrategy.dialog(EditorWindowProperties)

/** The app below the theme. */
@Composable
fun AppShell(services: AppServices, modifier: Modifier = Modifier) {
    val phase by services.phase.collectAsStateWithLifecycle()
    val databaseGeneration by services.databaseGeneration.collectAsStateWithLifecycle()
    val onboarding by services.onboarding.state.collectAsStateWithLifecycle()
    val restoreResult by services.restoreResult.collectAsStateWithLifecycle()
    val isHandoffFinished by services.clipboardHandoff.isFinished.collectAsStateWithLifecycle()
    val handoffPrompt by services.clipboardHandoff.prompt.collectAsStateWithLifecycle()
    // Made here, because a tapped reminder's question waits for the editor that it holds.
    val navigator = rememberNavigator()
    val backup = rememberBackupExportFlow(services)
    val restore = rememberRestoreFlow(services)
    val getBack = rememberGetBackFlow(services)
    // Outside the launch states, so that what it saves is kept while the database opens again.
    val keptPrayerTime = rememberKeptPrayerTime(services)
    val appSettings = rememberAppSettingsHeld()
    // A restored screen can be behind the locks that came while it was away, so none is drawn until the
    // stacks are cut for the count that the shell was first composed with.
    val openedAt = remember(navigator) { services.confidential.relockCount.value }
    val areSavedPagesChecked by services.areSavedPagesChecked.collectAsStateWithLifecycle()
    val isCutPending = navigator.lockCount < openedAt || !areSavedPagesChecked
    CloseProtectedContent(services, phase, navigator, keptPrayerTime)
    AppShell(
        phase = phase,
        databaseGeneration = databaseGeneration,
        onTryAgain = { services.open() },
        modifier = modifier,
        // Not before the clipboard check, whose link holds Welcome back.
        showsWelcome = onboarding.showsWelcome && isHandoffFinished,
        onGetStarted = { services.onboarding.getStarted() },
        onSkipTour = { services.onboarding.skip() },
        navigator = navigator,
        isCutPending = isCutPending,
        areSavedPagesChecked = areSavedPagesChecked,
        beside = {
            CardsFold(services, phase, navigator)
            PrayerTime(
                services = services,
                phase = phase,
                kept = keptPrayerTime,
                isCutPending = isCutPending,
                showsWelcome = onboarding.showsWelcome,
                showsRestoreResult = restoreResult != null,
                navigator = navigator,
            )
            BackupPresentation(backup)
            RestorePresentation(restore)
            GetBackPresentation(getBack)
            // Here, so that a fold that takes the default App Settings page away closes neither one.
            AppSettingsPresentation(
                appSettings,
                services.preferences,
                services.notificationAuthorization,
                rebuildReminders = { services.reconcileReminders() },
            )
            // Outside the launch states too, so that a failed restore's message is over "Can't Open Your
            // Prayers".
            restoreResult?.let {
                // The result is set just before the restore ends.
                if (phase != AppServices.Phase.Restoring) {
                    RestoreResultDialog(it, onDismiss = services::closeRestoreResult)
                }
            }
            ClipboardHandoffEffect(services)
            if (restoreResult == null) {
                ClipboardHandoffDialogs(
                    prompt = handoffPrompt,
                    onImport = services::importClipboard,
                    onCancel = services.clipboardHandoff::cancel,
                    onCloseNothingFound = services.clipboardHandoff::acknowledgeNothingFound,
                )
            }
            PinSheetHost(services.pinFlow)
        },
        entries = { current -> screenEntries(services, backup, restore, getBack, appSettings, current) },
    )
}

// Owned by the activity, so that leaving the page does not stop a backup.
@Composable
private fun rememberBackupExportFlow(services: AppServices): BackupExportFlow {
    val context = LocalContext.current.applicationContext
    return viewModel {
        BackupExportFlow(
            database = { checkNotNull(services.database) },
            directory = context.cacheDir.resolve("Backups"),
            resolver = context.contentResolver,
            savedState = createSavedStateHandle(),
        )
    }
}

// Owned by the activity, so that the picker, which locks the app, and a rotation leave the restore where
// it was.
@Composable
private fun rememberRestoreFlow(services: AppServices): RestoreFlow {
    val context = LocalContext.current.applicationContext
    return viewModel {
        RestoreFlow(
            services = services,
            // A folder of its own, because a backup clears its own folder.
            directory = context.cacheDir.resolve("Restore"),
            resolver = context.contentResolver,
            resources = context.resources,
            savedState = createSavedStateHandle(),
        )
    }
}

// Owned by the activity, so that a rotation or a fold keeps the question and a get-back under way.
@Composable
private fun rememberGetBackFlow(services: AppServices): GetBackFlow {
    val context = LocalContext.current.applicationContext
    // A folder of its own, because the page's read of the kept files empties its folder.
    return viewModel { GetBackFlow(services, context.cacheDir.resolve("GetBack")) }
}

/** Takes what a lock may not leave on screen off the stacks and out of Prayer Time. */
@Composable
private fun CloseProtectedContent(
    services: AppServices,
    phase: AppServices.Phase,
    navigator: Navigator,
    keptPrayerTime: MutableState<PrayerSessionSnapshot?>,
) {
    // Apart from the count, because the Collections page closes only for a session that was unlocked.
    LaunchedEffect(navigator) { services.confidential.isUnlocked.collect(navigator::onSessionUnlocked) }
    // Before any saved page is drawn, because an ended process left no lock to cut the stacks for.
    LaunchedEffect(navigator, phase) {
        if (phase != AppServices.Phase.Open || services.areSavedPagesChecked.value) return@LaunchedEffect
        navigator.closeSavedPages(ProtectedContent(services))
        services.areSavedPagesChecked.value = true
    }
    // Not until the database is open, because everything counts as protected until then.
    LaunchedEffect(navigator, phase) {
        if (phase != AppServices.Phase.Open) return@LaunchedEffect
        // No lifecycle gate, so that a lock of a stopped app cuts at once.
        services.confidential.relockCount.collect { count ->
            if (count > navigator.lockCount) closeProtectedContent(services, navigator, keptPrayerTime, count)
        }
    }
}

private suspend fun closeProtectedContent(
    services: AppServices,
    navigator: Navigator,
    keptPrayerTime: MutableState<PrayerSessionSnapshot?>,
    count: Int,
) {
    val content = ProtectedContent(services)
    val prayerIds = services.prayerSession.value?.items?.map { it.record.id } ?: keptPrayerTime.value?.prayerIds
    if (prayerIds != null && withContext(Dispatchers.IO) { content.hidesAnyPrayer(prayerIds) }) {
        keptPrayerTime.value = null
        services.closePrayerTime()
    }
    val hidden = navigator.pagesHidden(content::hides)
    // Read before the cut, so that the pages go in one step and none over the collection is drawn without it.
    val shut = navigator.openCollectionId?.takeIf { withContext(Dispatchers.IO) { content.shutsCollection(it) } }
    navigator.cut(hidden, count)
    shut?.let(navigator::closeCollection)
}

/** After two panes, cuts Cards' stack to what one pane shows, by [CardsPlace.shownOnFolding]. */
@Composable
private fun CardsFold(services: AppServices, phase: AppServices.Phase, navigator: Navigator) {
    val activity = LocalActivity.current ?: return
    val layout = LocalFoldLayout.current
    val isOnePane = layout.arrangement == FoldLayout.Arrangement.OneColumn
    LaunchedEffect(navigator, phase, isOnePane) {
        if (!isOnePane) {
            navigator.laidOutInTwoPanes()
            return@LaunchedEffect
        }
        if (phase != AppServices.Phase.Open || !navigator.awaitsFold(isOnePane = true)) return@LaunchedEffect
        // The hinge is told after a new activity's first frame, and without it an unfolded device can read as
        // one pane. A device that tells of none within the wait has none.
        val features = withTimeoutOrNull(HINGE_WAIT_MILLIS) {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).first().displayFeatures
        }.orEmpty()
        val foldParts = features.filterIsInstance<FoldingFeature>().any {
            it.orientation == FoldingFeature.Orientation.VERTICAL || it.state == FoldingFeature.State.HALF_OPENED
        }
        if (foldParts) return@LaunchedEffect
        val pages = navigator.openCardPages()
        val collection = navigator.heldCollectionId
        val place = navigator.cardsPlace
        val shown = try {
            withContext(Dispatchers.IO) {
                val database = checkNotNull(services.database)
                val isSessionUnlocked = services.confidential.isUnlocked.value
                val sections = database.cardList(isSessionUnlocked = isSessionUnlocked).sections
                place.shownOnFolding(
                    pages = pages,
                    collection = collection,
                    rows = CollectionProtection.rootSections(sections, isSessionUnlocked).let { it.user + it.system },
                    protectionMode = database::effectiveProtectionMode,
                    isSessionUnlocked = isSessionUnlocked,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Collections says that it cannot read, so the stack stays as it is.
            null
        }
        navigator.foldCards(shown)
    }
}

/** The Prayer Time session to open again after the system ended the process. */
@Composable
private fun rememberKeptPrayerTime(services: AppServices): MutableState<PrayerSessionSnapshot?> {
    val session by services.prayerSession.collectAsStateWithLifecycle()
    // The session that was found to hold no protected prayer, the only one that is ever saved.
    var unprotected by remember { mutableStateOf<PrayerSession?>(null) }
    // The session is read as the state is saved, so that the saved copy is never behind it.
    val kept = rememberSaveable(
        saver = Saver<MutableState<PrayerSessionSnapshot?>, PrayerSessionSnapshot>(
            save = { saved ->
                val open = services.prayerSession.value
                if (open == null) saved.value else open.takeIf { it === unprotected }?.snapshot()
            },
            restore = { mutableStateOf(it) },
        ),
    ) { mutableStateOf<PrayerSessionSnapshot?>(null) }
    LaunchedEffect(session) {
        val open = session ?: return@LaunchedEffect
        // An older session must not come back in the place of one that may not be saved.
        kept.value = null
        val ids = open.items.map { it.record.id }
        if (!withContext(Dispatchers.IO) { ProtectedContent(services).hidesAnyPrayer(ids) }) unprotected = open
    }
    return kept
}

/**
 * Prayer Time, in a full-screen dialog over the app while [services] holds a session, and what waits for a
 * clear screen: a tapped reminder, the notification ask and the shared items.
 */
@Composable
private fun PrayerTime(
    services: AppServices,
    phase: AppServices.Phase,
    kept: MutableState<PrayerSessionSnapshot?>,
    isCutPending: Boolean,
    showsWelcome: Boolean,
    showsRestoreResult: Boolean,
    navigator: Navigator,
) {
    val session by services.prayerSession.collectAsStateWithLifecycle()
    // Empty for an error with no message.
    var startFailure by rememberSaveable { mutableStateOf<String?>(null) }

    // A saved session with none open is one whose process the system ended.
    LaunchedEffect(phase, isCutPending) {
        // A cut that is pending can drop the saved session, so it goes first.
        val snapshot = kept.value
        if (isCutPending || snapshot == null || phase != AppServices.Phase.Open ||
            services.prayerSession.value != null
        ) {
            return@LaunchedEffect
        }
        try {
            if (!withContext(Dispatchers.IO) { services.restorePrayerTime(snapshot) }) kept.value = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            kept.value = null
            startFailure = error.localizedMessage.orEmpty()
        }
    }

    session?.takeUnless { isCutPending }?.let { open ->
        val close = {
            kept.value = null
            services.closePrayerTime()
        }
        Dialog(onDismissRequest = close, properties = EditorWindowProperties) {
            DialogSystemBars()
            CompositionLocalProvider(LocalSnackbarInDialog provides true) {
                PrayerSessionView(open, services.preferences, onClose = close)
            }
        }
    }
    startFailure?.let {
        CollectionErrorDialog(
            title = stringResource(R.string.couldnt_start_prayer_time),
            message = it.ifEmpty { null },
            onDismiss = { startFailure = null },
        )
    }
    val tapState by services.tapHandler.state.collectAsStateWithLifecycle()
    val reminderTap by services.reminderTap.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val isResumed = lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    fun isClear(holdsReminderTap: Boolean) = isClearForLaunchAsk(
        isResumed = isResumed,
        phase = phase,
        isPrayerTimeOpenOrWaiting = session != null || kept.value != null,
        showsStartFailure = startFailure != null,
        showsWelcome = showsWelcome,
        showsRestoreResult = showsRestoreResult,
        holdsReminderTap = holdsReminderTap,
    )
    val queue by services.inboundShare.queue.collectAsStateWithLifecycle()
    val pendingReads by services.inboundShare.pendingReads.collectAsStateWithLifecycle()
    val isImportIdle = queue.isEmpty() && pendingReads == 0
    val isHandoffFinished by services.clipboardHandoff.isFinished.collectAsStateWithLifecycle()
    val handoffPrompt by services.clipboardHandoff.prompt.collectAsStateWithLifecycle()
    val windowInfo = LocalWindowInfo.current
    // A sheet, a dialog or a menu is a window of its own, which takes the focus from this one.
    fun isUncovered() = !navigator.showsEditor && windowInfo.isWindowFocused
    // One rule over values, for what is composed and for what `isStillClear` reads from the sources.
    fun isClearForImport(
        isResumed: Boolean,
        phase: AppServices.Phase,
        isPrayerTimeOpenOrWaiting: Boolean,
        showsWelcome: Boolean,
        showsRestoreResult: Boolean,
        holdsImports: Boolean,
        tap: AppServices.ReminderTap,
        showsHandoffPrompt: Boolean,
    ) = !isCutPending && isUncovered() && !showsHandoffPrompt && isClearForLaunchAsk(
        isResumed = isResumed,
        phase = phase,
        isPrayerTimeOpenOrWaiting = isPrayerTimeOpenOrWaiting,
        showsStartFailure = startFailure != null,
        showsWelcome = showsWelcome,
        showsRestoreResult = showsRestoreResult,
        // A tap that only waits holds nothing back, because it is taken after the queue is empty.
        holdsReminderTap = holdsImports || tap != AppServices.ReminderTap.None,
    )
    ReminderTapQuestion(
        services = services,
        navigator = navigator,
        isCutPending = isCutPending,
        isScreenClear = isClear(holdsReminderTap = false) && isUncovered(),
        hasPendingTap = tapState.hasPendingTap,
        tap = reminderTap,
        isImportIdle = isImportIdle,
    )
    LaunchNotificationAsk(
        services = services,
        isClear = isImportIdle && isHandoffFinished &&
            isClear(tapState.hasPendingTap || reminderTap != AppServices.ReminderTap.None),
    )
    ImportQueue(
        services = services,
        navigator = navigator,
        head = queue.firstOrNull(),
        // The prompt by its state too, because a recreation can focus this window before the dialog's own.
        isScreenClear = isClearForImport(
            isResumed = isResumed,
            phase = phase,
            isPrayerTimeOpenOrWaiting = session != null || kept.value != null,
            showsWelcome = showsWelcome,
            showsRestoreResult = showsRestoreResult,
            holdsImports = tapState.holdsImports,
            tap = reminderTap,
            showsHandoffPrompt = handoffPrompt != null,
        ),
        // From the sources, because the draft's write can end ahead of the recomposition that would say it.
        isStillClear = {
            isClearForImport(
                isResumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
                phase = services.phase.value,
                isPrayerTimeOpenOrWaiting = services.prayerSession.value != null || kept.value != null,
                showsWelcome = services.onboarding.state.value.showsWelcome,
                showsRestoreResult = services.restoreResult.value != null,
                holdsImports = services.tapHandler.state.value.holdsImports,
                tap = services.reminderTap.value,
                showsHandoffPrompt = services.clipboardHandoff.prompt.value != null,
            )
        },
    )
}

/**
 * Shows the share links, files and texts that wait, one at a time: Confirm Import for what could be read
 * and an error for the rest. The next one shows once nothing covers the screen.
 */
@Composable
private fun ImportQueue(
    services: AppServices,
    navigator: Navigator,
    head: InboundShareHandler.Item?,
    isScreenClear: Boolean,
    isStillClear: () -> Boolean,
) {
    val presented by services.presentedImport.collectAsStateWithLifecycle()
    // Save, Close, "Discard Changes" and system back all take the key off its stack.
    val shown = presented
    val draftId = shown?.draftId
    val isClosed = draftId != null && !navigator.holds { it == EditorRoute.ConfirmImport(draftId) }
    LaunchedEffect(shown, isClosed) {
        if (shown != null && isClosed) services.dismissImport(shown.itemId)
    }

    val isShown = head != null && shown?.itemId == head.id
    val holdsConfirmImport = navigator.holds { it is EditorRoute.ConfirmImport }
    val stillClear by rememberUpdatedState(isStillClear)
    LaunchedEffect(head?.id, isShown, isScreenClear, holdsConfirmImport) {
        if (head == null || isShown || !isScreenClear) return@LaunchedEffect
        when (val content = head.content) {
            is InboundShareHandler.Content.Failed -> services.presentImport(head.id, draftId = null)
            // A new draft takes the place of the one before it, which an open Confirm Import still reads.
            is InboundShareHandler.Content.Payload -> if (!holdsConfirmImport) {
                val created = try {
                    services.importDrafts.create(content.payload, head.cardTitle)
                } catch (error: IOException) {
                    // The item stays queued, and the write is tried again when the screen next clears.
                    Log.w("AppShell", "Could not write the draft: ${error.javaClass.simpleName}")
                    return@LaunchedEffect
                }
                if (!stillClear()) return@LaunchedEffect
                navigator.open(EditorRoute.ConfirmImport(created))
                services.presentImport(head.id, created)
            }
        }
    }

    val failed = head?.content as? InboundShareHandler.Content.Failed
    // Kept up by what was presented, because the dialog's own window takes the focus.
    if (failed != null && isShown) {
        ImportErrorDialog(failed.failure, onDismiss = { services.dismissImport(head.id) })
    }
}

@Composable
private fun ImportErrorDialog(failure: InboundShareHandler.Failure, onDismiss: () -> Unit) {
    CollectionErrorDialog(
        title = stringResource(R.string.unable_to_import),
        message = stringResource(failure.message),
        onDismiss = onDismiss,
    )
}

@get:StringRes
private val InboundShareHandler.Failure.message: Int
    get() = when (this) {
        InboundShareHandler.Failure.InvalidRequestLink -> R.string.invalid_shared_prayer_link
        InboundShareHandler.Failure.InvalidCardLink -> R.string.invalid_shared_card_link
        InboundShareHandler.Failure.InvalidFile -> R.string.invalid_shared_card_file
        InboundShareHandler.Failure.NewerVersion -> R.string.shared_from_newer_version
        InboundShareHandler.Failure.EmptyText -> R.string.no_text_to_save
        InboundShareHandler.Failure.PayloadTooLarge -> R.string.text_too_long_to_save
    }

/** Opens a tapped reminder's unlocked page, or asks about its prayers, once nothing covers the screen. */
@Composable
private fun ReminderTapQuestion(
    services: AppServices,
    navigator: Navigator,
    isCutPending: Boolean,
    isScreenClear: Boolean,
    hasPendingTap: Boolean,
    tap: AppServices.ReminderTap,
    isImportIdle: Boolean,
) {
    // Again as the queue empties, which can change nothing else on the screen.
    LaunchedEffect(isScreenClear, isCutPending, hasPendingTap, tap, isImportIdle) {
        services.advanceReminderTap(isScreenClear)
        // A pending cut would take the protected page off again.
        if (isScreenClear && !isCutPending && tap is AppServices.ReminderTap.Page) {
            services.openTappedPage { prayerId ->
                // Only from another destination, because choosing the one that shows cuts its stack.
                if (navigator.tab != AppTab.Home) navigator.select(AppTab.Home)
                navigator.open(HomeRoute.Prayer(prayerId))
            }
        }
    }
    when (tap) {
        is AppServices.ReminderTap.Asking -> NotifiedPrayersDialog(
            onPrayNow = { services.prayForTappedReminder() },
            onCancel = { services.closeReminderTap() },
        )
        is AppServices.ReminderTap.StartFailed -> CollectionErrorDialog(
            title = stringResource(R.string.couldnt_start_prayer_time),
            message = tap.message.ifEmpty { null },
            onDismiss = { services.closeReminderTap() },
        )
        else -> Unit
    }
}

/**
 * Asks for the notification permission, once, of a person whose reminders were set before the app
 * could ask, as after an update from 1.7.2.
 */
@Composable
private fun LaunchNotificationAsk(services: AppServices, isClear: Boolean) {
    val notifications = services.notificationAuthorization
    val activity = LocalActivity.current ?: return
    var showedRationale by rememberSaveable { mutableStateOf(false) }
    // Composed whatever the state, so that an answer finds it after the activity is built again.
    val request = rememberNotificationRequest(notifications) { granted ->
        answerLaunchAsk(
            granted = granted,
            showedRationale = showedRationale,
            showsRationale = notifications.showsRationale(activity),
            preferences = services.preferences,
            rebuild = { services.reconcileReminders() },
        )
    }
    LaunchedEffect(isClear) {
        if (!isClear) return@LaunchedEffect
        val status = notifications.status(activity)
        val asks = withContext(Dispatchers.IO) {
            NotificationPromptPolicy.shouldRequest(
                status = status,
                allowNotifications = services.preferences.allowNotifications,
                hasReminder = { NotificationPromptPolicy.hasReminder(checkNotNull(services.database)) },
                isPresentationClear = true,
            )
        }
        // Asked of the queue again, because a link can have arrived during the read.
        if (asks && services.inboundShare.isIdle) {
            showedRationale = notifications.showsRationale(activity)
            request()
        }
    }
}

/**
 * The database's launch states, and the destinations once it is open, which Welcome takes the place
 * of while [showsWelcome]. [beside] holds what covers the app in windows of its own.
 */
@Composable
fun AppShell(
    phase: AppServices.Phase,
    databaseGeneration: Int,
    onTryAgain: () -> Unit,
    modifier: Modifier = Modifier,
    showsWelcome: Boolean = false,
    onGetStarted: () -> Unit = {},
    onSkipTour: () -> Unit = {},
    navigator: Navigator = rememberNavigator(),
    isCutPending: Boolean = false,
    areSavedPagesChecked: Boolean = true,
    beside: @Composable () -> Unit = {},
    entries: EntryProviderScope<NavKey>.(Navigator) -> Unit = {},
) {
    LaunchedEffect(navigator, databaseGeneration) { navigator.onDatabaseGeneration(databaseGeneration) }
    val foldFocus = viewModel { FoldFocusMemory() }
    val layout = currentFoldLayout()
    val isOnePane = layout.arrangement == FoldLayout.Arrangement.OneColumn
    // Not while Restoring, so that no screen reads the closed database, as one does on resume. Not before the
    // stacks are cleared, so that no screen of replaced data shows, nor before they are cut for a lock, so that
    // no protected screen does. Nor, on Cards, between two panes and the stack that one pane shows.
    val showsScreens = phase == AppServices.Phase.Open &&
        navigator.isClearedFor(databaseGeneration) && !isCutPending &&
        !(navigator.tab == AppTab.Cards && navigator.awaitsFold(isOnePane))
    CompositionLocalProvider(LocalFoldLayout provides layout, LocalFoldFocus provides foldFocus) {
        Surface(modifier.fillMaxSize()) {
            when (phase) {
                AppServices.Phase.Opening -> OpeningState()
                AppServices.Phase.Failed -> FailedState(onTryAgain)
                AppServices.Phase.Open, AppServices.Phase.Restoring -> {
                    // Above the branch, so that each screen keeps its saved state and ViewModel while
                    // Welcome shows or a restore runs.
                    val shellEntries = rememberShellEntries(navigator, entries)
                    // A screen reader finds nothing under "Restoring…". The box is always there, so that what
                    // is in it keeps its state.
                    Box(
                        if (phase == AppServices.Phase.Restoring) Modifier.clearAndSetSemantics {} else Modifier,
                        propagateMinConstraints = true,
                    ) {
                        if (showsWelcome) {
                            OnePaneColumn {
                                WelcomeSheet(
                                    getStarted = {
                                        // Only from another destination, because choosing the one that shows
                                        // cuts its stack, which a second tap must not do.
                                        if (navigator.tab != AppTab.Cards) navigator.select(AppTab.Cards)
                                        onGetStarted()
                                    },
                                    skip = onSkipTour,
                                    modifier = Modifier.indexCardWidth(LocalColumnWidth.current),
                                )
                            }
                        } else if (!areSavedPagesChecked) {
                            OpeningState()
                        } else {
                            Destinations(navigator, entries = shellEntries, showsScreens = showsScreens)
                        }
                    }
                    if (phase == AppServices.Phase.Restoring) RestoringOverlay()
                }
            }
            HighPriorityAnnouncementHost()
        }
        beside()
        FoldFocusWindow()
        // Where no destination shows, what is on screen is already there to take the focus.
        val isReady = phase != AppServices.Phase.Open || showsWelcome || (areSavedPagesChecked && showsScreens)
        HoldFoldFocus(foldFocus, layout, isReady)
    }
}

/** The one place where the window's size and fold are read. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun currentFoldLayout(): FoldLayout {
    val size = currentWindowDpSize()
    val hinge = currentWindowAdaptiveInfo().windowPosture.hingeList.firstOrNull()
    val fold = hinge?.let {
        with(LocalDensity.current) {
            FoldLayout.Fold(
                bounds = DpRect(
                    left = it.bounds.left.toDp(),
                    top = it.bounds.top.toDp(),
                    right = it.bounds.right.toDp(),
                    bottom = it.bounds.bottom.toDp(),
                ),
                runsTopToBottom = it.isVertical,
                isHalfFolded = !it.isFlat,
                isSeparating = it.isSeparating,
            )
        }
    }
    return FoldLayout.pick(size, fold)
}

/** Where each screen registers its keys, an editor's through [editorEntry]. */
private fun EntryProviderScope<NavKey>.screenEntries(
    services: AppServices,
    backup: BackupExportFlow,
    restore: RestoreFlow,
    getBack: GetBackFlow,
    appSettings: AppSettingsHeld,
    navigator: Navigator,
) {
    homeEntry(services, navigator)
    cardsEntry(services, navigator)
    prayersEntry(services, navigator)
    tagsEntry(services, navigator)
    collectionsEntry(services, navigator)
    val rebuildReminders: () -> Unit = { services.reconcileReminders() }
    val turnNotificationsOff: (() -> Unit) -> Unit = { clearShown -> services.turnNotificationsOff(clearShown) }
    settingsEntry(navigator, appSettings) {
        AppSettingsView(
            services.preferences,
            services.notificationAuthorization,
            onNavigateUp = {},
            rebuildReminders = rebuildReminders,
            turnNotificationsOff = turnNotificationsOff,
            held = appSettings,
            showsNavigateUp = false,
        )
    }
    backupEntry(services, backup, restore, getBack, navigator)
    appSettingsEntry(
        services.preferences,
        navigator,
        services.notificationAuthorization,
        rebuildReminders = rebuildReminders,
        turnNotificationsOff = turnNotificationsOff,
        held = appSettings,
    )
    // The prayer editor and page wait for the rebuild, so that they can say it failed.
    val reconcile: suspend () -> Unit = { services.reminders.reconcile() }
    prayerEditorEntry(
        navigator,
        reconcile,
        services::removeShownReminder,
        services.confidential,
        notifications = services.notificationAuthorization,
    ) {
        checkNotNull(services.database)
    }
    cardDetailEntries(services, navigator)
    helpEntry(navigator, onReplayTour = { services.onboarding.replay() })
    collectionEditorEntry(services, navigator)
    tagEditorEntry(services, navigator)
    prayerDetailEntries(
        { checkNotNull(services.database) },
        navigator,
        services.confidential,
        afterPrayerTime = { reload -> AfterPrayerTime(services, reload) },
        reconcile = reconcile,
    )
    collectionCardsEntry(services, navigator)
    cardEditorEntry(services, navigator)
    tagPrayersEntries(services, navigator)
    homeListEntries(services, navigator)
    quickAddEntry(services, navigator)
    confirmImportEntry(services, navigator)
    entry<SettingsRoute.About>(metadata = detailPaneMetadata(AppTab.Settings)) { key ->
        AboutView(
            services.diagnosticLog,
            onNavigateUp = { navigator.goBack(key) },
            showsNavigateUp = !isInTwoPanes(),
        )
    }
}

/** Registers an editor, which covers the navigation bar or rail in a full-window dialog that the shell owns. */
internal inline fun <reified K : EditorRoute> EntryProviderScope<NavKey>.editorEntry(
    noinline content: @Composable (K) -> Unit,
) {
    entry<K>(metadata = EditorWindowMetadata) { key -> content(key) }
}

@Composable
private fun Destinations(navigator: Navigator, entries: List<NavEntry<NavKey>>, showsScreens: Boolean) {
    // Three button navigation draws over the screens of a rail, which have no bar under them.
    val hasRail = LocalFoldLayout.current.hasRail
    val window = LocalActivity.current?.window
    DisposableEffect(window, hasRail) {
        if (Build.VERSION.SDK_INT >= 29) window?.isNavigationBarContrastEnforced = hasRail
        onDispose {
            if (Build.VERSION.SDK_INT >= 29) window?.isNavigationBarContrastEnforced = false
        }
    }
    DestinationSuite(selected = navigator.tab, onSelect = navigator::select) {
        if (showsScreens) {
            val layout = LocalFoldLayout.current
            // Settings divides at a fold and never by width, and its screens and scene read the answer here.
            val panes = if (navigator.tab == AppTab.Settings) {
                layout.copy(arrangement = SettingsLayout.pick(layout))
            } else {
                layout
            }
            CompositionLocalProvider(LocalFoldLayout provides panes) {
                val isRemoved = animationsRemoved()
                // A page moves between scenes as the window changes, and Compose crashes as it measures one that
                // left a lookahead scope, as the two panes' is. So every scene is in this one.
                LookaheadScope {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        NavDisplay(
                            entries = entries,
                            modifier = Modifier.fillMaxSize(),
                            sceneStrategies = listOf(
                                remember { DialogSceneStrategy() },
                                rememberCardsSplitScene(maxHeight) {
                                    UpperCardsPlaceholder(navigator.hasNoCollectionToOpen)
                                },
                                rememberListDetailScene(maxHeight),
                            ),
                            // A held back gesture drives this transition itself, so a duration scale of 0
                            // does not stop its movement.
                            predictivePopTransitionSpec = if (isRemoved) {
                                { EnterTransition.None togetherWith ExitTransition.None }
                            } else {
                                defaultPredictivePopTransitionSpec()
                            },
                            onBack = navigator::goBack,
                        )
                    }
                }
            }
        }
    }
}

/** The navigation bar below [content], or the rail at its start. */
@Composable
internal fun DestinationSuite(selected: AppTab, onSelect: (AppTab) -> Unit, content: @Composable () -> Unit) {
    val layout = LocalFoldLayout.current
    val type = if (layout.hasRail) NavigationSuiteType.NavigationRail else NavigationSuiteType.ShortNavigationBarCompact
    var height by remember { mutableIntStateOf(0) }
    var contentHeight by remember { mutableIntStateOf(0) }
    val firstDestination = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    NavigationSuiteScaffold(
        navigationItems = {
            if (layout.hasRail) {
                RailItems(layout.fold) { DestinationItems(selected, onSelect, type) }
            } else {
                val isParted = layout.fold?.let { it.runsTopToBottom && it.isSeparating } == true
                DestinationItems(selected, onSelect, type, Modifier.focusRequester(firstDestination), isParted)
            }
        },
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .onSizeChanged { height = it.height }
            .onFocusChanged { hasFocus = it.hasFocus },
        navigationSuiteType = type,
        navigationSuiteColors = NavigationSuiteDefaults.colors(
            navigationRailContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        // The suite consumes only the system bar's inset under a bar, so the keyboard's inset would add
        // the bar's height to the screen a second time.
        Box(
            Modifier
                .fillMaxSize()
                .testTag("shell-content")
                .onSizeChanged { contentHeight = it.height }
                .consumeWindowInsets(WindowInsets(bottom = (height - contentHeight).coerceAtLeast(0)))
                // The bar is first in the focus order, and is placed after the content.
                .focusProperties {
                    onEnter = {
                        if (!layout.hasRail && !hasFocus && requestedFocusDirection == FocusDirection.Next) {
                            firstDestination.requestFocus()
                        }
                    }
                }
                .focusGroup(),
        ) {
            content()
        }
    }
}

@Composable
private fun DestinationItems(
    selected: AppTab,
    onSelect: (AppTab) -> Unit,
    type: NavigationSuiteType,
    first: Modifier = Modifier,
    isParted: Boolean = false,
) {
    AppTab.entries.forEachIndexed { index, destination ->
        // The bar gives each of its places one width, so an empty one after the third puts the fold at the
        // middle between two of them, with no destination across it.
        if (isParted && index == 3) Spacer(Modifier)
        NavigationSuiteItem(
            selected = destination == selected,
            onClick = { onSelect(destination) },
            icon = { Icon(painterResource(destination.icon), contentDescription = null) },
            label = { DestinationLabel(destination.label, destination == selected) },
            // One name on the rail and the bar, so that the focus follows a destination from one to the other.
            modifier = (if (destination == AppTab.entries.first()) first else Modifier)
                .testTag("navigation-item-" + destination.name.lowercase())
                .focusRing(RoundedCornerShape(16.dp)),
            navigationSuiteType = type,
            colors = ShortNavigationBarItemDefaults.colors(selectedTextColor = MaterialTheme.colorScheme.onSurface),
        )
    }
}

/** The rail's items, which stay above a level half-fold and scroll in what is too short for them. */
@Composable
private fun RailItems(fold: FoldLayout.Fold?, items: @Composable () -> Unit) {
    var top by remember { mutableFloatStateOf(0f) }
    val foldTop = fold?.takeIf { !it.runsTopToBottom && it.isHalfFolded }?.bounds?.top
    val maxHeight = if (foldTop == null) {
        Dp.Unspecified
    } else {
        with(LocalDensity.current) { (foldTop - top.toDp()).coerceAtLeast(0.dp) }
    }
    Column(
        modifier = Modifier
            .onGloballyPositioned { top = it.positionInWindow().y }
            .heightIn(max = maxHeight)
            .testTag("navigation-rail")
            .semantics { isTraversalGroup = true }
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items()
    }
}

/** Home's screens under those of the destination that shows, each destination with its own saved state. */
@Composable
private fun rememberShellEntries(
    navigator: Navigator,
    entries: EntryProviderScope<NavKey>.(Navigator) -> Unit,
): List<NavEntry<NavKey>> {
    val provider = remember(navigator, entries) {
        entryProvider<NavKey>(fallback = ::fallbackEntry) { entries(navigator) }
    }
    val arrangement = LocalFoldLayout.current.arrangement
    var homePages = emptyList<Any>()
    val byDestination = AppTab.entries.associateWith { destination ->
        key(destination) {
            val keys = navigator.stack(destination).toList()
            val prefix = "${navigator.epoch}/$destination/"
            val entries = remember(keys, prefix, provider, arrangement) {
                val panes = if (destination == AppTab.Cards) cardsPanes(keys, arrangement) else null
                keys.map { navKey ->
                    val entry = provider(navKey).withPrefix(navKey, prefix)
                    val paned = if (destination == AppTab.Cards) {
                        entry.inCardsPanes(navKey, keys, navigator, panes, arrangement)
                    } else {
                        entry
                    }
                    paned.asPage(navKey, navigator)
                }
            }
            // Home's pages lie under every other destination's.
            val under = if (destination == AppTab.Home) emptyList() else homePages
            val pages = under + entries.map { it.contentKey }
            if (destination == AppTab.Home) homePages = pages
            rememberDecoratedNavEntries(
                entries = entries,
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                    rememberSnackbarPageDecorator(pages),
                ),
            )
        }
    }
    val home = byDestination.getValue(AppTab.Home)
    return if (navigator.tab == AppTab.Home) home else home + byDestination.getValue(navigator.tab)
}

// The same key can sit in two stacks, whose screens must not share their state.
private fun NavEntry<NavKey>.withPrefix(key: NavKey, prefix: String): NavEntry<NavKey> =
    NavEntry(key = key, contentKey = prefix + contentKey, metadata = metadata) {
        when {
            // Home and what opens over it keep one pane at every width.
            key == AppTab.Home || key is HomeRoute -> OnePaneColumn { Content() }
            key == AppTab.Prayers || key == AppTab.Tags -> ListPaneContent { Content() }
            key is PrayersRoute || key is TagsRoute -> DetailPaneContent { Content() }
            key == AppTab.Settings -> SettingsPane(isList = true) { Content() }
            key is SettingsRoute -> SettingsPane(isList = false) { Content() }
            else -> Content()
        }
    }

// An editor is a window of its own, which no pane holds.
private fun NavEntry<NavKey>.asPage(key: NavKey, navigator: Navigator): NavEntry<NavKey> {
    if (key is EditorRoute) return this
    return NavEntry(key = key, contentKey = contentKey, metadata = metadata) {
        // The top page above the destination's list, which is the one that a row opened.
        val isOpened = key !is AppTab && key == navigator.stack(navigator.tab).lastOrNull { it !is EditorRoute }
        Page(PAGE_TAG_PREFIX + key, isOpened) { Content() }
    }
}

// The pane of a page of Cards changes with the window and with what is open, so its entry gets its pane here
// and not where it is registered. The page is movable content, or a dialog or menu that it holds would close as
// its pane changes.
private fun NavEntry<NavKey>.inCardsPanes(
    key: NavKey,
    stack: List<NavKey>,
    navigator: Navigator,
    panes: CardsPanes?,
    arrangement: FoldLayout.Arrangement,
): NavEntry<NavKey> {
    if (key is EditorRoute) return this
    val isFirst = key == panes?.first
    val paneMetadata: Map<String, Any> = when {
        panes == null -> emptyMap()
        arrangement == FoldLayout.Arrangement.SplitAboveAndBelow -> cardsSplitMetadata(key)
        isFirst -> listPaneMetadata(AppTab.Cards) { CardsPlaceholder(navigator.hasNoCollectionToOpen) }
        key != AppTab.Cards -> detailPaneMetadata(AppTab.Cards)
        // Collections while the open collection holds the first pane.
        else -> emptyMap()
    }
    // The collection directly on Collections is part of that screen for system back.
    val backMetadata = if (panes != null && stack.size == 2 && key is CardsRoute.Collection) {
        BackLeavesPanesMetadata
    } else {
        emptyMap()
    }
    val entry = this
    return NavEntry(key = key, contentKey = contentKey, metadata = metadata + paneMetadata + backMetadata) {
        val latest by rememberUpdatedState(entry)
        val page = remember { movableContentOf { latest.Content() } }
        when {
            panes == null -> page()
            isFirst -> ListPaneContent(page)
            else -> DetailPaneContent(page)
        }
    }
}

private fun fallbackEntry(key: NavKey): NavEntry<NavKey> = when (key) {
    is AppTab -> NavEntry(key) { UntilRegistered(key.title) }
    is EditorRoute -> NavEntry(key, metadata = EditorWindowMetadata) { Surface(Modifier.fillMaxSize()) {} }
    else -> NavEntry(key) { Surface(Modifier.fillMaxSize()) {} }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UntilRegistered(@StringRes title: Int) {
    Surface(Modifier.fillMaxSize()) {
        Column {
            MediumTopAppBar(
                title = { Text(stringResource(title), style = MaterialTheme.typography.headlineMedium) },
            )
        }
    }
}

@Composable
private fun DestinationLabel(@StringRes label: Int, selected: Boolean) {
    val density = LocalDensity.current
    val capped = if (density.fontScale > MAX_LABEL_FONT_SCALE) {
        Density(density.density, MAX_LABEL_FONT_SCALE)
    } else {
        density
    }
    CompositionLocalProvider(LocalDensity provides capped) {
        Text(
            text = stringResource(label),
            fontWeight = if (selected) FontWeight.Bold else null,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** A launch state, centered, which scrolls where large text makes it taller than the screen. */
@Composable
private fun LaunchState(content: @Composable ColumnScope.() -> Unit) {
    OnePaneColumn {
        Column(
            modifier = Modifier
                .indexCardWidth(LocalColumnWidth.current)
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
private fun OpeningState() {
    LaunchState { AppProgressIndicator() }
}

@Composable
private fun FailedState(onTryAgain: () -> Unit) {
    LaunchState {
        Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
        Text(
            text = stringResource(R.string.cant_open_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onTryAgain, modifier = Modifier.heightIn(min = 56.dp).focusRing(CircleShape)) {
            Text(stringResource(R.string.try_again), style = ButtonTextStyle)
        }
    }
}

/**
 * "Restoring…" over the app, which [announce] speaks once for each restore. It is a window of its own, so that
 * touch, TalkBack and system back all stop at it.
 */
@Composable
internal fun RestoringOverlay(announce: (message: String) -> Unit = HighPriorityAnnouncement::post) {
    val post by rememberUpdatedState(announce)
    val message = stringResource(R.string.restoring)
    // Saved, so that a new activity does not say it again.
    var isAnnounced by rememberSaveable { mutableStateOf(false) }
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        DialogSystemBars()
        RestoringState()
        HighPriorityAnnouncementHost()
        // Posted from this window and not by the restore, whose passphrase dialog can still be composed as
        // it starts, with a host that would take the message away with it.
        LaunchedEffect(Unit) {
            if (isAnnounced) return@LaunchedEffect
            isAnnounced = true
            post(message)
        }
    }
}

@Composable
private fun RestoringState() {
    Surface(Modifier.fillMaxSize()) {
        LaunchState {
            AppProgressIndicator()
            Text(
                text = stringResource(R.string.restoring_ellipsis),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** The bar on the phone's previews and the rail on the wider ones. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@FormFactorPreviews
@Composable
private fun ShellPreview() {
    PracticingPrayerTheme {
        CompositionLocalProvider(LocalFoldLayout provides FoldLayout.pick(currentWindowDpSize(), fold = null)) {
            DestinationSuite(selected = AppTab.Home, onSelect = {}) { UntilRegistered(AppTab.Home.title) }
        }
    }
}

@Composable
private fun LaunchPreview(content: @Composable () -> Unit) {
    PracticingPrayerTheme { Surface(Modifier.fillMaxSize(), content = content) }
}

@FormFactorPreviews
@Composable
private fun OpeningPreview() = LaunchPreview { OpeningState() }

@FormFactorPreviews
@Composable
private fun FailedPreview() = LaunchPreview { FailedState(onTryAgain = {}) }

@FormFactorPreviews
@Composable
private fun RestoringPreview() = LaunchPreview { RestoringState() }

/** The page is drawn too, because a preview of a dialog alone has no size to render. */
@FormFactorPreviews
@Composable
private fun ImportErrorDialogPreview() = LaunchPreview {
    ImportErrorDialog(InboundShareHandler.Failure.NewerVersion, onDismiss = {})
}

@FormFactorPreviews
@Composable
private fun NoTextErrorDialogPreview() = LaunchPreview {
    ImportErrorDialog(InboundShareHandler.Failure.EmptyText, onDismiss = {})
}

@FormFactorPreviews
@Composable
private fun TextTooLongErrorDialogPreview() = LaunchPreview {
    ImportErrorDialog(InboundShareHandler.Failure.PayloadTooLarge, onDismiss = {})
}
