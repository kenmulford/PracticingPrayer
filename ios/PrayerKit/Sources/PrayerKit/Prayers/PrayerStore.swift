import Foundation
import GRDB

public enum PrayerSegment: Sendable, CaseIterable { case active, answered, all }

public enum PrayerStoreError: Error, Equatable {
    case emptyTitle
    case cardNotFound(Int64)
    case prayerNotFound(Int64)
}

public struct PrayerReminder: Sendable, Equatable {
    public var canNotify: Bool
    public var frequency: PrayerFrequency
    public var hour: Int
    public var minute: Int
    public var dayOfWeek: Int?
    public var dayOfMonth: Int?
    public var dateTicks: Int64?

    public init(
        canNotify: Bool, frequency: PrayerFrequency, hour: Int, minute: Int, dayOfWeek: Int? = nil,
        dayOfMonth: Int? = nil, dateTicks: Int64? = nil
    ) {
        self.canNotify = canNotify
        self.frequency = frequency
        self.hour = hour
        self.minute = minute
        self.dayOfWeek = dayOfWeek
        self.dayOfMonth = dayOfMonth
        self.dateTicks = dateTicks
    }
}

public struct PrayerDraft: Sendable, Equatable {
    public var prayerCardId: Int64
    public var title: String
    public var details: String?
    public var tagIds: [Int64]
    public var isImported: Bool?
    /// Nil leaves the reminder columns alone on update and writes the defaults on create.
    public var reminder: PrayerReminder?

    public init(
        prayerCardId: Int64, title: String, details: String? = nil, tagIds: [Int64] = [],
        isImported: Bool? = nil, reminder: PrayerReminder? = nil
    ) {
        self.prayerCardId = prayerCardId
        self.title = title
        self.details = details
        self.tagIds = tagIds
        self.isImported = isImported
        self.reminder = reminder
    }
}

public struct PrayerListItem: Sendable, Equatable {
    public var record: PrayerRequestRecord
    public var cardTitle: String
    public var tagIds: [Int64]
}

extension [PrayerListItem] {
    /// The items with these ids, in the order of `ids`. An id with no item is left out.
    public func items(withIds ids: [Int64]) -> [PrayerListItem] {
        let byId = Dictionary(map { ($0.record.id, $0) }, uniquingKeysWith: { first, _ in first })
        return ids.compactMap { byId[$0] }
    }

    /// The items by collection in the order of `list`, then card title, then prayer title. A card that no section
    /// lists counts as Loose Cards.
    public func arranged(by list: CardList) -> [PrayerListItem] {
        // Loose Cards leads the list, and has no section when it holds no card, so its place is 0 by number.
        var places: [Int64: Int] = [:]
        for (index, section) in list.sections.enumerated() where section.boxId != 0 {
            for item in section.cards { places[item.card.id] = index + 1 }
        }
        return sorted { a, b in
            let first = places[a.record.prayerCardId] ?? 0
            let second = places[b.record.prayerCardId] ?? 0
            if first != second { return first < second }
            // Not the list's own order within a section, which puts favorites first.
            switch a.cardTitle.localizedCaseInsensitiveCompare(b.cardTitle) {
            case .orderedAscending: return true
            case .orderedDescending: return false
            case .orderedSame: break
            }
            if a.record.prayerCardId != b.record.prayerCardId { return a.record.prayerCardId < b.record.prayerCardId }
            return PrayerStore.precedesOnCard(a.record, b.record)
        }
    }
}

public struct PrayerStore: Sendable {
    private let database: PrayerDatabase

    public init(database: PrayerDatabase) {
        self.database = database
    }

    public func create(_ draft: PrayerDraft, now: Date) throws -> Int64 {
        try validate(draft)
        return try database.dbQueue.write { db in
            try requireCard(draft.prayerCardId, db)
            return try Self.insertRow(draft, ticks: now.ticks, db)
        }
    }

    static func insertRow(_ draft: PrayerDraft, ticks: Int64, _ db: Database) throws -> Int64 {
        let reminder = draft.reminder
        // Raw insert: the record's encode always writes Id, which would pin it to 0.
        try db.execute(
            sql: """
                INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency,
                    NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate,
                    IsImported, IsAnswered, AnsweredAt, CreatedAt, UpdatedAt)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, NULL, ?, ?)
                """,
            arguments: [
                draft.prayerCardId, draft.title, draft.details, reminder?.canNotify ?? false,
                (reminder?.frequency ?? .weekly).rawValue, reminder?.hour ?? 9, reminder?.minute ?? 0,
                reminder?.dayOfWeek ?? -1, reminder?.dayOfMonth ?? -1, reminder?.dateTicks,
                draft.isImported ?? false, ticks, ticks,
            ])
        let id = db.lastInsertedRowID
        try Self.replaceTags(id, draft.tagIds, ticks, db)
        return id
    }

    public func update(id: Int64, with draft: PrayerDraft, now: Date) throws {
        try validate(draft)
        try database.dbQueue.write { db in
            var record = try requirePrayer(id, db)
            try requireCard(draft.prayerCardId, db)
            record.title = draft.title
            record.details = draft.details
            record.prayerCardId = draft.prayerCardId
            if let reminder = draft.reminder {
                record.canNotify = reminder.canNotify
                record.prayerFrequency = reminder.frequency
                record.notifyHour = reminder.hour
                record.notifyMinute = reminder.minute
                if let day = reminder.dayOfWeek { record.notifyDayOfWeek = day }
                if let day = reminder.dayOfMonth { record.notifyDayOfMonth = day }
                if let ticks = reminder.dateTicks { record.notifyDateTicks = ticks }
            }
            record.updatedAtTicks = now.ticks
            try record.update(db)
            try Self.replaceTags(id, draft.tagIds, now.ticks, db)
        }
    }

    public func delete(id: Int64) throws {
        try database.dbQueue.write { db in
            guard try Self.deleteRows(prayerId: id, db) else { throw PrayerStoreError.prayerNotFound(id) }
        }
    }

    // GRDB access is not reentrant, so a card delete runs this inside its own write.
    static func deleteRows(prayerId: Int64, _ db: Database) throws -> Bool {
        try db.execute(sql: "DELETE FROM PrayerInteraction WHERE PrayerId = ?", arguments: [prayerId])
        try db.execute(sql: "DELETE FROM PrayerCardTag WHERE PrayerRequestId = ?", arguments: [prayerId])
        return try PrayerRequestRecord.deleteOne(db, key: prayerId)
    }

    public func markAnswered(id: Int64, on answeredDate: Date? = nil, now: Date) throws {
        try database.dbQueue.write { db in
            var record = try requirePrayer(id, db)
            record.isAnswered = true
            record.answeredAtTicks = Calendar.current.startOfDay(for: answeredDate ?? now).ticks
            record.updatedAtTicks = now.ticks
            try record.update(db)
        }
    }

    public func markActive(id: Int64, now: Date) throws {
        try database.dbQueue.write { db in
            var record = try requirePrayer(id, db)
            record.isAnswered = false
            record.answeredAtTicks = nil
            record.updatedAtTicks = now.ticks
            try record.update(db)
        }
    }

    /// Pass `includingArchivedCards` as true only to reach a prayer a person can open from Archived Cards.
    public func prayers(
        segment: PrayerSegment, search: String = "", tagIds: Set<Int64> = [],
        isSessionUnlocked: Bool, includingArchivedCards: Bool
    ) throws -> [PrayerListItem] {
        let query = search.trimmingCharacters(in: .whitespacesAndNewlines)
        var blocked: Set<Int64> = []
        if !isSessionUnlocked {
            let (cards, boxes) = try database.dbQueue.read { db in
                (try PrayerCardRecord.fetchAll(db), try CardBoxRecord.fetchAll(db))
            }
            blocked = ProtectionPolicy.blockedCardIds(cards: cards, boxes: boxes, isSessionUnlocked: false)
        }
        return try loadItems(includingArchivedCards: includingArchivedCards).filter { item in
            if blocked.contains(item.record.prayerCardId) { return false }
            switch segment {
            case .active where item.record.isAnswered, .answered where !item.record.isAnswered:
                return false
            default:
                break
            }
            if !tagIds.isEmpty && tagIds.isDisjoint(with: item.tagIds) { return false }
            if query.isEmpty { return true }
            return item.record.title.range(of: query, options: .caseInsensitive) != nil
                || item.cardTitle.range(of: query, options: .caseInsensitive) != nil
        }
    }

    public func prayers(cardId: Int64) throws -> [PrayerListItem] {
        try loadItems(includingArchivedCards: true).filter { $0.record.prayerCardId == cardId }
    }

    private func validate(_ draft: PrayerDraft) throws {
        if draft.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            throw PrayerStoreError.emptyTitle
        }
    }

    private func requireCard(_ id: Int64, _ db: Database) throws {
        guard try PrayerCardRecord.exists(db, key: id) else { throw PrayerStoreError.cardNotFound(id) }
    }

    private func requirePrayer(_ id: Int64, _ db: Database) throws -> PrayerRequestRecord {
        guard let record = try PrayerRequestRecord.fetchOne(db, key: id) else {
            throw PrayerStoreError.prayerNotFound(id)
        }
        return record
    }

    private static func replaceTags(_ id: Int64, _ tagIds: [Int64], _ ticks: Int64, _ db: Database) throws {
        try db.execute(sql: "DELETE FROM PrayerCardTag WHERE PrayerRequestId = ?", arguments: [id])
        for tagId in Set(tagIds).sorted() {
            try db.execute(
                sql: """
                    INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt)
                    VALUES (0, ?, ?, ?)
                    """,
                arguments: [tagId, id, ticks])
        }
    }

    private func loadItems(includingArchivedCards: Bool) throws -> [PrayerListItem] {
        let (records, titles, tagRows) = try database.dbQueue.read { db in
            (
                try PrayerRequestRecord.fetchAll(
                    db,
                    sql: """
                        SELECT * FROM PrayerRequest
                        WHERE ? OR PrayerCardId NOT IN (
                            SELECT PrayerCard.Id FROM PrayerCard JOIN CardBox ON CardBox.Id = PrayerCard.BoxId
                            WHERE CardBox.SystemKey = 'archived')
                        """,
                    arguments: [includingArchivedCards]),
                try Row.fetchAll(db, sql: "SELECT Id, Title FROM PrayerCard"),
                try Row.fetchAll(
                    db,
                    sql: "SELECT PrayerRequestId, PrayerTagId FROM PrayerCardTag WHERE PrayerRequestId IS NOT NULL")
            )
        }
        var cardTitles: [Int64: String] = [:]
        for row in titles { cardTitles[row["Id"]] = row["Title"] }
        var tagsByPrayer: [Int64: Set<Int64>] = [:]
        for row in tagRows { tagsByPrayer[row["PrayerRequestId"], default: []].insert(row["PrayerTagId"]) }
        return records
            .map {
                PrayerListItem(
                    record: $0, cardTitle: cardTitles[$0.prayerCardId] ?? "",
                    tagIds: (tagsByPrayer[$0.id] ?? []).sorted())
            }
            .sorted { a, b in
                switch a.cardTitle.compare(b.cardTitle, options: .caseInsensitive) {
                case .orderedAscending: return true
                case .orderedDescending: return false
                default: return Self.precedesOnCard(a.record, b.record)
                }
            }
    }

    // `cardList` previews with this too, so a preview and the card's page can't order differently.
    static func precedesOnCard(_ a: PrayerRequestRecord, _ b: PrayerRequestRecord) -> Bool {
        switch a.title.compare(b.title, options: .caseInsensitive) {
        case .orderedAscending: true
        case .orderedDescending: false
        default: a.id < b.id
        }
    }
}
