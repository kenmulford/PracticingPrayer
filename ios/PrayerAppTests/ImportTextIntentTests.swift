import AppIntents
import Foundation
import Testing
@testable import PrayerApp

@Suite struct ImportTextIntentTests {
    private func perform(_ text: String, containerURL: URL?, handler: InboundShareHandler) async throws {
        let intent = ImportTextIntent(writer: AppGroupWriter(containerURL: { containerURL }), handler: handler)
        intent.sharedText = text
        _ = try await intent.perform()
    }

    private func withFolder(_ body: (URL) async throws -> Void) async throws {
        let folder = FileManager.default.temporaryDirectory
            .appendingPathComponent("ImportTextIntentTests-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        try await body(folder)
    }

    @Test func `A saved text raises the hand-off count`() async throws {
        try await withFolder { folder in
            let handler = InboundShareHandler()

            try await perform("Pray for Ann", containerURL: folder, handler: handler)

            #expect(handler.handOffCount == 1)
        }
    }

    @Test(arguments: [" \n", String(repeating: "a", count: 262_145)])
    func `A text that is not saved raises no hand-off count`(text: String) async throws {
        try await withFolder { folder in
            let handler = InboundShareHandler()

            await #expect(throws: IntentError.self) {
                try await perform(text, containerURL: folder, handler: handler)
            }

            #expect(handler.handOffCount == 0)
        }
    }

    @Test func `An unreachable container raises no hand-off count`() async {
        let handler = InboundShareHandler()

        await #expect(throws: IntentError.self) {
            try await perform("Pray for Ann", containerURL: nil, handler: handler)
        }

        #expect(handler.handOffCount == 0)
    }

    // Shortcuts and Siri read an error's text only through this conformance.
    @Test(arguments: [
        (IntentError.emptyText, "There's no text to save. Try again with a longer selection."),
        (.appGroupUnavailable, "Couldn't reach Practicing Prayer's storage. Reinstall the app to fix sharing."),
        (.payloadTooLarge(byteCount: 1), "That prayer is too long to save from the share sheet. Try a shorter selection."),
        (.writeFailed(underlying: nil), "Couldn't save the prayer right now. Try again."),
    ])
    func `The shortcut can show each error's message`(error: IntentError, message: String) throws {
        let thrown: any Error = error
        let shown = try #require(thrown as? any CustomLocalizedStringResourceConvertible)
        #expect(String(localized: shown.localizedStringResource) == message)
        #expect(error.errorDescription == message)
    }
}
