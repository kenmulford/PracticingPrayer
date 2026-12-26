import Foundation
import GRDB

public struct QuickAddPrayer: Sendable, Equatable {
    public var title: String
    public var details: String?

    public init(title: String, details: String? = nil) {
        self.title = title
        self.details = details
    }
}

public enum QuickAddTarget: Sendable, Equatable {
    case newCard(title: String, boxId: Int64)
    case existingCard(id: Int64)
}

public struct QuickAddRequest: Sendable, Equatable {
    public var target: QuickAddTarget
    public var prayers: [QuickAddPrayer]

    public init(target: QuickAddTarget, prayers: [QuickAddPrayer]) {
        self.target = target
        self.prayers = prayers
    }
}

public struct QuickAddResult: Sendable, Equatable {
    public let cardId: Int64
    public let savedCount: Int
}

public struct QuickAddSystemCard: Sendable, Equatable {
    public let card: PrayerCardRecord
    public let effectiveMode: CardProtectionMode
}

public struct QuickAddSaver: Sendable {
    private let database: PrayerDatabase

    public init(database: PrayerDatabase) {
        self.database = database
    }

    public func save(_ request: QuickAddRequest, now: Date) throws -> QuickAddResult {
        let drafts = try Self.titled(request.prayers)
        return try database.dbQueue.write { db in
            let ticks = now.ticks
            let cardId: Int64
            switch request.target {
            case .newCard(let title, let boxId):
                let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
                if trimmed.isEmpty { throw CardMutationError.emptyTitle }
                if boxId != 0, try !CardBoxRecord.exists(db, key: boxId) {
                    throw CardMutationError.boxNotFound(boxId)
                }
                cardId = try CardMutations.insertRow(CardDraft(title: trimmed, boxId: boxId), ticks: ticks, db)
            case .existingCard(let id):
                guard try PrayerCardRecord.exists(db, key: id) else { throw PrayerStoreError.cardNotFound(id) }
                cardId = id
            }
            return try Self.insert(drafts, onto: cardId, ticks: ticks, db)
        }
    }

    /// Creates the card when no card holds the key.
    public func saveToSystemCard(_ prayers: [QuickAddPrayer], now: Date) throws -> QuickAddResult {
        let drafts = try Self.titled(prayers)
        return try database.dbQueue.write { db in
            let ticks = now.ticks
            let cardId: Int64
            if let card = try Self.keyedCard(db) {
                cardId = card.id
            } else {
                let boxId = try Int64.fetchOne(
                    db, sql: "SELECT Id FROM CardBox WHERE SystemKey = 'system' ORDER BY Id") ?? 0
                // The title is stored data that 1.7.2 wrote in English, so it is not localized.
                cardId = try CardMutations.insertRow(
                    CardDraft(title: "Quick Add", boxId: boxId), ticks: ticks,
                    isSystem: true, systemKey: Self.systemKey, db)
            }
            return try Self.insert(drafts, onto: cardId, ticks: ticks, db)
        }
    }

    public func systemCard() throws -> QuickAddSystemCard? {
        try database.dbQueue.read { db in
            guard let card = try Self.keyedCard(db) else { return nil }
            let box = try card.boxId.flatMap { try CardBoxRecord.fetchOne(db, key: $0) }
            return QuickAddSystemCard(card: card, effectiveMode: ProtectionPolicy.effectiveMode(of: card, box: box))
        }
    }

    private static let systemKey = "quick_add"

    private static func keyedCard(_ db: Database) throws -> PrayerCardRecord? {
        try PrayerCardRecord.fetchOne(
            db, sql: "SELECT * FROM PrayerCard WHERE SystemKey = ? ORDER BY Id", arguments: [systemKey])
    }

    private static func titled(_ prayers: [QuickAddPrayer]) throws -> [QuickAddPrayer] {
        let titled = prayers.compactMap { prayer -> QuickAddPrayer? in
            let title = prayer.title.trimmingCharacters(in: .whitespacesAndNewlines)
            if title.isEmpty { return nil }
            let details = prayer.details?.trimmingCharacters(in: .whitespacesAndNewlines)
            return QuickAddPrayer(title: title, details: details?.isEmpty == false ? details : nil)
        }
        if titled.isEmpty { throw PrayerStoreError.emptyTitle }
        return titled
    }

    private static func insert(
        _ prayers: [QuickAddPrayer], onto cardId: Int64, ticks: Int64, _ db: Database
    ) throws -> QuickAddResult {
        for prayer in prayers {
            _ = try PrayerStore.insertRow(
                PrayerDraft(prayerCardId: cardId, title: prayer.title, details: prayer.details),
                ticks: ticks, db)
        }
        return QuickAddResult(cardId: cardId, savedCount: prayers.count)
    }
}
