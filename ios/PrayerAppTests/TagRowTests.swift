import Testing
@testable import PrayerApp

struct TagRowTests {
    @Test(arguments: [(0, "0 prayers"), (1, "1 prayer"), (4, "4 prayers")])
    func `Count text says what the number counts`(count: Int, expected: String) {
        #expect(TagRow.countText(count) == expected)
    }
}
