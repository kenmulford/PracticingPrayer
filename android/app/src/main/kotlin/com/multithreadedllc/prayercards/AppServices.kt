package com.multithreadedllc.prayercards

import android.os.SystemClock
import android.util.Log
import com.multithreadedllc.prayercards.backup.PreparedRestore
import com.multithreadedllc.prayercards.backup.RestoreFailure
import com.multithreadedllc.prayercards.backup.RestoreResult
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthenticating
import com.multithreadedllc.prayercards.confidential.PinFallbackFlow
import com.multithreadedllc.prayercards.confidential.ProtectedContent
import com.multithreadedllc.prayercards.confidential.secureWindowState
import com.multithreadedllc.prayercards.`import`.ConfirmImportDrafts
import com.multithreadedllc.prayercards.notifications.NotificationAuthorization
import com.multithreadedllc.prayercards.notifications.SystemNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchiveError
import com.multithreadedllc.prayercards.prayerkit.backup.LeftoverRecovery
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptStore
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptTracker
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord
import com.multithreadedllc.prayercards.prayerkit.confidential.PrivacyCoverPolicy
import com.multithreadedllc.prayercards.prayerkit.confidential.SecItemResult
import com.multithreadedllc.prayercards.prayerkit.confidential.SecItemStore
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.data.prayerIds
import com.multithreadedllc.prayercards.prayerkit.notifications.NotificationTapHandler
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingCoordinator
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerInteractionRecorder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.items
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderCenter
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderScheduler
import com.multithreadedllc.prayercards.prayertime.PrayerSession
import com.multithreadedllc.prayercards.prayertime.PrayerSessionSnapshot
import com.multithreadedllc.prayercards.reminders.ReminderReconciler
import com.multithreadedllc.prayercards.reminders.ReminderReconciling
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.sharing.ClipboardHandoffCoordinator
import com.multithreadedllc.prayercards.sharing.EmptyPasteboard
import com.multithreadedllc.prayercards.sharing.InboundShareHandler
import com.multithreadedllc.prayercards.sharing.PasteboardReading
import com.multithreadedllc.prayercards.sharing.SharedTextImport
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Fails every call, for an [AppServices] that was given no store, so that it never reads as no PIN. */
private object UnavailableSecItemStore : SecItemStore {
    private fun failed() = SecItemResult.Failed(IllegalStateException("No PIN store"))

    override fun copyData(service: String, account: String) = failed()

    override fun update(service: String, account: String, data: ByteArray) = failed()

    override fun add(service: String, account: String, data: ByteArray) = failed()
}

class AppServices(
    internal val databasePath: String,
    private val scope: CoroutineScope,
    val preferences: AppPreferences,
    val diagnosticLog: DiagnosticLog,
    reminderCenter: (prayerIds: () -> List<Long>) -> ReminderCenter,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val openDatabase: (String) -> PrayerDatabase = { PrayerDatabase.openOrCreate(it) },
    private val isOnboardingSuppressed: Boolean = false,
    /** The app passes its `SystemSecItemStore`. With none, no PIN can be read or set. */
    pinStore: SecItemStore = UnavailableSecItemStore,
    /** The app passes the system's boot count. */
    bootCount: () -> Int = { 0 },
    authenticator: DeviceOwnerAuthenticating = DeviceOwnerAuthenticating { DeviceOwnerAuthOutcome.Failed },
    announce: (message: Int) -> Unit = {},
    /** The app passes its resources. With none, what a PIN screen speaks is empty. */
    words: (id: Int, values: List<Any>) -> String = { _, _ -> "" },
    /** The queue of result messages, which a lock takes those that name a Hidden collection out of. */
    snackbar: AppSnackbar = defaultAppSnackbar,
    /** The app passes its no-backup folder, so that no backup carries shared text off the device. */
    draftFolder: () -> File = { checkNotNull(File(databasePath).absoluteFile.parentFile) },
    /** The app passes what reads a shared file through its content resolver. With none, no file is read. */
    readSharedFile: (link: String) -> ByteArray = { throw IOException("No content resolver") },
    /** The app passes its `SystemPasteboard`. With none, the clipboard reads as empty. */
    pasteboard: PasteboardReading = EmptyPasteboard,
) {
    /** The text of the open Confirm Import screen, which outlives the screen's activity and the process. */
    val importDrafts = ConfirmImportDrafts(draftFolder, scope, ioDispatcher)

    /** The share links, files and texts that wait to be shown, of which the process has one queue. */
    val inboundShare = InboundShareHandler(scope, ioDispatcher, readFile = readSharedFile)

    /** Held here, so that its check runs once in the process and its dialogs outlive the activity. */
    internal val clipboardHandoff = ClipboardHandoffCoordinator(preferences, pasteboard, inboundShare)

    /** The item at the head that shows, and for a payload the draft that its Confirm Import opened on. */
    internal data class PresentedImport(val itemId: UUID, val draftId: String?)

    private val mutablePresentedImport = MutableStateFlow<PresentedImport?>(null)

    /** Held here, so that a rotation keeps the error up and knows which item a closed screen showed. */
    internal val presentedImport: StateFlow<PresentedImport?> = mutablePresentedImport.asStateFlow()

    /** Its reads and writes block, so callers run them on a background dispatcher. */
    val pinRecord = PinRecord(pinStore)

    /** As [pinRecord], over the same store. */
    val pinAttempts = PinAttemptTracker(
        PinAttemptStore(pinStore),
        // Counts deep sleep, and setting the clock does not move it.
        monotonic = { SystemClock.elapsedRealtime() / 1000.0 },
        bootCount = bootCount,
    )

    /** The PIN screens, which open when the device has no screen lock. */
    internal val pinFlow = PinFallbackFlow(
        pinRecord,
        pinAttempts,
        CoroutineScope(scope.coroutineContext + Dispatchers.Main.immediate),
        words,
        ioDispatcher,
    )

    val confidential = ConfidentialSession(
        authenticator,
        CoroutineScope(scope.coroutineContext + Dispatchers.Main.immediate),
        announce,
    ).apply { pinFallback = pinFlow::run }

    init {
        scope.launch(Dispatchers.Main.immediate) {
            var wasUnlocked = false
            confidential.isUnlocked.collect {
                snackbar.sessionLocked(!it)
                // Only at a lock, so that the launch's locked state takes no message down.
                if (wasUnlocked && !it) HighPriorityAnnouncement.clear()
                wasUnlocked = it
            }
        }
    }

    /** Lazy, so that the app's start reads no settings. */
    val onboarding: OnboardingCoordinator by lazy {
        OnboardingCoordinator(preferences, isSuppressed = isOnboardingSuppressed)
    }

    sealed interface Phase {
        data object Opening : Phase
        data object Open : Phase
        data object Restoring : Phase
        data object Failed : Phase
    }

    /** Where the answer to a tapped reminder stands, once its tap is taken. */
    internal sealed interface ReminderTap {
        data object None : ReminderTap
        data object Reading : ReminderTap

        /** A protected prayer's page, unlocked and not yet open. */
        data class Page(val prayerId: Long) : ReminderTap

        /** Read, and not yet asked about. */
        data class Offered(val prayers: List<PrayerListItem>) : ReminderTap

        data class Asking(val prayers: List<PrayerListItem>) : ReminderTap

        /** "Pray Now" was chosen, and Prayer Time is not yet open. */
        data object Starting : ReminderTap

        /** [message] is empty for an error with none. */
        data class StartFailed(val message: String) : ReminderTap
    }

    private val mutablePhase = MutableStateFlow<Phase>(Phase.Opening)
    val phase: StateFlow<Phase> = mutablePhase.asStateFlow()

    private val mutableDatabaseGeneration = MutableStateFlow(0)

    /** Rises each time another database takes the open one's place, so that no screen keeps the old data. */
    val databaseGeneration: StateFlow<Int> = mutableDatabaseGeneration.asStateFlow()

    /**
     * Set once the pages that an ended process saved are checked for what a locked session may not draw.
     * Held here, because a recreated activity of this process is left to the lock.
     */
    internal val areSavedPagesChecked = MutableStateFlow(false)

    /** Set by a successful open and left open for as long as the process lives. */
    @Volatile
    var database: PrayerDatabase? = null
        private set

    /** True while screenshots must be blank. It follows the cards, and never whether the session is unlocked. */
    val secureWindow: StateFlow<Boolean> = secureWindowState(
        phase = phase,
        generation = databaseGeneration,
        commits = { checkNotNull(database).commits },
        hasProtectedCards = { PrivacyCoverPolicy.hasProtectedCards(checkNotNull(database)) },
        scope = scope,
        ioDispatcher = ioDispatcher,
    )

    private var openJob: Job? = null

    private val mutablePrayerSession = MutableStateFlow<PrayerSession?>(null)

    /** Prayer Time shows while this holds a session. */
    internal val prayerSession: StateFlow<PrayerSession?> = mutablePrayerSession.asStateFlow()

    /** Held here, as [reminderTap] is, so that a tap and its question outlive the activity. */
    internal val tapHandler = NotificationTapHandler(ioDispatcher)

    private val mutableReminderTap = MutableStateFlow<ReminderTap>(ReminderTap.None)
    internal val reminderTap: StateFlow<ReminderTap> = mutableReminderTap.asStateFlow()

    /** A UI test replaces it before it shows the app, so that no test meets the system's dialog. */
    var notificationAuthorization: NotificationAuthorization = SystemNotificationAuthorization()

    private val center = reminderCenter { checkNotNull(database).prayerIds() }

    // The phase is read under the reconciler's lock, so that a rebuild asked during a restore waits for it
    // and then reads the database that is open.
    private val reconciler = ReminderReconciler {
        if (phase.value is Phase.Open) ReminderScheduler(checkNotNull(database), preferences, center) else null
    }

    private val mutableRestoreResult = MutableStateFlow<RestoreResult?>(null)

    /** What the last restore came to, until it is closed. It does not outlive the process. */
    internal val restoreResult: StateFlow<RestoreResult?> = mutableRestoreResult.asStateFlow()

    val reminders = ReminderReconciling { scope.async(ioDispatcher) { rebuild() }.await() }

    @Synchronized
    fun openIfNeeded(): Job = openJob ?: open()

    @Synchronized
    fun open(): Job {
        // The phase decides, not `Job.isActive`: the job is still active for a moment after it
        // posts `Failed`, and a "Try Again" in that moment has to open.
        openJob?.takeIf { phase.value != Phase.Failed }?.let { return it }
        mutablePhase.value = Phase.Opening
        return scope.launch(ioDispatcher) {
            mutablePhase.value = recoverAndOpen()
            // Waited for, so that a rebuild asked for after this job runs after this one. Otherwise
            // this one could still be replacing the alarms when a broadcast's receiver finishes.
            reconcileReminders().join()
        }.also { openJob = it }
    }

    /** False, with nothing changed, while the database is not open or another restore runs. */
    fun beginRestore(): Boolean {
        if (!mutablePhase.compareAndSet(Phase.Open, Phase.Restoring)) return false
        // A question not yet answered holds prayers of the database that is going, so its tap waits again.
        val tap = mutableReminderTap.value
        if (tap is ReminderTap.Offered || tap is ReminderTap.Asking) {
            tapHandler.receiveTap()
            mutableReminderTap.compareAndSet(tap, ReminderTap.None)
        }
        // Its prayer is of the database that is going, and its unlock was asked once, so nothing waits.
        if (tap is ReminderTap.Page) mutableReminderTap.compareAndSet(tap, ReminderTap.None)
        return true
    }

    /** Only for a restore that stopped before it touched the open database. */
    fun endRestoreBeforeSwap() {
        mutablePhase.value = Phase.Open
    }

    fun didReplaceDatabase() {
        // A session holds prayers of the replaced database.
        closePrayerTime()
        mutableDatabaseGeneration.update { it + 1 }
    }

    internal fun showRestoreResult(result: RestoreResult) {
        mutableRestoreResult.value = result
    }

    internal fun closeRestoreResult() {
        mutableRestoreResult.value = null
    }

    /**
     * Replaces the database with the copy that [prepare] builds beside it, and sets [restoreResult]. Null,
     * with nothing changed, while the database is not open or another replacement runs. It runs in the app's
     * scope, so that no screen can cancel it. With [keepCurrent] the replaced database stays under a kept
     * name. [invalidSource] is the result when [prepare] finds its source damaged. [closeDatabase] and
     * [rename] are replaced only by a test.
     */
    internal fun replaceData(
        closeDatabase: (PrayerDatabase) -> Unit,
        rename: (File, File) -> Boolean,
        keepCurrent: Boolean = false,
        invalidSource: RestoreFailure = RestoreFailure.InvalidBackup,
        prepare: (database: File) -> PreparedRestore,
    ): Job? {
        if (!beginRestore()) return null
        return scope.launch(ioDispatcher) {
            reconciler.withoutRebuild { replace(closeDatabase, rename, keepCurrent, invalidSource, prepare) }
            reconcileReminders().join()
        }
    }

    // The phase leaves Restoring last, so that no prompt shows ahead of the result.
    private fun replace(
        closeDatabase: (PrayerDatabase) -> Unit,
        rename: (File, File) -> Boolean,
        keepCurrent: Boolean,
        invalidSource: RestoreFailure,
        prepare: (database: File) -> PreparedRestore,
    ) {
        val prepared = try {
            prepare(File(databasePath))
        } catch (error: Throwable) {
            stopBeforeSwap(error, invalidSource)
            return
        }
        try {
            closeDatabase(checkNotNull(database))
        } catch (error: Throwable) {
            prepared.copy.delete()
            stopBeforeSwap(error, invalidSource)
            return
        }
        val isReplaced = swap(prepared.copy, rename, keepCurrent)
        didReplaceDatabase()
        showRestoreResult(if (isReplaced) prepared.completion else RestoreFailure.General)
        mutablePhase.value = if (database == null) Phase.Failed else Phase.Open
    }

    private fun stopBeforeSwap(error: Throwable, invalidSource: RestoreFailure) {
        Log.w("AppServices", "The restore stopped before the swap: ${error.javaClass.simpleName}")
        showRestoreResult(
            when (error) {
                is BackupArchiveError.InvalidBackup -> invalidSource
                is BackupArchiveError.InsufficientStorage -> RestoreFailure.InsufficientStorage
                else -> RestoreFailure.General
            },
        )
        endRestoreBeforeSwap()
    }

    /**
     * Puts [copy] in the closed database's place and opens it, and is false when that failed. [database]
     * is then the old one, open again, or null.
     */
    private fun swap(copy: File, rename: (File, File) -> Boolean, keepCurrent: Boolean): Boolean {
        val file = File(databasePath)
        try {
            val moved = BackupArchive.swapIn(copy, file, rename)
            try {
                openCurrent()
            } catch (error: Throwable) {
                BackupArchive.putBack(moved, rename)
                throw error
            }
            if (keepCurrent) BackupArchive.finishKeeping(moved, rename) else BackupArchive.finish(moved)
            return true
        } catch (_: BackupArchiveError.PutBackFailed) {
            // An open now could create an empty database where the old one belongs.
            Log.e("AppServices", "The old database could not be put back")
            database = null
        } catch (error: Throwable) {
            Log.w("AppServices", "The restore failed in the swap: ${error.javaClass.simpleName}")
            database = null
            reopen(file)
        }
        return false
    }

    private fun reopen(file: File) {
        try {
            // Never a create, which would put an empty database where the old one belongs.
            check(file.exists())
            openCurrent()
        } catch (error: Throwable) {
            Log.w("AppServices", "The old database did not reopen: ${error.javaClass.simpleName}")
        }
    }

    /**
     * Opens Prayer Time as [snapshot] left it, and is false when none of its prayers can be read. A prayer
     * answered since stays. Blocks.
     */
    internal fun restorePrayerTime(snapshot: PrayerSessionSnapshot): Boolean {
        val items = PrayerStore(checkNotNull(database))
            .prayers(PrayerSegment.All, isSessionUnlocked = false, includesArchived = true)
            .items(withIds = snapshot.prayerIds)
        return showPrayerTime(items, snapshot)
    }

    internal fun closePrayerTime() {
        mutablePrayerSession.value = null
    }

    /**
     * Opens Prayer Time on [items], which are already the ones that may show, and is false for none and for
     * protected ones after a lock. [keepsOrder] leaves them as given instead of by collection. Blocks.
     */
    internal fun showPrayerTime(
        items: List<PrayerListItem>,
        restoring: PrayerSessionSnapshot? = null,
        keepsOrder: Boolean = false,
    ): Boolean {
        val session = PrayerSession.of(
            items = items,
            // Unlocked, so that every card finds its collection. The items are already the ones that may show.
            cardList = checkNotNull(database).cardList(isSessionUnlocked = true),
            recordPrayed = { ids ->
                PrayerInteractionRecorder(checkNotNull(database)).recordPrayed(ids, LocalDateTime.now())
            },
            markAnswered = { id -> PrayerStore(checkNotNull(database)).markAnswered(id, now = LocalDateTime.now()) },
            markActive = { id -> PrayerStore(checkNotNull(database)).markActive(id, LocalDateTime.now()) },
            reconcile = { reconcileReminders() },
            // The app's own, so that a write finishes when Prayer Time is closed.
            scope = scope,
            ioDispatcher = ioDispatcher,
            keepsOrder = keepsOrder,
            restoring = restoring,
        ) ?: return false
        // Not over a session that is already open.
        val isShown = mutablePrayerSession.compareAndSet(null, session)
        // Asked after the session shows: a lock before it had nothing to close, and a later one closes it.
        if (isShown && !confidential.isUnlocked.value &&
            ProtectedContent(database).hidesAnyPrayer(items.map { it.record.id })
        ) {
            mutablePrayerSession.compareAndSet(session, null)
            return false
        }
        return true
    }

    /** A link or a file that the system handed the app. Call on the main thread. */
    internal fun receiveShare(link: String, mimeType: String?, fileName: () -> String?) {
        markDeepLinkSession { inboundShare.handle(link, mimeType, fileName) }
    }

    /** "Import" of the clipboard prompt, whose link counts as a tapped one. Call on the main thread. */
    internal fun importClipboard() {
        markDeepLinkSession { clipboardHandoff.importClipboard() }
    }

    // Only where [handOff] turns the handler's mark on. That mark stays on for the process, so a later file
    // would otherwise hold the tour back again after "Take the Tour Again".
    private fun markDeepLinkSession(handOff: () -> Unit) {
        val wasMarked = inboundShare.isDeepLinkSession.value
        handOff()
        if (!wasMarked && inboundShare.isDeepLinkSession.value) onboarding.markDeepLinkSession()
    }

    /** Text that another app selected or shared, null when it sent none. */
    internal fun receiveSharedText(text: CharSequence?) {
        inboundShare.handleText {
            SharedTextImport.content(text, LocalDateTime.now(), importDrafts.dateFormatter())
        }
    }

    internal fun presentImport(itemId: UUID, draftId: String?) {
        mutablePresentedImport.value = PresentedImport(itemId, draftId)
    }

    /** Drops the item [itemId], unless another has taken the head since. Call on the main thread. */
    internal fun dismissImport(itemId: UUID) {
        mutablePresentedImport.update { shown -> shown?.takeUnless { it.itemId == itemId } }
        if (inboundShare.queue.value.firstOrNull()?.id == itemId) inboundShare.dismissHead()
    }

    /**
     * Takes a waiting tap on a reminder while [isScreenClear] and reads its answer, a protected prayer's
     * page or an offer that becomes the question once the screen is clear. An offer read under something that
     * opened meanwhile is dropped, and read again after that closes. A tap waits behind the shared items,
     * which show first. Call on the main thread.
     */
    internal fun advanceReminderTap(isScreenClear: Boolean) {
        when (val tap = mutableReminderTap.value) {
            ReminderTap.None -> if (isScreenClear && inboundShare.isIdle && tapHandler.state.value.hasPendingTap) {
                readTappedPrayers()
            }
            is ReminderTap.Offered -> if (isScreenClear) {
                mutableReminderTap.value = ReminderTap.Asking(tap.prayers)
            } else {
                // Before the offer goes, so that the tap never reads as gone.
                tapHandler.receiveTap()
                mutableReminderTap.value = ReminderTap.None
            }
            else -> Unit
        }
    }

    private fun readTappedPrayers() {
        // Before the take, so that the tap never reads as gone.
        mutableReminderTap.value = ReminderTap.Reading
        val tappedId = tapHandler.takeTap(isImportOnScreen = false)
        // In the app's scope, so that a rotation cancels nothing.
        scope.launch(ioDispatcher) {
            val answer = tapHandler.answerTap(
                prayerId = tappedId,
                rebuild = { reconcileReminders().join() },
                openDatabase = { database.takeIf { phase.value is Phase.Open } },
                unlock = {
                    withContext(Dispatchers.Main.immediate) {
                        confidential.authenticate(R.string.open_protected_prayer)
                    }
                },
                mayOpen = ::mayOpenTappedPage,
            )
            mutableReminderTap.value = when (answer) {
                is NotificationTapHandler.Answer.Page -> ReminderTap.Page(answer.prayerId)
                is NotificationTapHandler.Answer.Offer ->
                    if (answer.prayers.isEmpty()) ReminderTap.None else ReminderTap.Offered(answer.prayers)
            }
        }
    }

    // Asked as the unlock ends and again as the page opens, because a lock or a restore can come in between.
    private fun mayOpenTappedPage() =
        phase.value is Phase.Open && restoreResult.value == null && confidential.isUnlocked.value

    /** Hands a waiting page to [open] once, or drops it when it may no longer open. Call on the main thread. */
    internal fun openTappedPage(open: (prayerId: Long) -> Unit) {
        val tap = mutableReminderTap.value as? ReminderTap.Page ?: return
        mutableReminderTap.value = ReminderTap.None
        if (mayOpenTappedPage()) open(tap.prayerId)
    }

    /** "Pray Now": opens Prayer Time on the prayers that the question offered. */
    internal fun prayForTappedReminder() {
        val tap = mutableReminderTap.value as? ReminderTap.Asking ?: return
        mutableReminderTap.value = ReminderTap.Starting
        scope.launch(ioDispatcher) {
            mutableReminderTap.value = try {
                showPrayerTime(tap.prayers)
                ReminderTap.None
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ReminderTap.StartFailed(error.localizedMessage.orEmpty())
            }
        }
    }

    /** Closes the question, or the error that followed it. */
    internal fun closeReminderTap() {
        mutableReminderTap.update {
            if (it is ReminderTap.Asking || it is ReminderTap.StartFailed) ReminderTap.None else it
        }
    }

    /**
     * Sets the alarms again from the database, after a restore that is running, and does nothing while
     * it is not open. The caller can wait for the returned job, and cancelling the caller leaves the
     * rebuild running.
     */
    fun reconcileReminders(): Job = scope.launch(ioDispatcher) {
        try {
            rebuild()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Logged where it failed.
        }
    }

    /**
     * Takes the prayer's shown notification away. A failure is only logged, so that the save that asks
     * still succeeds.
     */
    suspend fun removeShownReminder(prayerId: Long): Unit = withContext(ioDispatcher) {
        // Not beside a rebuild, whose post the removal of the group's summary could take with it.
        reconciler.withoutRebuild {
            try {
                center.removeShown(prayerId)
            } catch (error: Exception) {
                // The class only, because an exception's message can quote a prayer.
                Log.e("AppServices", "Removing the notification failed: ${error.javaClass.simpleName}")
            }
        }
    }

    /**
     * Stores Allow Notifications off and removes every pending alarm and, by [clearShown], every shown
     * notification. It runs in the app's scope, so that leaving the page does not stop it.
     */
    fun turnNotificationsOff(clearShown: () -> Unit): Job {
        preferences.allowNotifications = false
        // Queues behind a rebuild that is already running.
        val rebuilding = reconcileReminders()
        return scope.launch(ioDispatcher) {
            removeNotifications(clearShown)
            rebuilding.join()
            // A rebuild that read the preference before it went off can have set alarms since.
            removeNotifications(clearShown)
        }
    }

    private fun removeNotifications(clearShown: () -> Unit) {
        // Turned on again meanwhile, whose rebuild is the one that counts.
        if (preferences.allowNotifications) return
        try {
            center.removeAllPendingRequests()
            clearShown()
        } catch (error: Exception) {
            Log.e("AppServices", "Removing the notifications failed: ${error.javaClass.simpleName}")
        }
    }

    private suspend fun rebuild() {
        try {
            reconciler.reconcile()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logRebuildFailure(error)
            throw error
        }
    }

    // The class only, because an exception's message can quote a prayer.
    private fun logRebuildFailure(error: Exception) {
        Log.e("AppServices", "The reminder rebuild failed: ${error.javaClass.simpleName}")
    }

    /**
     * The rebuild for a fired alarm. With no open database, or once the rebuild has failed, the due
     * reminder of [prayerId] posts with no title. Null only rebuilds.
     */
    fun deliverReminder(prayerId: Long?): Job = scope.launch(ioDispatcher) {
        try {
            reconciler.deliver(hasDatabase = { database != null }) { now ->
                if (prayerId != null) {
                    ReminderScheduler.postWithoutDatabase(center, preferences, prayerId, now)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logRebuildFailure(error)
        }
    }

    /** Opens the database and rebuilds, then calls [finished], whether or not that worked. */
    fun rebuildRemindersAfterBroadcast(finished: () -> Unit): Job = scope.launch(ioDispatcher) {
        try {
            openIfNeeded().join()
            reconcileReminders().join()
        } finally {
            finished()
        }
    }

    /**
     * As [rebuildRemindersAfterBroadcast], for a fired alarm, which creates no database where none is.
     * [prayerId] is the one that the alarm carries.
     */
    fun rebuildRemindersAfterAlarm(prayerId: Long? = null, finished: () -> Unit): Job = scope.launch(ioDispatcher) {
        try {
            openIfDatabaseExists()?.join()
            deliverReminder(prayerId).join()
        } finally {
            finished()
        }
    }

    // Null rather than an open that would create an empty database, whose rebuild would drop every alarm.
    // An opening moves and creates the files that the check reads, so one that has started is returned
    // without the check.
    @Synchronized
    private fun openIfDatabaseExists(): Job? =
        openJob ?: if (BackupArchive.hasDatabaseToOpen(File(databasePath))) open() else null

    private fun recoverAndOpen(): Phase = try {
        val file = File(databasePath)
        // Before the open, which creates a database where a leftover may belong.
        val recovery = BackupArchive.recoverLeftover(file)
        openCurrent()
        if (recovery == LeftoverRecovery.KeptBoth) keepLeftover(file)
        Phase.Open
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w("AppServices", "Could not open the database: ${error.javaClass.simpleName}")
        Phase.Failed
    }

    // Opens or creates the database, upgrades it and stores the Archived collection's ID. It recovers no
    // leftover, because during a restore the leftover is the old data.
    private fun openCurrent() {
        val opened = openDatabase(databasePath)
        try {
            SchemaUpkeep.runAtLaunch(opened)
            preferences.archivedFolderId = SchemaUpkeep.archivedBoxId(opened)?.toInt() ?: 0
            database = opened
        } catch (error: Throwable) {
            opened.close()
            throw error
        }
    }

    // A failed rename leaves the leftover for a later launch, which must not cost this one the app.
    private fun keepLeftover(file: File) {
        try {
            BackupArchive.keepLeftover(file)
        } catch (error: Exception) {
            Log.w("AppServices", "Could not set the leftover database aside: ${error.javaClass.simpleName}")
        }
    }
}
