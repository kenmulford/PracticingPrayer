package com.multithreadedllc.prayercards

import android.os.SystemClock
import android.util.Log
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthenticating
import com.multithreadedllc.prayercards.notifications.NotificationAuthorization
import com.multithreadedllc.prayercards.notifications.SystemNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.LeftoverRecovery
import com.multithreadedllc.prayercards.prayerkit.cards.cardList
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptStore
import com.multithreadedllc.prayercards.prayerkit.confidential.PinAttemptTracker
import com.multithreadedllc.prayercards.prayerkit.confidential.PinRecord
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
import java.io.File
import java.time.LocalDateTime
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

/** Fails every call, for an [AppServices] that was given no store, so that it never reads as no PIN. */
private object UnavailableSecItemStore : SecItemStore {
    private fun failed() = SecItemResult.Failed(IllegalStateException("No PIN store"))

    override fun copyData(service: String, account: String) = failed()

    override fun update(service: String, account: String, data: ByteArray) = failed()

    override fun add(service: String, account: String, data: ByteArray) = failed()
}

class AppServices(
    private val databasePath: String,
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
) {
    /** Its reads and writes block, so callers run them on a background dispatcher. */
    val pinRecord = PinRecord(pinStore)

    /** As [pinRecord], over the same store. */
    val pinAttempts = PinAttemptTracker(
        PinAttemptStore(pinStore),
        // Counts deep sleep, and setting the clock does not move it.
        monotonic = { SystemClock.elapsedRealtime() / 1000.0 },
        bootCount = bootCount,
    )

    val confidential = ConfidentialSession(
        authenticator,
        CoroutineScope(scope.coroutineContext + Dispatchers.Main.immediate),
        announce,
    )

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

    /** Where the question of a tapped reminder stands, once its tap is taken. */
    internal sealed interface ReminderTap {
        data object None : ReminderTap
        data object Reading : ReminderTap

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

    /** Set by a successful open and left open for as long as the process lives. */
    @Volatile
    var database: PrayerDatabase? = null
        private set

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

    private val reconciler = ReminderReconciler {
        ReminderScheduler(checkNotNull(database), preferences, center)
    }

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

    fun beginRestore() {
        mutablePhase.value = Phase.Restoring
    }

    /** Only for a restore that stopped before it touched the open database. */
    fun endRestoreBeforeSwap() {
        mutablePhase.value = Phase.Open
    }

    fun didReplaceDatabase() {
        mutableDatabaseGeneration.update { it + 1 }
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
     * Opens Prayer Time on [items], which are already the ones that may show, and is false for none.
     * [keepsOrder] leaves them as given instead of by collection. Blocks.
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
        mutablePrayerSession.compareAndSet(null, session)
        return true
    }

    /**
     * Takes a waiting tap on a reminder while [isScreenClear] and reads what it offers, which becomes the
     * question once the screen is clear. A read that ends under something that opened meanwhile is dropped,
     * and read again after that closes. Call on the main thread.
     */
    internal fun advanceReminderTap(isScreenClear: Boolean) {
        when (val tap = mutableReminderTap.value) {
            ReminderTap.None -> if (isScreenClear && tapHandler.state.value.hasPendingTap) readTappedPrayers()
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
        tapHandler.takeTap(isImportOnScreen = false)
        // In the app's scope, so that a rotation cancels nothing.
        scope.launch(ioDispatcher) {
            val prayers = tapHandler.prayersToOffer(
                rebuild = { reconcileReminders().join() },
                openDatabase = { database.takeIf { phase.value is Phase.Open } },
            )
            mutableReminderTap.value = if (prayers.isEmpty()) ReminderTap.None else ReminderTap.Offered(prayers)
        }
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
     * Sets the alarms again from the database, and does nothing until it is open. The caller can
     * wait for the returned job, and cancelling the caller leaves the rebuild running.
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
        if (phase.value !is Phase.Open) return
        try {
            reconciler.reconcile()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // The class only, because an exception's message can quote a prayer.
            Log.e("AppServices", "The reminder rebuild failed: ${error.javaClass.simpleName}")
            throw error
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

    /** As [rebuildRemindersAfterBroadcast], for a fired alarm, which creates no database where none is. */
    fun rebuildRemindersAfterAlarm(finished: () -> Unit): Job = scope.launch(ioDispatcher) {
        try {
            // An open would create an empty database, whose rebuild would drop every alarm.
            if (BackupArchive.hasDatabaseToOpen(File(databasePath))) {
                openIfNeeded().join()
                reconcileReminders().join()
            }
        } finally {
            finished()
        }
    }

    private fun recoverAndOpen(): Phase = try {
        val file = File(databasePath)
        // Before the open, which creates a database where a leftover may belong.
        val recovery = BackupArchive.recoverLeftover(file)
        val opened = openDatabase(databasePath)
        try {
            SchemaUpkeep.runAtLaunch(opened)
            preferences.archivedFolderId = SchemaUpkeep.archivedBoxId(opened)?.toInt() ?: 0
            if (recovery == LeftoverRecovery.KeptBoth) keepLeftover(file)
            database = opened
            Phase.Open
        } catch (error: Throwable) {
            opened.close()
            throw error
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w("AppServices", "Could not open the database: ${error.javaClass.simpleName}")
        Phase.Failed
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
