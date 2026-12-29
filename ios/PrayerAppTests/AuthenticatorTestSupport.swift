@testable import PrayerApp

/// Answers each owner check with `outcome`, after `delay`, and counts the checks.
@MainActor
final class CountingAuthenticator: DeviceOwnerAuthenticating {
    var outcome: DeviceOwnerAuthOutcome
    private let delay: Duration
    private(set) var calls = 0

    init(_ outcome: DeviceOwnerAuthOutcome, delay: Duration = .zero) {
        self.outcome = outcome
        self.delay = delay
    }

    func authenticate(reason: String) async -> DeviceOwnerAuthOutcome {
        calls += 1
        if delay > .zero { try? await Task.sleep(for: delay) }
        return outcome
    }
}
