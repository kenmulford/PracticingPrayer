import Testing
@testable import PrayerApp

@MainActor
struct ChooseCardsSheetTests {
    @Test(arguments: [(0, ""), (1, "1 selected"), (2, "2 selected")])
    func `Subtitle counts the selected cards and is empty with none`(count: Int, subtitle: String) {
        #expect(ChooseCardsSheet.subtitle(forSelected: count) == subtitle)
    }
}
