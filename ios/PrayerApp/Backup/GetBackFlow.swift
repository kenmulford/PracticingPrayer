import Foundation
import Observation
import OSLog
import PrayerKit

/// Lists the kept databases and gets one back.
@Observable
final class GetBackFlow {
    enum Phase: Equatable { case idle, confirming(KeptDatabase), working }

    private(set) var phase: Phase = .idle
    /// Nil until the kept files have been read.
    private(set) var files: [KeptDatabase]?

    @ObservationIgnored private let services: AppServices
    @ObservationIgnored private let freeSpace: @Sendable (URL) -> Int64?
    @ObservationIgnored private let announce: @MainActor (String) -> Void

    private nonisolated static let log = Logger(subsystem: "com.multithreadedllc.prayercards", category: "Backup")

    init(services: AppServices,
         freeSpace: @escaping @Sendable (URL) -> Int64? = { RestoreFlow.availableCapacity(in: $0) },
         announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post) {
        self.services = services
        self.freeSpace = freeSpace
        self.announce = announce
    }

    var isBusy: Bool { phase != .idle }

    var confirming: KeptDatabase? {
        if case .confirming(let file) = phase { file } else { nil }
    }

    var isSessionUnlocked: Bool { services.confidential.isUnlocked }

    private var databaseURL: URL { URL(fileURLWithPath: services.databasePath) }

    func load() async {
        files = await Self.read(beside: databaseURL) ?? []
    }

    func start(_ file: KeptDatabase) {
        guard phase == .idle else { return }
        phase = .confirming(file)
    }

    func cancel() {
        if confirming != nil { phase = .idle }
    }

    /// Takes the file, because the alert that asks can cancel this flow before its button's work starts.
    func confirm(_ file: KeptDatabase) async {
        guard phase != .working else { return }
        phase = .working
        defer { phase = .idle }
        guard await passesOwnerCheck() else { return }
        await getBack(file)
    }

    /// Older data can hold a card from before it was protected, so every file counts. The check is not
    /// asked for when nothing is protected, because it offers PIN setup to a person with no passcode.
    private func passesOwnerCheck() async -> Bool {
        guard !isSessionUnlocked else { return true }
        let database = services.database
        var isProtected = await Task.detached { KeptDatabase.holdsProtected(in: database) }.value
        if !isProtected {
            isProtected = await Self.read(beside: databaseURL)?.contains(where: \.mayHoldProtected) ?? true
        }
        guard isProtected else { return true }
        return await services.confidential.verifyOwner(reason: "Get back earlier data")
    }

    /// Nil when the folder can't be listed.
    private nonisolated static func read(beside databaseURL: URL) async -> [KeptDatabase]? {
        await Task.detached {
            do {
                return try BackupArchive.keptDatabases(beside: databaseURL)
            } catch {
                log.error("Kept files unreadable: \(error.localizedDescription, privacy: .public)")
                return nil
            }
        }.value
    }

    private func getBack(_ file: KeptDatabase) async {
        services.beginRestore()
        announce(String(localized: "Restoring"))
        let keptURL = file.url
        let databaseURL = databaseURL
        let freeSpace = freeSpace
        let prepared: URL
        do {
            prepared = try await Task.detached {
                // Free space that can't be read counts as none, so the current data is never put at risk.
                try BackupArchive.prepare(
                    keptURL: keptURL, databaseURL: databaseURL,
                    availableBytes: freeSpace(databaseURL.deletingLastPathComponent()) ?? 0)
            }.value
        } catch {
            Self.log.error("Get back stopped before the swap: \(error.localizedDescription, privacy: .public)")
            services.endRestoreBeforeSwap()
            switch error {
            case BackupArchiveError.invalidBackup: services.restoreFailure = .damagedEarlierData
            case BackupArchiveError.insufficientStorage: services.restoreFailure = .insufficientStorage
            default: services.restoreFailure = .general
            }
            return
        }
        var completion: AppServices.RestoreCompletion?
        do {
            try await services.replaceDatabase(with: prepared, keepingCurrent: true)
            completion = .earlierData
        } catch is AppServices.CloseFailure {
            services.restoreFailure = .general
            return
        } catch {
            Self.log.error("Get back failed in the swap: \(error.localizedDescription, privacy: .public)")
            services.restoreFailure = .general
        }
        // The swap closed the old connection even when it threw, so the tabs are rebuilt either way.
        services.didReplaceDatabase()
        // No await since the reopen, so no waiting prompt can present ahead of the result.
        services.restoreCompletion = completion
        if services.phase == .open {
            services.reconcileReminders()
        }
    }
}
