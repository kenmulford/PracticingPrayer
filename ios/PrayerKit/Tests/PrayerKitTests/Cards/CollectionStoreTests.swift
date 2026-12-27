import Foundation
import GRDB
import Testing
@testable import PrayerKit

private func repoRoot() -> URL {
    var url = URL(fileURLWithPath: #filePath)
    for _ in 0..<6 { url.deleteLastPathComponent() }
    return url
}

private func tempCopy(of file: String) throws -> String {
    let source = repoRoot().appendingPathComponent("contracts/db/\(file)")
    let dest = FileManager.default.temporaryDirectory
        .appendingPathComponent("pk_collectionstore_\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: source, to: dest)
    return dest.path
}

private func removeTemp(_ path: String) {
    for suffix in ["", "-journal", "-wal", "-shm"] {
        try? FileManager.default.removeItem(atPath: path + suffix)
    }
}

private func withCopy<T>(_ file: String, _ body: (PrayerDatabase, CollectionStore) throws -> T) throws -> T {
    let path = try tempCopy(of: file)
    defer { removeTemp(path) }
    let database = try PrayerDatabase(path: path)
    defer { try? database.close() }
    return try body(database, CollectionStore(database: database))
}

private func count(_ database: PrayerDatabase, _ table: String, where clause: String = "1") throws -> Int {
    try database.dbQueue.read { try Int.fetchOne($0, sql: "SELECT COUNT(*) FROM \(table) WHERE \(clause)") ?? 0 }
}

private func run(_ database: PrayerDatabase, _ sql: String) throws {
    try database.dbQueue.write { try $0.execute(sql: sql) }
}

private func card(_ database: PrayerDatabase, _ id: Int64) throws -> PrayerCardRecord {
    try #require(database.dbQueue.read { try PrayerCardRecord.fetchOne($0, key: id) })
}

private func box(_ database: PrayerDatabase, _ id: Int64) throws -> CardBoxRecord? {
    try database.dbQueue.read { try CardBoxRecord.fetchOne($0, key: id) }
}

private func hiddenCollection(
    _ database: PrayerDatabase, _ store: CollectionStore, _ name: String, now: Date
) throws -> CardBoxRecord {
    let id = try store.create(name: name, now: now).id
    try store.setProtection(id: id, protectAllCards: true, mode: .hidden, now: now, ownerVerified: false)
    return try #require(try box(database, id))
}

private func isAbortedWrite(_ error: any Error) -> Bool {
    (error as? DatabaseError)?.message == "aborted"
}

@Suite struct CollectionStoreTests {
    let now = Date(timeIntervalSince1970: 1_800_000_000)
    let later = Date(timeIntervalSince1970: 1_800_100_000)

    @Test func createPersistsTrimmedNameWithProtectAllOff() throws {
        try withCopy("fresh-install.db") { database, store in
            let created = try store.create(name: "  Family  ", now: now)
            #expect(created.name == "Family")
            #expect(!created.protectAllCards)
            #expect(!created.isSystem)
            try #expect(count(database, "CardBox") == 3)
        }
    }

    @Test func listOnFreshInstallIsSystemThenArchived() throws {
        try withCopy("fresh-install.db") { _, store in
            try #expect(store.collections().map(\.name) == ["System", "Archived"])
        }
    }

    @Test func listOrdersBySortOrderThenName() throws {
        try withCopy("fresh-install.db") { _, store in
            _ = try store.create(name: "Zeta", now: now)
            _ = try store.create(name: "alpha", now: now)
            try #expect(store.collections().map(\.name) == ["alpha", "Zeta", "System", "Archived"])
        }
    }

    @Test func renameBumpsUpdatedAt() throws {
        try withCopy("fresh-install.db") { database, store in
            let created = try store.create(name: "Home", now: now)
            try store.rename(id: created.id, to: "Work", now: later)
            let fetched = try #require(try box(database, created.id))
            #expect(fetched.name == "Work")
            #expect(fetched.updatedAtTicks == later.ticks)
        }
    }

    @Test func emptyWhitespaceOrOverlongNameThrowsAndWritesNothing() throws {
        try withCopy("fresh-install.db") { database, store in
            #expect(throws: CollectionError.emptyName) { try store.create(name: "   ", now: now) }
            #expect(throws: CollectionError.emptyName) {
                try store.create(name: String(repeating: "a", count: 51), now: now)
            }
            try #expect(count(database, "CardBox") == 2)
        }
    }

    @Test func duplicateNameThrowsAndWritesNothing() throws {
        try withCopy("fresh-install.db") { database, store in
            #expect(throws: CollectionError.duplicateName) { try store.create(name: "System", now: now) }
            try #expect(count(database, "CardBox") == 2)
            let first = try store.create(name: "First", now: now)
            let second = try store.create(name: "Second", now: now)
            #expect(throws: CollectionError.duplicateName) {
                try store.rename(id: second.id, to: "First", now: later)
            }
            try #expect(box(database, first.id) == first)
            try #expect(box(database, second.id) == second)
            try #expect(count(database, "CardBox") == 4)
        }
    }

    @Test func `Create while locked renames only the Hidden collection`() throws {
        try withCopy("long-upgraded.db") { database, store in
            let hidden = try hiddenCollection(database, store, "Family", now: now)
            try run(database, "UPDATE CardBox SET SortOrder = 7 WHERE Id = \(hidden.id)")
            try run(database, "UPDATE PrayerCard SET BoxId = \(hidden.id) WHERE Id IN (2, 3)")
            let cards = try [card(database, 2), card(database, 3)]
            var expected = try #require(try box(database, hidden.id))

            let created = try store.create(name: "  Family ", now: later)

            expected.name = "Family 2"
            expected.updatedAtTicks = later.ticks
            #expect(created.name == "Family")
            try #expect(box(database, hidden.id) == expected)
            try #expect([card(database, 2), card(database, 3)] == cards)
        }
    }

    @Test func `Rename while locked renames the Hidden collection`() throws {
        try withCopy("fresh-install.db") { database, store in
            let hidden = try hiddenCollection(database, store, "Family", now: now)
            let home = try store.create(name: "Home", now: now)

            try store.rename(id: home.id, to: "Family", now: later)

            try #expect(box(database, home.id)?.name == "Family")
            try #expect(box(database, hidden.id)?.name == "Family 2")
        }
    }

    @Test func `Taken numbers are skipped`() throws {
        try withCopy("fresh-install.db") { database, store in
            let hidden = try hiddenCollection(database, store, "Family", now: now)
            _ = try store.create(name: "Family 2", now: now)
            _ = try store.create(name: "Family 3", now: now)

            _ = try store.create(name: "Family", now: later)

            try #expect(box(database, hidden.id)?.name == "Family 4")
        }
    }

    @Test func `The name of the collection being renamed counts as taken`() throws {
        try withCopy("fresh-install.db") { database, store in
            let hidden = try hiddenCollection(database, store, "Family", now: now)
            let renamed = try store.create(name: "Family 2", now: now)

            try store.rename(id: renamed.id, to: "Family", now: later)

            try #expect(box(database, renamed.id)?.name == "Family")
            try #expect(box(database, hidden.id)?.name == "Family 3")
        }
    }

    @Test(arguments: [
        (String(repeating: "a", count: 50), String(repeating: "a", count: 48) + " 2"),
        (String(repeating: "a", count: 47) + " bb", String(repeating: "a", count: 47) + " 2"),
    ])
    func `A long Hidden name is shortened to the limit`(name: String, expected: String) throws {
        try withCopy("fresh-install.db") { database, store in
            let hidden = try hiddenCollection(database, store, name, now: now)

            _ = try store.create(name: name, now: later)

            try #expect(box(database, hidden.id)?.name == expected)
        }
    }

    @Test func `The name of a collection that shows still throws while locked`() throws {
        try withCopy("fresh-install.db") { database, store in
            let locked = try store.create(name: "Locked", now: now)
            try store.setProtection(
                id: locked.id, protectAllCards: true, mode: .lockedVisible, now: now, ownerVerified: false)
            _ = try store.create(name: "Open", now: now)
            try run(database, "UPDATE CardBox SET CardProtectionMode = 2 WHERE Name = 'Open'")
            try run(database, "UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = 2 WHERE IsSystem = 1")
            let other = try store.create(name: "Other", now: now)
            let before = try store.collections()

            for name in ["Locked", "Open", "System", "Archived"] {
                #expect(throws: CollectionError.duplicateName) { try store.create(name: name, now: later) }
                #expect(throws: CollectionError.duplicateName) {
                    try store.rename(id: other.id, to: name, now: later)
                }
            }
            try #expect(store.collections() == before)
        }
    }

    @Test func `A Hidden name still throws while unlocked`() throws {
        try withCopy("fresh-install.db") { database, store in
            _ = try hiddenCollection(database, store, "Family", now: now)
            let home = try store.create(name: "Home", now: now)
            let before = try store.collections()

            #expect(throws: CollectionError.duplicateName) {
                try store.create(name: "Family", now: later, isSessionUnlocked: true)
            }
            #expect(throws: CollectionError.duplicateName) {
                try store.rename(id: home.id, to: "Family", now: later, isSessionUnlocked: true)
            }
            try #expect(store.collections() == before)
        }
    }

    @Test func `A name differing only in case leaves the Hidden collection`() throws {
        try withCopy("fresh-install.db") { database, store in
            let hidden = try hiddenCollection(database, store, "Family", now: now)

            let created = try store.create(name: "family", now: later)

            #expect(created.name == "family")
            try #expect(box(database, hidden.id) == hidden)
        }
    }

    @Test func `A failed write rolls back the Hidden rename`() throws {
        try withCopy("fresh-install.db") { database, store in
            let hidden = try hiddenCollection(database, store, "Family", now: now)
            let home = try store.create(name: "Home", now: now)
            try run(database, """
                CREATE TRIGGER abort_insert BEFORE INSERT ON CardBox BEGIN SELECT RAISE(ABORT, 'aborted'); END
                """)
            try run(database, """
                CREATE TRIGGER abort_update BEFORE UPDATE ON CardBox WHEN OLD.Id = \(home.id)
                BEGIN SELECT RAISE(ABORT, 'aborted'); END
                """)
            let before = try store.collections()

            #expect { try store.create(name: "Family", now: later) } throws: { isAbortedWrite($0) }
            #expect { try store.rename(id: home.id, to: "Family", now: later) } throws: { isAbortedWrite($0) }

            try #expect(store.collections() == before)
            try #expect(box(database, hidden.id) == hidden)
        }
    }

    @Test func `A rejected save leaves the Hidden collection`() throws {
        try withCopy("fresh-install.db") { database, store in
            let hidden = try hiddenCollection(database, store, "Family", now: now)
            let before = try store.collections()

            for name in ["", "   ", String(repeating: "a", count: 51)] {
                #expect(throws: CollectionError.emptyName) { try store.create(name: name, now: later) }
                #expect(throws: CollectionError.emptyName) { try store.rename(id: hidden.id, to: name, now: later) }
            }
            try store.rename(id: 999, to: "Family", now: later)
            try store.rename(id: 1, to: "Family", now: later)

            try #expect(store.collections() == before)
        }
    }

    @Test func protectAllCascadesToUnprotectedCardsOnly() throws {
        try withCopy("long-upgraded.db") { database, store in
            let created = try store.create(name: "Locked", now: now)
            try run(database, "UPDATE PrayerCard SET BoxId = \(created.id) WHERE Id IN (2, 3)")
            try run(database, "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 3")
            try store.setProtection(id: created.id, protectAllCards: true, mode: .hidden, now: later, ownerVerified: false)
            let updated = try #require(try box(database, created.id))
            try #expect(ProtectionPolicy.effectiveMode(of: card(database, 2), box: updated) == .hidden)
            try #expect(ProtectionPolicy.effectiveMode(of: card(database, 3), box: updated) == .lockedVisible)
        }
    }

    @Test func protectAllOffResolvesToNoneWithoutRewritingCards() throws {
        try withCopy("long-upgraded.db") { database, store in
            let created = try store.create(name: "Locked", now: now)
            try run(database, "UPDATE PrayerCard SET BoxId = \(created.id) WHERE Id IN (2, 3)")
            let before = try card(database, 2)
            try store.setProtection(id: created.id, protectAllCards: true, mode: .hidden, now: later, ownerVerified: false)
            try store.setProtection(id: created.id, protectAllCards: false, mode: .hidden, now: later, ownerVerified: true)
            let updated = try #require(try box(database, created.id))
            try #expect(ProtectionPolicy.effectiveMode(of: card(database, 2), box: updated) == .unprotected)
            try #expect(card(database, 2) == before)
        }
    }

    @Test func loweringProtectionAndDeletingProtectedNeedOwnerVerification() throws {
        try withCopy("long-upgraded.db") { database, store in
            let created = try store.create(name: "Locked", now: now)
            try store.setProtection(id: created.id, protectAllCards: true, mode: .hidden, now: later, ownerVerified: false)
            let before = try #require(try box(database, created.id))
            #expect(throws: ProtectionError.ownerVerificationRequired) {
                try store.setProtection(
                    id: created.id, protectAllCards: false, mode: .hidden, now: later, ownerVerified: false)
            }
            #expect(throws: ProtectionError.ownerVerificationRequired) {
                try store.setProtection(
                    id: created.id, protectAllCards: true, mode: .lockedVisible, now: later, ownerVerified: false)
            }
            #expect(throws: ProtectionError.ownerVerificationRequired) {
                try store.delete(id: created.id, option: .unassignCards, ownerVerified: false)
            }
            try #expect(box(database, created.id) == before)
            try store.setProtection(
                id: created.id, protectAllCards: true, mode: .hidden, now: later, ownerVerified: false)
            try store.delete(id: created.id, option: .unassignCards, ownerVerified: true)
            try #expect(box(database, created.id) == nil)
        }
    }

    @Test func deleteUnassignKeepsCardsPrayersInteractions() throws {
        try withCopy("long-upgraded.db") { database, store in
            let created = try store.create(name: "Temp", now: now)
            try run(database, "UPDATE PrayerCard SET BoxId = \(created.id) WHERE Id IN (2, 3)")
            try store.delete(id: created.id, option: .unassignCards, ownerVerified: false)
            try #expect(card(database, 2).boxId == 0)
            try #expect(card(database, 3).boxId == 0)
            try #expect(count(database, "PrayerCard") == 4)
            try #expect(count(database, "PrayerRequest") == 7)
            try #expect(count(database, "PrayerInteraction") == 3)
            try #expect(box(database, created.id) == nil)
        }
    }

    @Test func deleteAllRemovesCardsAndPrayers() throws {
        try withCopy("long-upgraded.db") { database, store in
            let created = try store.create(name: "Temp", now: now)
            try run(database, "UPDATE PrayerCard SET BoxId = \(created.id) WHERE Id IN (2, 3)")
            try store.delete(id: created.id, option: .deleteAll, ownerVerified: false)
            try #expect(count(database, "PrayerCard") == 2)
            try #expect(count(database, "PrayerRequest") == 4)
            try #expect(count(database, "PrayerInteraction") == 0)
            try #expect(box(database, created.id) == nil)
        }
    }

    @Test func deleteEmptyCollectionUnderEitherOption() throws {
        try withCopy("fresh-install.db") { database, store in
            let one = try store.create(name: "One", now: now)
            let two = try store.create(name: "Two", now: now)
            try store.delete(id: one.id, option: .unassignCards, ownerVerified: false)
            try store.delete(id: two.id, option: .deleteAll, ownerVerified: false)
            try #expect(count(database, "CardBox") == 2)
        }
    }

    @Test func systemAndArchivedAreImmutable() throws {
        try withCopy("fresh-install.db") { database, store in
            for id: Int64 in [1, 2] {
                let before = try #require(try box(database, id))
                try store.rename(id: id, to: "Renamed", now: later)
                try store.setProtection(id: id, protectAllCards: true, mode: .hidden, now: later, ownerVerified: false)
                try store.delete(id: id, option: .deleteAll, ownerVerified: false)
                try #expect(box(database, id) == before)
            }
        }
    }

    @Test func missingIdIsNoOp() throws {
        try withCopy("fresh-install.db") { database, store in
            try store.delete(id: 999, option: .deleteAll, ownerVerified: false)
            try store.rename(id: 999, to: "Nope", now: later)
            try #expect(count(database, "CardBox") == 2)
        }
    }
}
