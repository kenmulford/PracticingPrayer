import Foundation
import MetricKit

nonisolated final class DiagnosticRecorder: NSObject, MXMetricManagerSubscriber, Sendable {
    private let log: DiagnosticLog

    init(log: DiagnosticLog) {
        self.log = log
        super.init()
    }

    // Fields are picked one by one: a diagnostic's own JSON holds free text that can quote the user.
    func didReceive(_ payloads: [MXDiagnosticPayload]) {
        for payload in payloads {
            for crash in payload.crashDiagnostics ?? [] {
                log.log(category: "Crash", lines: Self.crashLines(
                    appVersion: crash.applicationVersion, build: crash.metaData.applicationBuildVersion,
                    osVersion: crash.metaData.osVersion, deviceType: crash.metaData.deviceType,
                    exceptionType: crash.exceptionType?.intValue, exceptionCode: crash.exceptionCode?.intValue,
                    signal: crash.signal?.intValue, callStackTree: crash.callStackTree.jsonRepresentation()))
            }
            for hang in payload.hangDiagnostics ?? [] {
                log.log(category: "Hang", lines: Self.hangLines(
                    appVersion: hang.applicationVersion, build: hang.metaData.applicationBuildVersion,
                    osVersion: hang.metaData.osVersion, deviceType: hang.metaData.deviceType,
                    duration: hang.hangDuration, callStackTree: hang.callStackTree.jsonRepresentation()))
            }
        }
        log.trim()
    }

    static func crashLines(
        appVersion: String?, build: String?, osVersion: String?, deviceType: String?, exceptionType: Int?,
        exceptionCode: Int?, signal: Int?, callStackTree: Data
    ) -> [String] {
        lines([
            ("App version", appVersion), ("Build", build), ("OS version", osVersion), ("Device type", deviceType),
            ("Exception type", exceptionType.map { String($0) }),
            ("Exception code", exceptionCode.map { String($0) }),
            ("Signal", signal.map { String($0) }),
            ("Call stack", String(data: callStackTree, encoding: .utf8)),
        ])
    }

    static func hangLines(
        appVersion: String?, build: String?, osVersion: String?, deviceType: String?,
        duration: Measurement<UnitDuration>, callStackTree: Data
    ) -> [String] {
        lines([
            ("App version", appVersion), ("Build", build), ("OS version", osVersion), ("Device type", deviceType),
            ("Hang duration", String(format: "%.2f s", duration.converted(to: .seconds).value)),
            ("Call stack", String(data: callStackTree, encoding: .utf8)),
        ])
    }

    private static func lines(_ fields: [(name: String, value: String?)]) -> [String] {
        fields.compactMap { field in
            guard let value = field.value, !value.isEmpty else { return nil }
            return "\(field.name): \(value)"
        }
    }
}
