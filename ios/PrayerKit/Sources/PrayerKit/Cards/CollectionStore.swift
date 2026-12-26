import Foundation
import GRDB

public enum CollectionError: Error, Equatable { case emptyName, duplicateName }

public enum CollectionDeleteOption: Sendable, Equatable { case unassignCards, deleteAll }

public struct CollectionStore: Sendable {
    public static let maxNameLength = 50

    private let database: PrayerDatabase

    public init(database: PrayerDatabase) {
        self.database = database
    }

    public func collections() throws -> [CardBoxRecord] {
        let records = try database.dbQueue.read { try CardBoxRecord.fetchAll($0) }
        return records.sorted { lhs, rhs in
            if lhs.sortOrder != rhs.sortOrder { return lhs.sortOrder < rhs.sortOrder }
            let order = lhs.name.localizedCaseInsensitiveCompare(rhs.name)
            if order != .orderedSame { return order == .orderedAscending }
            return lhs.id < rhs.id
        }
    }

    public func create(name: String, now: Date, isSessionUnlocked: Bool = false) throws -> CardBoxRecord {
        let trimmed = try validated(name)
        let ticks = now.ticks
        return try mappingDuplicate {
            try database.dbQueue.write { db in
                if !isSessionUnlocked { try renameHiddenCollection(named: trimmed, saving: nil, ticks: ticks, db) }
                // Raw insert: the record's encode always writes Id, which would pin it to 0.
                try db.execute(
                    sql: """
                        INSERT INTO CardBox (Name, IsSystem, SystemKey, SortOrder, ProtectAllCards,
                            CardProtectionMode, CreatedAt, UpdatedAt)
                        VALUES (?, 0, NULL, 0, 0, 0, ?, ?)
                        """,
                    arguments: [trimmed, ticks, ticks])
                return try CardBoxRecord.find(db, key: db.lastInsertedRowID)
            }
        }
    }

    public func rename(id: Int64, to name: String, now: Date, isSessionUnlocked: Bool = false) throws {
        let trimmed = try validated(name)
        try mappingDuplicate {
            try database.dbQueue.write { db in
                guard var record = try CardBoxRecord.fetchOne(db, key: id), !record.isSystem else { return }
                if !isSessionUnlocked { try renameHiddenCollection(named: trimmed, saving: id, ticks: now.ticks, db) }
                record.name = trimmed
                record.updatedAtTicks = now.ticks
                try record.update(db)
            }
        }
    }

    public func setProtection(
        id: Int64, protectAllCards: Bool, mode: CardProtectionMode, now: Date, ownerVerified: Bool
    ) throws {
        try database.dbQueue.write { db in
            guard var record = try CardBoxRecord.fetchOne(db, key: id), !record.isSystem else { return }
            let old = record.protectAllCards ? record.cardProtectionMode : .unprotected
            let new = protectAllCards ? mode : .unprotected
            if ProtectionPolicy.isLowering(from: old, to: new) && !ownerVerified {
                throw ProtectionError.ownerVerificationRequired
            }
            record.protectAllCards = protectAllCards
            record.cardProtectionMode = mode
            record.updatedAtTicks = now.ticks
            try record.update(db)
        }
    }

    public func delete(id: Int64, option: CollectionDeleteOption, ownerVerified: Bool) throws {
        try database.dbQueue.write { db in
            guard let record = try CardBoxRecord.fetchOne(db, key: id), !record.isSystem else { return }
            if record.protectAllCards && record.cardProtectionMode != .unprotected && !ownerVerified {
                throw ProtectionError.ownerVerificationRequired
            }
            switch option {
            case .unassignCards:
                try db.execute(sql: "UPDATE PrayerCard SET BoxId = 0 WHERE BoxId = ?", arguments: [id])
            case .deleteAll:
                let cardIds = try Int64.fetchAll(
                    db, sql: "SELECT Id FROM PrayerCard WHERE BoxId = ? ORDER BY Id", arguments: [id])
                for cardId in cardIds {
                    try CardMutations.deleteRows(cardId: cardId, db)
                }
            }
            _ = try CardBoxRecord.deleteOne(db, key: id)
        }
    }

    // A "duplicate name" error would reveal a Hidden collection while locked, so that collection gives up the name.
    // It has to do so before the saved collection is written, because CardBox_Name allows one row per name.
    private func renameHiddenCollection(named name: String, saving id: Int64?, ticks: Int64, _ db: Database) throws {
        // Matched in SQL so that names compare as CardBox_Name compares them, not by Swift's Unicode equivalence.
        guard let hidden = try CardBoxRecord.fetchOne(db, sql: "SELECT * FROM CardBox WHERE Name = ?", arguments: [name]),
            hidden.id != id, !hidden.isSystem, hidden.protectAllCards, hidden.cardProtectionMode == .hidden
        else { return }
        var number = 2
        var candidate: String
        repeat {
            let suffix = " \(number)"
            var base = hidden.name.prefix(Self.maxNameLength - suffix.count)
            while base.last?.isWhitespace == true { base.removeLast() }
            candidate = base + suffix
            number += 1
        } while try Bool.fetchOne(
            db, sql: "SELECT EXISTS(SELECT 1 FROM CardBox WHERE Name = ?)", arguments: [candidate]) == true
        try db.execute(
            sql: "UPDATE CardBox SET Name = ?, UpdatedAt = ? WHERE Id = ?", arguments: [candidate, ticks, hidden.id])
    }

    private func validated(_ name: String) throws -> String {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty || trimmed.count > Self.maxNameLength { throw CollectionError.emptyName }
        return trimmed
    }

    private func mappingDuplicate<T>(_ body: () throws -> T) throws -> T {
        do {
            return try body()
        } catch let error as DatabaseError where error.extendedResultCode == .SQLITE_CONSTRAINT_UNIQUE {
            throw CollectionError.duplicateName
        }
    }
}
