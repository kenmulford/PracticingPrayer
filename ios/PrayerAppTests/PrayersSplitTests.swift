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
    func `With no fold iPad's split view is left to the system`(sizeClass: UserInterfaceSizeClass) {
        let split = PrayersSplit.pick(size: wide, horizontalSizeClass: sizeClass, fold: nil, idiom: .pad)

        #expect(split == PrayersSplit(arrangement: .columns, leadingWidth: nil, foldMargin: 0, isBalanced: false))
    }

    // Unfolding widens the window before the fold is read, and a system-style split view shown then stays over
    // the open prayer.
    @Test(arguments: [UserInterfaceSizeClass.compact, .regular])
    func `A phone's split view is balanced before a fold is read`(sizeClass: UserInterfaceSizeClass) {
        let split = PrayersSplit.pick(size: wide, horizontalSizeClass: sizeClass, fold: nil, idiom: .phone)

        #expect(split == PrayersSplit(isBalanced: true))
    }

    @Test(arguments: [
        CGSize(width: 800, height: 1000), CGSize(width: 820, height: 1180), CGSize(width: 1032, height: 1376),
    ])
    func `Held tall and 800 pt wide or more, iPad holds both columns`(size: CGSize) {
        let split = PrayersSplit.pick(size: size, horizontalSizeClass: .regular, fold: nil, idiom: .pad)

        #expect(split == PrayersSplit(arrangement: .columns, leadingWidth: 420, foldMargin: 0, isBalanced: true))
    }

    @Test(arguments: [
        (CGSize(width: 744, height: 1133), UserInterfaceSizeClass.regular),
        (CGSize(width: 799, height: 1180), .regular),
        (CGSize(width: 820, height: 1180), .compact),
        (CGSize(width: 1180, height: 820), .regular),
        (CGSize(width: 1000, height: 1000), .regular),
    ])
    func `Narrow, compact or landscape, iPad's split view is left to the system`(
        size: CGSize, sizeClass: UserInterfaceSizeClass
    ) {
        let split = PrayersSplit.pick(size: size, horizontalSizeClass: sizeClass, fold: nil, idiom: .pad)

        #expect(split == PrayersSplit())
    }

    // The fold is 40 pt around x 475, and the system's margin is 16 pt, so 4 pt more keeps 20 pt from its middle.
    @Test(arguments: [false, true])
    func `Held wide, the columns meet in the middle of the fold`(isHalfFolded: Bool) {
        let fold = FoldLayout.Fold(frame: CGRect(x: 455, y: 0, width: 40, height: 669), isHalfFolded: isHalfFolded)

        let split = PrayersSplit.pick(size: wide, horizontalSizeClass: .regular, fold: fold, idiom: .phone)

        #expect(split == PrayersSplit(arrangement: .columns, leadingWidth: 475, foldMargin: 4, isBalanced: true))
    }

    @Test func `Flat and held tall, Prayers is one column`() {
        let split = PrayersSplit.pick(
            size: tall, horizontalSizeClass: .regular, fold: acrossFold(isHalfFolded: false), idiom: .phone)

        #expect(split.arrangement == .stack)
    }

    @Test func `Half folded and held tall, Prayers splits above and below`() {
        let split = PrayersSplit.pick(
            size: tall, horizontalSizeClass: .regular, fold: acrossFold(isHalfFolded: true), idiom: .phone)

        #expect(split.arrangement == .aboveAndBelow)
    }

    // The width class can change before the fold is read again.
    @Test func `A compact width with the open Duo's fold still read keeps the split view`() {
        let split = PrayersSplit.pick(
            size: tall, horizontalSizeClass: .compact, fold: acrossFold(isHalfFolded: false), idiom: .phone)

        #expect(split.arrangement == .columns)
        #expect(split.leadingWidth == nil)
    }

    @Test func `The lists are rebuilt when the arrangement changes`() {
        #expect(PrayersSplit(arrangement: .stack).rebuilds(PrayersSplit()))
        #expect(!PrayersSplit(leadingWidth: 475, foldMargin: 4).rebuilds(PrayersSplit()))
        #expect(!PrayersSplit().rebuilds(nil))
    }

    @Test func `The lists are rebuilt when only the style changes`() {
        #expect(PrayersSplit(isBalanced: true).rebuilds(PrayersSplit()))
        #expect(PrayersSplit().rebuilds(PrayersSplit(isBalanced: true)))
    }
}
