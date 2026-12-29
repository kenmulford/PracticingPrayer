import Foundation
import Observation
import PrayerKit

/// Receives universal links and `.prayercard` files the system hands the app and queues each as a payload to
/// confirm or a failure to report. A singleton because the scene delegate gets links before `AppRoot` builds
/// its services.
@Observable
final class InboundShareHandler {
    static let shared = InboundShareHandler()

    enum Failure: Equatable {
        case invalidRequestLink, invalidCardLink, invalidFile, newerVersion

        var message: LocalizedStringResource {
            switch self {
            case .invalidRequestLink: "The shared prayer link appears to be invalid or incomplete."
            case .invalidCardLink: "The shared prayer card link appears to be invalid or incomplete."
            case .invalidFile: "The shared prayer card file appears to be invalid."
            case .newerVersion:
                "This prayer was shared from a newer version of Practicing Prayer. Please update the app to import it."
            }
        }
    }

    enum Content: Equatable {
        case payload(SharePayload)
        case failure(Failure)
    }

    struct Item: Identifiable, Equatable {
        let id: UUID
        let content: Content
        /// A parsed title the App Group pickup proposes for the new card; nil for links and files.
        var cardTitle: String?
    }

    private(set) var queue: [Item] = []
    /// Set once a share link opens the app, so the first-run welcome and tour never cover the import.
    private(set) var isDeepLinkSession = false
    /// Only rises, once for each App Group hand-off the running app is told of. An already active shell changes no
    /// phase then, so this is what makes it read the file.
    private(set) var handOffCount = 0

    @ObservationIgnored private let readFile: (URL) throws -> Data

    init(readFile: @escaping (URL) throws -> Data = InboundShareHandler.readCapped) {
        self.readFile = readFile
    }

    /// Reads at most `ShareCodec.maxFileBytes` and throws past it, so a hostile file never loads whole.
    nonisolated static func readCapped(_ url: URL) throws -> Data {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        let data = try handle.read(upToCount: ShareCodec.maxFileBytes + 1) ?? Data()
        guard data.count <= ShareCodec.maxFileBytes else { throw CocoaError(.fileReadTooLarge) }
        return data
    }

    func handle(_ url: URL) {
        switch InboundShareRoute(url: url) {
        case .link(let kind):
            isDeepLinkSession = true
            receive(ShareCodec.decode(link: url.absoluteString), invalid: kind == .request ? .invalidRequestLink : .invalidCardLink)
        case .file:
            guard let data = try? readFile(url) else {
                enqueue(.failure(.invalidFile))
                return
            }
            receive(ShareCodec.decode(file: data), invalid: .invalidFile)
        case .ignored:
            // The share extension's URL carries nothing: its text is already in the hand-off file.
            if url == PendingImportWriter.hostURL { noteHandOff() }
        }
    }

    func noteHandOff() {
        handOffCount += 1
    }

    func handle(userActivity: NSUserActivity) {
        guard userActivity.activityType == NSUserActivityTypeBrowsingWeb, let url = userActivity.webpageURL else { return }
        handle(url)
    }

    func enqueue(_ payload: SharePayload, cardTitle: String? = nil) {
        enqueue(.payload(payload), cardTitle: cardTitle)
    }

    func dismissHead() {
        guard !queue.isEmpty else { return }
        queue.removeFirst()
    }

    #if DEBUG
    func handleLaunchArgument(defaults: UserDefaults = .standard) {
        guard let string = defaults.string(forKey: "InboundShareURL"), let url = URL(string: string) else { return }
        handle(url)
    }
    #endif

    private func receive(_ result: ShareDecodeResult, invalid: Failure) {
        switch result {
        case .payload(let payload): enqueue(payload)
        case .newerVersion: enqueue(.failure(.newerVersion))
        case .invalid: enqueue(.failure(invalid))
        case .empty, .notAShareLink: break
        }
    }

    // A scene on the legacy route can receive one opened URL twice, from its delegate and from `onOpenURL`.
    private func enqueue(_ content: Content, cardTitle: String? = nil) {
        guard queue.last?.content != content else { return }
        queue.append(Item(id: UUID(), content: content, cardTitle: cardTitle))
    }
}
