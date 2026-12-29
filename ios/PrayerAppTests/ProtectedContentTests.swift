import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

private struct Seeded {
    var locked: Int64 = 0
    var hidden: Int64 = 0
    var card: Int64 = 0
    var lockedCard: Int64 = 0
    var prayer: Int64 = 0
    var lockedPrayer: Int64 = 0
}

@MainActor
private func withContent(_ body: (ProtectedContent, PrayerDatabase, Seeded) throws -> Void) throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("ProtectedContentTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let preferences = AppPreferences(
        defaults: UserDefaults(suiteName: "ProtectedContentTests-\(UUID().uuidString)")!)
    let cards = CardMutations(database: database, preferences: preferences)
    let prayers = PrayerStore(database: database)
    var seeded = Seeded()
    seeded.locked = try makeCollection("Content Locked", .lockedVisible, in: database)
    seeded.hidden = try makeCollection("Content Hidden", .hidden, in: database)
    seeded.card = try cards.create(CardDraft(title: "Open card"), now: .now).id
    // Protected by its collection alone.
    seeded.lockedCard = try cards.create(CardDraft(title: "Shut card", boxId: seeded.locked), now: .now).id
    seeded.prayer = try prayers.create(PrayerDraft(prayerCardId: seeded.card, title: "Open prayer"), now: .now)
    seeded.lockedPrayer = try prayers.create(
        PrayerDraft(prayerCardId: seeded.lockedCard, title: "Shut prayer"), now: .now)
    try body(ProtectedContent(database: database), database, seeded)
}

@MainActor
@Suite struct ProtectedContentTests {
    @Test func `Protected and missing cards and prayers are hidden`() throws {
        try withContent { content, _, seeded in
            #expect(!content.hidesCard(seeded.card))
            #expect(content.hidesCard(seeded.lockedCard))
            #expect(content.hidesCard(987_654))
            #expect(!content.hidesPrayer(seeded.prayer))
            #expect(content.hidesPrayer(seeded.lockedPrayer))
            #expect(content.hidesPrayer(987_654))
            #expect(!content.hidesAnyPrayer([seeded.prayer]))
            #expect(content.hidesAnyPrayer([seeded.prayer, seeded.lockedPrayer]))
        }
    }

    @Test func `A lock leaves an archived prayer open unless it is protected`() throws {
        try withContent { content, database, seeded in
            try database.dbQueue.write { db in
                try db.execute(
                    sql: "UPDATE PrayerCard SET BoxId = (SELECT Id FROM CardBox WHERE SystemKey = 'archived') WHERE Id = ?",
                    arguments: [seeded.card])
            }
            #expect(!content.hidesPrayer(seeded.prayer))
            try database.dbQueue.write { db in
                try db.execute(sql: "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = ?", arguments: [seeded.card])
            }
            #expect(content.hidesPrayer(seeded.prayer))
        }
    }

    @Test func `Only a Hidden or missing collection is hidden`() throws {
        try withContent { content, _, seeded in
            #expect(!content.hidesCollection(seeded.locked))
            #expect(content.hidesCollection(seeded.hidden))
            #expect(content.hidesCollection(987_654))
        }
    }

    @Test func `What can't be read is hidden`() throws {
        try withContent { content, database, seeded in
            try database.close()
            #expect(content.hidesCard(seeded.card))
            #expect(content.hidesPrayer(seeded.prayer))
            #expect(content.hidesAnyPrayer([seeded.prayer]))
            #expect(throws: (any Error).self) { try content.readHidesCard(seeded.card) }
            #expect(content.hidesCollection(seeded.locked))
        }
    }

    @Test func `Only the routes that show protected content are hidden`() throws {
        try withContent { content, _, seeded in
            #expect(content.hides(HomeRoute.card(id: seeded.lockedCard)))
            #expect(!content.hides(HomeRoute.overdue))
            #expect(content.hides(CardsRoute.prayer(id: seeded.lockedPrayer)))
            #expect(!content.hides(CardsRoute.card(id: seeded.card)))
            #expect(!content.hides(PrayersRoute.tagPrayers(id: 987_654)))
            #expect(!content.hides(TagsRoute.openedTag(id: 987_654)))
        }
    }
}
