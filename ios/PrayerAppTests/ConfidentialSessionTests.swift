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

    @Test(arguments: [(DeviceOwnerAuthOutcome.success, [true]), (.failed, [])])
    func `A lowering card change runs only after the check passes`(
        outcome: DeviceOwnerAuthOutcome, expected: [Bool]
    ) async {
        let authenticator = CountingAuthenticator(outcome)
        let session = ConfidentialSession(authenticator: authenticator)
        var changes: [Bool] = []
        await session.changeCard(lowering: true) { changes.append($0) }?.value
        #expect(changes == expected)
        #expect(authenticator.calls == 1)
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
        let announcements = RecordedAnnouncements()
        let session = ConfidentialSession(
            authenticator: CountingAuthenticator(.success), announce: { announcements.record($0) })
        #expect(await session.authenticate(reason: "Open protected card"))
        session.relock()
        #expect(!session.isUnlocked)
        #expect(announcements.messages == ["Confidential cards unlocked"])
    }

    @Test func `Every lock is counted, one of a locked session too`() async {
        let session = ConfidentialSession(authenticator: CountingAuthenticator(.success), announce: { _ in })
        session.relock()
        #expect(await session.authenticate(reason: "Open protected card"))
        session.relock()
        #expect(session.relockCount == 2)
    }

    @Test func `Unlocking while already unlocked announces nothing again`() async {
        let announcements = RecordedAnnouncements()
        let session = ConfidentialSession(
            authenticator: CountingAuthenticator(.success), announce: { announcements.record($0) })
        #expect(await session.authenticate(reason: "Open protected card"))
        #expect(await session.authenticate(reason: "Open protected card"))
        #expect(await session.verifyOwner(reason: "Change card protection"))
        #expect(announcements.messages == ["Confidential cards unlocked"])
    }

    @Test func `Hide Confidential announces the lock`() async {
        let announcements = RecordedAnnouncements()
        let session = ConfidentialSession(
            authenticator: CountingAuthenticator(.success), announce: { announcements.record($0) })
        #expect(await session.authenticate(reason: "Show confidential cards"))
        session.toggle()
        #expect(!session.isUnlocked)
        #expect(announcements.messages == ["Confidential cards unlocked", "Confidential cards locked"])
    }

    // The passcodeNotSet case is a PIN sheet closed without a PIN.
    @Test(arguments: [DeviceOwnerAuthOutcome.failed, .passcodeNotSet])
    func `A refused owner check announces nothing`(outcome: DeviceOwnerAuthOutcome) async {
        let announcements = RecordedAnnouncements()
        let session = ConfidentialSession(
            authenticator: CountingAuthenticator(outcome), announce: { announcements.record($0) })
        session.pinFallback = { false }
        #expect(await session.authenticate(reason: "Show confidential cards") == false)
        #expect(await session.verifyOwner(reason: "Change card protection") == false)
        #expect(announcements.messages.isEmpty)
    }

    @Test(arguments: [DeviceOwnerAuthOutcome.success, .failed])
    func successAndFailedNeverCallPinFallback(outcome: DeviceOwnerAuthOutcome) async {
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
