import Foundation
import Observation
import PrayerKit

@Observable
final class BackupExportFlow {
    enum Phase: Equatable { case idle, choosing, promptingPassphrase, exporting, sharing(URL) }

    private(set) var phase: Phase = .idle
    var showsFailure = false
    private var isShareSheetShown = false

    @ObservationIgnored private var passphrase: String?
    @ObservationIgnored private let database: PrayerDatabase
    @ObservationIgnored private let exportDirectory: URL

    init(database: PrayerDatabase, exportDirectory: URL = BackupExportFlow.defaultExportDirectory) {
        self.database = database
        self.exportDirectory = exportDirectory
    }

    // BackupArchive.export deletes every .pcrd in its directory, so it gets a folder of its own.
    static var defaultExportDirectory: URL {
        URL.cachesDirectory.appending(path: "Backups")
    }

    // A share sheet that never appears is never dismissed, so it must not hold Back Up Now disabled.
    var isBusy: Bool {
        switch phase {
        case .idle: false
        case .sharing: isShareSheetShown
        case .choosing, .promptingPassphrase, .exporting: true
        }
    }

    var isPromptingPassphrase: Bool {
        get { phase == .promptingPassphrase }
        set { if !newValue, phase == .promptingPassphrase { cancel() } }
    }

    func backUpNow() async {
        finishSharing()
        phase = .exporting
        let database = database
        do {
            let hasConfidential = try await Task.detached { try BackupExporter.hasConfidentialCards(in: database) }.value
            if hasConfidential {
                phase = .choosing
            } else {
                await export(passphrase: nil)
            }
        } catch {
            fail()
        }
    }

    func chooseProtect() {
        phase = .promptingPassphrase
    }

    func continueUnencrypted() async {
        phase = .exporting
        await export(passphrase: nil, acknowledgingPlaintext: true)
    }

    // The export waits for passphraseSheetDismissed, because a share sheet presented while
    // another presentation is closing is dropped.
    func confirmPassphrase(_ entered: String) {
        guard phase == .promptingPassphrase else { return }
        passphrase = entered
        phase = .exporting
    }

    func passphraseSheetDismissed() async {
        guard let entered = passphrase else { return }
        passphrase = nil
        await export(passphrase: entered)
    }

    func cancel() {
        passphrase = nil
        phase = .idle
    }

    func shareSheetAppeared() {
        isShareSheetShown = true
    }

    // The share sheet dismisses on completion and on failure; the file is a throwaway copy either way.
    // The guard keeps a late dismissal from resetting a backup that has already started again.
    func finishSharing() {
        guard case .sharing(let url) = phase else { return }
        try? FileManager.default.removeItem(at: url)
        isShareSheetShown = false
        phase = .idle
    }

    private func export(passphrase: String?, acknowledgingPlaintext: Bool = false) async {
        let database = database
        let directory = exportDirectory
        do {
            let url = try await Task.detached {
                try BackupExporter.export(
                    database: database, passphrase: passphrase, acknowledgingPlaintext: acknowledgingPlaintext,
                    to: directory)
            }.value
            phase = .sharing(url)
        } catch BackupExporterError.confidentialCardsPresent {
            phase = .choosing
        } catch {
            fail()
        }
    }

    private func fail() {
        phase = .idle
        showsFailure = true
    }
}
