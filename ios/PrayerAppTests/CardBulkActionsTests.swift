import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withActions(_ body: (CardBulkActions, PrayerDatabase) async throws -> Void) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("CardBulkActionsTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardBulkActionsTests-\(UUID().uuidString)")!)
    preferences.archivedFolderId = 2
    try await body(CardBulkActions(database: database, preferences: preferences), database)
}

@MainActor
private func boxId(of cardId: Int64, in database: PrayerDatabase) throws -> Int64? {
    let list = try database.cardList(isSessionUnlocked: false)
    return list.sections.lazy.flatMap(\.cards).first { $0.card.id == cardId }?.card.boxId
}

@MainActor
@Suite struct CardBulkActionsTests {
    @Test func moveMovesEverySelectedCard() async throws {
        try await withActions { actions, _ in
            let result = actions.move([2, 4], toBox: 0, reconcile: {})
            #expect(result.succeeded == [2, 4])
            #expect(result.errorMessage == nil)
        }
    }

    @Test func archiveMovesCardsToArchived() async throws {
        try await withActions { actions, database in
            let result = actions.archive([2, 3], reconcile: {})
            #expect(result.succeeded == [2, 3])
            let boxes = try [2, 3].map { try boxId(of: Int64($0), in: database) }
            #expect(boxes == [2, 2])
        }
    }

    @Test func deleteStopsAtFirstFailure() async throws {
        try await withActions { actions, database in
            let result = actions.delete([2, 999])
            #expect(result.succeeded == [2])
            #expect(result.errorMessage != nil)
            let remaining = try database.cardList(isSessionUnlocked: false).sections.flatMap(\.cards).map(\.card.id)
            #expect(remaining.contains(3))
            #expect(!remaining.contains(2))
        }
    }

    private func actions(in harness: ReminderHarness) -> CardBulkActions {
        CardBulkActions(database: harness.database, preferences: harness.preferences)
    }

    @Test func `A Select Move To or Archive rebuilds the reminders once`() async throws {
        try await withReminders { harness in
            let locked = try makeCollection("Bulk Reminder", .lockedVisible, in: harness.database)

            let moves = try await harness.rebuilds { reconcile in
                _ = actions(in: harness).move([2, 3], toBox: locked, reconcile: reconcile)
            }
            #expect(moves == 1)
            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])

            let archives = try await harness.rebuilds { reconcile in
                _ = actions(in: harness).archive([2, 3], ownerVerified: true, reconcile: reconcile)
            }
            #expect(archives == 1)
            #expect(harness.pendingBodies == ["Fixture Prayer 1"])
        }
    }

    @Test func `A Select change that stops part way rebuilds once, and only when a card changed`() async throws {
        try await withReminders { harness in
            let bulk = actions(in: harness)

            let moved = try await harness.rebuilds { _ = bulk.move([2, 999], toBox: 0, reconcile: $0) }
            let archived = try await harness.rebuilds { _ = bulk.archive([3, 999], reconcile: $0) }
            let untouched = try await harness.rebuilds { reconcile in
                _ = bulk.move([999], toBox: 0, reconcile: reconcile)
                _ = bulk.archive([999], reconcile: reconcile)
            }

            #expect(moved == 1)
            #expect(archived == 1)
            #expect(untouched == 0)
        }
    }

    @Test func `One card that would be lowered asks for the whole selection`() async throws {
        try await withActions { actions, database in
            let locked = try makeCollection("Bulk Locked", .lockedVisible, in: database)
            #expect(!actions.moveRequiresOwnerVerification([2, 3], toBox: locked))
            _ = actions.move([2], toBox: locked, reconcile: {})

            #expect(actions.moveRequiresOwnerVerification([2, 3], toBox: 0))
            #expect(actions.archiveRequiresOwnerVerification([2, 3]))
            #expect(!actions.moveRequiresOwnerVerification([3], toBox: 0))
            #expect(!actions.archiveRequiresOwnerVerification([3]))
            #expect(!actions.archiveRequiresOwnerVerification([]))

            for unverified in [actions.move([2, 3], toBox: 0, reconcile: {}), actions.archive([2, 3], reconcile: {})] {
                #expect(unverified.succeeded.isEmpty)
                #expect(unverified.errorMessage != nil)
            }
            #expect(try boxId(of: 2, in: database) == locked)

            #expect(actions.move([2, 3], toBox: 0, ownerVerified: true, reconcile: {}).succeeded == [2, 3])
            _ = actions.move([2], toBox: locked, reconcile: {})
            #expect(actions.archive([2, 3], ownerVerified: true, reconcile: {}).succeeded == [2, 3])
        }
    }
}
