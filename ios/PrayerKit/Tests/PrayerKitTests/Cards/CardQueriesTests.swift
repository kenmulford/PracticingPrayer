import Foundation
import Testing
import GRDB
@testable import PrayerKit

private func repoRoot() -> URL {
    var url = URL(fileURLWithPath: #filePath)
    for _ in 0..<6 { url.deleteLastPathComponent() }
    return url
}

private func list(
    of file: String,
    sql: [String] = [],
    filter: CardListFilter = CardListFilter(),
    isSessionUnlocked: Bool = true
) throws -> CardList {
    let source = repoRoot().appendingPathComponent("contracts/db/\(file)")
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("pk_cardlist_\(UUID().uuidString).db").path
    try FileManager.default.copyItem(atPath: source.path, toPath: path)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: path + suffix)
        }
    }
    let database = try PrayerDatabase(path: path)
    defer { try? database.close() }
    try database.dbQueue.write { db in
        for statement in sql { try db.execute(sql: statement) }
    }
    return try database.cardList(filter: filter, isSessionUnlocked: isSessionUnlocked)
}

private func boxIds(_ list: CardList) -> [Int64] { list.sections.map(\.boxId) }

private func ids(_ list: CardList, box: Int64) -> [Int64] {
    list.sections.first { $0.boxId == box }?.cards.map(\.card.id) ?? []
}

private func newCard(_ id: Int, _ title: String, box: Int, favorite: Int = 0) -> String {
    "INSERT INTO PrayerCard (Id, Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, BoxId) "
        + "VALUES (\(id), '\(title)', 0, 0, 0, \(favorite), 638712864000000000, 638712864000000000, \(box))"
}

private func newBox(_ id: Int, _ name: String) -> String {
    "INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) "
        + "VALUES (\(id), '\(name)', 0, 1, 0, 0, 638712864000000000, 638712864000000000)"
}

private func newPrayer(_ id: Int, _ title: String, card: Int, answered: Int = 0) -> String {
    "INSERT INTO PrayerRequest (Id, PrayerCardId, Title, CanNotify, PrayerFrequency, IsAnswered, CreatedAt, UpdatedAt) "
        + "VALUES (\(id), \(card), '\(title)', 0, 0, \(answered), 638712864000000000, 638712864000000000)"
}

private func item(_ list: CardList, card: Int64) throws -> CardListItem {
    try #require(list.sections.flatMap(\.cards).first { $0.card.id == card })
}

private let tagInserts = [
    "INSERT INTO PrayerCardTag (Id, PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) VALUES (10, 0, 4, 638712864000000000, 6)",
    "INSERT INTO PrayerCardTag (Id, PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) VALUES (11, 0, 5, 638712864000000000, 7)",
]

@Test func defaultOrderOnLongUpgraded() throws {
    let result = try list(of: "long-upgraded.db")
    #expect(boxIds(result) == [0, 1, 2])
    #expect(ids(result, box: 0) == [3, 1, 2])
    #expect(result.sections[0].cards.map(\.activePrayerCount) == [1, 4, 1])
    #expect(ids(result, box: 1) == [4])
    #expect(ids(result, box: 2).isEmpty)
    #expect(result.totalMatchCount == 4)
}

@Test func userCollectionsSortByNameThenId() throws {
    let result = try list(of: "long-upgraded.db", sql: [newBox(10, "beta"), newBox(11, "Alpha"), newBox(12, "alpha")])
    #expect(boxIds(result) == [0, 11, 12, 10, 1, 2])
}

@Test func cardsSortFavoriteThenTitleThenId() throws {
    let result = try list(of: "long-upgraded.db", sql: [newCard(20, "same", box: 0), newCard(21, "Same", box: 0)])
    #expect(ids(result, box: 0) == [3, 1, 2, 20, 21])
}

@Test func emptyDatabaseKeepsUserAndArchivedSections() throws {
    let result = try list(of: "fresh-install.db", sql: ["DELETE FROM PrayerCard", newBox(10, "Mine")])
    #expect(boxIds(result) == [10, 2])
    #expect(result.sections.allSatisfy { $0.cards.isEmpty })
    #expect(result.totalMatchCount == 0)
}

@Test func searchIsTrimmedCaseInsensitiveSubstring() throws {
    let result = try list(of: "long-upgraded.db", filter: CardListFilter(searchText: "  fixture CARD "))
    #expect(boxIds(result) == [0, 1, 2])
    #expect(ids(result, box: 0) == [3, 2])
    #expect(result.totalMatchCount == 2)
}

@Test func tagFilterUsesUnansweredPrayerTagsOnly() throws {
    let both = try list(of: "long-upgraded.db", sql: tagInserts, filter: CardListFilter(tagIds: [4, 5]))
    #expect(ids(both, box: 0) == [3])
    #expect(both.totalMatchCount == 1)
    let answeredOnly = try list(of: "long-upgraded.db", sql: tagInserts, filter: CardListFilter(tagIds: [4]))
    #expect(answeredOnly.totalMatchCount == 0)
}

@Test func searchAndTagFilterBothMustMatch() throws {
    let result = try list(of: "long-upgraded.db", sql: tagInserts, filter: CardListFilter(searchText: "General", tagIds: [5]))
    #expect(result.totalMatchCount == 0)
}

@Test func noMatchReturnsEverySectionEmpty() throws {
    let result = try list(of: "long-upgraded.db", filter: CardListFilter(searchText: "zzz"))
    #expect(boxIds(result) == [0, 1, 2])
    #expect(result.sections.allSatisfy { $0.cards.isEmpty })
    #expect(result.totalMatchCount == 0)
}

@Test func whitespaceSearchAndEmptyTagsAreNoFilter() throws {
    let filtered = try list(of: "long-upgraded.db", filter: CardListFilter(searchText: "  \n", tagIds: []))
    #expect(filtered == (try list(of: "long-upgraded.db")))
}

@Test func orphanBoxIdCardIsOmitted() throws {
    let result = try list(of: "long-upgraded.db", sql: ["UPDATE PrayerCard SET BoxId = 99 WHERE Id = 2"])
    #expect(!result.sections.contains { $0.cards.contains { $0.card.id == 2 } })
    #expect(result.totalMatchCount == 3)
}

@Test func missingArchivedBoxOmitsArchivedSection() throws {
    let result = try list(of: "long-upgraded.db", sql: ["DELETE FROM CardBox WHERE Id = 2"])
    #expect(boxIds(result) == [0, 1])
}

@Test func readFailureThrows() throws {
    #expect(throws: (any Error).self) {
        try list(of: "long-upgraded.db", sql: ["DROP TABLE PrayerRequest"])
    }
}

@Test func `Previews the first two active prayers by title without regard to case, then id`() throws {
    let result = try list(of: "long-upgraded.db", sql: [
        newCard(20, "previewed", box: 0),
        newPrayer(100, "beta", card: 20),
        newPrayer(101, "alpha", card: 20),
        newPrayer(102, "Alpha", card: 20),
    ])
    let card = try item(result, card: 20)
    #expect(card.previewTitles == ["alpha", "Alpha"])
    #expect(card.activePrayerCount == 3)
    #expect(card.hasAnsweredPrayers == false)
}

@Test(arguments: [(["beta"], ["beta"]), (["beta", "alpha"], ["alpha", "beta"])])
func `A card with one or two active prayers previews them all`(titles: [String], preview: [String]) throws {
    let prayers = titles.enumerated().map { newPrayer(100 + $0.offset, $0.element, card: 20) }
    let result = try list(of: "long-upgraded.db", sql: [newCard(20, "previewed", box: 0)] + prayers)
    let card = try item(result, card: 20)
    #expect(card.previewTitles == preview)
    #expect(card.activePrayerCount == titles.count)
}

@Test func `Answered prayers are neither counted nor previewed`() throws {
    let result = try list(of: "long-upgraded.db", sql: [
        newCard(20, "mixed", box: 0),
        newPrayer(100, "aardvark", card: 20, answered: 1),
        newPrayer(101, "beta", card: 20),
    ])
    let card = try item(result, card: 20)
    #expect(card.previewTitles == ["beta"])
    #expect(card.activePrayerCount == 1)
    #expect(card.hasAnsweredPrayers == true)
}

@Test func `No prayers and all answered differ only in the answered state`() throws {
    let result = try list(of: "long-upgraded.db", sql: [
        newCard(20, "empty", box: 0),
        newCard(21, "answered", box: 0),
        newPrayer(100, "alpha", card: 21, answered: 1),
        newPrayer(101, "beta", card: 21, answered: 1),
    ])
    let empty = try item(result, card: 20)
    #expect(empty.activePrayerCount == 0)
    #expect(empty.previewTitles.isEmpty)
    #expect(empty.hasAnsweredPrayers == false)
    let answered = try item(result, card: 21)
    #expect(answered.activePrayerCount == 0)
    #expect(answered.previewTitles.isEmpty)
    #expect(answered.hasAnsweredPrayers == true)
}

@Test func `A masked card carries no previews, count or answered state until unlocked`() throws {
    let sql = [
        newCard(20, "secret", box: 0),
        "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 20",
        newPrayer(100, "alpha", card: 20, answered: 1),
        newPrayer(101, "beta", card: 20),
    ]
    let locked = try item(try list(of: "long-upgraded.db", sql: sql, isSessionUnlocked: false), card: 20)
    #expect(locked.isMasked)
    #expect(locked.card.title == ProtectionPolicy.maskedTitle)
    #expect(locked.previewTitles.isEmpty)
    #expect(locked.activePrayerCount == nil)
    #expect(locked.hasAnsweredPrayers == nil)
    let unlocked = try item(try list(of: "long-upgraded.db", sql: sql), card: 20)
    #expect(!unlocked.isMasked)
    #expect(unlocked.previewTitles == ["beta"])
    #expect(unlocked.activePrayerCount == 1)
    #expect(unlocked.hasAnsweredPrayers == true)
}

@Test func `A protected card is read under its real name and a missing card is nil`() throws {
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("pk_storedcard_\(UUID().uuidString).db").path
    try FileManager.default.copyItem(atPath: repoRoot().appendingPathComponent("contracts/db/fresh-install.db").path,
                                     toPath: path)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: path + suffix)
        }
    }
    let database = try PrayerDatabase(path: path)
    defer { try? database.close() }
    try database.dbQueue.write { db in
        try db.execute(sql: newCard(20, "secret", box: 0))
        try db.execute(sql: "UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 20")
    }
    #expect(try database.storedCard(id: 20)?.title == "secret")
    #expect(try database.storedCard(id: 999) == nil)
}

@Test func effectiveProtectionModeFollowsCardThenCollection() throws {
    let source = repoRoot().appendingPathComponent("contracts/db/fresh-install.db")
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("pk_protection_\(UUID().uuidString).db").path
    try FileManager.default.copyItem(atPath: source.path, toPath: path)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: path + suffix)
        }
    }
    let database = try PrayerDatabase(path: path)
    defer { try? database.close() }
    try database.dbQueue.write { db in
        try db.execute(sql: newBox(10, "Locked").replacingOccurrences(of: "0, 0, 638712864000000000, 638712864000000000)", with: "1, 1, 638712864000000000, 638712864000000000)"))
        try db.execute(sql: newCard(20, "inBox", box: 10))
        try db.execute(sql: newCard(21, "loose", box: 0))
    }
    #expect(try database.effectiveProtectionMode(ofCard: 20) == .lockedVisible)
    #expect(try database.effectiveProtectionMode(ofCard: 21) == .unprotected)
    #expect(try database.effectiveProtectionMode(ofCard: 999) == nil)
}
