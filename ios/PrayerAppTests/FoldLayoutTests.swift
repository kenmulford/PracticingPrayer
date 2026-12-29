import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

@MainActor
struct FoldLayoutTests {
    // An open Duo held wide and held tall, each with its fold across the middle.
    private static let openWide = CGSize(width: 951, height: 669)
    private static let openTall = CGSize(width: 669, height: 951)
    private nonisolated static let topToBottom = CGRect(x: 455, y: 0, width: 40, height: 669)
    private nonisolated static let leftToRight = CGRect(x: 0, y: 455, width: 669, height: 40)

    @Test(arguments: [UserInterfaceSizeClass.compact, .regular, nil])
    func `Only a regular width with no fold takes large tag titles`(sizeClass: UserInterfaceSizeClass?) {
        #expect(showsLargeTagTitles(horizontalSizeClass: sizeClass, fold: nil) == (sizeClass == .regular))
    }

    @Test(arguments: [topToBottom, leftToRight], [false, true])
    func `A Duo keeps its tag titles, flat or half folded`(frame: CGRect, isHalfFolded: Bool) {
        let fold = FoldLayout.Fold(frame: frame, isHalfFolded: isHalfFolded)

        #expect(!showsLargeTagTitles(horizontalSizeClass: .regular, fold: fold))
    }

    @Test func `Nothing is read before the first geometry`() {
        #expect(FoldLayout() == FoldLayout(arrangement: .oneColumn, fold: nil))
    }

    @Test(
        arguments: [CGSize(width: 440, height: 956), CGSize(width: 466, height: 678)],
        [UserInterfaceSizeClass.compact, nil])
    func `A compact or unknown width is one column`(size: CGSize, sizeClass: UserInterfaceSizeClass?) {
        let layout = FoldLayout.pick(size: size, horizontalSizeClass: sizeClass, fold: nil)

        #expect(layout == FoldLayout(arrangement: .oneColumn, fold: nil))
    }

    // A compact width stays one column however wide the view is.
    @Test func `A wide view at a compact width is one column`() {
        let layout = FoldLayout.pick(
            size: CGSize(width: 1032, height: 1376), horizontalSizeClass: .compact, fold: nil)

        #expect(layout.arrangement == .oneColumn)
    }

    @Test(arguments: [
        (CGSize(width: 1032, height: 1376), FoldLayout.Arrangement.twoColumns),
        (CGSize(width: 1376, height: 1032), .twoColumns),
        (CGSize(width: 800, height: 1000), .twoColumns),
        (CGSize(width: 799, height: 1000), .oneColumn),
    ])
    func `A regular width takes two columns from 800 pt`(size: CGSize, arrangement: FoldLayout.Arrangement) {
        let layout = FoldLayout.pick(size: size, horizontalSizeClass: .regular, fold: nil)

        #expect(layout == FoldLayout(arrangement: arrangement, fold: nil))
    }

    // Without a fold there is nothing to split, so the screen's rule for an open Duo stays out of it.
    @Test func `A screen's rule is ignored without a fold`() {
        let layout = FoldLayout.pick(
            size: Self.openTall, horizontalSizeClass: .regular, fold: nil, openTallRule: .splitAboveAndBelow)

        #expect(layout == FoldLayout(arrangement: .oneColumn, fold: nil))
    }

    @Test(arguments: [false, true], [UserInterfaceSizeClass.compact, .regular, nil])
    func `A top to bottom fold gives two columns`(isHalfFolded: Bool, sizeClass: UserInterfaceSizeClass?) {
        let fold = FoldLayout.Fold(frame: Self.topToBottom, isHalfFolded: isHalfFolded)

        let layout = FoldLayout.pick(
            size: Self.openWide, horizontalSizeClass: sizeClass, fold: fold, openTallRule: .splitAboveAndBelow)

        #expect(layout == FoldLayout(arrangement: .twoColumns, fold: fold))
    }

    @Test(arguments: [nil, FoldLayout.Arrangement.oneColumn, .twoColumns, .splitAboveAndBelow])
    func `A half folded left to right fold splits above and below`(rule: FoldLayout.Arrangement?) {
        let fold = FoldLayout.Fold(frame: Self.leftToRight, isHalfFolded: true)

        let layout = FoldLayout.pick(
            size: Self.openTall, horizontalSizeClass: .regular, fold: fold, openTallRule: rule)

        #expect(layout == FoldLayout(arrangement: .splitAboveAndBelow, fold: fold))
    }

    @Test(arguments: [
        (nil, FoldLayout.Arrangement.oneColumn),
        (FoldLayout.Arrangement.splitAboveAndBelow, .splitAboveAndBelow),
        (.twoColumns, .twoColumns),
    ])
    func `A flat left to right fold gives the screen's rule`(
        rule: FoldLayout.Arrangement?, arrangement: FoldLayout.Arrangement
    ) {
        let fold = FoldLayout.Fold(frame: Self.leftToRight, isHalfFolded: false)

        let layout = FoldLayout.pick(
            size: Self.openTall, horizontalSizeClass: .regular, fold: fold, openTallRule: rule)

        #expect(layout == FoldLayout(arrangement: arrangement, fold: fold))
    }

    @Test(arguments: [false, true])
    func `Only a regular width holds two columns at a top to bottom fold`(isHalfFolded: Bool) {
        let fold = FoldLayout.Fold(frame: Self.topToBottom, isHalfFolded: isHalfFolded)

        #expect(FoldLayout.isBesideFold(horizontalSizeClass: .regular, fold: fold))
        #expect(!FoldLayout.isBesideFold(horizontalSizeClass: .compact, fold: fold))
    }

    @Test func `No fold and a left to right fold hold no columns at it`() {
        let fold = FoldLayout.Fold(frame: Self.leftToRight, isHalfFolded: true)

        #expect(!FoldLayout.isBesideFold(horizontalSizeClass: .regular, fold: nil))
        #expect(!FoldLayout.isBesideFold(horizontalSizeClass: .regular, fold: fold))
    }

    @Test(arguments: [
        (Bool?.none, false, false, false), (nil, true, false, false), (false, false, false, false),
        (false, true, false, true), (false, true, true, false), (true, true, false, false),
        (true, false, false, false),
    ])
    func `A split view is built again only when the window opens flat into two columns at the fold`(
        wasBesideFold: Bool?, isBesideFold: Bool, isHalfFolded: Bool, rebuilds: Bool
    ) {
        let rebuilt = FoldLayout.rebuildsColumns(
            wasBesideFold: wasBesideFold, isBesideFold: isBesideFold, isHalfFolded: isHalfFolded)

        #expect(rebuilt == rebuilds)
    }

    @Test(arguments: [
        (topToBottom, true, UserInterfaceSizeClass.regular, CGFloat(20)), (topToBottom, false, .regular, 0),
        (topToBottom, true, .compact, 0), (leftToRight, true, .regular, 0),
    ])
    func `Only a half folded column beside the fold gives bar room`(
        frame: CGRect, isHalfFolded: Bool, sizeClass: UserInterfaceSizeClass, room: CGFloat
    ) {
        let fold = FoldLayout.Fold(frame: frame, isHalfFolded: isHalfFolded)

        #expect(FoldLayout.barRoom(horizontalSizeClass: sizeClass, fold: fold) == room)
        #expect(FoldLayout.barRoom(horizontalSizeClass: sizeClass, fold: nil) == 0)
    }

    @Test(arguments: [LayoutDirection.leftToRight, .rightToLeft])
    func `Bar room comes off the navigation controller's side at the fold`(direction: LayoutDirection) async throws {
        let input = BarRoomInput()
        let navigation = UINavigationController(
            rootViewController: UIHostingController(rootView: BarRoomHost(input: input, direction: direction)))
        let window = try hostedWindow(navigation)
        defer { window.isHidden = true }

        func expectRoom(_ room: CGFloat) async throws {
            let expected = UIEdgeInsets(
                top: 0, left: direction == .rightToLeft ? -room : 0, bottom: 0,
                right: direction == .rightToLeft ? 0 : -room)
            for _ in 0..<100 where navigation.additionalSafeAreaInsets != expected {
                try await Task.sleep(for: .milliseconds(20))
            }
            #expect(navigation.additionalSafeAreaInsets == expected)
        }

        try await expectRoom(20)
        input.room = 0
        try await expectRoom(0)
        input.room = 20
        try await expectRoom(20)
        // As a collapsed split view shows the open page over the list.
        navigation.pushViewController(UIViewController(), animated: false)
        try await expectRoom(0)
        navigation.popViewController(animated: false)
        try await expectRoom(20)
    }

    // A half folded column's margin is negative, and a negative safe area padding is ignored.
    @Test(arguments: [(4.0, 24.0), (0.0, 20.0), (-16.0, 4.0)])
    func `A fold margin adds to or takes from the inset around a column`(margin: CGFloat, held: CGFloat) async throws {
        var trailing: CGFloat?
        let controller = UIHostingController(
            rootView: Color.clear
                .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).maxX } action: { trailing = $0 }
                .foldMargin(.trailing, margin))
        controller.additionalSafeAreaInsets.right = 20
        let window = try hostedWindow(controller)
        defer { window.isHidden = true }

        for _ in 0..<100 where trailing != window.bounds.maxX - held {
            try await Task.sleep(for: .milliseconds(20))
        }
        #expect(trailing == window.bounds.maxX - held)
    }

    @Test func `The reported layout follows the view's width and size class`() async throws {
        let input = ReaderInput()
        var reported: [FoldLayout] = []
        let window = try hostedWindow(
            UIHostingController(rootView: ReaderHost(input: input) { reported.append($0) }))
        defer { window.isHidden = true }

        func expectReported(_ arrangement: FoldLayout.Arrangement) async throws {
            for _ in 0..<100 where reported.last?.arrangement != arrangement {
                try await Task.sleep(for: .milliseconds(20))
            }
            #expect(reported.last?.arrangement == arrangement)
        }

        try await expectReported(.twoColumns)
        input.width = 700
        try await expectReported(.oneColumn)
        input.width = 900
        try await expectReported(.twoColumns)
        input.sizeClass = .compact
        try await expectReported(.oneColumn)
    }
}

@MainActor @Observable
private final class BarRoomInput {
    var room: CGFloat = 20
}

private struct BarRoomHost: View {
    let input: BarRoomInput
    let direction: LayoutDirection

    var body: some View {
        Color.clear
            .background(FoldBarRoom(room: input.room))
            .environment(\.layoutDirection, direction)
    }
}

@MainActor @Observable
private final class ReaderInput {
    var width: CGFloat = 900
    var sizeClass: UserInterfaceSizeClass? = .regular
}

private struct ReaderHost: View {
    let input: ReaderInput
    let report: (FoldLayout) -> Void

    var body: some View {
        Color.clear
            .frame(width: input.width, height: 400)
            .onFoldLayoutChange(action: report)
            .environment(\.horizontalSizeClass, input.sizeClass)
    }
}
