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

    // The circle grows with the text size and indents only the row's content, so the card has to follow the content.
    @Test(arguments: [DynamicTypeSize.large, .accessibility5])
    func `In select mode the circle is on the page color and the card starts beside it`(
        dynamicTypeSize: DynamicTypeSize
    ) async throws {
        let list = List(selection: .constant(Set<Int>())) {
            Section {
                Text("Selectable").frame(maxWidth: .infinity, minHeight: 200)
                    .tag(1)
                    .indexCardSingleRow(isBesideSelectionCircle: true)
            }
        }
        .indexCardList()
        .environment(\.editMode, .constant(.active))

        try await withHosted(list.frame(width: 440), dynamicTypeSize: dynamicTypeSize) { window, list in
            window.overrideUserInterfaceStyle = .light
            window.layoutIfNeeded()
            let cell = try #require(list.cellForItem(at: IndexPath(item: 0, section: 0)) as? UICollectionViewListCell)
            let text = cell.contentView.convert(cell.contentView.bounds, to: window)
            let row = cell.convert(cell.bounds, to: window)
            let image = UIGraphicsImageRenderer(bounds: window.bounds).image { _ in
                window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
            }

            #expect(text.minX > row.minX + 20, "the system indents the text past its circle")
            #expect(try hex(of: image, at: CGPoint(x: row.minX + 4, y: row.minY + 4)) == "EBE4D3")
            #expect(try hex(of: image, at: CGPoint(x: text.minX + 6, y: row.minY + 40)) == "EBE4D3")
            #expect(try hex(of: image, at: CGPoint(x: text.minX + 30, y: row.minY + 40)) == "FFFDF5")
        }
    }

    private func hex(of image: UIImage, at point: CGPoint) throws -> String {
        let pixel = CGRect(x: point.x * image.scale, y: point.y * image.scale, width: 1, height: 1)
        let cropped = try #require(image.cgImage?.cropping(to: pixel))
        var rgba = [UInt8](repeating: 0, count: 4)
        let context = try #require(
            CGContext(
                data: &rgba, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
        context.draw(cropped, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        return String(format: "%02X%02X%02X", rgba[0], rgba[1], rgba[2])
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
