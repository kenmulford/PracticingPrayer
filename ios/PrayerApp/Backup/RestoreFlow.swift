import Foundation
import Observation
import OSLog
import PrayerKit
import SwiftUI

@Observable
final class RestoreFlow {
    enum Phase: Equatable { case idle, confirming, picking, promptingPassphrase, restoring }
    enum Failure: Equatable { case invalidBackup }

    private(set) var phase: Phase = .idle
    var failure: Failure?

    @ObservationIgnored private let services: AppServices
    @ObservationIgnored private let importDirectory: URL
    @ObservationIgnored private let freeSpace: @Sendable (URL) -> Int64?
    @ObservationIgnored private var stagedArchive: URL?
    @ObservationIgnored private var confidentialBlob: Data?
    @ObservationIgnored private(set) var skippedProtectedCards = false

    private nonisolated static let log = Logger(subsystem: "com.multithreadedllc.prayercards", category: "Backup")

    init(services: AppServices, importDirectory: URL = URL.temporaryDirectory,
         freeSpace: @escaping @Sendable (URL) -> Int64? = { RestoreFlow.availableCapacity(in: $0) }) {
        self.services = services
        self.importDirectory = importDirectory
        self.freeSpace = freeSpace
    }

    nonisolated static func availableCapacity(in folder: URL) -> Int64? {
        try? folder.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
            .volumeAvailableCapacityForImportantUsage
    }

    var isBusy: Bool { phase != .idle }

    func start() {
        phase = .confirming
    }

    func confirm() {
        #if DEBUG
        if let path = ProcessInfo.processInfo.environment["PRAYER_RESTORE_IMPORT_URL"] {
            phase = .picking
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
                await restore(passphrase: nil)
            } else {
                phase = .promptingPassphrase
            }
        } catch {
            discardStaged()
            failure = .invalidBackup
        }
    }

    func restore(passphrase: String?) async {
        guard let archive = stagedArchive else { phase = .idle; return }
        phase = .restoring
        defer {
            discardStaged()
            phase = .idle
        }
        services.beginRestore()
        AccessibilityNotification.Announcement(String(localized: "Restoring")).post()
        var payload: ConfidentialExportPayload?
        if let passphrase, let blob = confidentialBlob {
            payload = try? await Task.detached { try ConfidentialBackupImporter.decode(blob, passphrase: passphrase) }.value
        }
        let confidential = payload
        // Only a passphrase the user entered counts as wrong; cancelling the prompt keeps the plain message.
        let decodeFailed = passphrase != nil && confidentialBlob != nil && payload == nil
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
            if case BackupArchiveError.invalidBackup = error {
                failure = .invalidBackup
            } else {
                services.restoreFailed = true
            }
            return
        }
        var restored = false
        do {
            try await services.replaceDatabase(with: prepared.copyURL)
            skippedProtectedCards = decodeFailed || prepared.protectedCardsLeftOut
            restored = true
        } catch is AppServices.CloseFailure {
            // Nothing closed or moved, so there is nothing to reset.
            services.restoreFailed = true
            return
        } catch {
            Self.log.error("Restore failed in the swap: \(error.localizedDescription, privacy: .public)")
            services.restoreFailed = true
        }
        // The swap closed the old connection even when it threw. The tabs are rebuilt from here because a
        // view callback never runs when the restore finishes before the view it hangs on appears.
        services.didReplaceDatabase()
        if services.phase == .open {
            services.reconcileReminders()
            if restored {
                let message = skippedProtectedCards
                    ? String(localized: "Restore complete. Protected cards weren't restored because the passphrase was wrong.")
                    : String(localized: "Restore complete")
                AccessibilityNotification.Announcement(message).post()
            }
        }
    }

    func acknowledgeFailure() {
        failure = nil
    }

    private func discardStaged() {
        if let stagedArchive { try? FileManager.default.removeItem(at: stagedArchive) }
        stagedArchive = nil
        confidentialBlob = nil
    }
}
