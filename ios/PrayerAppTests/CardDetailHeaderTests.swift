import Foundation
import Testing
@testable import PrayerApp

@MainActor
struct CardDetailHeaderTests {
    private let locale = Locale(identifier: "en_US")
    private var calendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .gmt
        return calendar
    }

    private func day(_ year: Int, _ month: Int, _ day: Int) throws -> Date {
        try #require(calendar.date(from: DateComponents(year: year, month: month, day: day, hour: 12)))
    }

    @Test(arguments: [
        (false, 2026, "Last prayed December 3"),
        (false, 2025, "Last prayed December 3, 2025"),
        (true, 2026, "Prayed Dec 3"),
        (true, 2025, "Prayed Dec 3, 2025"),
    ])
    func `The header date is the month and day, with the year when it is another year`(
        isAccessibilitySize: Bool, year: Int, text: String
    ) throws {
        #expect(
            CardDetailHeader.lastPrayedText(
                try day(year, 12, 3), now: try day(2026, 12, 26), isAccessibilitySize: isAccessibilitySize,
                calendar: calendar, locale: locale) == text)
    }

    @Test(arguments: [false, true])
    func `A card never prayed says so`(isAccessibilitySize: Bool) throws {
        #expect(
            CardDetailHeader.lastPrayedText(
                nil, now: try day(2026, 12, 26), isAccessibilitySize: isAccessibilitySize,
                calendar: calendar, locale: locale) == "Not prayed yet")
    }

    @Test func `VoiceOver reads the name, Hidden, Favorite, collection and last prayed in order`() {
        #expect(
            CardDetailHeader.voiceOverLabel(
                name: "Sarah", isHidden: true, isFavorite: true, collectionName: "Church",
                lastPrayed: "Not prayed yet") == "Sarah, Hidden, Favorite, Church, Not prayed yet")
    }

    @Test func `VoiceOver leaves out what the header does not show`() {
        #expect(
            CardDetailHeader.voiceOverLabel(
                name: "Sarah", isHidden: false, isFavorite: false, collectionName: "",
                lastPrayed: "Not prayed yet") == "Sarah, Not prayed yet")
    }

    @Test(arguments: [
        (CGFloat(0), CGFloat(80), false),
        (79, 80, false),
        (80, 80, true),
        (400, 80, true),
        // Not measured yet.
        (50, 0, false),
    ])
    func `The name moves into the top bar once the whole header has scrolled away`(
        offset: CGFloat, headerBottom: CGFloat, moved: Bool
    ) {
        #expect(CardDetailHeader.hasScrolledAway(offset: offset, headerBottom: headerBottom) == moved)
    }
}
