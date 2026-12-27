import Foundation
import GRDB

public enum CardMutationError: Error, Equatable {
    case emptyTitle
    case cardNotFound(Int64)
    case boxNotFound(Int64)
    case systemCard(Int64)
    case archivedFolderUnset
}

public struct CardDraft: Sendable, Equatable {
    public var title: String
    public var boxId: Int64
    public var protectionMode: CardProtectionMode
    public var isImported: Bool?

    public init(
        title: String, boxId: Int64 = 0, protectionMode: CardProtectionMode = .unprotected,
        isImported: Bool? = nil
    ) {
        self.title = title
        self.boxId = boxId
        self.protectionMode = protectionMode
        self.isImported = isImported
    }
}

// Not Sendable: AppPreferences holds UserDefaults.
public struct CardMutations {
    private let database: PrayerDatabase
    private let preferences: AppPreferences

    public init(database: PrayerDatabase, preferences: AppPreferences) {
        self.database = database
        self.preferences = preferences
    }

    public func create(_ draft: CardDraft, now: Date) throws -> PrayerCardRecord {
        try validate(draft)
        return try database.dbQueue.write { db in
            try requireBox(draft.boxId, db)
            let id = try Self.insertRow(draft, ticks: now.ticks, db)
            return try requireCard(id, db)
        }
    }

    // GRDB access is not reentrant, so an import inserts inside its own write.
    static func insertRow(
        _ draft: CardDraft, ticks: Int64, isSystem: Bool = false, systemKey: String? = nil, _ db: Database
    ) throws -> Int64 {
        // Raw insert: the record's encode always writes Id, which would pin it to 0.
        try db.execute(
            sql: """
                INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, IsSystem,
                    IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey, CreatedAt, UpdatedAt)
                VALUES (?, 0, ?, 0, 0, ?, ?, ?, ?, NULL, ?, ?, ?)
                """,
            arguments: [
                draft.title, PrayerFrequency.weekly.rawValue, isSystem, draft.isImported ?? false,
                draft.protectionMode.rawValue, draft.boxId, systemKey, ticks, ticks,
            ])
        return db.lastInsertedRowID
    }

    public func update(id: Int64, with draft: CardDraft, now: Date, ownerVerified: Bool) throws {
        try validate(draft)
        try database.dbQueue.write { db in
            var record = try requireCard(id, db)
            try requireBox(draft.boxId, db)
            var edited = record
            edited.boxId = draft.boxId
            edited.protectionMode = draft.protectionMode
            if try lowersProtection(from: record, to: edited, db) && !ownerVerified {
                throw ProtectionError.ownerVerificationRequired
            }
            record.title = draft.title
            record.boxId = draft.boxId
            record.protectionMode = draft.protectionMode
            record.updatedAtTicks = now.ticks
            try record.update(db)
        }
    }

    public func setFavorite(id: Int64, _ isFavorite: Bool, now: Date) throws {
        try database.dbQueue.write { db in
            var record = try requireCard(id, db)
            record.isFavorite = isFavorite
            record.updatedAtTicks = now.ticks
            try record.update(db)
        }
    }

    public func move(id: Int64, toBox boxId: Int64, now: Date, ownerVerified: Bool) throws {
        try relocate(id, .move(toBox: boxId), now: now, ownerVerified: ownerVerified)
    }

    public func archive(id: Int64, now: Date, ownerVerified: Bool) throws {
        try relocate(id, .archive, now: now, ownerVerified: ownerVerified)
    }

    public func unarchive(id: Int64, now: Date, ownerVerified: Bool) throws {
        try relocate(id, .unarchive, now: now, ownerVerified: ownerVerified)
    }

    // These answer from the plan and comparison the writes use, so a question and its write can't disagree.
    public func moveLowersProtection(id: Int64, toBox boxId: Int64) throws -> Bool {
        try relocationLowersProtection(id, .move(toBox: boxId))
    }

    public func archiveLowersProtection(id: Int64) throws -> Bool {
        try relocationLowersProtection(id, .archive)
    }

    public func unarchiveLowersProtection(id: Int64) throws -> Bool {
        try relocationLowersProtection(id, .unarchive)
    }

    private enum Relocation {
        case move(toBox: Int64)
        case archive
        case unarchive
    }

    private func relocate(_ id: Int64, _ relocation: Relocation, now: Date, ownerVerified: Bool) throws {
        let folder = Int64(preferences.archivedFolderId)
        try database.dbQueue.write { db in
            guard let change = try plan(relocation, of: id, archivedFolderId: folder, db) else { return }
            if try lowersProtection(from: change.stored, to: change.moved, db) && !ownerVerified {
                throw ProtectionError.ownerVerificationRequired
            }
            var record = change.moved
            record.updatedAtTicks = now.ticks
            try record.update(db)
        }
    }

    private func relocationLowersProtection(_ id: Int64, _ relocation: Relocation) throws -> Bool {
        let folder = Int64(preferences.archivedFolderId)
        return try database.dbQueue.read { db in
            guard let change = try plan(relocation, of: id, archivedFolderId: folder, db) else { return false }
            return try lowersProtection(from: change.stored, to: change.moved, db)
        }
    }

    private func lowersProtection(
        from stored: PrayerCardRecord, to changed: PrayerCardRecord, _ db: Database
    ) throws -> Bool {
        func box(of card: PrayerCardRecord) throws -> CardBoxRecord? {
            try card.boxId.flatMap { try CardBoxRecord.fetchOne(db, key: $0) }
        }
        return try ProtectionPolicy.isLowering(
            from: ProtectionPolicy.effectiveMode(of: stored, box: box(of: stored)),
            to: ProtectionPolicy.effectiveMode(of: changed, box: box(of: changed)))
    }

    /// The card as it is stored and as the change would store it, or nil when the change writes nothing.
    private func plan(
        _ relocation: Relocation, of id: Int64, archivedFolderId folder: Int64, _ db: Database
    ) throws -> (stored: PrayerCardRecord, moved: PrayerCardRecord)? {
        let stored: PrayerCardRecord
        var moved: PrayerCardRecord
        switch relocation {
        case .move(let boxId):
            stored = try requireCard(id, db)
            try requireBox(boxId, db)
            moved = stored
            moved.boxId = boxId
        case .archive:
            stored = try requireMutableCard(id, db)
            guard folder != 0 else { throw CardMutationError.archivedFolderUnset }
            let current = stored.boxId ?? 0
            if current == folder { return nil }
            moved = stored
            moved.preArchiveBoxId = current
            moved.boxId = folder
        case .unarchive:
            stored = try requireMutableCard(id, db)
            if folder == 0 || (stored.boxId ?? 0) != folder { return nil }
            var target: Int64 = 0
            if let stash = stored.preArchiveBoxId, stash != 0, try CardBoxRecord.exists(db, key: stash) {
                target = stash
            }
            moved = stored
            moved.boxId = target
            moved.preArchiveBoxId = nil
        }
        return (stored, moved)
    }

    public func delete(id: Int64) throws {
        try database.dbQueue.write { db in
            _ = try requireMutableCard(id, db)
            try Self.deleteRows(cardId: id, db)
        }
    }

    // GRDB access is not reentrant, so a collection delete runs this inside its own write.
    static func deleteRows(cardId: Int64, _ db: Database) throws {
        let prayerIds = try Int64.fetchAll(
            db, sql: "SELECT Id FROM PrayerRequest WHERE PrayerCardId = ? ORDER BY Id", arguments: [cardId])
        for prayerId in prayerIds {
            _ = try PrayerStore.deleteRows(prayerId: prayerId, db)
        }
        _ = try PrayerCardRecord.deleteOne(db, key: cardId)
    }

    private func validate(_ draft: CardDraft) throws {
        if draft.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw CardMutationError.emptyTitle
        }
    }

    private func requireCard(_ id: Int64, _ db: Database) throws -> PrayerCardRecord {
        guard let record = try PrayerCardRecord.fetchOne(db, key: id) else {
            throw CardMutationError.cardNotFound(id)
        }
        return record
    }

    private func requireMutableCard(_ id: Int64, _ db: Database) throws -> PrayerCardRecord {
        let record = try requireCard(id, db)
        if record.isSystem == true { throw CardMutationError.systemCard(id) }
        return record
    }

    private func requireBox(_ id: Int64, _ db: Database) throws {
        if id != 0, try !CardBoxRecord.exists(db, key: id) { throw CardMutationError.boxNotFound(id) }
    }
}
