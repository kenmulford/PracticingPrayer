import Foundation
import Observation
import OSLog
import PrayerKit

protocol ReminderReconciling {
    func reconcile(now: Date) async throws
}

extension ReminderScheduler: ReminderReconciling {}

/// Runs one rebuild at a time, because a rebuild that read a card before it was protected would otherwise add the
/// prayer's title back after a newer one.
final class ReminderReconciler: ReminderReconciling {
    private let scheduler: () -> any ReminderReconciling
    private var last: Task<Void, any Error>?

    init(scheduler: @escaping () -> any ReminderReconciling) {
        self.scheduler = scheduler
    }

    func reconcile(now: Date) async throws {
        try await enqueue(now: now).value
    }

    /// Synchronous, so a request takes its place before anything else can run. The task is never cancelled, because
    /// a rebuild stopped between removing and adding would leave reminders missing.
    func enqueue(now: Date) -> Task<Void, any Error> {
        let scheduler = scheduler()
        let previous = last
        let task = Task {
            _ = await previous?.result
            try await scheduler.reconcile(now: now)
        }
        last = task
        return task
    }
}

@Observable
final class AppServices {
    enum Phase: Equatable { case opening, open, restoring, failed }
    enum RestoreFailure: Equatable {
        case general, insufficientStorage, damagedEarlierData

        var message: LocalizedStringResource {
            switch self {
            case .general: "Your data wasn't changed. Restart the app and try again."
            case .insufficientStorage: "Your data wasn't changed. Free up some storage, then try again."
            case .damagedEarlierData: "This earlier data is damaged and can't be opened. Your data wasn't changed."
            }
        }
    }

    enum RestoreCompletion: Equatable {
        case everything, protectedCardsLeftOut, protectedCardsNotAdded, earlierData

        var message: LocalizedStringResource {
            switch self {
            case .earlierData: "Your earlier data is back. The data it replaced is listed in Backup & Restore."
            case .everything: "Everything in this backup was restored."
            case .protectedCardsLeftOut:
                "The protected cards in this backup weren't restored. To include them, restore it again with the passphrase."
            case .protectedCardsNotAdded:
                "Your passphrase is correct, but the protected cards couldn't be restored. Everything else was restored. Keep this backup file."
            }
        }
    }

    typealias OpenStep = @Sendable (String) throws -> (PrayerDatabase, Int)
    /// The live database couldn't be closed, so no file moved and the connection is still open.
    nonisolated struct CloseFailure: Error {}

    private nonisolated enum Replacement {
        case closeFailed
        case opened(PrayerDatabase, archivedBoxId: Int, failure: (any Error)?)
        case unopened(any Error)
    }

    private(set) var phase: Phase = .opening
    private(set) var databaseGeneration = 0
    let preferences: AppPreferences
    let onboarding: OnboardingCoordinator
    let inboundShare: InboundShareHandler
    let clipboardHandoff: ClipboardHandoffCoordinator
    let confidential: ConfidentialSession
    var prayerSession: PrayerSession?
    /// Lives here and not on `RestoreFlow`, because `didReplaceDatabase()` destroys the screen that owns the flow.
    var restoreFailure: RestoreFailure?
    var showsRestoreFailure: Bool {
        get { restoreFailure != nil }
        set { if !newValue { restoreFailure = nil } }
    }
    var restoreCompletion: RestoreCompletion?
    var showsRestoreCompletion: Bool {
        get { restoreCompletion != nil }
        set { if !newValue { restoreCompletion = nil } }
    }
    /// Every other prompt waits for this, so none covers or replaces the result alert.
    var isShowingRestoreResult: Bool { restoreFailure != nil || restoreCompletion != nil }

    private nonisolated static let backupLog = Logger(subsystem: "com.multithreadedllc.prayercards", category: "Backup")

    @ObservationIgnored private var openedDatabase: PrayerDatabase?
    @ObservationIgnored let databasePath: String
    @ObservationIgnored private let openStep: OpenStep
    @ObservationIgnored private let reminderCenter: any ReminderCenter

    var database: PrayerDatabase {
        guard phase == .open || phase == .restoring, let openedDatabase else {
            preconditionFailure("AppServices.database read before the database opened")
        }
        return openedDatabase
    }

    init(preferences: AppPreferences = AppServices.defaultPreferences, databasePath: String = AppServices.defaultDatabasePath,
         inboundShare: InboundShareHandler = .shared, reminderCenter: any ReminderCenter = SystemReminderCenter(),
         authenticator: any DeviceOwnerAuthenticating = AppServices.defaultAuthenticator,
         openStep: @escaping OpenStep = { try AppServices.openPrepared(path: $0) }) {
        self.openStep = openStep
        self.reminderCenter = reminderCenter
        self.preferences = preferences
        self.inboundShare = inboundShare
        clipboardHandoff = ClipboardHandoffCoordinator(
            preferences: preferences, pasteboard: Self.defaultPasteboard, inboundShare: inboundShare)
        onboarding = OnboardingCoordinator(preferences: preferences, isSuppressed: Self.suppressesOnboarding)
        self.databasePath = databasePath
        confidential = ConfidentialSession(authenticator: authenticator)
        let pinStore = Self.defaultPinStore
        let pinFlow = PinFallbackFlow(
            record: PinRecord(store: pinStore),
            tracker: PinAttemptTracker(store: PinAttemptStore(store: pinStore)),
            presenter: PinSheetWindow())
        confidential.pinFallback = { await pinFlow.run() }
    }

    static var defaultPinStore: any SecItemStore {
        #if DEBUG
        if ProcessInfo.processInfo.environment["CONFIDENTIAL_PIN_STORE"] == "memory" {
            return InMemorySecItemStore()
        }
        #endif
        return SystemSecItemStore()
    }

    static var defaultAuthenticator: any DeviceOwnerAuthenticating {
        #if DEBUG
        if let stub = StubDeviceOwnerAuthenticator(
            environmentValue: ProcessInfo.processInfo.environment["CONFIDENTIAL_AUTH_STUB"]) {
            return stub
        }
        #endif
        return SystemDeviceOwnerAuthenticator()
    }

    static var defaultPreferences: AppPreferences {
        #if DEBUG
        if let suite = ProcessInfo.processInfo.environment["PRAYER_DEFAULTS_SUITE"],
           let defaults = UserDefaults(suiteName: suite) {
            return AppPreferences(defaults: defaults)
        }
        #endif
        return AppPreferences()
    }

    // UI suites that point at a fixture database skip the tour unless they pass an onboarding argument.
    static var suppressesOnboarding: Bool {
        #if DEBUG
        let arguments = ProcessInfo.processInfo.arguments
        return ProcessInfo.processInfo.environment["PRAYER_DB_PATH"] != nil
            && !arguments.contains("-OnboardingStep") && !arguments.contains("-OnboardingComplete")
        #else
        return false
        #endif
    }

    // Fixture-driven UI suites would otherwise meet the system permission alert on a fresh simulator.
    static var suppressesNotificationPrompt: Bool {
        #if DEBUG
        return ProcessInfo.processInfo.environment["PRAYER_DB_PATH"] != nil
        #else
        return false
        #endif
    }

    static var defaultPasteboard: any PasteboardReading {
        #if DEBUG
        if let text = UserDefaults.standard.string(forKey: "StubClipboard") {
            return StubPasteboard(text: text)
        }
        if ProcessInfo.processInfo.environment["PRAYER_DB_PATH"] != nil {
            return StubPasteboard(text: "")
        }
        #endif
        return SystemPasteboard()
    }

    static var defaultDatabasePath: String {
        #if DEBUG
        if let override = ProcessInfo.processInfo.environment["PRAYER_DB_PATH"] {
            return override
        }
        #endif
        return URL.libraryDirectory.appendingPathComponent("prayer_app.db").path
    }

    // One for the app's life, so a rebuild asked for after a restore still waits for the one before it.
    @ObservationIgnored private lazy var reconciler = ReminderReconciler { [unowned self] in
        ReminderScheduler(database: database, preferences: preferences, center: reminderCenter)
    }

    var reminders: any ReminderReconciling { reconciler }

    @discardableResult
    func reconcileReminders() -> Task<Void, Never> {
        let rebuild = reconciler.enqueue(now: .now)
        return Task {
            do {
                try await rebuild.value
            } catch {
                ReminderScheduler.logError("Reminder reconcile failed: \(error.localizedDescription)")
            }
        }
    }

    func didReplaceDatabase() {
        databaseGeneration += 1
    }

    func beginRestore() {
        phase = .restoring
    }

    /// Only for a restore that stopped before `replaceDatabase(with:)`, with the live database untouched.
    func endRestoreBeforeSwap() {
        phase = .open
    }

    /// The one order a restore and a get-back follow. The copy is built and checked before anything closes, so a
    /// failure there leaves the current data open and untouched. `invalid` reports a source that fails those checks.
    func replaceData(
        logName: String, keepingCurrent: Bool = false,
        freeSpace: @escaping @Sendable (URL) -> Int64?, announce: () -> Void,
        prepare: @escaping @Sendable (_ databaseURL: URL, _ availableBytes: Int64) throws -> (URL, RestoreCompletion),
        invalid: () -> Void
    ) async {
        beginRestore()
        announce()
        let databaseURL = URL(fileURLWithPath: databasePath)
        let copyURL: URL
        let preparedCompletion: RestoreCompletion
        do {
            (copyURL, preparedCompletion) = try await Task.detached {
                // Free space that can't be read counts as none, so the current data is never put at risk.
                try prepare(databaseURL, freeSpace(databaseURL.deletingLastPathComponent()) ?? 0)
            }.value
        } catch {
            Self.backupLog.error(
                "\(logName, privacy: .public) stopped before the swap: \(error.localizedDescription, privacy: .public)")
            endRestoreBeforeSwap()
            switch error {
            case BackupArchiveError.invalidBackup: invalid()
            case BackupArchiveError.insufficientStorage: restoreFailure = .insufficientStorage
            default: restoreFailure = .general
            }
            return
        }
        var completion: RestoreCompletion?
        do {
            try await replaceDatabase(with: copyURL, keepingCurrent: keepingCurrent)
            completion = preparedCompletion
        } catch is CloseFailure {
            // Nothing closed or moved, so there is nothing to reset.
            restoreFailure = .general
            return
        } catch {
            Self.backupLog.error(
                "\(logName, privacy: .public) failed in the swap: \(error.localizedDescription, privacy: .public)")
            restoreFailure = .general
        }
        // The swap closed the old connection even when it threw. The tabs are rebuilt from here because a
        // view callback never runs when the work finishes before the view it hangs on appears.
        didReplaceDatabase()
        // No await since the reopen, so no waiting prompt can present ahead of the result.
        restoreCompletion = completion
        if phase == .open {
            reconcileReminders()
        }
    }

    /// Closes the live database and swaps the prepared copy in, keeping the old file until the copy has opened.
    /// Then it removes that file, or keeps it under a kept name when `keepingCurrent`.
    /// Holds `.restoring` for the swap (the shell keeps its tabs and the restore overlay mounted, while every
    /// `.open` gate pauses) and never leaves `.opening`, so nothing queries the closed connection.
    func replaceDatabase(with preparedURL: URL, keepingCurrent: Bool = false) async throws {
        phase = .restoring
        let closing = openedDatabase
        let path = databasePath
        let openStep = openStep
        let replacement = await Task.detached {
            Self.replace(closing, at: path, with: preparedURL, keepingCurrent: keepingCurrent, open: openStep)
        }.value
        switch replacement {
        case .closeFailed:
            phase = .open
            throw CloseFailure()
        case .opened(let database, let archivedBoxId, let failure):
            adopt(database, archivedBoxId: archivedBoxId)
            if let failure { throw failure }
        case .unopened(let failure):
            openedDatabase = nil
            phase = .failed
            throw failure
        }
    }

    private nonisolated static func replace(
        _ closing: PrayerDatabase?, at path: String, with preparedURL: URL, keepingCurrent: Bool, open: OpenStep
    ) -> Replacement {
        do {
            try closing?.close()
        } catch {
            try? FileManager.default.removeItem(at: preparedURL)
            return .closeFailed
        }
        do {
            let swap = try BackupArchive.swapIn(preparedURL: preparedURL, databaseURL: URL(fileURLWithPath: path))
            do {
                let (database, archivedBoxId) = try open(path)
                if keepingCurrent {
                    BackupArchive.finishKeeping(swap)
                } else {
                    BackupArchive.finish(swap)
                }
                return .opened(database, archivedBoxId: archivedBoxId, failure: nil)
            } catch {
                try BackupArchive.putBack(swap)
                throw error
            }
        } catch BackupArchiveError.putBackFailed {
            // Opening now could create an empty database where the old one belongs.
            return .unopened(BackupArchiveError.putBackFailed)
        } catch {
            do {
                let (database, archivedBoxId) = try open(path)
                return .opened(database, archivedBoxId: archivedBoxId, failure: error)
            } catch {
                return .unopened(error)
            }
        }
    }

    func open() async {
        phase = .opening
        let path = databasePath
        let openStep = openStep
        do {
            let (database, archivedBoxId) = try await Task.detached {
                try Self.recoverAndOpen(path: path, open: openStep)
            }.value
            adopt(database, archivedBoxId: archivedBoxId)
            reconcileReminders()
        } catch {
            openedDatabase = nil
            phase = .failed
        }
    }

    // Recovery comes first, because opening creates a database where a leftover may belong.
    private nonisolated static func recoverAndOpen(path: String, open: OpenStep) throws -> (PrayerDatabase, Int) {
        let databaseURL = URL(fileURLWithPath: path)
        let recovery = try BackupArchive.recoverLeftover(databaseURL: databaseURL)
        let opened = try open(path)
        // A failed rename leaves the leftover for a later launch, which must not cost this one the app.
        if recovery == .keptBoth { try? BackupArchive.keepLeftover(databaseURL: databaseURL) }
        return opened
    }

    private func adopt(_ database: PrayerDatabase, archivedBoxId: Int) {
        openedDatabase = database
        preferences.archivedFolderId = archivedBoxId
        phase = .open
    }

    /// Opens (creating a missing file on a fresh install), runs the 1.7.2 schema upkeep, and returns the
    /// Archived box id that `AppPreferences.archivedFolderId` mirrors. Blocking; call off the main thread.
    nonisolated static func openPrepared(path: String) throws -> (PrayerDatabase, Int) {
        let database = try PrayerDatabase.openOrCreate(path: path)
        do {
            try SchemaUpkeep.runAtLaunch(on: database)
            return (database, Int(try SchemaUpkeep.archivedBoxId(on: database) ?? 0))
        } catch {
            try? database.close()
            throw error
        }
    }
}
