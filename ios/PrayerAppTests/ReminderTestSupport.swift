import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

/// Replaces a pending request that has the same identifier, as the notification center does.
final class StubReminderCenter: ReminderCenter, @unchecked Sendable {
    private let lock = NSLock()
    private var requests: [ReminderRequest] = []
    private var holdsNextRemoval = false
    private var held: CheckedContinuation<Void, Never>?

    var pendingBodies: [String] { lock.withLock { requests.map(\.body) } }
    var pendingIdentifiers: [String] { lock.withLock { requests.map(\.identifier) } }
    var isHolding: Bool { lock.withLock { held != nil } }

    /// Stops the next rebuild after it has removed the pending requests and before it adds any, until `release()`.
    func holdNextRemoval() { lock.withLock { holdsNextRemoval = true } }

    func release() {
        let continuation = lock.withLock {
            defer { held = nil }
            return held
        }
        continuation?.resume()
    }

    func removeAllPendingRequests() async {
        let holds = lock.withLock {
            defer { holdsNextRemoval = false }
            requests = []
            return holdsNextRemoval
        }
        guard holds else { return }
        await withCheckedContinuation { continuation in lock.withLock { held = continuation } }
    }

    func add(_ request: ReminderRequest) async throws {
        lock.withLock {
            requests.removeAll { $0.identifier == request.identifier }
            requests.append(request)
        }
    }
}

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

/// A database opened by `AppServices` in which card 2's "Fixture Prayer 1" has the only daily reminder.
@MainActor
struct ReminderHarness {
    let services: AppServices
    let center: StubReminderCenter

    var database: PrayerDatabase { services.database }
    var preferences: AppPreferences { services.preferences }
    var pendingBodies: [String] { center.pendingBodies }
    var mutations: CardMutations { CardMutations(database: database, preferences: preferences) }

    func card(_ id: Int64) throws -> PrayerCardRecord {
        let cards = try database.cardList(isSessionUnlocked: true).sections.flatMap { $0.cards.map(\.card) }
        return try #require(cards.first { $0.id == id })
    }

    /// Gives `change` a `reconcile` closure wired as the views wire theirs, awaits every rebuild it asked for
    /// and returns how many there were.
    @discardableResult
    func rebuilds(_ change: (_ reconcile: () -> Void) throws -> Void) async throws -> Int {
        var tasks: [Task<Void, Never>] = []
        try change { tasks.append(services.reconcileReminders()) }
        for task in tasks { await task.value }
        return tasks.count
    }

    /// Puts card 2 in a Locked collection, so its reminder is already the protected one.
    func protectCard() async throws -> Int64 {
        let locked = try makeCollection("Reminder Locked", .lockedVisible, in: database)
        try mutations.move(id: 2, toBox: locked, now: .now, ownerVerified: false)
        await services.reconcileReminders().value
        try #require(pendingBodies == [ReminderScheduler.protectedBody])
        return locked
    }

    /// Makes every write to a card or a collection throw.
    func failWrites() throws {
        try database.dbQueue.write { db in
            for (table, event) in [("PrayerCard", "INSERT"), ("PrayerCard", "UPDATE"), ("CardBox", "UPDATE")] {
                try db.execute(sql: """
                    CREATE TRIGGER Fail\(table)\(event) BEFORE \(event) ON \(table)
                    BEGIN SELECT RAISE(ABORT, 'write failed'); END
                    """)
            }
        }
    }
}

@MainActor
func withReminders(
    allowNotifications: Bool = true, turnedOn: Bool = true,
    authenticator: any DeviceOwnerAuthenticating = AppServices.defaultAuthenticator,
    _ body: (ReminderHarness) async throws -> Void
) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("ReminderHarness-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    let suite = "ReminderHarness-\(UUID().uuidString)"
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
        UserDefaults().removePersistentDomain(forName: suite)
    }
    let preferences = AppPreferences(defaults: try #require(UserDefaults(suiteName: suite)))
    // Set, so the first rebuild does not remove the MAUI-era requests before it reads.
    preferences.nativeRemindersMigrated = true
    preferences.allowNotifications = allowNotifications
    let center = StubReminderCenter()
    let services = AppServices(
        preferences: preferences, databasePath: copy.path, reminderCenter: center, authenticator: authenticator)
    await services.open()
    try #require(services.phase == .open)
    defer { try? services.database.close() }
    let reminding = turnedOn ? 5 : 0
    try await services.database.dbQueue.write { db in
        try db.execute(sql: "UPDATE PrayerRequest SET CanNotify = (Id = \(reminding)), PrayerFrequency = 1")
    }
    await services.reconcileReminders().value
    try await body(ReminderHarness(services: services, center: center))
}
