import Foundation
import Observation
import OSLog
import PrayerKit
import SwiftUI

@Observable
final class RestoreFlow {
    /// `readyToRestore` and `damagedBackup` close the sheet and wait for its `onDismiss`.
    enum Phase: Equatable {
        case idle, confirming, picking, promptingPassphrase, readyToRestore, damagedBackup, restoring
    }
    enum Failure: Equatable { case invalidBackup }

    private(set) var phase: Phase = .idle
    var failure: Failure?
    private(set) var isWrongPassphrase = false
    // A check can end before the sheet has drawn it, which leaves both values above and isChecking
    // reading as they did, so only a count shows the sheet every refusal.
    private(set) var refusals = 0
    private var pendingCheck: Task<ConfidentialExportPayload, any Error>?

    @ObservationIgnored private let services: AppServices
    @ObservationIgnored private let importDirectory: URL
    @ObservationIgnored private let freeSpace: @Sendable (URL) -> Int64?
    @ObservationIgnored private let announce: @MainActor (String) -> Void
    @ObservationIgnored private var stagedArchive: URL?
    @ObservationIgnored private var confidentialBlob: Data?
    @ObservationIgnored private var checkedCards: ConfidentialExportPayload?

    private nonisolated static let log = Logger(subsystem: "com.multithreadedllc.prayercards", category: "Backup")

    init(services: AppServices, importDirectory: URL = URL.temporaryDirectory,
         freeSpace: @escaping @Sendable (URL) -> Int64? = { RestoreFlow.availableCapacity(in: $0) },
         announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post) {
        self.services = services
        self.importDirectory = importDirectory
        self.freeSpace = freeSpace
        self.announce = announce
    }

    nonisolated static func availableCapacity(in folder: URL) -> Int64? {
        try? folder.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
            .volumeAvailableCapacityForImportantUsage
    }

    var isBusy: Bool { phase != .idle }

    var isChecking: Bool { pendingCheck != nil }

    var isPromptingPassphrase: Bool {
        get { phase == .promptingPassphrase }
        set { if !newValue, phase == .promptingPassphrase { cancel() } }
    }

    func start() {
        phase = .confirming
    }

    func confirm() {
        #if DEBUG
        if let path = ProcessInfo.processInfo.environment["PRAYER_RESTORE_IMPORT_URL"] {
            // Never .picking here: a file picker asked for and withdrawn before it has appeared makes
            // SwiftUI drop whatever this flow presents next.
            phase = .idle
            Task { await picked(.success(URL(fileURLWithPath: path))) }
            return
        }
        #endif
        phase = .picking
    }

    func cancel() {
        discardStaged()
        phase = .idle
    }

    func picked(_ result: Result<URL, any Error>) async {
        guard case .success(let url) = result else {
            phase = .idle
            if case .failure(let error) = result, (error as? CocoaError)?.code != .userCancelled {
                failure = .invalidBackup
            }
            return
        }
        phase = .idle
        let directory = importDirectory
        do {
            let (staged, blob) = try await Task.detached {
                let scoped = url.startAccessingSecurityScopedResource()
                defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
                let staged = directory.appendingPathComponent("restore-import.pcrd")
                try? FileManager.default.removeItem(at: staged)
                try FileManager.default.copyItem(at: url, to: staged)
                return (staged, try BackupArchive.inspect(archiveURL: staged).confidentialPayload)
            }.value
            stagedArchive = staged
            confidentialBlob = blob
            if blob == nil {
                await restore()
            } else {
                phase = .promptingPassphrase
            }
        } catch {
            discardStaged()
            failure = .invalidBackup
        }
    }

    /// Only decodes the protected part, so nothing is replaced whatever the passphrase is.
    func check(passphrase: String) async {
        guard phase == .promptingPassphrase, pendingCheck == nil, let blob = confidentialBlob else { return }
        isWrongPassphrase = false
        let check = Task.detached { try ConfidentialBackupImporter.decode(blob, passphrase: passphrase) }
        pendingCheck = check
        let result = await check.result
        // X, a swipe or a newer restore has dropped this check, so its late result changes nothing.
        guard pendingCheck == check else { return }
        pendingCheck = nil
        switch result {
        case .success(let cards):
            checkedCards = cards
            phase = .readyToRestore
        case .failure(ConfidentialBackupError.authenticationFailed):
            isWrongPassphrase = true
            refusals += 1
            announce(String(localized: "That passphrase isn't right. Nothing was replaced. Try again."))
        case .failure(let error):
            Self.log.error("Protected part unreadable: \(error.localizedDescription, privacy: .public)")
            phase = .damagedBackup
        }
    }

    func restoreWithoutProtected() {
        guard phase == .promptingPassphrase, pendingCheck == nil else { return }
        phase = .readyToRestore
    }

    // The next step starts here, because iOS drops a presentation that starts while the sheet is closing.
    func passphraseSheetDismissed() async {
        switch phase {
        case .readyToRestore:
            await restore()
        case .damagedBackup:
            discardStaged()
            phase = .idle
            failure = .invalidBackup
        case .promptingPassphrase:
            cancel()
        case .idle, .confirming, .picking, .restoring:
            break
        }
    }

    func restore() async {
        guard let archive = stagedArchive else { phase = .idle; return }
        phase = .restoring
        defer {
            discardStaged()
            phase = .idle
        }
        services.beginRestore()
        AccessibilityNotification.Announcement(String(localized: "Restoring")).post()
        let confidential = checkedCards
        let hasProtectedPart = confidentialBlob != nil
        let databaseURL = URL(fileURLWithPath: services.databasePath)
        let freeSpace = freeSpace
        let prepared: BackupPrepareResult
        do {
            prepared = try await Task.detached {
                // Free space that can't be read counts as none, so the current data is never put at risk.
                try BackupArchive.prepare(
                    archiveURL: archive, databaseURL: databaseURL, confidential: confidential,
                    availableBytes: freeSpace(databaseURL.deletingLastPathComponent()) ?? 0)
            }.value
        } catch {
            Self.log.error("Restore stopped before the swap: \(error.localizedDescription, privacy: .public)")
            services.endRestoreBeforeSwap()
            switch error {
            case BackupArchiveError.invalidBackup: failure = .invalidBackup
            case BackupArchiveError.insufficientStorage: services.restoreFailure = .insufficientStorage
            default: services.restoreFailure = .general
            }
            return
        }
        var completion: AppServices.RestoreCompletion?
        do {
            try await services.replaceDatabase(with: prepared.copyURL)
            if prepared.protectedCardsLeftOut {
                completion = .protectedCardsNotAdded
            } else {
                completion = hasProtectedPart && confidential == nil ? .protectedCardsLeftOut : .everything
            }
        } catch is AppServices.CloseFailure {
            // Nothing closed or moved, so there is nothing to reset.
            services.restoreFailure = .general
            return
        } catch {
            Self.log.error("Restore failed in the swap: \(error.localizedDescription, privacy: .public)")
            services.restoreFailure = .general
        }
        // The swap closed the old connection even when it threw. The tabs are rebuilt from here because a
        // view callback never runs when the restore finishes before the view it hangs on appears.
        services.didReplaceDatabase()
        // No await since the reopen, so no waiting prompt can present ahead of the result.
        services.restoreCompletion = completion
        if services.phase == .open {
            services.reconcileReminders()
        }
    }

    func acknowledgeFailure() {
        failure = nil
    }

    private func discardStaged() {
        if let stagedArchive { try? FileManager.default.removeItem(at: stagedArchive) }
        stagedArchive = nil
        confidentialBlob = nil
        checkedCards = nil
        pendingCheck?.cancel()
        pendingCheck = nil
        isWrongPassphrase = false
    }
}
