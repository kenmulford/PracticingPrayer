import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

@MainActor
private final class Rebuilds {
    private(set) var count = 0

    func record() { count += 1 }
}

/// Cards as a collection lists them, the system card among them.
private func items(_ database: PrayerDatabase) throws -> [CardListItem] {
    try database.cardList(isSessionUnlocked: true).sections.flatMap(\.cards)
}

private func model(
    _ harness: ReminderHarness, _ ids: [Int64], rebuilds: Rebuilds, announced: RecordedAnnouncements
) throws -> MergeCardsModel {
    MergeCardsModel(
        database: harness.database, preferences: harness.preferences,
        cards: MergeCardsModel.cards(try items(harness.database), selectionOrder: ids),
        reconcile: rebuilds.record, announce: announced.record)
}

@MainActor
@Suite struct MergeCardsModelTests {
    // In the fixture, 2 is "Fixture Card 1", 3 is "Fixture Card 2" and 4 is the Quick Add card. A list shows the
    // favorite, 3, first.
    private static let listed: [Int64] = [3, 2, 4]

    private func name(afterSelecting steps: [[Int64]], in harness: ReminderHarness) throws -> String {
        var order: [Int64] = []
        for selected in steps {
            order = MergeCardsModel.selectionOrder(order, selected: Self.listed.filter(selected.contains))
        }
        return try model(harness, order, rebuilds: Rebuilds(), announced: RecordedAnnouncements()).name
    }

    @Test(arguments: [
        ([[2], [2, 3]], "Fixture Card 1"),
        ([[3], [2, 3]], "Fixture Card 2"),
        // The first one selected is deselected, so the earliest still selected gives the name.
        ([[2], [2, 3], [3]], "Fixture Card 2"),
        // Selected again, it joins at the end.
        ([[2], [2, 3], [3], [2, 3]], "Fixture Card 2"),
        // One gesture counts in list order.
        ([[2, 3]], "Fixture Card 2"),
        // The Quick Add card never gives its name.
        ([[4], [2, 4], [2, 3, 4]], "Fixture Card 1"),
    ])
    func `The name starts as the card selected first`(steps: [[Int64]], expected: String) async throws {
        try await withReminders { harness in
            let name = try name(afterSelecting: steps, in: harness)
            #expect(name == expected)
        }
    }

    @Test func `The order keeps what stays selected and adds the rest in list order`() {
        #expect(MergeCardsModel.selectionOrder([], selected: [3, 2]) == [3, 2])
        #expect(MergeCardsModel.selectionOrder([2], selected: [3, 2, 4]) == [2, 3, 4])
        #expect(MergeCardsModel.selectionOrder([2, 3, 4], selected: [3, 4]) == [3, 4])
        #expect(MergeCardsModel.selectionOrder([2, 3], selected: []) == [])
    }

    @Test func `The sheet leaves out the Quick Add card`() async throws {
        try await withReminders { harness in
            let model = try model(harness, [4, 2, 3], rebuilds: Rebuilds(), announced: RecordedAnnouncements())

            #expect(model.cards.map(\.id) == [2, 3])
        }
    }

    @Test func `A blank name can't merge`() async throws {
        try await withReminders { harness in
            let model = try model(harness, [2, 3], rebuilds: Rebuilds(), announced: RecordedAnnouncements())
            #expect(model.canMerge)

            model.name = " \n "
            #expect(!model.canMerge)
            #expect(model.merge() == nil)
            #expect(model.failure == nil)
            #expect(try items(harness.database).map(\.card.id).sorted() == [1, 2, 3, 4])
        }
    }

    @Test func `A merge writes the typed name, rebuilds once and announces it`() async throws {
        try await withReminders { harness in
            let rebuilds = Rebuilds()
            let announced = RecordedAnnouncements()
            let model = try model(harness, [2, 3], rebuilds: rebuilds, announced: announced)
            model.name = "Worship Team"

            let id = try #require(model.merge())

            #expect(try harness.card(id).title == "Worship Team")
            #expect(try items(harness.database).map(\.card.id).sorted() == [1, 4, id])
            #expect(rebuilds.count == 1)
            #expect(announced.messages == ["Merged 2 cards into Worship Team"])
        }
    }

    @Test func `A reminder still fires once after a merge`() async throws {
        try await withReminders { harness in
            var rebuilds: [Task<Void, Never>] = []
            let model = MergeCardsModel(
                database: harness.database, preferences: harness.preferences,
                cards: MergeCardsModel.cards(try items(harness.database), selectionOrder: [2, 3]),
                reconcile: { rebuilds.append(harness.services.reconcileReminders()) }, announce: { _ in })
            _ = try #require(model.merge())
            for task in rebuilds { await task.value }

            #expect(rebuilds.count == 1)
            #expect(harness.pendingBodies.count == 1)
        }
    }

    @Test func `A failed merge says so, keeps the name and rebuilds nothing`() async throws {
        try await withReminders { harness in
            let rebuilds = Rebuilds()
            let announced = RecordedAnnouncements()
            let model = try model(harness, [2, 3], rebuilds: rebuilds, announced: announced)
            model.name = "Worship Team"
            try CardMutations(database: harness.database, preferences: harness.preferences).delete(id: 3)

            #expect(model.merge() == nil)

            #expect(model.failure != nil)
            #expect(model.name == "Worship Team")
            #expect(try items(harness.database).map(\.card.id).sorted() == [1, 2, 4])
            #expect(rebuilds.count == 0)
            #expect(announced.messages.isEmpty)
        }
    }

    @Test func `The sheet names the protection a merge adds`() async throws {
        try await withReminders { harness in
            try await harness.database.dbQueue.write { db in
                try db.execute(sql: "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2")
            }
            let added = try model(harness, [2, 3], rebuilds: Rebuilds(), announced: RecordedAnnouncements())
            #expect(added.addedProtection == .lockedVisible)

            try await harness.database.dbQueue.write { db in
                try db.execute(sql: "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 3")
            }
            let kept = try model(harness, [2, 3], rebuilds: Rebuilds(), announced: RecordedAnnouncements())
            #expect(kept.addedProtection == nil)
        }
    }
}
