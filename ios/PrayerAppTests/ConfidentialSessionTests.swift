import Foundation
import Testing
@testable import PrayerApp

@MainActor
private final class CountingAuthenticator: DeviceOwnerAuthenticating {
    let outcome: DeviceOwnerAuthOutcome
    private(set) var calls = 0

    init(_ outcome: DeviceOwnerAuthOutcome) {
        self.outcome = outcome
    }

    func authenticate(reason: String) async -> DeviceOwnerAuthOutcome {
        calls += 1
        try? await Task.sleep(for: .milliseconds(50))
        return outcome
    }
}

@MainActor
@Suite struct ConfidentialSessionTests {
    @Test func concurrentCallsShareOneAuthentication() async {
        let authenticator = CountingAuthenticator(.success)
        let session = ConfidentialSession(authenticator: authenticator)
        async let first = session.authenticate(reason: "Open protected card")
        async let second = session.authenticate(reason: "Open protected card")
        let results = await [first, second]
        #expect(results == [true, true])
        #expect(authenticator.calls == 1)
        #expect(session.isUnlocked)
    }

    @Test func failedAuthenticationStaysLocked() async {
        let session = ConfidentialSession(authenticator: CountingAuthenticator(.failed))
        #expect(await session.authenticate(reason: "Open protected card") == false)
        #expect(!session.isUnlocked)
    }

    @Test func passcodeNotSetWithoutFallbackStaysLocked() async {
        let session = ConfidentialSession(authenticator: CountingAuthenticator(.passcodeNotSet))
        #expect(await session.authenticate(reason: "Open protected card") == false)
        #expect(!session.isUnlocked)
    }

    @Test func passcodeNotSetUsesPinFallback() async {
        let session = ConfidentialSession(authenticator: CountingAuthenticator(.passcodeNotSet))
        session.pinFallback = { true }
        #expect(await session.authenticate(reason: "Open protected card"))
        #expect(session.isUnlocked)
    }

    @Test func verifyOwnerPromptsEvenWhenUnlocked() async {
        let authenticator = CountingAuthenticator(.success)
        let session = ConfidentialSession(authenticator: authenticator)
        #expect(await session.authenticate(reason: "Open protected card"))
        #expect(await session.verifyOwner(reason: "Change card protection"))
        #expect(authenticator.calls == 2)
    }

    @Test func verifyOwnerUsesPinFallbackWithoutPasscode() async {
        let session = ConfidentialSession(authenticator: CountingAuthenticator(.passcodeNotSet))
        var asked = 0
        session.pinFallback = { asked += 1; return true }
        #expect(await session.verifyOwner(reason: "Change card protection"))
        #expect(asked == 1)
        #expect(!session.isUnlocked)
    }

    @Test func `A lowering card change runs only after the check passes`() async {
        for (outcome, expected) in [(DeviceOwnerAuthOutcome.success, [true]), (.failed, [])] {
            let authenticator = CountingAuthenticator(outcome)
            let session = ConfidentialSession(authenticator: authenticator)
            var changes: [Bool] = []
            await session.changeCard(lowering: true) { changes.append($0) }?.value
            #expect(changes == expected)
            #expect(authenticator.calls == 1)
        }
    }

    @Test func `A card change that lowers nothing runs at once and asks nothing`() {
        let authenticator = CountingAuthenticator(.failed)
        let session = ConfidentialSession(authenticator: authenticator)
        var changes: [Bool] = []
        session.changeCard(lowering: false) { changes.append($0) }
        #expect(changes == [false])
        #expect(authenticator.calls == 0)
    }

    @Test func relockClearsUnlock() async {
        let session = ConfidentialSession(authenticator: CountingAuthenticator(.success))
        #expect(await session.authenticate(reason: "Open protected card"))
        session.relock()
        #expect(!session.isUnlocked)
    }

    @Test func successAndFailedNeverCallPinFallback() async {
        for outcome in [DeviceOwnerAuthOutcome.success, .failed] {
            let session = ConfidentialSession(authenticator: CountingAuthenticator(outcome))
            var fallbackCalls = 0
            session.pinFallback = {
                fallbackCalls += 1
                return true
            }
            _ = await session.authenticate(reason: "Open protected card")
            #expect(fallbackCalls == 0)
        }
    }
}
