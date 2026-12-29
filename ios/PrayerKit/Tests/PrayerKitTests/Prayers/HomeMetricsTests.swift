import Foundation
import Testing
import GRDB
@testable import PrayerKit

private func repoRoot() -> URL {
    var url = URL(fileURLWithPath: #filePath)
    for _ in 0..<6 { url.deleteLastPathComponent() }
    return url
}

private func withStore(_ body: (UserDefaults, AppPreferences) throws -> Void) rethrows {
    let name = "HomeMetricsTests.\(UUID().uuidString)"
    let defaults = UserDefaults(suiteName: name)!
    defer { defaults.removePersistentDomain(forName: name) }
    try body(defaults, AppPreferences(defaults: defaults))
}

private func withDatabase(_ file: String, _ body: (PrayerDatabase) throws -> Void) throws {
    let source = repoRoot().appendingPathComponent("contracts/db/\(file)")
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("pk_home_\(UUID().uuidString).db").path
    try FileManager.default.copyItem(atPath: source.path, toPath: path)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: path + suffix)
        }
    }
    let database = try PrayerDatabase(path: path)
    defer { try? database.close() }
    try body(database)
}

private func local(_ year: Int, _ month: Int, _ day: Int, _ hour: Int = 0, _ minute: Int = 0) -> Date {
    Calendar.current.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute))!
}

private func ids(_ records: [PrayerRequestRecord]) -> [Int64] { records.map(\.id) }

@Suite struct HomeMetricsTests {
    @Test func recordPrayedInsertsOnePrayedRow() throws {
        try withDatabase("long-upgraded.db") { database in
            let now = local(2025, 2, 1, 8, 30)
            try PrayerInteractionRecorder(database: database).recordPrayed(prayerIds: [1], now: now)
            let row = try database.dbQueue.read { db in
                try Row.fetchOne(db, sql: "SELECT * FROM PrayerInteraction WHERE Id = 4")
            }
            #expect(row?["PrayerId"] as Int64? == 1)
            #expect(row?["InteractionType"] as String? == "Prayed")
            #expect(row?["InteractionAt"] as Int64? == now.ticks)
            #expect(row?["CreatedAt"] as Int64? == now.ticks)
            #expect(row?["UpdatedAt"] as Int64? == now.ticks)
        }
    }

    @Test func interactionCountCountsRows() throws {
        try withDatabase("long-upgraded.db") { database in
            let r1 = try (database.interactionCount(prayerId: 5) == 1)
            #expect(r1)
            let r2 = try (database.interactionCount(prayerId: 1) == 0)
            #expect(r2)
        }
    }

    @Test func overdueUsesDefaultThreshold() throws {
        try withStore { _, preferences in
            try withDatabase("long-upgraded.db") { database in
                let metrics = try database.homeMetrics(
                    now: local(2025, 2, 15, 12), overdueDayThreshold: preferences.overdueDayThreshold,
                    isSessionUnlocked: true)
                #expect(ids(metrics.overdue) == [5, 7])
            }
        }
    }

    @Test func latestExactlyAtCutoffIsNotOverdue() throws {
        try withDatabase("long-upgraded.db") { database in
            let now = local(2025, 1, 31)
            let r3 = try (database.overduePrayers(now: now, overdueDayThreshold: 30, isSessionUnlocked: true).isEmpty)
            #expect(r3)
            let r4 = try (ids(database.overduePrayers(now: now.addingTimeInterval(1), overdueDayThreshold: 30, isSessionUnlocked: true)) == [5, 7])
            #expect(r4)
        }
    }

    @Test func overdueOrdersOldestLatestFirst() throws {
        try withDatabase("long-upgraded.db") { database in
            try PrayerInteractionRecorder(database: database).recordPrayed(prayerIds: [5], now: local(2025, 1, 10))
            let r5 = try (ids(database.overduePrayers(now: local(2025, 3, 1), isSessionUnlocked: true)) == [7, 5])
            #expect(r5)
        }
    }

    @Test func `An overdue prayer comes with the time it was last prayed`() throws {
        try withDatabase("long-upgraded.db") { database in
            let recorder = PrayerInteractionRecorder(database: database)
            try recorder.recordPrayed(prayerIds: [5], now: local(2024, 12, 1))
            try recorder.recordPrayed(prayerIds: [5], now: local(2025, 1, 10, 8, 30))
            let now = local(2025, 3, 1)
            let read = try database.overdueWithLastPrayed(now: now, isSessionUnlocked: true)
            #expect(read.map(\.record.id) == [7, 5])
            #expect(read.last?.lastPrayed == local(2025, 1, 10, 8, 30))
            #expect(try database.overduePrayers(now: now, isSessionUnlocked: true) == read.map(\.record))
        }
    }

    @Test func activeCardsAndUnanswered() throws {
        try withDatabase("long-upgraded.db") { database in
            let metrics = try database.homeMetrics(now: local(2025, 2, 15), isSessionUnlocked: true)
            #expect(metrics.activeCards == 3)
            #expect(metrics.unanswered == 6)
        }
    }

    @Test func lastPrayedIsMaxInteraction() throws {
        try withDatabase("long-upgraded.db") { database in
            let r6 = try (database.lastPrayed() == (Date(ticks: 638712864000000000)))
            #expect(r6)
        }
    }

    @Test func `Last prayed on a card is the latest interaction of the prayers now on it`() throws {
        try withDatabase("long-upgraded.db") { database in
            let base: Int64 = 638712864000000000
            // Card 2 holds prayer 5 (active) and 6 (answered).
            try database.dbQueue.write { db in
                try db.execute(sql: "DELETE FROM PrayerInteraction")
                for (prayer, type, offset) in [(1, "Prayed", 1), (5, "Prayed", 2), (6, "Other", 3), (7, "Prayed", 4)] {
                    try db.execute(
                        sql: "INSERT INTO PrayerInteraction (PrayerId, InteractionType, InteractionAt) VALUES (?, ?, ?)",
                        arguments: [prayer, type, base + Int64(offset) * 10_000_000])
                }
            }
            let second = try Date(ticks: base + 20_000_000)
            let third = try Date(ticks: base + 30_000_000)
            let fourth = try Date(ticks: base + 40_000_000)
            #expect(try database.lastPrayed(cardId: 2) == third)
            #expect(try database.lastPrayed(cardId: 3) == fourth)

            try database.dbQueue.write { db in try db.execute(sql: "UPDATE PrayerRequest SET PrayerCardId = 1 WHERE Id = 6") }
            #expect(try database.lastPrayed(cardId: 2) == second)
            #expect(try database.lastPrayed(cardId: 1) == third)
        }
    }

    // Card 1 was never prayed, card 4 has no prayers and card 999 does not exist.
    @Test(arguments: [1, 4, 999] as [Int64])
    func `Last prayed is nil without an interaction`(cardId: Int64) throws {
        try withDatabase("long-upgraded.db") { database in
            let last = try database.lastPrayed(cardId: cardId)
            #expect(last == nil)
        }
    }

    @Test func `Last prayed on a card throws when the interactions can't be read`() throws {
        try withDatabase("long-upgraded.db") { database in
            try database.dbQueue.write { db in try db.execute(sql: "DROP TABLE PrayerInteraction") }
            #expect(throws: DatabaseError.self) { try database.lastPrayed(cardId: 2) }
        }
    }

    @Test func answeredOnThisDayMatchesEarlierYear() throws {
        try withDatabase("long-upgraded.db") { database in
            let r7 = try (ids(database.answeredOnThisDay(now: local(2026, 1, 1, 9), isSessionUnlocked: true)) == [6])
            #expect(r7)
            let r8 = try (database.answeredOnThisDay(now: local(2025, 1, 1, 9), isSessionUnlocked: true).isEmpty)
            #expect(r8)
            let r9 = try (database.answeredOnThisDay(now: local(2026, 1, 2, 9), isSessionUnlocked: true).isEmpty)
            #expect(r9)
        }
    }

    @Test func emptyDatabaseReturnsZeros() throws {
        try withDatabase("fresh-install.db") { database in
            let metrics = try database.homeMetrics(now: local(2026, 1, 1), isSessionUnlocked: true)
            #expect(metrics == HomeMetrics(overdue: [], activeCards: 0, unanswered: 0, lastPrayed: nil, answeredOnThisDay: []))
            let r10 = try (database.interactionCount(prayerId: 1) == 0)
            #expect(r10)
        }
    }

    @Test func readFailureThrows() throws {
        try withDatabase("long-upgraded.db") { database in
            try database.dbQueue.write { db in try db.execute(sql: "DROP TABLE PrayerInteraction") }
            #expect(throws: DatabaseError.self) { try database.homeMetrics(now: local(2026, 1, 1), isSessionUnlocked: true) }
            #expect(throws: DatabaseError.self) { try database.interactionCount(prayerId: 1) }
        }
    }

    private func protectCard(ofPrayer id: Int64, in database: PrayerDatabase) throws {
        try database.dbQueue.write { db in
            try db.execute(
                sql: "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = (SELECT PrayerCardId FROM PrayerRequest WHERE Id = ?)",
                arguments: [id])
        }
    }

    @Test func lockedAnsweredOnThisDayExcludesProtectedCard() throws {
        try withDatabase("long-upgraded.db") { database in
            try protectCard(ofPrayer: 6, in: database)
            let now = local(2026, 1, 1, 9)
            #expect(try ids(database.answeredOnThisDay(now: now, isSessionUnlocked: false)).isEmpty)
            #expect(try ids(database.answeredOnThisDay(now: now, isSessionUnlocked: true)) == [6])
        }
    }

    @Test func lockedOverdueExcludesProtectedCard() throws {
        try withDatabase("long-upgraded.db") { database in
            try protectCard(ofPrayer: 5, in: database)
            let now = local(2025, 2, 15, 12)
            #expect(try !ids(database.overduePrayers(now: now, isSessionUnlocked: false)).contains(5))
            #expect(try ids(database.overduePrayers(now: now, isSessionUnlocked: true)) == [5, 7])
        }
    }

    @Test func lockedHomeMetricsExcludeProtectedPrayers() throws {
        try withDatabase("long-upgraded.db") { database in
            try protectCard(ofPrayer: 5, in: database)
            let locked = try database.homeMetrics(now: local(2025, 2, 15, 12), isSessionUnlocked: false)
            let unlocked = try database.homeMetrics(now: local(2025, 2, 15, 12), isSessionUnlocked: true)
            #expect(!ids(locked.overdue).contains(5))
            #expect(locked.unanswered < unlocked.unanswered)
        }
    }

    @Test(arguments: [false, true])
    func `An archived card's prayers leave every Home figure until it is unarchived`(isSessionUnlocked: Bool) throws {
        try withStore { _, preferences in
            try withDatabase("long-upgraded.db") { database in
                preferences.archivedFolderId = 2
                let cards = CardMutations(database: database, preferences: preferences)
                let now = local(2026, 1, 1, 9)
                func figures() throws -> HomeMetrics {
                    try database.homeMetrics(now: now, isSessionUnlocked: isSessionUnlocked)
                }
                let before = try figures()
                #expect(ids(before.overdue) == [5, 7])
                #expect(before.activeCards == 3)
                #expect(before.unanswered == 6)
                #expect(ids(before.answeredOnThisDay) == [6])

                // Card 2 holds prayer 5 (active) and prayer 6 (answered).
                try cards.archive(id: 2, now: now, ownerVerified: false)
                let archived = try figures()
                #expect(ids(archived.overdue) == [7])
                #expect(archived.activeCards == 2)
                #expect(archived.unanswered == 5)
                #expect(archived.answeredOnThisDay.isEmpty)

                try cards.unarchive(id: 2, now: now, ownerVerified: false)
                #expect(try figures() == before)

                for id in [1, 2, 3] as [Int64] { try cards.archive(id: id, now: now, ownerVerified: false) }
                #expect(
                    try figures() == HomeMetrics(
                        overdue: [], activeCards: 0, unanswered: 0, lastPrayed: before.lastPrayed,
                        answeredOnThisDay: []))
            }
        }
    }
}
