import Foundation
import GRDB
import Testing
@testable import PrayerKit

private func repoRoot() -> URL {
    var url = URL(fileURLWithPath: #filePath)
    for _ in 0..<5 { url.deleteLastPathComponent() }
    return url
}

private func tempCopy(of file: String) throws -> String {
    let source = repoRoot().appendingPathComponent("contracts/db/\(file)")
    let dest = FileManager.default.temporaryDirectory
        .appendingPathComponent("pk_cardmutations_\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: source, to: dest)
    return dest.path
}

private func removeTemp(_ path: String) {
    for suffix in ["", "-journal", "-wal", "-shm"] {
        try? FileManager.default.removeItem(atPath: path + suffix)
    }
}

private func withCopy<T>(
    _ file: String, archivedFolderId: Int = 2, _ body: (PrayerDatabase, CardMutations) throws -> T
) throws -> T {
    let path = try tempCopy(of: file)
    defer { removeTemp(path) }
    let database = try PrayerDatabase(path: path)
    defer { try? database.close() }
    let suite = "pk_cardmutations_\(UUID().uuidString)"
    let defaults = UserDefaults(suiteName: suite)!
    defer { defaults.removePersistentDomain(forName: suite) }
    let preferences = AppPreferences(defaults: defaults)
    preferences.archivedFolderId = archivedFolderId
    return try body(database, CardMutations(database: database, preferences: preferences))
}

private func card(_ database: PrayerDatabase, _ id: Int64) throws -> PrayerCardRecord {
    try #require(database.dbQueue.read { try PrayerCardRecord.fetchOne($0, key: id) })
}

private func count(_ database: PrayerDatabase, _ table: String, where clause: String = "1") throws -> Int {
    try database.dbQueue.read { try Int.fetchOne($0, sql: "SELECT COUNT(*) FROM \(table) WHERE \(clause)") ?? 0 }
}

private func run(_ database: PrayerDatabase, _ sql: String) throws {
    try database.dbQueue.write { try $0.execute(sql: sql) }
}

private struct Contents: Equatable {
    var cards: [PrayerCardRecord]
    var prayers: [PrayerRequestRecord]
    var tags: [PrayerCardTagRecord]
    var history: [PrayerInteractionRecord]
}

private func contents(_ database: PrayerDatabase) throws -> Contents {
    try database.dbQueue.read { db in
        try Contents(
            cards: PrayerCardRecord.fetchAll(db, sql: "SELECT * FROM PrayerCard ORDER BY Id"),
            prayers: PrayerRequestRecord.fetchAll(db, sql: "SELECT * FROM PrayerRequest ORDER BY Id"),
            tags: PrayerCardTagRecord.fetchAll(db, sql: "SELECT * FROM PrayerCardTag ORDER BY Id"),
            history: PrayerInteractionRecord.fetchAll(db, sql: "SELECT * FROM PrayerInteraction ORDER BY Id"))
    }
}

private func addEmptyCard(
    _ mutations: CardMutations, _ title: String = "Empty", boxId: Int64 = 0,
    mode: CardProtectionMode = .unprotected
) throws -> Int64 {
    try mutations.create(
        CardDraft(title: title, boxId: boxId, protectionMode: mode),
        now: Date(timeIntervalSince1970: 1_700_000_000)
    ).id
}

private func effectiveMode(_ database: PrayerDatabase, _ id: Int64) throws -> CardProtectionMode? {
    try database.effectiveProtectionMode(ofCard: id)
}

private func addBox(
    _ database: PrayerDatabase, _ id: Int64, protecting mode: CardProtectionMode = .unprotected
) throws {
    let ticks = Date(timeIntervalSince1970: 1_700_000_000).ticks
    let protectsAll = mode != .unprotected
    try run(
        database,
        "INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) VALUES (\(id), 'Box\(id)', 0, 1, \(protectsAll), \(mode.rawValue), \(ticks), \(ticks))"
    )
}

// SQL, because no store call protects the Archived collection.
private func protectArchived(_ database: PrayerDatabase, _ mode: CardProtectionMode) throws {
    try run(database, "UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = \(mode.rawValue) WHERE Id = 2")
}

@Suite struct CardMutationsTests {
    let now = Date(timeIntervalSince1970: 1_800_000_000)

    @Test func createPersistsValuesAndReturnsId() throws {
        try withCopy("fresh-install.db") { database, mutations in
            try addBox(database, 10)
            for (index, mode) in CardProtectionMode.allCases.enumerated() {
                let created = try mutations.create(
                    CardDraft(title: "T\(index)", boxId: 10, protectionMode: mode, isImported: index == 1), now: now)
                #expect(created.id != 0)
                let fetched = try card(database, created.id)
                #expect(fetched == created)
                #expect(fetched.title == "T\(index)")
                #expect(fetched.boxId == 10)
                #expect(fetched.protectionMode == mode)
                #expect(fetched.isImported == (index == 1))
                #expect(fetched.prayerFrequency == .weekly)
                #expect(!fetched.isFavorite)
                #expect(!fetched.isAnswered)
                #expect(fetched.createdAtTicks == now.ticks)
            }
        }
    }

    @Test func editChangesOnlyTitleBoxAndMode() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10)
            let before = try card(database, 2)
            let later = now.addingTimeInterval(60)
            try mutations.update(
                id: 2, with: CardDraft(title: "Renamed", boxId: 10, protectionMode: .hidden, isImported: true),
                now: later, ownerVerified: false)
            var expected = before
            expected.title = "Renamed"
            expected.boxId = 10
            expected.protectionMode = .hidden
            expected.updatedAtTicks = later.ticks
            #expect(try card(database, 2) == expected)
        }
    }

    @Test func loweringProtectionNeedsOwnerVerification() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try run(database, "UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 2")
            let before = try card(database, 2)
            #expect(throws: ProtectionError.ownerVerificationRequired) {
                try mutations.update(
                    id: 2, with: CardDraft(title: "Open", protectionMode: .unprotected), now: now, ownerVerified: false)
            }
            #expect(try card(database, 2) == before)
            try mutations.update(
                id: 2, with: CardDraft(title: "Open", protectionMode: .unprotected), now: now, ownerVerified: true)
            #expect(try card(database, 2).protectionMode == .unprotected)
        }
    }

    @Test func favoriteAndUnfavoritePersist() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try mutations.setFavorite(id: 2, true, now: now)
            #expect(try card(database, 2).isFavorite)
            try mutations.setFavorite(id: 2, false, now: now)
            #expect(try !card(database, 2).isFavorite)
        }
    }

    @Test func moveSetsBoxIdAndZeroMakesLoose() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10)
            try mutations.move(id: 2, toBox: 10, now: now, ownerVerified: false)
            #expect(try card(database, 2).boxId == 10)
            try mutations.move(id: 2, toBox: 0, now: now, ownerVerified: false)
            #expect(try card(database, 2).boxId == 0)
        }
    }

    @Test func archiveStashesBoxAndUnarchiveRestores() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10)
            try mutations.move(id: 2, toBox: 10, now: now, ownerVerified: false)
            try mutations.archive(id: 2, now: now, ownerVerified: false)
            var record = try card(database, 2)
            #expect(record.boxId == 2)
            #expect(record.preArchiveBoxId == 10)
            try mutations.unarchive(id: 2, now: now, ownerVerified: false)
            record = try card(database, 2)
            #expect(record.boxId == 10)
            #expect(record.preArchiveBoxId == nil)
        }
    }

    @Test func deleteRemovesCardPrayersInteractionsAndTagRows() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try run(
                database,
                "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) SELECT 0, Id, 5, CreatedAt FROM PrayerTag LIMIT 1"
            )
            #expect(try count(database, "PrayerCardTag", where: "PrayerRequestId = 5") == 1)
            try mutations.delete(id: 2)
            #expect(try count(database, "PrayerCard", where: "Id = 2") == 0)
            #expect(try count(database, "PrayerRequest", where: "PrayerCardId = 2") == 0)
            #expect(try count(database, "PrayerRequest", where: "Id IN (5, 6)") == 0)
            #expect(try count(database, "PrayerInteraction", where: "PrayerId IN (5, 6)") == 0)
            #expect(try count(database, "PrayerCardTag", where: "PrayerRequestId IN (5, 6)") == 0)
            #expect(try count(database, "PrayerCard", where: "Id IN (1, 3, 4)") == 3)
            #expect(try count(database, "PrayerRequest", where: "Id IN (1, 2, 3, 4, 7)") == 5)
            #expect(try count(database, "PrayerInteraction", where: "PrayerId = 7") == 1)
        }
    }

    @Test func emptyTitleThrowsAndWritesNothing() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            let cards = try count(database, "PrayerCard")
            let before = try card(database, 2)
            for title in ["", "  \n"] {
                #expect(throws: CardMutationError.emptyTitle) {
                    try mutations.create(CardDraft(title: title), now: now)
                }
                #expect(throws: CardMutationError.emptyTitle) {
                    try mutations.update(id: 2, with: CardDraft(title: title), now: now, ownerVerified: false)
                }
            }
            #expect(try count(database, "PrayerCard") == cards)
            #expect(try card(database, 2) == before)
        }
    }

    @Test func unarchiveFallsBackToLoose() throws {
        for stash in ["NULL", "0", "99"] {
            try withCopy("long-upgraded.db") { database, mutations in
                try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = \(stash) WHERE Id = 2")
                try mutations.unarchive(id: 2, now: now, ownerVerified: false)
                let record = try card(database, 2)
                #expect(record.boxId == 0)
                #expect(record.preArchiveBoxId == nil)
            }
        }
    }

    @Test func systemCardRejectsArchiveUnarchiveDelete() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            let before = try card(database, 4)
            #expect(throws: CardMutationError.systemCard(4)) {
                try mutations.archive(id: 4, now: now, ownerVerified: false)
            }
            #expect(throws: CardMutationError.systemCard(4)) {
                try mutations.unarchive(id: 4, now: now, ownerVerified: false)
            }
            #expect(throws: CardMutationError.systemCard(4)) { try mutations.delete(id: 4) }
            #expect(try card(database, 4) == before)
        }
    }

    @Test func moveToMissingBoxThrows() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            let cards = try count(database, "PrayerCard")
            let before = try card(database, 2)
            #expect(throws: CardMutationError.boxNotFound(99)) {
                try mutations.move(id: 2, toBox: 99, now: now, ownerVerified: false)
            }
            #expect(throws: CardMutationError.boxNotFound(99)) {
                try mutations.create(CardDraft(title: "X", boxId: 99), now: now)
            }
            #expect(throws: CardMutationError.boxNotFound(99)) {
                try mutations.update(id: 2, with: CardDraft(title: "X", boxId: 99), now: now, ownerVerified: false)
            }
            #expect(try count(database, "PrayerCard") == cards)
            #expect(try card(database, 2) == before)
        }
    }

    @Test func archiveWithUnsetFolderThrows() throws {
        try withCopy("long-upgraded.db", archivedFolderId: 0) { database, mutations in
            let before = try card(database, 2)
            #expect(throws: CardMutationError.archivedFolderUnset) {
                try mutations.archive(id: 2, now: now, ownerVerified: false)
            }
            #expect(try card(database, 2) == before)
        }
    }

    @Test func archiveTwiceAndUnarchiveLooseAreNoOps() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            let loose = try card(database, 3)
            try mutations.unarchive(id: 3, now: now, ownerVerified: false)
            #expect(try card(database, 3) == loose)
            try mutations.archive(id: 2, now: now, ownerVerified: false)
            let archived = try card(database, 2)
            try mutations.archive(id: 2, now: now.addingTimeInterval(60), ownerVerified: false)
            #expect(try card(database, 2) == archived)
        }
    }

    @Test func missingCardThrowsNotFound() throws {
        try withCopy("long-upgraded.db") { _, mutations in
            let error = CardMutationError.cardNotFound(999)
            #expect(throws: error) { try mutations.update(id: 999, with: CardDraft(title: "X"), now: now, ownerVerified: false) }
            #expect(throws: error) { try mutations.setFavorite(id: 999, true, now: now) }
            #expect(throws: error) { try mutations.move(id: 999, toBox: 0, now: now, ownerVerified: false) }
            #expect(throws: error) { try mutations.archive(id: 999, now: now, ownerVerified: false) }
            #expect(throws: error) { try mutations.unarchive(id: 999, now: now, ownerVerified: false) }
            #expect(throws: error) { try mutations.delete(id: 999) }
        }
    }

    @Test func failedDeleteRollsBack() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try run(
                database,
                "CREATE TRIGGER pk_fail BEFORE DELETE ON PrayerRequest WHEN OLD.Id = 6 BEGIN SELECT RAISE(ABORT, 'fail'); END"
            )
            #expect(throws: DatabaseError.self) { try mutations.delete(id: 2) }
            #expect(try count(database, "PrayerCard", where: "Id = 2") == 1)
            #expect(try count(database, "PrayerRequest", where: "Id IN (5, 6)") == 2)
            #expect(try count(database, "PrayerInteraction") == 3)
        }
    }

    @Test func longUpgradedArchivedCardRoundTrips() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10)
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 10 WHERE Id = 2")
            try mutations.unarchive(id: 2, now: now, ownerVerified: false)
            var record = try card(database, 2)
            #expect(record.boxId == 10)
            #expect(record.preArchiveBoxId == nil)
            try mutations.archive(id: 2, now: now, ownerVerified: false)
            record = try card(database, 2)
            #expect(record.boxId == 2)
            #expect(record.preArchiveBoxId == 10)
        }
    }

    @Test(arguments: [
        (CardProtectionMode.hidden, CardProtectionMode.lockedVisible), (.hidden, .unprotected),
        (.lockedVisible, .unprotected),
    ])
    func `A move that lowers protection needs owner verification`(from: CardProtectionMode, to: CardProtectionMode) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: from)
            try addBox(database, 11, protecting: to)
            try run(database, "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")
            let before = try card(database, 2)
            #expect(try mutations.moveLowersProtection(id: 2, toBox: 11))
            #expect(try card(database, 2) == before)
            #expect(throws: ProtectionError.ownerVerificationRequired) {
                try mutations.move(id: 2, toBox: 11, now: now, ownerVerified: false)
            }
            #expect(try card(database, 2) == before)
            try mutations.move(id: 2, toBox: 11, now: now, ownerVerified: true)
            #expect(try card(database, 2).boxId == 11)
        }
    }

    @Test func `A Quick Add move that lowers protection needs owner verification`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: .lockedVisible)
            try run(database, "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 4")
            let before = try card(database, 4)
            #expect(try mutations.moveLowersProtection(id: 4, toBox: 0))
            #expect(throws: ProtectionError.ownerVerificationRequired) {
                try mutations.move(id: 4, toBox: 0, now: now, ownerVerified: false)
            }
            #expect(try card(database, 4) == before)
        }
    }

    @Test(arguments: [CardProtectionMode.lockedVisible, .hidden])
    func `Archive out of a protected collection needs owner verification`(mode: CardProtectionMode) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: mode)
            try run(database, "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")
            let before = try card(database, 2)
            #expect(try mutations.archiveLowersProtection(id: 2))
            #expect(throws: ProtectionError.ownerVerificationRequired) {
                try mutations.archive(id: 2, now: now, ownerVerified: false)
            }
            #expect(try card(database, 2) == before)
            try mutations.archive(id: 2, now: now, ownerVerified: true)
            #expect(try card(database, 2).boxId == 2)
            #expect(try card(database, 2).preArchiveBoxId == 10)
        }
    }

    // A stored collection that is gone, or none, sends the card to Loose Cards.
    @Test(arguments: [("10", Int64(10)), ("99", 0), ("NULL", 0)])
    func `Unarchive that lowers protection needs owner verification`(stash: String, destination: Int64) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10)
            try protectArchived(database, .lockedVisible)
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = \(stash) WHERE Id = 2")
            let before = try card(database, 2)
            #expect(try mutations.unarchiveLowersProtection(id: 2))
            #expect(throws: ProtectionError.ownerVerificationRequired) {
                try mutations.unarchive(id: 2, now: now, ownerVerified: false)
            }
            #expect(try card(database, 2) == before)
            try mutations.unarchive(id: 2, now: now, ownerVerified: true)
            #expect(try card(database, 2).boxId == destination)
        }
    }

    @Test(arguments: [
        (CardProtectionMode.unprotected, CardProtectionMode.unprotected), (.unprotected, .lockedVisible),
        (.unprotected, .hidden), (.lockedVisible, .lockedVisible), (.lockedVisible, .hidden), (.hidden, .hidden),
    ])
    func `A move that keeps or raises protection asks nothing`(from: CardProtectionMode, to: CardProtectionMode) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: from)
            try addBox(database, 11, protecting: to)
            try run(database, "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")
            #expect(try !mutations.moveLowersProtection(id: 2, toBox: 11))
            try mutations.move(id: 2, toBox: 11, now: now, ownerVerified: false)
            #expect(try card(database, 2).boxId == 11)
        }
    }

    @Test(arguments: [CardProtectionMode.lockedVisible, .hidden])
    func `A card with its own protection asks nothing`(own: CardProtectionMode) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: .hidden)
            try run(database, "UPDATE PrayerCard SET BoxId = 10, ProtectionMode = \(own.rawValue) WHERE Id = 2")
            #expect(try !mutations.moveLowersProtection(id: 2, toBox: 0))
            #expect(try !mutations.archiveLowersProtection(id: 2))
            try mutations.move(id: 2, toBox: 0, now: now, ownerVerified: false)
            try mutations.move(id: 2, toBox: 10, now: now, ownerVerified: false)
            try mutations.archive(id: 2, now: now, ownerVerified: false)
            try protectArchived(database, .hidden)
            #expect(try !mutations.unarchiveLowersProtection(id: 2))
            try mutations.unarchive(id: 2, now: now, ownerVerified: false)
            #expect(try card(database, 2).boxId == 10)
        }
    }

    @Test func `A move to the card's own collection asks nothing`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: .hidden)
            try run(database, "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")
            #expect(try !mutations.moveLowersProtection(id: 2, toBox: 10))
            try mutations.move(id: 2, toBox: 10, now: now, ownerVerified: false)
            #expect(try card(database, 2).boxId == 10)
        }
    }

    @Test func `Archiving an archived card and unarchiving an active one ask nothing`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: .hidden)
            try run(database, "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 10 WHERE Id = 3")
            let active = try card(database, 2)
            let archived = try card(database, 3)
            #expect(try !mutations.unarchiveLowersProtection(id: 2))
            #expect(try !mutations.archiveLowersProtection(id: 3))
            try mutations.unarchive(id: 2, now: now, ownerVerified: false)
            try mutations.archive(id: 3, now: now, ownerVerified: false)
            #expect(try card(database, 2) == active)
            #expect(try card(database, 3) == archived)
        }
    }

    @Test(arguments: ["10", "99", "NULL"])
    func `Unarchive from an unprotected Archived collection asks nothing`(stash: String) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: .hidden)
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = \(stash) WHERE Id = 2")
            #expect(try !mutations.unarchiveLowersProtection(id: 2))
            try mutations.unarchive(id: 2, now: now, ownerVerified: false)
            #expect(try card(database, 2).boxId != 2)
        }
    }

    @Test func `Unarchive into a collection as protected as Archived asks nothing`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: .lockedVisible)
            try protectArchived(database, .lockedVisible)
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 10 WHERE Id = 2")
            #expect(try !mutations.unarchiveLowersProtection(id: 2))
            try mutations.unarchive(id: 2, now: now, ownerVerified: false)
            #expect(try card(database, 2).boxId == 10)
        }
    }

    @Test func `A merge moves every prayer to one new card and deletes the originals`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10)
            try run(database, "UPDATE PrayerCard SET BoxId = 10, IsFavorite = 0 WHERE Id IN (2, 3)")
            // Two prayers of one title, one with every field a move could drop.
            try run(
                database,
                "UPDATE PrayerRequest SET Title = 'Same', Details = 'Kept', CanNotify = 1, NotifyHour = 7, NotifyMinute = 30, IsImported = 1 WHERE Id IN (5, 7)"
            )
            try run(
                database,
                "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) SELECT 0, Id, 5, CreatedAt FROM PrayerTag LIMIT 1"
            )
            let before = try contents(database)

            let id = try mutations.merge([3, 2], title: "Worship Team", now: now)

            let after = try contents(database)
            let merged = try card(database, id)
            #expect(merged.title == "Worship Team")
            #expect(merged.boxId == 10)
            #expect(merged.preArchiveBoxId == nil)
            #expect(merged.protectionMode == .unprotected)
            #expect(!merged.isFavorite)
            #expect(merged.createdAtTicks == now.ticks)
            #expect(after.cards.map(\.id) == before.cards.map(\.id).filter { ![2, 3].contains($0) } + [id])
            let expected = before.prayers.map { prayer in
                var moved = prayer
                if [2, 3].contains(prayer.prayerCardId) {
                    moved.prayerCardId = id
                    moved.updatedAtTicks = now.ticks
                }
                return moved
            }
            #expect(after.prayers == expected)
            #expect(after.prayers.filter { $0.prayerCardId == id }.count == 3)
            #expect(after.prayers.contains { $0.prayerCardId == id && $0.isAnswered })
            #expect(after.tags == before.tags)
            #expect(after.history == before.history)
        }
    }

    @Test func `Cards with no prayers merge into one with none`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            let first = try addEmptyCard(mutations)
            let second = try addEmptyCard(mutations)
            let prayers = try contents(database).prayers

            let id = try mutations.merge([first, second], title: "Both", now: now)

            #expect(try count(database, "PrayerCard", where: "Id IN (\(first), \(second))") == 0)
            #expect(try count(database, "PrayerRequest", where: "PrayerCardId = \(id)") == 0)
            #expect(try contents(database).prayers == prayers)
        }
    }

    // Card 3 is a favorite in the fixture and card 2 is not.
    @Test(arguments: [([Int64(2), 3], true), ([3, 2], true), ([2], false)])
    func `A merged card is a favorite if any original was`(cards: [Int64], isFavorite: Bool) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            let others = cards.count > 1 ? cards : cards + [try addEmptyCard(mutations)]
            let id = try mutations.merge(others, title: "Merged", now: now)
            #expect(try card(database, id).isFavorite == isFavorite)
        }
    }

    // The second argument is the stored collection of the first selected card: none, a deleted one, or a real one.
    @Test(arguments: [("NULL", Int64(11)), ("99", 11), ("0", 11), ("10", 10)])
    func `An archived merge stays archived and unarchives to the first collection a card has`(
        stash: String, destination: Int64
    ) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10)
            try addBox(database, 11)
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = \(stash) WHERE Id = 2")
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 11 WHERE Id = 3")

            let id = try mutations.merge([2, 3], title: "Archived", now: now)

            #expect(try card(database, id).boxId == 2)
            #expect(try card(database, id).preArchiveBoxId == destination)
            try mutations.unarchive(id: id, now: now, ownerVerified: false)
            #expect(try card(database, id).boxId == destination)
        }
    }

    @Test func `A merge refuses the Quick Add card`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            let before = try contents(database)
            #expect(throws: CardMutationError.systemCard(4)) { try mutations.merge([2, 4], title: "X", now: now) }
            #expect(throws: CardMutationError.systemCard(4)) { try mutations.mergePlan([4, 2]) }
            #expect(try contents(database) == before)
        }
    }

    @Test func `A merge of a missing card changes nothing`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            let before = try contents(database)
            #expect(throws: CardMutationError.cardNotFound(999)) {
                try mutations.merge([2, 3, 999], title: "X", now: now)
            }
            #expect(try contents(database) == before)
        }
    }

    @Test func `A merge needs a name`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            let before = try contents(database)
            #expect(throws: CardMutationError.emptyTitle) { try mutations.merge([2, 3], title: " \n", now: now) }
            #expect(try contents(database) == before)
        }
    }

    @Test(arguments: [[], [Int64(2)], [2, 2]])
    func `A merge needs two cards`(cards: [Int64]) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            let before = try contents(database)
            #expect(throws: CardMutationError.tooFewCards) { try mutations.merge(cards, title: "X", now: now) }
            #expect(try contents(database) == before)
        }
    }

    // The second card fails to delete, after the prayers have moved and the first card is gone.
    @Test func `A merge that fails part way changes nothing`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try run(
                database,
                "CREATE TRIGGER pk_fail BEFORE DELETE ON PrayerCard WHEN OLD.Id = 3 BEGIN SELECT RAISE(ABORT, 'fail'); END"
            )
            let before = try contents(database)
            #expect(throws: DatabaseError.self) { try mutations.merge([2, 3], title: "X", now: now) }
            #expect(try contents(database) == before)
        }
    }

    @Test(arguments: [CardProtectionMode.unprotected, .lockedVisible, .hidden])
    func `A merge of cards with no protection of their own follows the collection`(mode: CardProtectionMode) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: mode)
            try run(database, "UPDATE PrayerCard SET BoxId = 10 WHERE Id IN (2, 3)")
            #expect(try mutations.mergePlan([2, 3]).addedProtection == nil)
            let id = try mutations.merge([2, 3], title: "Merged", now: now)
            #expect(try card(database, id).protectionMode == .unprotected)
            #expect(try effectiveMode(database, id) == mode)
        }
    }

    @Test(arguments: [
        (CardProtectionMode.lockedVisible, CardProtectionMode.unprotected, CardProtectionMode.lockedVisible),
        (.unprotected, .hidden, .hidden), (.lockedVisible, .hidden, .hidden), (.hidden, .lockedVisible, .hidden),
    ])
    func `A merge takes the strongest protection of its cards`(
        first: CardProtectionMode, second: CardProtectionMode, strongest: CardProtectionMode
    ) throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try run(database, "UPDATE PrayerCard SET ProtectionMode = \(first.rawValue) WHERE Id = 2")
            try run(database, "UPDATE PrayerCard SET ProtectionMode = \(second.rawValue) WHERE Id = 3")
            // The line shows only when a card whose prayers were open joins the protected one.
            let added: CardProtectionMode? = first == .unprotected || second == .unprotected ? strongest : nil

            #expect(try mutations.mergePlan([2, 3]).addedProtection == added)
            let id = try mutations.merge([2, 3], title: "Merged", now: now)

            #expect(try card(database, id).protectionMode == strongest)
        }
    }

    @Test func `A card's own Locked in a Hidden collection merges to Hidden`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10, protecting: .hidden)
            try run(database, "UPDATE PrayerCard SET BoxId = 10 WHERE Id IN (2, 3)")
            try run(database, "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 3")

            #expect(try mutations.mergePlan([2, 3]).addedProtection == nil)
            let id = try mutations.merge([2, 3], title: "Merged", now: now)

            #expect(try card(database, id).protectionMode == .hidden)
            #expect(try effectiveMode(database, id) == .hidden)
        }
    }

    @Test func `A card with no prayers adds no protection to name`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try run(database, "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2")
            let empty = try addEmptyCard(mutations)
            let plan = try mutations.mergePlan([2, empty])
            #expect(plan.protectionMode == .lockedVisible)
            #expect(plan.addedProtection == nil)
        }
    }

    @Test func `An archived merge keeps the protection a card would have after unarchiving`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10)
            try addBox(database, 11, protecting: .hidden)
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 10 WHERE Id = 2")
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 11 WHERE Id = 3")

            #expect(try mutations.mergePlan([2, 3]).addedProtection == .hidden)
            let id = try mutations.merge([2, 3], title: "Merged", now: now)

            #expect(try card(database, id).protectionMode == .hidden)
            #expect(try effectiveMode(database, id) == .hidden)
            try mutations.unarchive(id: id, now: now, ownerVerified: false)
            #expect(try card(database, id).boxId == 10)
            #expect(try effectiveMode(database, id) == .hidden)
        }
    }

    @Test func `An archived merge that unarchives to the protected collection adds no protection of its own`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try addBox(database, 10)
            try addBox(database, 11, protecting: .hidden)
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 10 WHERE Id = 2")
            try run(database, "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = 11 WHERE Id = 3")

            #expect(try mutations.mergePlan([3, 2]).addedProtection == nil)
            let id = try mutations.merge([3, 2], title: "Merged", now: now)

            #expect(try card(database, id).protectionMode == .unprotected)
            try mutations.unarchive(id: id, now: now, ownerVerified: false)
            #expect(try effectiveMode(database, id) == .hidden)
        }
    }

    @Test func `A merge in a protected Archived collection stays protected after unarchiving`() throws {
        try withCopy("long-upgraded.db") { database, mutations in
            try protectArchived(database, .lockedVisible)
            try run(database, "UPDATE PrayerCard SET BoxId = 2 WHERE Id IN (2, 3)")

            #expect(try mutations.mergePlan([2, 3]).addedProtection == nil)
            let id = try mutations.merge([2, 3], title: "Merged", now: now)

            #expect(try card(database, id).protectionMode == .lockedVisible)
            try mutations.unarchive(id: id, now: now, ownerVerified: false)
            #expect(try effectiveMode(database, id) == .lockedVisible)
        }
    }

    @Test func `A refused change throws from the answer as from the write`() throws {
        try withCopy("long-upgraded.db") { _, mutations in
            let missing = CardMutationError.cardNotFound(999)
            #expect(throws: missing) { try mutations.moveLowersProtection(id: 999, toBox: 0) }
            #expect(throws: missing) { try mutations.archiveLowersProtection(id: 999) }
            #expect(throws: missing) { try mutations.unarchiveLowersProtection(id: 999) }
            #expect(throws: CardMutationError.boxNotFound(99)) {
                try mutations.moveLowersProtection(id: 2, toBox: 99)
            }
            #expect(throws: CardMutationError.systemCard(4)) { try mutations.archiveLowersProtection(id: 4) }
            #expect(throws: CardMutationError.systemCard(4)) { try mutations.unarchiveLowersProtection(id: 4) }
        }
        try withCopy("long-upgraded.db", archivedFolderId: 0) { database, mutations in
            try addBox(database, 10, protecting: .hidden)
            try run(database, "UPDATE PrayerCard SET BoxId = 10 WHERE Id = 2")
            #expect(throws: CardMutationError.archivedFolderUnset) { try mutations.archiveLowersProtection(id: 2) }
            // With no folder set nothing is archived, so Unarchive writes nothing.
            #expect(try !mutations.unarchiveLowersProtection(id: 2))
        }
    }
}
