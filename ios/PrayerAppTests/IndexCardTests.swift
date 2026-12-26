import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

@MainActor
struct IndexCardTests {
    @Test func `The header above lines rounds the top and has the red rule`() {
        #expect(
            IndexCardRow.pick(isHeader: true, isFirst: true, isLast: false)
                == IndexCardRow(roundsTop: true, roundsBottom: false, rule: .red))
    }

    @Test func `A middle line has square corners and the blue rule`() {
        #expect(
            IndexCardRow.pick(isHeader: false, isFirst: false, isLast: false)
                == IndexCardRow(roundsTop: false, roundsBottom: false, rule: .blue))
    }

    @Test func `The last line rounds the bottom and has no rule`() {
        #expect(
            IndexCardRow.pick(isHeader: false, isFirst: false, isLast: true)
                == IndexCardRow(roundsTop: false, roundsBottom: true, rule: nil))
    }

    @Test func `A header with no lines has all four corners and keeps the red rule`() {
        #expect(
            IndexCardRow.pick(isHeader: true, isFirst: true, isLast: true)
                == IndexCardRow(roundsTop: true, roundsBottom: true, rule: .red))
    }

    @Test func `A line that is the only row has all four corners and no rule`() {
        #expect(
            IndexCardRow.pick(isHeader: false, isFirst: true, isLast: true)
                == IndexCardRow(roundsTop: true, roundsBottom: true, rule: nil))
    }

    // The header's bottom inset holds its 8 pt and the 2 pt rule.
    @Test(arguments: [
        (false, false, false, EdgeInsets(top: 11, leading: 18, bottom: 11, trailing: 18)),
        (false, true, false, EdgeInsets(top: 11, leading: 10, bottom: 11, trailing: 10)),
        (false, false, true, EdgeInsets(top: 8, leading: 18, bottom: 8, trailing: 18)),
        (true, false, false, EdgeInsets(top: 13, leading: 18, bottom: 10, trailing: 18)),
        (true, true, false, EdgeInsets(top: 14, leading: 10, bottom: 10, trailing: 10)),
        (true, false, true, EdgeInsets(top: 13, leading: 18, bottom: 10, trailing: 18)),
    ])
    func `A row's text takes the card's spacing`(
        isHeader: Bool, isAccessibilitySize: Bool, isInCollection: Bool, insets: EdgeInsets
    ) {
        let row = IndexCardRow.pick(isHeader: isHeader, isFirst: isHeader, isLast: false)

        #expect(
            row.contentInsets(isAccessibilitySize: isAccessibilitySize, isInCollection: isInCollection) == insets)
    }

    @Test(arguments: [(UIUserInterfaceStyle.light, "E1E4D2"), (.dark, "454330")])
    func `A selected card's paper is tinted`(style: UIUserInterfaceStyle, hex: String) throws {
        let color = try #require(UIColor(named: "SelectedPaper"))
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        color.resolvedColor(with: UITraitCollection(userInterfaceStyle: style)).getRed(&r, green: &g, blue: &b, alpha: &a)
        let resolved = String(format: "%02X%02X%02X", Int((r * 255).rounded()), Int((g * 255).rounded()), Int((b * 255).rounded()))
        #expect(resolved == hex)
    }

    @Test(arguments: [(CGFloat(440), CGFloat(16), CGFloat(408)), (800, 100, 600)])
    func `A card sits 16 pt from the edge and is at most 600 pt wide, centered`(
        listWidth: CGFloat, x: CGFloat, width: CGFloat
    ) async throws {
        try await withHosted(cards().frame(width: listWidth)) { _, list in
            let rows = try rowFrames(in: list)

            #expect(rows.joined().allSatisfy { abs($0.minX - x) < 0.5 && abs($0.width - width) < 0.5 })
        }
    }

    @Test func `Cards are 14 pt apart, below the stack's lowest sheet too`() async throws {
        try await withHosted(cards().frame(width: 440)) { _, list in
            let rows = try rowFrames(in: list)

            for (card, next) in zip(rows, rows.dropFirst()) {
                let bottom = try #require(card.last).maxY
                #expect(abs(try #require(next.first).minY - bottom - 14) < 0.5)
            }
        }
    }

    @Test func `A stack adds its two sheets under the last row only`() async throws {
        try await withHosted(cards().frame(width: 440)) { _, list in
            let rows = try rowFrames(in: list)

            #expect(abs(rows[0][2].height - rows[0][1].height - 12) < 0.5)
            #expect(abs(rows[1][2].height - rows[1][1].height) < 0.5)
        }
    }

    @Test func `A text row is not stretched and a control row is 44 pt`() async throws {
        let list = List {
            IndexCard {
                Text("Header")
            } lines: {
                Text("Small").font(.caption2)
                Button {} label: { Text("Small").font(.caption2) }
                    .indexCardControl()
            }
        }
        .indexCardList()

        try await withHosted(list.frame(width: 440)) { _, list in
            let rows = try rowFrames(in: list)

            #expect(rows[0][1].height < 44)
            #expect(abs(rows[0][2].height - 44) < 0.5)
        }
    }

    @Test func `The header and lines grow with wrapped text at the largest size`() async throws {
        let long = "New members to feel welcome, and time to get to know each other"
        let list = List {
            IndexCard {
                Text("A")
            } lines: {
                Text("A")
            }
            IndexCard {
                Text(long)
            } lines: {
                Text(long)
            }
        }
        .indexCardList()

        try await withHosted(list.frame(width: 440), dynamicTypeSize: .accessibility5) { _, list in
            let rows = try rowFrames(in: list)

            #expect(rows[1][0].height > rows[0][0].height * 3)
            #expect(rows[1][1].height > rows[0][1].height * 3)
        }
    }

    @Test(arguments: [(false, CGFloat(28)), (true, 86)])
    func `The last line scrolls clear of the fade and the pinned button`(
        hasButton: Bool, added: CGFloat
    ) async throws {
        var plain: CGFloat = 0
        try await withHosted(cards()) { _, list in plain = list.adjustedContentInset.bottom }

        try await withHosted(faded(cards(), hasButton: hasButton)) { _, list in
            #expect(abs(list.adjustedContentInset.bottom - plain - added) < 0.5)
        }
    }

    @Test func `The fade takes no touches`() async throws {
        try await withHosted(faded(cards(), hasButton: true)) { window, list in
            let barTop = list.bounds.height - list.adjustedContentInset.bottom
            let inFade = list.convert(CGPoint(x: list.bounds.midX, y: list.bounds.minY + barTop + 14), to: window)

            let hit = try #require(window.hitTest(inFade, with: nil))

            #expect(hit.isDescendant(of: list))
        }
    }

    private func cards() -> some View {
        List {
            IndexCard(isStacked: true) {
                Text("Today")
            } lines: {
                Text("One")
                Text("Two")
            }
            IndexCard(isSelected: true) {
                Text("Second")
            } lines: {
                Text("One")
                Text("Two")
            }
            IndexCard {
                Text("Third")
            }
        }
        .indexCardList()
    }

    @ViewBuilder
    private func faded(_ list: some View, hasButton: Bool) -> some View {
        if hasButton {
            list.bottomFade { Color.red.frame(height: 50) }
        } else {
            list.bottomFade()
        }
    }

    private func rowFrames(in list: UICollectionView) throws -> [[CGRect]] {
        try (0..<list.numberOfSections).map { section in
            try (0..<list.numberOfItems(inSection: section)).map { item in
                try #require(list.layoutAttributesForItem(at: IndexPath(item: item, section: section))).frame
            }
        }
    }

    private func withHosted(
        _ view: some View, dynamicTypeSize: DynamicTypeSize = .large,
        check: (UIWindow, UICollectionView) throws -> Void
    ) async throws {
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(
            rootView: view.environment(\.dynamicTypeSize, dynamicTypeSize))
        window.makeKeyAndVisible()
        defer { window.isHidden = true }

        var found: UICollectionView?
        for _ in 0..<100 where found == nil {
            try await Task.sleep(for: .milliseconds(20))
            found = collectionView(in: window)
        }
        // The side margins follow the list's width, which arrives after the first layout.
        try await Task.sleep(for: .milliseconds(500))
        window.layoutIfNeeded()
        try check(window, try #require(found))
    }

    private func collectionView(in view: UIView) -> UICollectionView? {
        if let list = view as? UICollectionView { return list }
        return view.subviews.lazy.compactMap { collectionView(in: $0) }.first
    }
}
