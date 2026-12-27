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

    private func pick(
        size: CGSize, sizeClass: UserInterfaceSizeClass = .regular, fold: FoldLayout.Fold? = nil,
        idiom: UIUserInterfaceIdiom = .pad, isTabSidebarOpen: Bool = false, textSize: DynamicTypeSize = .large
    ) -> PrayersSplit {
        PrayersSplit.pick(
            size: size, horizontalSizeClass: sizeClass, fold: fold, idiom: idiom, isTabSidebarOpen: isTabSidebarOpen,
            textSize: textSize)
    }

    @Test(arguments: [UserInterfaceSizeClass.compact, .regular])
    func `With no fold iPad's split view is left to the system`(sizeClass: UserInterfaceSizeClass) {
        let split = pick(size: wide, sizeClass: sizeClass)

        #expect(split == PrayersSplit(arrangement: .columns, leadingWidth: nil, foldMargin: 0, isBalanced: false))
    }

    // Unfolding widens the window before the fold is read, and a system-style split view shown then stays over
    // the open prayer.
    @Test(arguments: [UserInterfaceSizeClass.compact, .regular])
    func `A phone's split view is balanced before a fold is read`(sizeClass: UserInterfaceSizeClass) {
        let split = pick(size: wide, sizeClass: sizeClass, idiom: .phone)

        #expect(split == PrayersSplit(isBalanced: true))
    }

    @Test(arguments: [
        CGSize(width: 800, height: 1000), CGSize(width: 820, height: 1180), CGSize(width: 1032, height: 1376),
    ])
    func `Held tall and 800 pt wide or more, iPad holds both columns`(size: CGSize) {
        let split = pick(size: size)

        #expect(split == PrayersSplit(arrangement: .columns, leadingWidth: 420, foldMargin: 0, isBalanced: true))
    }

    @Test(
        arguments: [
            (CGSize(width: 744, height: 1133), UserInterfaceSizeClass.regular),
            (CGSize(width: 799, height: 1180), .regular),
            (CGSize(width: 820, height: 1180), .compact),
            (CGSize(width: 1180, height: 820), .regular),
            (CGSize(width: 1000, height: 1000), .regular),
        ], [DynamicTypeSize.large, .xxxLarge])
    func `Narrow, compact or landscape, iPad's split view is left to the system`(
        view: (size: CGSize, sizeClass: UserInterfaceSizeClass), textSize: DynamicTypeSize
    ) {
        let split = pick(size: view.size, sizeClass: view.sizeClass, textSize: textSize)

        #expect(split == PrayersSplit())
    }

    @Test(
        arguments: [
            CGSize(width: 800, height: 600), CGSize(width: 1180, height: 820), CGSize(width: 1376, height: 1032),
            CGSize(width: 1000, height: 1000),
        ], [DynamicTypeSize.accessibility1, .accessibility5])
    func `Held wide at an accessibility text size, iPad holds both columns`(size: CGSize, textSize: DynamicTypeSize) {
        let split = pick(size: size, textSize: textSize)

        #expect(split == PrayersSplit(arrangement: .columns, leadingWidth: 420, foldMargin: 0, isBalanced: true))
    }

    @Test(
        arguments: [
            CGSize(width: 800, height: 600), CGSize(width: 1180, height: 820), CGSize(width: 1376, height: 1032),
        ], [DynamicTypeSize.xSmall, .large, .accessibility5])
    func `Held wide beside an open tab sidebar, iPad holds both columns`(size: CGSize, textSize: DynamicTypeSize) {
        let split = pick(size: size, isTabSidebarOpen: true, textSize: textSize)

        #expect(split == PrayersSplit(arrangement: .columns, leadingWidth: 420, foldMargin: 0, isBalanced: true))
    }

    @Test(arguments: [
        (CGSize(width: 440, height: 956), UserInterfaceSizeClass.compact),
        (CGSize(width: 1180, height: 820), .compact),
        (CGSize(width: 744, height: 1133), .regular),
        (CGSize(width: 799, height: 600), .regular),
    ])
    func `Compact or narrow, an accessibility size and an open sidebar leave the split view to the system`(
        size: CGSize, sizeClass: UserInterfaceSizeClass
    ) {
        let split = pick(size: size, sizeClass: sizeClass, isTabSidebarOpen: true, textSize: .accessibility5)

        #expect(split == PrayersSplit())
    }

    // Each result is what the same view and fold get at a standard size with the sidebar closed.
    @Test(arguments: [
        (
            CGRect(x: 455, y: 0, width: 40, height: 669), false, UserInterfaceSizeClass.regular,
            PrayersSplit(leadingWidth: 475, foldMargin: 4, isBalanced: true)
        ),
        (
            CGRect(x: 455, y: 0, width: 40, height: 669), true, .regular,
            PrayersSplit(leadingWidth: 475, foldMargin: -16, isBalanced: true)
        ),
        (
            CGRect(x: 0, y: 455, width: 669, height: 40), false, .regular,
            PrayersSplit(arrangement: .stack, isBalanced: true)
        ),
        (
            CGRect(x: 0, y: 455, width: 669, height: 40), true, .regular,
            PrayersSplit(arrangement: .aboveAndBelow, isBalanced: true)
        ),
        (CGRect(x: 0, y: 455, width: 669, height: 40), false, .compact, PrayersSplit(isBalanced: true)),
    ])
    func `An accessibility size and an open sidebar leave the Duo's fold layouts alone`(
        frame: CGRect, isHalfFolded: Bool, sizeClass: UserInterfaceSizeClass, expected: PrayersSplit
    ) {
        let split = pick(
            size: frame.height > frame.width ? wide : tall, sizeClass: sizeClass,
            fold: FoldLayout.Fold(frame: frame, isHalfFolded: isHalfFolded), idiom: .phone, isTabSidebarOpen: true,
            textSize: .accessibility5)

        #expect(split == expected)
    }

    // The fold is 40 pt around x 475, and the system's margin is 16 pt, so 4 pt more keeps 20 pt from its middle.
    // Half folded, the system adds 20 pt of its own, and the column takes it back.
    @Test(arguments: [(false, 4.0), (true, -16.0)])
    func `Held wide, the columns meet in the middle of the fold`(isHalfFolded: Bool, margin: CGFloat) {
        let fold = FoldLayout.Fold(frame: CGRect(x: 455, y: 0, width: 40, height: 669), isHalfFolded: isHalfFolded)

        let split = pick(size: wide, fold: fold, idiom: .phone)

        #expect(split == PrayersSplit(arrangement: .columns, leadingWidth: 475, foldMargin: margin, isBalanced: true))
    }

    @Test func `Flat and held tall, Prayers is one column`() {
        let split = pick(size: tall, fold: acrossFold(isHalfFolded: false), idiom: .phone)

        #expect(split.arrangement == .stack)
    }

    @Test func `Half folded and held tall, Prayers splits above and below`() {
        let split = pick(size: tall, fold: acrossFold(isHalfFolded: true), idiom: .phone)

        #expect(split.arrangement == .aboveAndBelow)
    }

    // The width class can change before the fold is read again.
    @Test func `A compact width with the open Duo's fold still read keeps the split view`() {
        let split = pick(size: tall, sizeClass: .compact, fold: acrossFold(isHalfFolded: false), idiom: .phone)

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
