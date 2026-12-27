import Foundation
import GRDB

public struct PrayerInteractionRecorder: Sendable {
    private let database: PrayerDatabase

    public init(database: PrayerDatabase) {
        self.database = database
    }

    @discardableResult
    public func recordPrayed(prayerId: Int64, now: Date) throws -> Int64 {
        try database.dbQueue.write { db in
            try Self.insertPrayed(prayerId: prayerId, now: now, db)
        }
    }

    /// Records each prayer and clears its Recently Notified tag in one transaction, so a throw keeps none of it.
    public func recordPrayed(prayerIds: [Int64], now: Date) throws {
        try database.dbQueue.write { db in
            for prayerId in prayerIds {
                try Self.insertPrayed(prayerId: prayerId, now: now, db)
                try TagStore.removeRecentlyNotified(prayerId: prayerId, db)
            }
        }
    }

    @discardableResult
    private static func insertPrayed(prayerId: Int64, now: Date, _ db: Database) throws -> Int64 {
        let ticks = now.ticks
        try db.execute(
            sql: """
                INSERT INTO PrayerInteraction (PrayerId, InteractionType, InteractionAt, CreatedAt, UpdatedAt)
                VALUES (?, 'Prayed', ?, ?, ?)
                """,
            arguments: [prayerId, ticks, ticks, ticks])
        return db.lastInsertedRowID
    }
}
