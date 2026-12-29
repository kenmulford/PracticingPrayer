import Foundation
import GRDB
import Testing
@testable import PrayerKit

private func repoRoot() -> URL {
    var url = URL(fileURLWithPath: #filePath)
    for _ in 0..<6 { url.deleteLastPathComponent() }
    return url
}

private func tempCopy(of source: URL) throws -> String {
    let dest = FileManager.default.temporaryDirectory
        .appendingPathComponent("pk_quickadd_\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: source, to: dest)
    return dest.path
}

private func removeTemp(_ path: String) {
    for suffix in ["", "-journal", "-wal", "-shm"] {
        try? FileManager.default.removeItem(atPath: path + suffix)
    }
}

private func withCopy<T>(_ file: String, _ body: (PrayerDatabase) throws -> T) throws -> T {
    let path = try tempCopy(of: repoRoot().appendingPathComponent("contracts/db/\(file)"))
    defer { removeTemp(path) }
    let database = try PrayerDatabase(path: path)
    defer { try? database.close() }
    return try body(database)
}

private func count(_ database: PrayerDatabase, _ table: String, where clause: String = "1") throws -> Int {
    try database.dbQueue.read { try Int.fetchOne($0, sql: "SELECT COUNT(*) FROM \(table) WHERE \(clause)") ?? 0 }
}

private func record(_ database: PrayerDatabase, _ id: Int64) throws -> PrayerCardRecord? {
    try database.dbQueue.read { try PrayerCardRecord.fetchOne($0, key: id) }
}

private func execute(_ database: PrayerDatabase, _ sql: String, _ arguments: StatementArguments = []) throws {
    try database.dbQueue.write { try $0.execute(sql: sql, arguments: arguments) }
}

private func failPrayerInserts(titled title: String, in database: PrayerDatabase) throws {
    try execute(database, """
        CREATE TRIGGER boom BEFORE INSERT ON PrayerRequest WHEN NEW.Title = '\(title)'
        BEGIN SELECT RAISE(ABORT, 'boom'); END
        """)
}

// long-upgraded.db holds one card with the quick_add key, as Id 4 in the system collection.
private func removeSystemCard(_ database: PrayerDatabase) throws {
    try execute(database, "DELETE FROM PrayerCard WHERE SystemKey = 'quick_add'")
}

@Suite struct QuickAddSaverTests {
    let now = Date(timeIntervalSince1970: 1_800_000_000)

    @Test func newCardSavesCardAndTitledPrayers() throws {
        try withCopy("long-upgraded.db") { database in
            let request = QuickAddRequest(
                target: .newCard(title: " Family ", boxId: 0),
                prayers: [
                    QuickAddPrayer(title: "A", details: " note "),
                    QuickAddPrayer(title: "  "),
                    QuickAddPrayer(title: "B", details: "   "),
                ])
            let result = try QuickAddSaver(database: database).save(request, now: now)
            #expect(result.savedCount == 2)
            try #expect(count(database, "PrayerCard") == 5)
            try #expect(count(database, "PrayerRequest") == 9)
            let card = try #require(try record(database, result.cardId))
            #expect(card.title == "Family")
            #expect(card.isSystem == false)
            #expect(card.systemKey == nil)
            let details = try database.dbQueue.read {
                try String?.fetchAll(
                    $0, sql: "SELECT Details FROM PrayerRequest WHERE PrayerCardId = ? ORDER BY Id",
                    arguments: [result.cardId])
            }
            #expect(details == ["note", nil])
        }
    }

    @Test func existingCardSavesPrayers() throws {
        try withCopy("long-upgraded.db") { database in
            let request = QuickAddRequest(target: .existingCard(id: 1), prayers: [QuickAddPrayer(title: "One")])
            let result = try QuickAddSaver(database: database).save(request, now: now)
            #expect(result.cardId == 1)
            try #expect(count(database, "PrayerCard") == 4)
            try #expect(count(database, "PrayerRequest") == 8)
        }
    }

    @Test func prayerInsertFailureLeavesNoCard() throws {
        try withCopy("long-upgraded.db") { database in
            try failPrayerInserts(titled: "Boom", in: database)
            let request = QuickAddRequest(
                target: .newCard(title: "Family", boxId: 0),
                prayers: [QuickAddPrayer(title: "A"), QuickAddPrayer(title: "Boom")])
            #expect(throws: (any Error).self) { try QuickAddSaver(database: database).save(request, now: now) }
            try #expect(count(database, "PrayerCard") == 4)
            try #expect(count(database, "PrayerRequest") == 7)
        }
    }

    @Test func blankCardTitleThrows() throws {
        try withCopy("long-upgraded.db") { database in
            let request = QuickAddRequest(
                target: .newCard(title: "  ", boxId: 0), prayers: [QuickAddPrayer(title: "A")])
            #expect(throws: CardMutationError.emptyTitle) {
                try QuickAddSaver(database: database).save(request, now: now)
            }
            try #expect(count(database, "PrayerRequest") == 7)
        }
    }

    @Test func missingBoxThrows() throws {
        try withCopy("long-upgraded.db") { database in
            let request = QuickAddRequest(
                target: .newCard(title: "X", boxId: 999), prayers: [QuickAddPrayer(title: "A")])
            #expect(throws: CardMutationError.boxNotFound(999)) {
                try QuickAddSaver(database: database).save(request, now: now)
            }
            try #expect(count(database, "PrayerCard") == 4)
        }
    }

    @Test func missingCardThrows() throws {
        try withCopy("long-upgraded.db") { database in
            let request = QuickAddRequest(
                target: .existingCard(id: 999), prayers: [QuickAddPrayer(title: "A")])
            #expect(throws: PrayerStoreError.cardNotFound(999)) {
                try QuickAddSaver(database: database).save(request, now: now)
            }
        }
    }

    @Test func noTitledPrayerThrows() throws {
        try withCopy("long-upgraded.db") { database in
            let request = QuickAddRequest(
                target: .newCard(title: "X", boxId: 0), prayers: [QuickAddPrayer(title: " ")])
            #expect(throws: PrayerStoreError.emptyTitle) {
                try QuickAddSaver(database: database).save(request, now: now)
            }
            try #expect(count(database, "PrayerCard") == 4)
            try #expect(count(database, "PrayerRequest") == 7)
        }
    }

    @Test func savedPrayersAreNotImported() throws {
        try withCopy("long-upgraded.db") { database in
            let request = QuickAddRequest(
                target: .newCard(title: "X", boxId: 0), prayers: [QuickAddPrayer(title: "A")])
            let result = try QuickAddSaver(database: database).save(request, now: now)
            #expect(
                try count(database, "PrayerRequest", where: "PrayerCardId = \(result.cardId) AND IsImported = 0") == 1)
            try #expect(count(database, "PrayerCard", where: "Id = \(result.cardId) AND IsImported = 0") == 1)
        }
    }

    @Test func `The system card is found by its key, not its title`() throws {
        try withCopy("long-upgraded.db") { database in
            try execute(database, "UPDATE PrayerCard SET Title = 'Renamed' WHERE Id = 4")
            let result = try QuickAddSaver(database: database).saveToSystemCard(
                [QuickAddPrayer(title: " A ", details: " note "), QuickAddPrayer(title: "  ")], now: now)
            #expect(result.cardId == 4)
            #expect(result.savedCount == 1)
            try #expect(count(database, "PrayerCard") == 4)
            try #expect(
                count(database, "PrayerRequest", where: "PrayerCardId = 4 AND Title = 'A' AND Details = 'note'") == 1)
        }
    }

    @Test func `The lowest Id wins among system cards`() throws {
        try withCopy("long-upgraded.db") { database in
            try execute(database, "UPDATE PrayerCard SET SystemKey = 'quick_add' WHERE Id = 2")
            let saver = QuickAddSaver(database: database)
            #expect(try saver.systemCard()?.card.id == 2)
            #expect(try saver.saveToSystemCard([QuickAddPrayer(title: "A")], now: now).cardId == 2)
        }
    }

    @Test func `A person's own Quick Add card is never used`() throws {
        try withCopy("long-upgraded.db") { database in
            try execute(database, "UPDATE PrayerCard SET SystemKey = NULL, IsSystem = 0 WHERE Id = 4")
            let own = try #require(try record(database, 4))
            let saver = QuickAddSaver(database: database)
            #expect(try saver.systemCard() == nil)
            let result = try saver.saveToSystemCard([QuickAddPrayer(title: "A")], now: now)
            #expect(result.cardId != 4)
            #expect(try record(database, 4) == own)
            try #expect(count(database, "PrayerRequest", where: "PrayerCardId = 4") == 0)
        }
    }

    @Test func `Launch upkeep leaves a person's own Quick Add card alone once the system card exists`() throws {
        try withCopy("long-upgraded.db") { database in
            try removeSystemCard(database)
            let saver = QuickAddSaver(database: database)
            let ownId = try saver.save(
                QuickAddRequest(target: .newCard(title: "Quick Add", boxId: 0), prayers: [QuickAddPrayer(title: "A")]),
                now: now
            ).cardId
            let first = try saver.saveToSystemCard([QuickAddPrayer(title: "B")], now: now)
            let own = try #require(try record(database, ownId))
            try SchemaUpkeep.run(on: database, now: now)
            #expect(try record(database, ownId) == own)
            #expect(try saver.systemCard()?.card.id == first.cardId)
            #expect(try saver.saveToSystemCard([QuickAddPrayer(title: "C")], now: now).cardId == first.cardId)
        }
    }

    @Test func `A missing system card is created`() throws {
        try withCopy("long-upgraded.db") { database in
            try removeSystemCard(database)
            let result = try QuickAddSaver(database: database)
                .saveToSystemCard([QuickAddPrayer(title: "A")], now: now)
            let expected = PrayerCardRecord(
                id: result.cardId, title: "Quick Add", canNotify: false, prayerFrequency: .weekly,
                isAnswered: false, isFavorite: false, isSystem: true, isImported: false,
                protectionMode: .unprotected, boxId: 1, preArchiveBoxId: nil, systemKey: "quick_add",
                createdAtTicks: now.ticks, updatedAtTicks: now.ticks)
            #expect(try record(database, result.cardId) == expected)
            try #expect(count(database, "PrayerRequest", where: "PrayerCardId = \(result.cardId)") == 1)
        }
    }

    @Test func `A created system card has no collection without a System box`() throws {
        try withCopy("long-upgraded.db") { database in
            try removeSystemCard(database)
            try execute(database, "DELETE FROM CardBox WHERE SystemKey = 'system'")
            let result = try QuickAddSaver(database: database)
                .saveToSystemCard([QuickAddPrayer(title: "A")], now: now)
            #expect(try record(database, result.cardId)?.boxId == 0)
        }
    }

    @Test func `Two saves create one system card`() throws {
        try withCopy("long-upgraded.db") { database in
            try removeSystemCard(database)
            let saver = QuickAddSaver(database: database)
            let first = try saver.saveToSystemCard([QuickAddPrayer(title: "A")], now: now)
            let second = try saver.saveToSystemCard([QuickAddPrayer(title: "B")], now: now)
            #expect(first.cardId == second.cardId)
            try #expect(count(database, "PrayerCard", where: "SystemKey = 'quick_add'") == 1)
            try #expect(count(database, "PrayerRequest", where: "PrayerCardId = \(first.cardId)") == 2)
        }
    }

    @Test func `A failed save leaves no system card`() throws {
        try withCopy("long-upgraded.db") { database in
            try removeSystemCard(database)
            try failPrayerInserts(titled: "Boom", in: database)
            #expect(throws: (any Error).self) {
                try QuickAddSaver(database: database).saveToSystemCard(
                    [QuickAddPrayer(title: "A"), QuickAddPrayer(title: "Boom")], now: now)
            }
            try #expect(count(database, "PrayerCard") == 3)
            try #expect(count(database, "PrayerRequest") == 7)
        }
    }

    @Test func `A blank save creates no system card`() throws {
        try withCopy("long-upgraded.db") { database in
            try removeSystemCard(database)
            #expect(throws: PrayerStoreError.emptyTitle) {
                try QuickAddSaver(database: database).saveToSystemCard([QuickAddPrayer(title: " ")], now: now)
            }
            try #expect(count(database, "PrayerCard") == 3)
            try #expect(count(database, "PrayerRequest") == 7)
        }
    }

    @Test func `Reading a missing system card writes nothing`() throws {
        try withCopy("long-upgraded.db") { database in
            try removeSystemCard(database)
            #expect(try QuickAddSaver(database: database).systemCard() == nil)
            try #expect(count(database, "PrayerCard") == 3)
        }
    }

    @Test func `The read returns the stored system card`() throws {
        try withCopy("long-upgraded.db") { database in
            let stored = try #require(try record(database, 4))
            let found = try #require(try QuickAddSaver(database: database).systemCard())
            #expect(found.card == stored)
            #expect(ProtectionPolicy.effectiveMode(of: found.card, box: found.box) == .unprotected)
            #expect(try record(database, 4) == stored)
        }
    }

    @Test(arguments: [CardProtectionMode.lockedVisible, .hidden], [false, true])
    func `A protected system card is read and saved to`(mode: CardProtectionMode, fromCollection: Bool) throws {
        try withCopy("long-upgraded.db") { database in
            if fromCollection {
                try execute(database, """
                    INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode,
                        CreatedAt, UpdatedAt)
                    VALUES (50, 'Private', 0, 1, 1, ?, 0, 0)
                    """, [mode.rawValue])
                try execute(database, "UPDATE PrayerCard SET BoxId = 50 WHERE Id = 4")
            } else {
                try execute(database, "UPDATE PrayerCard SET ProtectionMode = ? WHERE Id = 4", [mode.rawValue])
            }
            let saver = QuickAddSaver(database: database)
            let found = try #require(try saver.systemCard())
            #expect(ProtectionPolicy.effectiveMode(of: found.card, box: found.box) == mode)
            #expect(try saver.saveToSystemCard([QuickAddPrayer(title: "A")], now: now).cardId == 4)
            try #expect(count(database, "PrayerRequest", where: "PrayerCardId = 4") == 1)
        }
    }
}
