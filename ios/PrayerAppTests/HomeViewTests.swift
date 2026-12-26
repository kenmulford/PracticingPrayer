import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

private func openFixture() throws -> (PrayerDatabase, URL) {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("HomeViewTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    return (try PrayerDatabase(path: copy.path), copy)
}

@MainActor
struct HomeViewTests {
    private let locale = Locale(identifier: "en_US")
    private var calendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .gmt
        return calendar
    }

    private func moment(_ year: Int, _ month: Int, _ day: Int, _ hour: Int, _ minute: Int) throws -> Date {
        try #require(
            calendar.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute)))
    }

    @Test(arguments: [
        (25, 0, 10, "Last prayed today"),
        (24, 23, 59, "Last prayed yesterday"),
        (24, 0, 0, "Last prayed yesterday"),
        (23, 23, 59, "Last prayed December 23"),
        (3, 12, 0, "Last prayed December 3"),
    ])
    func `The last prayed line goes by calendar day`(day: Int, hour: Int, minute: Int, text: String) throws {
        #expect(
            HomeModel.lastPrayedText(
                try moment(2026, 12, day, hour, minute), now: try moment(2026, 12, 25, 0, 30),
                calendar: calendar, locale: locale) == text)
    }

    @Test func `A day in another year carries its year`() throws {
        #expect(
            HomeModel.lastPrayedText(
                try moment(2025, 12, 3, 12, 0), now: try moment(2026, 12, 25, 12, 0),
                calendar: calendar, locale: locale) == "Last prayed December 3, 2025")
    }

    @Test func `The last day of last year is yesterday on New Year's Day`() throws {
        #expect(
            HomeModel.lastPrayedText(
                try moment(2026, 12, 31, 22, 0), now: try moment(2027, 1, 1, 8, 0),
                calendar: calendar, locale: locale) == "Last prayed yesterday")
    }

    @Test func `Nothing prayed says so`() throws {
        #expect(
            HomeModel.lastPrayedText(nil, now: try moment(2026, 12, 25, 12, 0), calendar: calendar, locale: locale)
                == "Not prayed yet")
    }

    @Test(arguments: [(0, "0 prayers"), (1, "1 prayer"), (5, "5 prayers")])
    func `A prayer count names prayers`(count: Int, text: String) {
        #expect(HomeModel.countText(count, of: .prayers) == text)
    }

    @Test(arguments: [(0, "0 cards"), (1, "1 card"), (6, "6 cards")])
    func `A card count names cards`(count: Int, text: String) {
        #expect(HomeModel.countText(count, of: .cards) == text)
    }

    @Test func loadReadsFixtureMetrics() async throws {
        let (database, copy) = try openFixture()
        defer { try? FileManager.default.removeItem(at: copy) }
        let now = Date.now
        let model = HomeModel()
        await model.load { try database.homeMetrics(now: now, isSessionUnlocked: false) }
        let expected = try database.homeMetrics(now: now, isSessionUnlocked: false)
        #expect(model.metrics == expected)
        #expect(!model.loadFailed)
    }

    @Test func `A read moves the date Home shows`() async throws {
        let (database, copy) = try openFixture()
        defer { try? FileManager.default.removeItem(at: copy) }
        let model = HomeModel()
        let before = Date.now
        await model.load { try database.homeMetrics(now: .now, isSessionUnlocked: false) }
        #expect(model.readAt >= before)
    }

    @Test func loadFailureKeepsZeroMetrics() async {
        let model = HomeModel()
        await model.load { throw PrayerDatabaseError.notADatabase }
        #expect(model.loadFailed)
        #expect(model.metrics.unanswered == 0)
        #expect(model.metrics.overdue.isEmpty)
        #expect(model.metrics.lastPrayed == nil)
    }

    @Test func retryAfterFailureClearsFlag() async throws {
        let (database, copy) = try openFixture()
        defer { try? FileManager.default.removeItem(at: copy) }
        let model = HomeModel()
        await model.load { throw PrayerDatabaseError.notADatabase }
        #expect(model.loadFailed)
        await model.load { try database.homeMetrics(now: .now, isSessionUnlocked: false) }
        #expect(!model.loadFailed)
    }
}
