import AppIntents
import Foundation

/// Shortcuts and Siri read an error's text only from `localizedStringResource`.
nonisolated enum IntentError: Error, LocalizedError, CustomLocalizedStringResourceConvertible {
    case emptyText
    case appGroupUnavailable
    case payloadTooLarge(byteCount: Int)
    case writeFailed(underlying: Error?)

    var localizedStringResource: LocalizedStringResource {
        switch self {
        case .emptyText:
            "There's no text to save. Try again with a longer selection."
        case .appGroupUnavailable:
            "Couldn't reach Practicing Prayer's storage. Reinstall the app to fix sharing."
        case .payloadTooLarge:
            "That prayer is too long to save from the share sheet. Try a shorter selection."
        case .writeFailed:
            "Couldn't save the prayer right now. Try again."
        }
    }

    var errorDescription: String? { String(localized: localizedStringResource) }
}

/// The type name and phrases stay as in 1.7.2 so saved shortcuts keep working.
struct ImportTextIntent: AppIntent {
    static let title: LocalizedStringResource = "Save to Prayer"
    static let description = IntentDescription(
        "Save shared text as a new prayer card in Practicing Prayer.")

    static let openAppWhenRun: Bool = true

    @Parameter(
        title: "Shared Text",
        description: "Text to save as a prayer card.",
        requestValueDialog: IntentDialog("What text should I save?")
    )
    var sharedText: String

    static var parameterSummary: some ParameterSummary {
        Summary("Save \(\.$sharedText) to Practicing Prayer")
    }

    private let writer: AppGroupWriter
    private let handler: InboundShareHandler?

    init() {
        self.init(writer: AppGroupWriter())
    }

    /// A nil handler is the shared one, which this nonisolated type cannot name as a default.
    init(writer: AppGroupWriter, handler: InboundShareHandler? = nil) {
        self.writer = writer
        self.handler = handler
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        try writer.writePendingImport(rawText: sharedText)
        // The system foregrounds the app before this runs, so the shell has already looked for the file.
        (handler ?? .shared).noteHandOff()
        return .result()
    }
}
