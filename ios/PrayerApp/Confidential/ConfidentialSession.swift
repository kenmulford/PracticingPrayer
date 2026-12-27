import Foundation
import Observation

@Observable
final class ConfidentialSession {
    private(set) var isUnlocked = false
    /// Counts every lock, one of an already locked session too, which changes nothing else.
    private(set) var relockCount = 0
    /// Handles `.passcodeNotSet`; the PIN flow installs it.
    @ObservationIgnored var pinFallback: (() async -> Bool)?

    @ObservationIgnored private let authenticator: any DeviceOwnerAuthenticating
    @ObservationIgnored private var inFlight: Task<Bool, Never>?
    @ObservationIgnored private var verifyInFlight: Task<Bool, Never>?
    @ObservationIgnored private let announce: @MainActor (String) -> Void

    init(authenticator: any DeviceOwnerAuthenticating,
         announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post) {
        self.authenticator = authenticator
        self.announce = announce
    }

    func authenticate(reason: LocalizedStringResource) async -> Bool {
        if isUnlocked { return true }
        if let inFlight { return await inFlight.value }
        let task = Task { [self] in
            let ok = await evaluate(reason: reason)
            inFlight = nil
            if ok { unlock() }
            return ok
        }
        inFlight = task
        return await task.value
    }

    /// Always prompts, even when unlocked: lowering protection or deleting a protected collection needs a fresh
    /// owner check. It does not change the lock state.
    func verifyOwner(reason: LocalizedStringResource) async -> Bool {
        if let verifyInFlight { return await verifyInFlight.value }
        let task = Task { [self] in
            let ok = await evaluate(reason: reason)
            verifyInFlight = nil
            return ok
        }
        verifyInFlight = task
        return await task.value
    }

    /// Runs a card change at once when it lowers no protection, and otherwise only after the owner check passes.
    @discardableResult
    func changeCard(lowering: Bool, _ change: @escaping (_ ownerVerified: Bool) -> Void) -> Task<Void, Never>? {
        guard lowering else {
            change(false)
            return nil
        }
        return Task {
            if await verifyOwner(reason: "Change card protection") { change(true) }
        }
    }

    func toggle() {
        if isUnlocked {
            relock()
            // Not in relock(), which also runs when the app goes to the background.
            announce(String(localized: "Confidential cards locked"))
        } else {
            Task { _ = await authenticate(reason: "Show confidential cards") }
        }
    }

    func relock() {
        isUnlocked = false
        relockCount += 1
    }

    private func unlock() {
        guard !isUnlocked else { return }
        isUnlocked = true
        announce(String(localized: "Confidential cards unlocked"))
    }

    private func evaluate(reason: LocalizedStringResource) async -> Bool {
        switch await authenticator.authenticate(reason: String(localized: reason)) {
        case .success: return true
        case .failed: return false
        case .passcodeNotSet:
            guard let pinFallback else { return false }
            return await pinFallback()
        }
    }
}
