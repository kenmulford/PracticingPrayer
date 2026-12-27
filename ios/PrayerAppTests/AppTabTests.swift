import Foundation
import Testing
@testable import PrayerApp

@Suite struct AppTabTests {
    @Test func cardsTitleIsCollections() {
        #expect(String(localized: AppTab.cards.title) == "Collections")
        #expect(String(localized: AppTab.cards.label) == "Cards")
    }

    @Test func `A closed page takes the pages over it`() {
        var path: [CardsRoute] = [.tagPrayers(id: 1), .card(id: 2), .prayer(id: 3)]
        path.close { $0 == .card(id: 2) }
        #expect(path == [.tagPrayers(id: 1)])
        path.close { $0 == .card(id: 2) }
        #expect(path == [.tagPrayers(id: 1)])
    }
}
