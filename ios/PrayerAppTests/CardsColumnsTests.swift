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

struct CardsSplitTests {
    @Test func `A compact width shares the two-column view at the system's width`() {
        let split = CardsSplit.pick(horizontalSizeClass: .compact, fold: nil)
        #expect(split == CardsSplit(hasTwoColumns: true, leadingWidth: nil, foldMargin: 0))
    }

    @Test func `A regular width with no fold keeps three columns`() {
        let split = CardsSplit.pick(horizontalSizeClass: .regular, fold: nil)
        #expect(!split.hasTwoColumns)
    }

    // The fold is 40 pt around x 475, and the system's margin is 16 pt, so 4 pt more keeps 20 pt from its middle.
    @Test(arguments: [false, true])
    func `Held wide, the columns meet in the middle of the fold`(isHalfFolded: Bool) {
        let fold = FoldLayout.Fold(
            frame: CGRect(x: 455, y: 0, width: 40, height: 669), isHalfFolded: isHalfFolded)
        let split = CardsSplit.pick(horizontalSizeClass: .regular, fold: fold)
        #expect(split == CardsSplit(hasTwoColumns: true, leadingWidth: 475, foldMargin: 4))
    }

    @Test func `Flat and held tall, the collections column is 280 pt`() {
        let fold = FoldLayout.Fold(frame: CGRect(x: 0, y: 455, width: 669, height: 40), isHalfFolded: false)
        let split = CardsSplit.pick(horizontalSizeClass: .regular, fold: fold)
        #expect(split == CardsSplit(hasTwoColumns: true, leadingWidth: 280, foldMargin: 0))
    }

    @Test func `Half folded and held tall, Cards splits above and below`() {
        let fold = FoldLayout.Fold(frame: CGRect(x: 0, y: 455, width: 669, height: 40), isHalfFolded: true)
        let split = CardsSplit.pick(horizontalSizeClass: .regular, fold: fold)
        #expect(split.isAboveAndBelow)
    }
}
