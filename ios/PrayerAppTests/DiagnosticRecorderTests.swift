import Foundation
import MetricKit
import Testing
import UIKit
@testable import PrayerApp

/// Free text a diagnostic can carry, which must never reach the log.
private nonisolated let freeText = "Pray for Sarah Mitchell"

private nonisolated let tree = #"{"callStacks":[]}"#

private nonisolated final class StubTree: MXCallStackTree {
    override func jsonRepresentation() -> Data { Data(tree.utf8) }
}

private nonisolated final class StubMetaData: MXMetaData {
    override var osVersion: String { "iPhone OS 27.0 (24A1)" }
    override var deviceType: String { "iPhone18,1" }
    override var applicationBuildVersion: String { "12" }
}

private nonisolated final class StubReason: MXCrashDiagnosticObjectiveCExceptionReason {
    override var composedMessage: String { freeText }
}

private nonisolated final class StubCrash: MXCrashDiagnostic {
    override var applicationVersion: String { "2.0.0" }
    override var metaData: MXMetaData { StubMetaData() }
    override var callStackTree: MXCallStackTree { StubTree() }
    override var exceptionType: NSNumber? { 1 }
    override var exceptionCode: NSNumber? { 2 }
    override var signal: NSNumber? { 11 }
    override var terminationReason: String? { freeText }
    override var virtualMemoryRegionInfo: String? { freeText }
    override var exceptionReason: MXCrashDiagnosticObjectiveCExceptionReason? { StubReason() }
    override func jsonRepresentation() -> Data { Data(freeText.utf8) }
}

private nonisolated final class StubHang: MXHangDiagnostic {
    override var applicationVersion: String { "2.0.0" }
    override var metaData: MXMetaData { StubMetaData() }
    override var callStackTree: MXCallStackTree { StubTree() }
    override var hangDuration: Measurement<UnitDuration> { Measurement(value: 2500, unit: .milliseconds) }
    override func jsonRepresentation() -> Data { Data(freeText.utf8) }
}

private nonisolated final class StubPayload: MXDiagnosticPayload {
    private let crashes: Int
    private let hangs: Int

    init(crashes: Int = 0, hangs: Int = 0) {
        self.crashes = crashes
        self.hangs = hangs
        super.init()
    }

    required init?(coder: NSCoder) { nil }

    override var crashDiagnostics: [MXCrashDiagnostic]? { (0..<crashes).map { _ in StubCrash() } }
    override var hangDiagnostics: [MXHangDiagnostic]? { (0..<hangs).map { _ in StubHang() } }
    override var cpuExceptionDiagnostics: [MXCPUExceptionDiagnostic]? { [MXCPUExceptionDiagnostic()] }
    override var diskWriteExceptionDiagnostics: [MXDiskWriteExceptionDiagnostic]? {
        [MXDiskWriteExceptionDiagnostic()]
    }
    override func jsonRepresentation() -> Data { Data(freeText.utf8) }
}

@MainActor
struct DiagnosticRecorderTests {
    private func withLog(_ body: (DiagnosticLog) throws -> Void) throws {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("DiagnosticRecorderTests-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: directory) }
        try body(DiagnosticLog(directory: directory))
    }

    /// Each entry of the log, without the line that closes it.
    private func entries(of log: DiagnosticLog) -> [String] {
        let text = (try? String(contentsOf: log.logURL, encoding: .utf8)) ?? ""
        return text.components(separatedBy: "---\n").filter { !$0.isEmpty }
    }

    /// An entry's lines under its timestamp and category.
    private func body(of entry: String) -> [String] {
        entry.split(separator: "\n").dropFirst().map(String.init)
    }

    @Test func `A crash entry holds the versions, the device, the exception and the call stack`() {
        let lines = DiagnosticRecorder.crashLines(
            appVersion: "2.0.0", build: "12", osVersion: "iPhone OS 27.0 (24A1)", deviceType: "iPhone18,1",
            exceptionType: 1, exceptionCode: 2, signal: 11, callStackTree: Data(tree.utf8))

        #expect(
            lines == [
                "App version: 2.0.0", "Build: 12", "OS version: iPhone OS 27.0 (24A1)", "Device type: iPhone18,1",
                "Exception type: 1", "Exception code: 2", "Signal: 11", "Call stack: \(tree)",
            ])
    }

    @Test func `A crash entry leaves out the values the system does not give`() {
        let lines = DiagnosticRecorder.crashLines(
            appVersion: "2.0.0", build: "", osVersion: nil, deviceType: "iPhone18,1", exceptionType: nil,
            exceptionCode: nil, signal: 9, callStackTree: Data())

        #expect(lines == ["App version: 2.0.0", "Device type: iPhone18,1", "Signal: 9"])
    }

    @Test func `A hang entry holds the versions, the device, the duration and the call stack`() {
        let lines = DiagnosticRecorder.hangLines(
            appVersion: "2.0.0", build: "12", osVersion: "iPhone OS 27.0 (24A1)", deviceType: "iPhone18,1",
            duration: Measurement(value: 2500, unit: .milliseconds), callStackTree: Data(tree.utf8))

        #expect(
            lines == [
                "App version: 2.0.0", "Build: 12", "OS version: iPhone OS 27.0 (24A1)", "Device type: iPhone18,1",
                "Hang duration: 2.50 s", "Call stack: \(tree)",
            ])
    }

    @Test func `Each delivered crash and hang adds one entry without the diagnostic's free text`() throws {
        try withLog { log in
            DiagnosticRecorder(log: log).didReceive([StubPayload(crashes: 2), StubPayload(hangs: 1)])

            let entries = entries(of: log)
            try #require(entries.count == 3)
            #expect(entries.map { $0.contains("] [Crash]\n") } == [true, true, false])
            #expect(entries[2].contains("] [Hang]\n"))
            #expect(
                body(of: entries[0]) == [
                    "App version: 2.0.0", "Build: 12", "OS version: iPhone OS 27.0 (24A1)", "Device type: iPhone18,1",
                    "Exception type: 1", "Exception code: 2", "Signal: 11", "Call stack: \(tree)",
                ])
            #expect(
                body(of: entries[2]) == [
                    "App version: 2.0.0", "Build: 12", "OS version: iPhone OS 27.0 (24A1)", "Device type: iPhone18,1",
                    "Hang duration: 2.50 s", "Call stack: \(tree)",
                ])
            #expect(!entries.joined().contains(freeText))
        }
    }

    @Test func `A delivery leaves the newest 100 entries`() throws {
        try withLog { log in
            for number in 1...100 { log.log(category: "Entry\(number)", lines: ["line"]) }

            DiagnosticRecorder(log: log).didReceive([StubPayload(crashes: 1)])

            let entries = entries(of: log)
            try #require(entries.count == DiagnosticLog.maxEntries)
            #expect(entries[0].contains("[Entry2]"))
            #expect(entries[99].contains("[Crash]"))
        }
    }

    @Test func `Metric payloads and other kinds of diagnostic add nothing`() throws {
        try withLog { log in
            let recorder = DiagnosticRecorder(log: log)

            recorder.didReceive([StubPayload()])

            #expect(log.logsToSend == [])
            #expect(!recorder.responds(to: NSSelectorFromString("didReceiveMetricPayloads:")))
            #expect(recorder.responds(to: NSSelectorFromString("didReceiveDiagnosticPayloads:")))
        }
    }

    @Test func `The app subscribes to MetricKit at launch`() {
        let delegate = AppDelegate()
        var subscribers: [any MXMetricManagerSubscriber] = []
        delegate.subscribe = { subscribers.append($0) }

        _ = delegate.application(UIApplication.shared, didFinishLaunchingWithOptions: nil)

        #expect(subscribers.count == 1)
        #expect(subscribers.first is DiagnosticRecorder)
    }
}
