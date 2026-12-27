import Foundation

nonisolated final class DiagnosticLog: Sendable {
    static let fileName = "diagnostics.log"
    static let maxEntries = 100
    private static let delimiter = "---"

    let logURL: URL
    let olderURL: URL?
    private let lock = NSLock()

    // One instance for the app, because the lock is per instance. 1.7.2 wrote its log in Library.
    static let shared: DiagnosticLog = {
        #if DEBUG
        // Replaces both places, so a UI test never reads the simulator's own Library log.
        if let override = ProcessInfo.processInfo.environment["PRAYER_DIAGNOSTICS_DIR"] {
            return DiagnosticLog(directory: URL(fileURLWithPath: override, isDirectory: true))
        }
        #endif
        return DiagnosticLog(directory: .applicationSupportDirectory, olderDirectory: .libraryDirectory)
    }()

    init(directory: URL, olderDirectory: URL? = nil) {
        logURL = directory.appendingPathComponent(Self.fileName)
        olderURL = olderDirectory?.appendingPathComponent(Self.fileName)
    }

    var logsToSend: [URL] {
        lock.lock()
        defer { lock.unlock() }
        return [logURL, olderURL].compactMap { $0 }.filter(Self.hasContent)
    }

    func log(category: String, lines: [String]) {
        append("[\(Self.timestamp("yyyy-MM-dd HH:mm:ss"))] [\(category)]\n"
            + "\(lines.joined(separator: "\n"))\n\(Self.delimiter)\n")
    }

    func log(category: String, error: any Error) {
        let entry = "[\(Self.timestamp("yyyy-MM-dd HH:mm:ss"))] [\(category)] "
            + "\(String(describing: type(of: error))): \(error.localizedDescription)\n"
            + "\(Thread.callStackSymbols.joined(separator: "\n"))\n\(Self.delimiter)\n"
        append(entry)
    }

    func log(category: String, message: String) {
        append("[\(Self.timestamp("yyyy-MM-dd HH:mm:ss.SSS"))] [\(category)] \(message)\n")
    }

    func trim() {
        lock.lock()
        defer { lock.unlock() }
        guard let content = try? String(contentsOf: logURL, encoding: .utf8) else { return }
        let entries = content.components(separatedBy: Self.delimiter + "\n").filter { !$0.isEmpty }
        guard entries.count > Self.maxEntries else { return }
        let kept = entries.suffix(Self.maxEntries).joined(separator: Self.delimiter + "\n") + Self.delimiter + "\n"
        try? kept.write(to: logURL, atomically: true, encoding: .utf8)
    }

    // `URL.resourceValues` caches on the URL, and the same URLs are asked again on each visit to About.
    private static func hasContent(_ url: URL) -> Bool {
        let manager = FileManager.default
        guard let attributes = try? manager.attributesOfItem(atPath: url.path),
              attributes[.type] as? FileAttributeType == .typeRegular,
              let size = attributes[.size] as? Int, size > 0 else { return false }
        return manager.isReadableFile(atPath: url.path)
    }

    private func append(_ entry: String) {
        lock.lock()
        defer { lock.unlock() }
        let data = Data(entry.utf8)
        let manager = FileManager.default
        try? manager.createDirectory(at: logURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        if let handle = try? FileHandle(forWritingTo: logURL) {
            defer { try? handle.close() }
            _ = try? handle.seekToEnd()
            try? handle.write(contentsOf: data)
        } else {
            try? data.write(to: logURL)
        }
    }

    private static func timestamp(_ pattern: String) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(identifier: "UTC")
        formatter.dateFormat = pattern
        return formatter.string(from: Date())
    }
}
