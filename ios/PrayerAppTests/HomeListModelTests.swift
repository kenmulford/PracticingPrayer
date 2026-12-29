import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withModel(
    scope: HomeListScope,
    announce: @escaping @MainActor (String) -> Void = { _ in },
    _ body: (HomeListModel, PrayerDatabase) async throws -> Void
) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("HomeListModelTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let model = HomeListModel(scope: scope, database: database, overdueDayThreshold: 30, announce: announce)
    model.load()
    try await body(model, database)
}

@MainActor
private func ids(_ model: HomeListModel) -> [Int64] {
    (model.sections ?? []).flatMap(\.items).map(\.record.id)
}

@MainActor
@Suite struct HomeListModelTests {
    @Test func reloadFollowsLiveUnlockState() async throws {
        try await withModel(scope: .unanswered) { _, database in
            let card = try CardMutations(database: database, preferences: AppPreferences(defaults: UserDefaults(suiteName: "HomeListModelTests-\(UUID().uuidString)")!))
                .create(CardDraft(title: "Hidden reloadFollowsLiveUnlockState", protectionMode: .hidden), now: .now)
            let id = try PrayerStore(database: database)
                .create(PrayerDraft(prayerCardId: card.id, title: "reloadFollowsLiveUnlockState"), now: .now)
            var unlocked = true
            let model = HomeListModel(
                scope: .unanswered, database: database, overdueDayThreshold: 30, isSessionUnlocked: { unlocked })
            model.load()
            #expect(ids(model).contains(id))
            unlocked = false
            model.load()
            #expect(!ids(model).contains(id))
        }
    }

    @Test func overdueMatchesStoreOrder() async throws {
        try await withModel(scope: .overdue) { model, database in
            let expected = try database.overduePrayers(now: .now, overdueDayThreshold: 30, isSessionUnlocked: false)
                .map(\.id)
            #expect(ids(model) == expected)
        }
    }

    @Test func unansweredIsEveryActivePrayer() async throws {
        try await withModel(scope: .unanswered) { model, database in
            let expected = try PrayerStore(database: database)
                .prayers(segment: .active, isSessionUnlocked: false, includingArchivedCards: false)
                .map(\.record.id)
            #expect(ids(model) == expected)
            #expect(model.sections?.count == 1)
            #expect(model.sections?.first?.title == nil)
        }
    }

    @Test func activeCardsGroupsByCard() async throws {
        try await withModel(scope: .activeCards) { model, database in
            let metrics = try database.homeMetrics(now: .now, overdueDayThreshold: 30, isSessionUnlocked: false)
            let sections = try #require(model.sections)
            #expect(sections.count == metrics.activeCards)
            for section in sections {
                #expect(section.items.allSatisfy { $0.record.prayerCardId == section.id })
                #expect(section.title == section.items[0].cardTitle)
            }
        }
    }

    @Test(arguments: [HomeListScope.unanswered, .activeCards, .overdue])
    func `A list leaves out an archived card's prayers`(scope: HomeListScope) async throws {
        try await withModel(scope: scope) { model, database in
            // Card 2 holds "Fixture Prayer 1", which is active and was last prayed long ago.
            #expect(ids(model).contains(5))
            try database.dbQueue.write { db in
                try db.execute(sql: """
                    UPDATE PrayerCard SET BoxId = (SELECT Id FROM CardBox WHERE SystemKey = 'archived') WHERE Id = 2
                    """)
            }
            model.load()
            #expect(!ids(model).contains(5))
        }
    }

    @Test func markAnsweredRemovesRow() async throws {
        try await withModel(scope: .unanswered) { model, _ in
            let before = ids(model)
            let first = try #require((model.sections ?? []).flatMap(\.items).first)
            model.setAnswered(first, answered: true)
            let after = ids(model)
            #expect(!after.contains(first.record.id))
            #expect(after.count == before.count - 1)
            #expect(model.errorMessage == nil)
        }
    }

    @Test(arguments: [false, true])
    func `Answered on This Day lists earlier years in the store's order`(isUnlocked: Bool) async throws {
        try await withModel(scope: .unanswered) { _, database in
            let now = try day(2040, 6, 15)
            let visible = try answeredPrayer("Visible", answeredAt: day(2038, 6, 15), in: database)
            let thisYear = try answeredPrayer("This year", answeredAt: day(2040, 6, 15), in: database)
            let otherDay = try answeredPrayer("Other day", answeredAt: day(2039, 6, 14), in: database)
            let hidden = try answeredPrayer(
                "Hidden", answeredAt: day(2039, 6, 15), protectionMode: .hidden, in: database)

            let model = HomeListModel(
                scope: .answeredOnThisDay, database: database, overdueDayThreshold: 30,
                isSessionUnlocked: { isUnlocked }, now: { now })
            model.load()

            let expected = try database.answeredOnThisDay(now: now, isSessionUnlocked: isUnlocked).map(\.id)
            #expect(ids(model) == expected)
            #expect(ids(model).contains(visible))
            #expect(!ids(model).contains(thisYear))
            #expect(!ids(model).contains(otherDay))
            #expect(ids(model).contains(hidden) == isUnlocked)
            #expect(model.sections?.count == 1)
            #expect(model.sections?.first?.title == nil)
            #expect(model.sections?.first?.items.first { $0.record.id == visible }?.cardTitle == "Card Visible")
        }
    }

    @Test(arguments: [false, true])
    func `A changed row leaves Answered on This Day`(deletes: Bool) async throws {
        try await withModel(scope: .unanswered) { _, database in
            let now = try day(2040, 6, 15)
            let id = try answeredPrayer("Changed", answeredAt: day(2039, 6, 15), in: database)
            let announcements = RecordedAnnouncements()
            let model = HomeListModel(
                scope: .answeredOnThisDay, database: database, overdueDayThreshold: 30, now: { now },
                announce: announcements.record)
            model.load()
            let item = try #require((model.sections ?? []).flatMap(\.items).first { $0.record.id == id })

            if deletes {
                model.pendingDelete = item
                model.confirmDelete()
            } else {
                model.setAnswered(item, answered: false)
            }

            #expect(!ids(model).contains(id))
            #expect(model.errorMessage == nil)
            // The changed row was the only one, so the message outlives the list it came from.
            #expect(model.isEmpty)
            #expect(announcements.messages == [deletes ? "Prayer deleted" : "Prayer marked as active"])
        }
    }

    @Test func `Mark Answered announces its result once`() async throws {
        let announcements = RecordedAnnouncements()
        try await withModel(scope: .unanswered, announce: announcements.record) { model, _ in
            let first = try #require((model.sections ?? []).flatMap(\.items).first)
            model.setAnswered(first, answered: true)
            #expect(announcements.messages == ["Prayer marked as answered"])
        }
    }

    @Test func `A failed row action announces nothing`() async throws {
        let announcements = RecordedAnnouncements()
        try await withModel(scope: .unanswered, announce: announcements.record) { model, database in
            let first = try #require((model.sections ?? []).flatMap(\.items).first)
            try PrayerStore(database: database).delete(id: first.record.id)
            model.setAnswered(first, answered: true)
            #expect(model.errorMessage != nil)
            model.errorMessage = nil
            model.setAnswered(first, answered: false)
            #expect(model.errorMessage != nil)
            model.errorMessage = nil
            model.pendingDelete = first
            model.confirmDelete()
            #expect(model.errorMessage != nil)
            #expect(announcements.messages.isEmpty)
        }
    }

    private func day(_ year: Int, _ month: Int, _ day: Int) throws -> Date {
        try #require(Calendar.current.date(from: DateComponents(year: year, month: month, day: day, hour: 12)))
    }

    private func answeredPrayer(
        _ title: String, answeredAt: Date, protectionMode: CardProtectionMode = .unprotected,
        in database: PrayerDatabase
    ) throws -> Int64 {
        let preferences = AppPreferences(
            defaults: try #require(UserDefaults(suiteName: "HomeListModelTests-\(UUID().uuidString)")))
        let card = try CardMutations(database: database, preferences: preferences)
            .create(CardDraft(title: "Card \(title)", protectionMode: protectionMode), now: .now)
        let store = PrayerStore(database: database)
        let id = try store.create(PrayerDraft(prayerCardId: card.id, title: title), now: .now)
        try store.markAnswered(id: id, now: answeredAt)
        return id
    }

    @Test func failedDeleteKeepsRowsAndSetsError() async throws {
        try await withModel(scope: .unanswered) { model, _ in
            let first = try #require((model.sections ?? []).flatMap(\.items).first)
            model.pendingDelete = first
            model.confirmDelete()
            let remaining = ids(model)
            #expect(model.errorMessage == nil)
            model.pendingDelete = first
            model.confirmDelete()
            #expect(ids(model) == remaining)
            #expect(model.errorMessage != nil)
        }
    }
}
