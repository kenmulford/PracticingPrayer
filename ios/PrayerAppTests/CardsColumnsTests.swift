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
        let columns = CardsColumns.pick(width: width, isTabSidebarOpen: false, textSize: .large)
        #expect(columns.visibility == .all)
        #expect(columns.collectionsWidth == collections)
        #expect(columns.cardsWidth == cards)
    }

    @Test func `A view narrower than 1032 pt shows the cards list beside the page at the system's widths`() {
        let columns = CardsColumns.pick(width: 1031, isTabSidebarOpen: false, textSize: .large)
        #expect(columns.visibility == .doubleColumn)
        #expect(columns.collectionsWidth == nil)
        #expect(columns.cardsWidth == nil)
    }

    // Only the collections column offers Add Card and the tour's tip to a person with no cards.
    @Test(arguments: [CGFloat(820), 1031], [false, true])
    func `With no cards a narrow view shows the collections column unless the tab sidebar is open`(
        width: CGFloat, isTabSidebarOpen: Bool
    ) {
        let columns = CardsColumns.pick(
            width: width, isTabSidebarOpen: isTabSidebarOpen, textSize: .large, hasNoCards: true)
        #expect(columns.visibility == (isTabSidebarOpen ? .doubleColumn : .all))
    }

    @Test(arguments: [CGFloat(1376), 1032, 1031])
    func `An open tab sidebar hides the collections column`(width: CGFloat) {
        let columns = CardsColumns.pick(width: width, isTabSidebarOpen: true, textSize: .large)
        #expect(columns.visibility == .doubleColumn)
    }

    // The word "Collections" is 311 pt wide as a large title at the largest size.
    @Test(
        arguments: [CGFloat(820), 1032, 1376],
        [DynamicTypeSize.accessibility1, .accessibility3])
    func `An accessibility text size widens the collections column for its title`(width: CGFloat, textSize: DynamicTypeSize) {
        let columns = CardsColumns.pick(width: width, isTabSidebarOpen: false, textSize: textSize)
        let usual = CardsColumns.pick(width: width, isTabSidebarOpen: false, textSize: .large)

        #expect(columns.collectionsWidth == 360)
        #expect(columns.cardsWidth == usual.cardsWidth)
        #expect(columns.visibility == usual.visibility)
    }

    @Test(arguments: [CGFloat(820), 1031], [DynamicTypeSize.accessibility4, .accessibility5])
    func `The two largest sizes widen a narrow view's cards column for its title`(
        width: CGFloat, textSize: DynamicTypeSize
    ) {
        let columns = CardsColumns.pick(width: width, isTabSidebarOpen: false, textSize: textSize)

        #expect(columns.cardsWidth == 400)
        #expect(columns.visibility == .doubleColumn)
    }

    @Test(arguments: [CGFloat(1032), 1376], [DynamicTypeSize.accessibility4, .accessibility5])
    func `From 1032 pt the largest sizes keep the cards column's width`(width: CGFloat, textSize: DynamicTypeSize) {
        let columns = CardsColumns.pick(width: width, isTabSidebarOpen: false, textSize: textSize)
        let usual = CardsColumns.pick(width: width, isTabSidebarOpen: false, textSize: .large)

        #expect(columns.cardsWidth == usual.cardsWidth)
    }

    @Test func `The largest size short of accessibility keeps the usual widths`() {
        let columns = CardsColumns.pick(width: 1032, isTabSidebarOpen: false, textSize: .xxxLarge)

        #expect(columns.collectionsWidth == 300)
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
    // Half folded, the system adds 20 pt of its own: the trailing column takes it back from its content, and the
    // leading column from its navigation controller.
    @Test(arguments: [(false, 4.0, 0.0), (true, -16.0, 20.0)])
    func `Held wide, the columns meet in the middle of the fold`(
        isHalfFolded: Bool, margin: CGFloat, barRoom: CGFloat
    ) {
        let fold = FoldLayout.Fold(
            frame: CGRect(x: 455, y: 0, width: 40, height: 669), isHalfFolded: isHalfFolded)
        let split = CardsSplit.pick(horizontalSizeClass: .regular, fold: fold)
        #expect(split == CardsSplit(hasTwoColumns: true, leadingWidth: 475, foldMargin: margin, barRoom: barRoom))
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
