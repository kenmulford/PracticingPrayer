import Foundation
import GRDB

public struct PrayerInteractionRecorder: Sendable {
    private let database: PrayerDatabase

    public init(database: PrayerDatabase) {
        self.database = database
    }

    /// Records each prayer and clears its Recently Notified tag in one transaction, so a throw keeps none of it.
    public func recordPrayed(prayerIds: [Int64], now: Date) throws {
        let ticks = now.ticks
        try database.dbQueue.write { db in
            for prayerId in prayerIds {
                try db.execute(
                    sql: """
                        INSERT INTO PrayerInteraction (PrayerId, InteractionType, InteractionAt, CreatedAt, UpdatedAt)
                        VALUES (?, 'Prayed', ?, ?, ?)
                        """,
                    arguments: [prayerId, ticks, ticks, ticks])
                try TagStore.removeRecentlyNotified(prayerId: prayerId, db)
            }
        }
    }
}
