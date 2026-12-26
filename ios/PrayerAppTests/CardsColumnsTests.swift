import SwiftUI
import Testing
@testable import PrayerApp

struct CardsColumnsTests {
    @Test(arguments: [
        (CGFloat(1376), CGFloat(320), CGFloat(420)),
        (1372, 320, 420),
        (1371, 300, 370),
        (1032, 300, 370),
    ])
    func `A wide view shows all three columns at set widths`(width: CGFloat, collections: CGFloat, cards: CGFloat) {
        let columns = CardsColumns.pick(width: width, isTabSidebarOpen: false)
        #expect(columns.visibility == .all)
        #expect(columns.collectionsWidth == collections)
        #expect(columns.cardsWidth == cards)
    }

    @Test func `A view narrower than 1032 pt keeps the system's columns`() {
        let columns = CardsColumns.pick(width: 1031, isTabSidebarOpen: false)
        #expect(columns.visibility == .automatic)
        #expect(columns.collectionsWidth == nil)
        #expect(columns.cardsWidth == nil)
    }

    @Test(arguments: [CGFloat(1376), 1032, 1031])
    func `An open tab sidebar hides the collections column`(width: CGFloat) {
        let columns = CardsColumns.pick(width: width, isTabSidebarOpen: true)
        #expect(columns.visibility == .doubleColumn)
    }
}
