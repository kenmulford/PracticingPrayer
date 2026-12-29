import Foundation
import Testing
@testable import PrayerApp

struct DiagnosticLogTests {
    private struct SampleError: Error {}

    private func freshDirectory() throws -> URL {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("DiagnosticLogTests-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return directory
    }

    @Test func `A message is appended as one line`() throws {
        let directory = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let log = DiagnosticLog(directory: directory)

        log.log(category: "Test", message: "hello")

        let text = try String(contentsOf: log.logURL, encoding: .utf8)
        #expect(text.split(separator: "\n").count == 1)
        #expect(text.range(of: #"^\[\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}\] \[Test\] hello"#, options: .regularExpression) != nil)
    }

    @Test func `An error entry ends with the delimiter`() throws {
        let directory = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let log = DiagnosticLog(directory: directory)

        log.log(category: "Test", error: SampleError())

        let text = try String(contentsOf: log.logURL, encoding: .utf8)
        #expect(text.hasSuffix("---\n"))
        #expect(text.contains("[Test] SampleError"))
    }

    @Test func `Trimming keeps the last hundred entries`() throws {
        let directory = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let log = DiagnosticLog(directory: directory)
        for index in 1...105 {
            log.log(category: "Entry\(index)", error: SampleError())
        }

        log.trim()

        let text = try String(contentsOf: log.logURL, encoding: .utf8)
        let entries = text.components(separatedBy: "---\n").filter { !$0.isEmpty }
        #expect(entries.count == DiagnosticLog.maxEntries)
        #expect(entries[0].contains("[Entry6] "))
        #expect(entries[99].contains("[Entry105] "))
    }

    @Test func `A missing log file is not sent`() throws {
        let directory = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let log = DiagnosticLog(directory: directory, olderDirectory: directory.appendingPathComponent("Library"))

        #expect(log.logsToSend == [])
        log.trim()
        #expect(!FileManager.default.fileExists(atPath: log.logURL.path))
    }

    @Test func `A folder at a log's path is not sent and drops a write`() throws {
        let directory = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let log = DiagnosticLog(directory: directory)
        try FileManager.default.createDirectory(at: log.logURL, withIntermediateDirectories: false)

        log.log(category: "Test", lines: ["line"])
        log.trim()

        #expect(log.logsToSend == [])
    }

    @Test func `A file that cannot be read is not sent`() throws {
        let directory = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let log = DiagnosticLog(directory: directory)
        try Data("entry\n".utf8).write(to: log.logURL)
        try FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: log.logURL.path)

        #expect(log.logsToSend == [])
    }

    @Test func `An entry of lines starts with the category and ends with the delimiter`() throws {
        let directory = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let log = DiagnosticLog(directory: directory)

        log.log(category: "Test", lines: ["first", "second"])

        let text = try String(contentsOf: log.logURL, encoding: .utf8)
        #expect(
            text.range(
                of: #"^\[\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\] \[Test\]\nfirst\nsecond\n---\n$"#,
                options: .regularExpression) != nil, "\(text)")
    }

    @Test func `A log in Application Support is sent`() throws {
        let directory = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let log = DiagnosticLog(directory: directory, olderDirectory: directory.appendingPathComponent("Library"))

        log.log(category: "Test", message: "hello")

        #expect(log.logsToSend == [log.logURL])
    }

    @Test func `A log in Library is sent and never changed`() throws {
        let directory = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let library = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: library) }
        let older = library.appendingPathComponent(DiagnosticLog.fileName)
        // More than the limit, so a trim of this file would show.
        let written = Data(String(repeating: "entry\n---\n", count: 105).utf8)
        try written.write(to: older)
        let log = DiagnosticLog(directory: directory, olderDirectory: library)

        #expect(log.logsToSend == [older])
        log.trim()
        #expect(try Data(contentsOf: older) == written)

        log.log(category: "Test", lines: ["line"])
        log.trim()

        #expect(log.logsToSend == [log.logURL, older])
        #expect(try Data(contentsOf: older) == written)
    }

    @Test func `Empty logs are not sent`() throws {
        let directory = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let library = try freshDirectory()
        defer { try? FileManager.default.removeItem(at: library) }
        let log = DiagnosticLog(directory: directory, olderDirectory: library)
        try Data().write(to: log.logURL)
        try Data().write(to: library.appendingPathComponent(DiagnosticLog.fileName))

        #expect(log.logsToSend == [])

        // The same log is asked again each time About is shown.
        log.log(category: "Test", message: "hello")
        #expect(log.logsToSend == [log.logURL])
    }

    @Test func `The app writes in Application Support and reads Library`() {
        let log = DiagnosticLog.shared

        #expect(log.logURL == URL.applicationSupportDirectory.appendingPathComponent("diagnostics.log"))
        #expect(log.olderURL == URL.libraryDirectory.appendingPathComponent("diagnostics.log"))
    }
}
