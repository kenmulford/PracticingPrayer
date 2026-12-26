import SwiftUI
import Testing
@testable import PrayerApp

struct PrayersSplitTests {
    // An open Duo, held wide and held tall.
    private let wide = CGSize(width: 951, height: 669)
    private let tall = CGSize(width: 669, height: 951)

    private func acrossFold(isHalfFolded: Bool) -> FoldLayout.Fold {
        FoldLayout.Fold(frame: CGRect(x: 0, y: 455, width: 669, height: 40), isHalfFolded: isHalfFolded)
    }

    @Test(arguments: [UserInterfaceSizeClass.compact, .regular])
    func `With no fold the split view is left to the system`(sizeClass: UserInterfaceSizeClass) {
        let split = PrayersSplit.pick(size: wide, horizontalSizeClass: sizeClass, fold: nil)

        #expect(split == PrayersSplit(arrangement: .columns, leadingWidth: nil, foldMargin: 0, isBalanced: false))
    }

    // The fold is 40 pt around x 475, and the system's margin is 16 pt, so 4 pt more keeps 20 pt from its middle.
    @Test(arguments: [false, true])
    func `Held wide, the columns meet in the middle of the fold`(isHalfFolded: Bool) {
        let fold = FoldLayout.Fold(frame: CGRect(x: 455, y: 0, width: 40, height: 669), isHalfFolded: isHalfFolded)

        let split = PrayersSplit.pick(size: wide, horizontalSizeClass: .regular, fold: fold)

        #expect(split == PrayersSplit(arrangement: .columns, leadingWidth: 475, foldMargin: 4, isBalanced: true))
    }

    @Test func `Flat and held tall, Prayers is one column`() {
        let split = PrayersSplit.pick(size: tall, horizontalSizeClass: .regular, fold: acrossFold(isHalfFolded: false))

        #expect(split.arrangement == .stack)
    }

    @Test func `Half folded and held tall, Prayers splits above and below`() {
        let split = PrayersSplit.pick(size: tall, horizontalSizeClass: .regular, fold: acrossFold(isHalfFolded: true))

        #expect(split.arrangement == .aboveAndBelow)
    }

    // The width class can change before the fold is read again.
    @Test func `A compact width with the open Duo's fold still read keeps the split view`() {
        let split = PrayersSplit.pick(size: tall, horizontalSizeClass: .compact, fold: acrossFold(isHalfFolded: false))

        #expect(split.arrangement == .columns)
        #expect(split.leadingWidth == nil)
    }

    // A style that came and went would rebuild both columns on every fold.
    @Test func `A split view that has met a fold stays balanced`() {
        let shown = PrayersSplit(leadingWidth: 475, foldMargin: 4, isBalanced: true)

        let closed = PrayersSplit().following(shown)

        #expect(closed == PrayersSplit(isBalanced: true))
        #expect(!closed.rebuilds(shown))
    }

    @Test func `The lists are rebuilt when the arrangement or the style changes`() {
        #expect(PrayersSplit(arrangement: .stack).rebuilds(PrayersSplit()))
        #expect(PrayersSplit(isBalanced: true).rebuilds(PrayersSplit()))
        #expect(!PrayersSplit(leadingWidth: 475, foldMargin: 4).rebuilds(PrayersSplit()))
        #expect(!PrayersSplit().rebuilds(nil))
    }
}
