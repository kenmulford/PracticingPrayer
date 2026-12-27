import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

private struct Seeded {
    let box: CardBoxRecord
    let cardId: Int64
}

@MainActor
private func withCollection(
    _ mode: CardProtectionMode, _ body: (PrayerDatabase, Seeded) async throws -> Void
) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("CollectionDeleteFlowTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let preferences = AppPreferences(
        defaults: UserDefaults(suiteName: "CollectionDeleteFlowTests-\(UUID().uuidString)")!)
    let id = try makeCollection("Doomed", mode, in: database)
    let card = try CardMutations(database: database, preferences: preferences)
        .create(CardDraft(title: "In Doomed", boxId: id), now: .now)
    let box = try #require(try CollectionStore(database: database).collections().first { $0.id == id })
    try await body(database, Seeded(box: box, cardId: card.id))
}

private func holds(_ database: PrayerDatabase, collection id: Int64) throws -> Bool {
    try CollectionStore(database: database).collections().contains { $0.id == id }
}

private func record(protectAll: Bool, mode: CardProtectionMode) -> CardBoxRecord {
    CardBoxRecord(
        id: 1, name: "Box", isSystem: false, systemKey: nil, sortOrder: 0,
        protectAllCards: protectAll, cardProtectionMode: mode,
        createdAtTicks: 0, updatedAtTicks: 0)
}

@MainActor
@Suite struct CollectionDeleteFlowTests {
    @Test func `A protected collection is deleted once the owner check passes`() async throws {
        try await withCollection(.lockedVisible) { database, seeded in
            var checks = 0
            let announced = RecordedAnnouncements()
            let deleted = try await CollectionDeleteFlow.delete(
                seeded.box, option: .deleteAll, database: database, announce: announced.record
            ) {
                checks += 1
                #expect(announced.messages.isEmpty)
                return true
            }
            #expect(deleted)
            #expect(checks == 1)
            #expect(announced.messages == ["Collection deleted"])
            #expect(try !holds(database, collection: seeded.box.id))
            #expect(try database.effectiveProtectionMode(ofCard: seeded.cardId) == nil)
        }
    }

    @Test func `A refused owner check deletes nothing`() async throws {
        try await withCollection(.hidden) { database, seeded in
            let announced = RecordedAnnouncements()
            let deleted = try await CollectionDeleteFlow.delete(
                seeded.box, option: .deleteAll, database: database, announce: announced.record
            ) { false }
            #expect(!deleted)
            #expect(announced.messages.isEmpty)
            #expect(try holds(database, collection: seeded.box.id))
            #expect(try database.effectiveProtectionMode(ofCard: seeded.cardId) != nil)
        }
    }

    @Test func `A delete that throws announces nothing`() async throws {
        try await withCollection(.hidden) { database, seeded in
            // Reads unprotected, so no owner check runs and the store refuses the delete.
            var stale = seeded.box
            stale.protectAllCards = false
            let announced = RecordedAnnouncements()
            await #expect(throws: ProtectionError.ownerVerificationRequired) {
                try await CollectionDeleteFlow.delete(
                    stale, option: .deleteAll, database: database, announce: announced.record
                ) { true }
            }
            #expect(announced.messages.isEmpty)
            let kept = try holds(database, collection: seeded.box.id)
            #expect(kept)
        }
    }

    @Test func `An unprotected collection is deleted with no owner check`() async throws {
        try await withCollection(.unprotected) { database, seeded in
            var checks = 0
            let announced = RecordedAnnouncements()
            let deleted = try await CollectionDeleteFlow.delete(
                seeded.box, option: .unassignCards, database: database, announce: announced.record
            ) {
                checks += 1
                return false
            }
            #expect(deleted)
            #expect(announced.messages == ["Collection deleted"])
            #expect(checks == 0)
            #expect(try !holds(database, collection: seeded.box.id))
            #expect(try database.effectiveProtectionMode(ofCard: seeded.cardId) != nil)
        }
    }

    @Test func `A relock drops a pending Hidden collection only`() {
        let hidden = record(protectAll: true, mode: .hidden)
        let locked = record(protectAll: true, mode: .lockedVisible)
        #expect(CollectionDeleteFlow.pending(hidden, isSessionUnlocked: false) == nil)
        #expect(CollectionDeleteFlow.pending(hidden, isSessionUnlocked: true) == hidden)
        #expect(CollectionDeleteFlow.pending(locked, isSessionUnlocked: false) == locked)
        #expect(CollectionDeleteFlow.pending(nil, isSessionUnlocked: false) == nil)
    }

    @Test(arguments: [CollectionDeleteOption.deleteAll, .unassignCards])
    func `The open card closes only when the delete removed it`(option: CollectionDeleteOption) async throws {
        try await withCollection(.unprotected) { database, seeded in
            let route = CardsRoute.card(id: seeded.cardId)
            #expect(!CardsView.showsDeletedCard(route, database: database))
            _ = try await CollectionDeleteFlow.delete(seeded.box, option: option, database: database) { true }
            #expect(CardsView.showsDeletedCard(route, database: database) == (option == .deleteAll))
            #expect(!CardsView.showsDeletedCard(nil, database: database))
        }
    }
}
