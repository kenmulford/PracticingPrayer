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

private func listed(_ collection: HomeListCollection?) -> ListedCollection? {
    guard case .listed(let listed) = collection else { return nil }
    return listed
}

private func name(_ collection: HomeListCollection?) -> String? {
    collection == .looseCards ? "Loose Cards" : listed(collection)?.name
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

    @Test func overdueHoldsTheStorePrayers() async throws {
        try await withModel(scope: .overdue) { model, database in
            let metrics = try database.homeMetrics(now: .now, overdueDayThreshold: 30, isSessionUnlocked: false)
            #expect(ids(model).sorted() == metrics.overdue.map(\.id).sorted())
        }
    }

    @Test func `It's Been a While groups by collection and then card, longest wait first`() async throws {
        try await withModel(scope: .unanswered) { _, database in
            try forgetInteractions(in: database)
            let now = try day(2040, 6, 15)
            // Each name sorts after the one the longer wait puts ahead of it.
            let family = try makeCollection("Family", .unprotected, in: database)
            let group = try makeCollection("Small Group", .unprotected, in: database)
            let groupSam = try card("Sam", in: group, database)
            let familySam = try card("Sam", in: family, database)
            let familyAlex = try card("Alex", in: family, database)
            let loose = try card("Jo", database)
            @MainActor func prayer(_ title: String, on card: Int64, daysAgo: Int) throws -> Int64 {
                try overduePrayer(title, on: card, prayed: try days(daysAgo, before: now), in: database)
            }
            let zion = try prayer("Zion", on: groupSam, daysAgo: 200)
            let able = try prayer("Able", on: groupSam, daysAgo: 50)
            let third = try prayer("Third", on: familySam, daysAgo: 150)
            let fourth = try prayer("Fourth", on: familySam, daysAgo: 90)
            let fifth = try prayer("Fifth", on: familyAlex, daysAgo: 100)
            let sixth = try prayer("Sixth", on: loose, daysAgo: 120)
            _ = try overduePrayer("Never prayed", on: loose, prayed: nil, in: database)

            let model = HomeListModel(scope: .overdue, database: database, overdueDayThreshold: 30, now: { now })
            model.load()

            let sections = try #require(model.sections)
            #expect(sections.map(\.id) == [groupSam, familySam, familyAlex, loose])
            #expect(sections.map(\.title) == ["Sam", "Sam", "Alex", "Jo"])
            #expect(sections.map { name($0.collection) } == ["Small Group", "Family", nil, "Loose Cards"])
            let listed = [zion, able, third, fourth, fifth, sixth]
            #expect(ids(model) == listed)
            #expect(model.prayScope == .overdue(listed))
        }
    }

    @Test func `A card and a collection leave the list with their last row`() async throws {
        try await withModel(scope: .unanswered) { _, database in
            try forgetInteractions(in: database)
            let now = try day(2040, 6, 15)
            let family = try makeCollection("Family", .unprotected, in: database)
            let first = try overduePrayer(
                "First", on: try card("Sam", in: family, database), prayed: try days(90, before: now), in: database)
            _ = try overduePrayer(
                "Second", on: try card("Alex", in: family, database), prayed: try days(60, before: now),
                in: database)
            let model = HomeListModel(scope: .overdue, database: database, overdueDayThreshold: 30, now: { now })
            model.load()

            model.setAnswered(try #require(model.sections?.first?.items.first { $0.record.id == first }), answered: true)
            #expect(model.sections?.map(\.title) == ["Alex"])
            #expect(model.sections?.map { name($0.collection) } == ["Family"])

            model.pendingDelete = try #require(model.sections?.first?.items.first)
            model.confirmDelete()
            #expect(model.sections == [])
            #expect(model.isEmpty)
            #expect(model.prayScope == nil)
        }
    }

    @Test func `Each row's line says when its prayer was last prayed`() async throws {
        try await withModel(scope: .unanswered) { _, database in
            try forgetInteractions(in: database)
            let now = try day(2040, 6, 15)
            let owner = try card("Sam", database)
            let lastYear = try day(2039, 11, 3)
            let thisYear = try day(2040, 4, 3)
            let older = try overduePrayer("Older", on: owner, prayed: lastYear, in: database)
            let newer = try overduePrayer("Newer", on: owner, prayed: thisYear, in: database)
            let yesterday = try overduePrayer(
                "Yesterday", on: owner, prayed: try days(1, before: now).addingTimeInterval(-3600), in: database)

            let model = HomeListModel(scope: .overdue, database: database, overdueDayThreshold: 1, now: { now })
            model.load()

            #expect(model.lastPrayedLines[older] == HomeModel.lastPrayedText(lastYear, now: now))
            #expect(model.lastPrayedLines[older]?.contains("2039") == true)
            #expect(model.lastPrayedLines[newer] == HomeModel.lastPrayedText(thisYear, now: now))
            #expect(model.lastPrayedLines[newer]?.contains("2040") == false)
            #expect(model.lastPrayedLines[yesterday] == "Last prayed yesterday")
        }
    }

    @Test(arguments: [(1, "1 day"), (0, "1 day"), (-4, "1 day"), (30, "30 days")])
    func `The top line names the day setting, never below 1`(setting: Int, days: String) async throws {
        try await withModel(scope: .unanswered) { _, database in
            let model = HomeListModel(scope: .overdue, database: database, overdueDayThreshold: setting)
            model.load()
            #expect(model.explanation == "You haven't prayed for these in more than \(days).")
        }
    }

    @Test func `A changed day setting counts at the next load`() async throws {
        try await withModel(scope: .unanswered) { _, database in
            try forgetInteractions(in: database)
            let now = try day(2040, 6, 15)
            let id = try overduePrayer(
                "Ten days", on: try card("Sam", database), prayed: try days(10, before: now), in: database)
            var setting = 30
            let model = HomeListModel(scope: .overdue, database: database, overdueDayThreshold: setting, now: { now })
            model.load()
            #expect(ids(model).isEmpty)

            setting = 5
            model.load()
            #expect(ids(model) == [id])
            #expect(model.explanation == "You haven't prayed for these in more than 5 days.")
        }
    }

    @Test(arguments: [CardProtectionMode.lockedVisible, .hidden])
    func `A locked app lists no protected prayer, card or collection`(mode: CardProtectionMode) async throws {
        try await withModel(scope: .unanswered) { _, database in
            try forgetInteractions(in: database)
            let now = try day(2040, 6, 15)
            let secret = try makeCollection("Secret", mode, in: database)
            let id = try overduePrayer(
                "Kept", on: try card("Private", in: secret, database), prayed: try days(90, before: now),
                in: database)
            var unlocked = false
            let model = HomeListModel(
                scope: .overdue, database: database, overdueDayThreshold: 30, isSessionUnlocked: { unlocked },
                now: { now })
            model.load()
            #expect(model.sections == [])

            unlocked = true
            model.load()
            #expect(ids(model) == [id])
            let heading = try #require(listed(model.sections?.first?.collection))
            #expect(heading.name == "Secret")
            #expect(!heading.isLocked)
        }
    }

    @Test func `A failed read of the last prayed dates fails the list`() async throws {
        try await withModel(scope: .overdue) { model, database in
            #expect(!model.loadFailed)
            try database.dbQueue.write { db in
                try db.execute(sql: "ALTER TABLE PrayerInteraction RENAME TO PrayerInteractionUnread")
            }
            model.load()
            #expect(model.loadFailed)
        }
    }

    @Test(arguments: [HomeListScope.unanswered, .activeCards, .answeredOnThisDay])
    func `Other lists have no top line, dates or collection names`(scope: HomeListScope) async throws {
        try await withModel(scope: scope) { model, _ in
            #expect(model.explanation == nil)
            #expect(model.lastPrayedLines.isEmpty)
            #expect((model.sections ?? []).allSatisfy { $0.collection == nil })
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

    private func forgetInteractions(in database: PrayerDatabase) throws {
        try database.dbQueue.write { db in try db.execute(sql: "DELETE FROM PrayerInteraction") }
    }

    private func days(_ count: Int, before now: Date) throws -> Date {
        try #require(Calendar.current.date(byAdding: .day, value: -count, to: now))
    }

    private func card(_ title: String, in box: Int64 = 0, _ database: PrayerDatabase) throws -> Int64 {
        let preferences = AppPreferences(
            defaults: try #require(UserDefaults(suiteName: "HomeListModelTests-\(UUID().uuidString)")))
        return try CardMutations(database: database, preferences: preferences)
            .create(CardDraft(title: title, boxId: box), now: .now).id
    }

    private func overduePrayer(
        _ title: String, on card: Int64, prayed: Date?, in database: PrayerDatabase
    ) throws -> Int64 {
        let id = try PrayerStore(database: database).create(PrayerDraft(prayerCardId: card, title: title), now: .now)
        if let prayed {
            try PrayerInteractionRecorder(database: database).recordPrayed(prayerIds: [id], now: prayed)
        }
        return id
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
