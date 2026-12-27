import PrayerKit
import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

// Light, with increased contrast.
private let accent = "415432"
private let highContrastBorder = "857A5E"
private let selectedPaper = "E1E4D2"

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
            let image = snapshot(window)

            #expect(text.minX > row.minX + 20, "the system indents the text past its circle")
            #expect(try hex(of: image, at: CGPoint(x: row.minX + 4, y: row.minY + 4)) == "EBE4D3")
            #expect(try hex(of: image, at: CGPoint(x: text.minX + 6, y: row.minY + 40)) == "EBE4D3")
            #expect(try hex(of: image, at: CGPoint(x: text.minX + 30, y: row.minY + 40)) == "FFFDF5")
        }
    }

    @Test(arguments: [
        (true, true, ColorSchemeContrast.standard, true),
        (true, false, .increased, true),
        (true, true, .increased, true),
        (true, false, .standard, false),
        (false, true, .standard, false),
        (false, false, .increased, false),
        (false, true, .increased, false),
        (false, false, .standard, false),
    ])
    func `Only a chosen item with either setting on takes the accent border`(
        isSelected: Bool, differentiateWithoutColor: Bool, contrast: ColorSchemeContrast, shows: Bool
    ) {
        #expect(
            showsChosenBorder(
                isSelected: isSelected, differentiateWithoutColor: differentiateWithoutColor, contrast: contrast)
                == shows)
    }

    @Test func `With increased contrast a chosen card has a 2 pt accent border around its rows`() async throws {
        let list = List {
            IndexCard(isSelected: true) {
                Text("Header")
            } lines: {
                Text("One")
                Text("Two")
            }
            IndexCard {
                Text("Other")
            }
        }
        .indexCardList()

        try await withHosted(list.frame(width: 440), contrast: .high) { window, list in
            let cards = try rowFrames(in: list).map { $0.map { list.convert($0, to: window) } }
            let image = snapshot(window)
            let chosen = cards[0]

            for row in chosen {
                for x in [row.minX + 0.5, row.minX + 1.5, row.maxX - 1.5, row.maxX - 0.5] {
                    #expect(try hex(of: image, at: CGPoint(x: x, y: row.midY)) == accent, "\(x) \(row)")
                }
                #expect(try hex(of: image, at: CGPoint(x: row.minX + 2.5, y: row.midY)) == selectedPaper)
            }
            let header = chosen[0]
            #expect(try hex(of: image, at: CGPoint(x: header.midX, y: header.minY + 1.5)) == accent)
            #expect(try hex(of: image, at: CGPoint(x: chosen[2].midX, y: chosen[2].maxY - 1.5)) == accent)
            // No border crosses from one row to the next, and the rules are drawn inside it.
            #expect(try hex(of: image, at: CGPoint(x: header.midX, y: header.maxY - 1)) == "CF5A52")
            #expect(try hex(of: image, at: CGPoint(x: header.minX + 1.5, y: header.maxY - 1)) == accent)
            #expect(try hex(of: image, at: CGPoint(x: header.midX, y: chosen[1].minY + 0.5)) == selectedPaper)
            #expect(try hex(of: image, at: CGPoint(x: header.midX, y: chosen[1].maxY - 0.5)) == "A9C4DC")
            #expect(try hex(of: image, at: CGPoint(x: header.midX, y: chosen[2].minY + 0.5)) == selectedPaper)

            let other = try #require(cards[1].first)
            #expect(try hex(of: image, at: CGPoint(x: other.minX + 0.5, y: other.midY)) == highContrastBorder)
            #expect(try hex(of: image, at: CGPoint(x: other.minX + 1.5, y: other.midY)) == "FFFDF5")
        }
    }

    @Test func `A chosen one-row card's rules stop inside its accent border`() async throws {
        let list = List {
            ForEach([true, false], id: \.self) { isSelected in
                Section {
                    VStack(spacing: 0) {
                        Color.clear.frame(height: 40).overlay(alignment: .bottom) { IndexCardRule(rule: .red) }
                        Color.clear.frame(height: 40).overlay(alignment: .bottom) { IndexCardRule(rule: .blue) }
                        Color.clear.frame(height: 40)
                    }
                    .indexCardSingleRow(isSelected: isSelected)
                }
            }
        }
        .indexCardList()

        try await withHosted(list.frame(width: 440), contrast: .high) { window, list in
            let cards = try rowFrames(in: list).joined().map { list.convert($0, to: window) }
            let image = snapshot(window)
            let (chosen, other) = (cards[0], cards[1])

            for (y, rule) in [(chosen.minY + 39, "CF5A52"), (chosen.minY + 79.5, "A9C4DC")] {
                #expect(try hex(of: image, at: CGPoint(x: chosen.minX + 1.5, y: y)) == accent)
                #expect(try hex(of: image, at: CGPoint(x: chosen.minX + 2.5, y: y)) == rule)
                #expect(try hex(of: image, at: CGPoint(x: chosen.maxX - 1.5, y: y)) == accent)
                #expect(try hex(of: image, at: CGPoint(x: chosen.maxX - 2.5, y: y)) == rule)
            }
            #expect(try hex(of: image, at: CGPoint(x: other.minX + 0.5, y: other.minY + 39)) == highContrastBorder)
            #expect(try hex(of: image, at: CGPoint(x: other.minX + 1.5, y: other.minY + 39)) == "CF5A52")
        }
    }

    @Test(arguments: [DynamicTypeSize.large, .accessibility5])
    func `In select mode a chosen card's accent border starts beside its circle`(
        dynamicTypeSize: DynamicTypeSize
    ) async throws {
        let list = List(selection: .constant(Set([1]))) {
            Section {
                Text("Selectable").frame(maxWidth: .infinity, minHeight: 200)
                    .tag(1)
                    .indexCardSingleRow(isSelected: true, isBesideSelectionCircle: true)
            }
        }
        .indexCardList()
        .environment(\.editMode, .constant(.active))

        try await withHosted(list.frame(width: 440), dynamicTypeSize: dynamicTypeSize, contrast: .high) {
            window, list in
            let cell = try #require(list.cellForItem(at: IndexPath(item: 0, section: 0)) as? UICollectionViewListCell)
            let text = cell.contentView.convert(cell.contentView.bounds, to: window)
            let row = cell.convert(cell.bounds, to: window)
            let image = snapshot(window)

            #expect(try hex(of: image, at: CGPoint(x: text.minX + 11, y: row.minY + 40)) == "EBE4D3")
            #expect(try hex(of: image, at: CGPoint(x: text.minX + 13, y: row.minY + 40)) == accent)
            #expect(try hex(of: image, at: CGPoint(x: text.minX + 15, y: row.minY + 40)) == selectedPaper)
            #expect(try hex(of: image, at: CGPoint(x: row.maxX - 1.5, y: row.minY + 40)) == accent)
            #expect(try hex(of: image, at: CGPoint(x: row.maxX - 20, y: row.minY + 1.5)) == accent)
        }
    }

    @Test(arguments: [
        (UIUserInterfaceStyle.light, "FFFDF5", "E3E8DA", "A9C4DC", "CFC5AC"),
        (.dark, "322C1F", "1D2218", "6F8BA3", "5A5140"),
    ])
    func `Prayer Time draws a ruled paper card on its background`(
        style: UIUserInterfaceStyle, paper: String, background: String, rule: String, border: String
    ) async throws {
        try await withSession(cards: [["inkA"]]) { session, _, _ in
            try await withSessionScreen(session, style: style) { window, scrolls in
                let scroll = try #require(scrolls.first)
                let lines = scroll.convert(scroll.bounds, to: window)
                let image = snapshot(window)
                // The sixth line of the card, clear of the one short prayer.
                let line = lines.minY + 5 * 32

                #expect(try hex(of: image, at: CGPoint(x: lines.maxX - 8, y: line + 16)) == paper)
                #expect(try hex(of: image, at: CGPoint(x: lines.maxX - 8, y: line - 0.5)) == rule)
                #expect(try hex(of: image, at: CGPoint(x: lines.minX + 0.5, y: line + 16)) == border)
                #expect(try hex(of: image, at: CGPoint(x: 4, y: line + 16)) == background)
            }
        }
    }

    @Test func `Every face of a split card fits inside the drawn card`() async throws {
        let titles = (1...14).map { "A prayer long enough to wrap onto a second line of the card, number \($0)" }
        try await withSession(cards: [titles]) { session, _, _ in
            try await withSessionScreen(session, style: .light) { _, scrolls in
                #expect(session.faces.count > 1)
                try #require(!scrolls.isEmpty)
                #expect(scrolls.allSatisfy { abs($0.bounds.width - 396) < 0.5 && $0.bounds.height < 610 })
                #expect(scrolls.allSatisfy { $0.contentSize.height <= $0.bounds.height + 0.5 })
            }
        }
    }

    @Test(arguments: [
        (0, 1, 0), (0, 2, 1), (0, 3, 2), (0, 4, 3), (0, 9, 3), (7, 9, 1), (8, 9, 0), (9, 9, 0),
    ])
    func `One edge shows for each face still to come, three at most`(faceIndex: Int, faceCount: Int, edges: Int) {
        #expect(IndexCardStack.edgeCount(faceIndex: faceIndex, faceCount: faceCount) == edges)
    }

    @Test(arguments: [
        // iPhone in portrait, at the default and accessibility sizes
        (CGSize(width: 440, height: 750), UserInterfaceSizeClass.compact, UserInterfaceSizeClass.regular, false,
         CGSize(width: 396, height: 610), CGFloat(1)),
        (CGSize(width: 440, height: 750), .compact, .regular, true, CGSize(width: 408, height: 680), 1),
        // iPhone in landscape, of both widths
        (CGSize(width: 832, height: 400), .regular, .compact, false, CGSize(width: 560, height: 336), 1),
        (CGSize(width: 750, height: 400), .compact, .compact, true, CGSize(width: 560, height: 336), 1),
        // iPad in portrait and landscape
        (CGSize(width: 1032, height: 1200), .regular, .regular, false, CGSize(width: 940, height: 664), 1.45),
        (CGSize(width: 1376, height: 880), .regular, .regular, true, CGSize(width: 1100, height: 664), 1.45),
    ])
    func `Each window shape takes its card size and text scale`(
        space: CGSize, horizontal: UserInterfaceSizeClass, vertical: UserInterfaceSizeClass,
        isAccessibilitySize: Bool, card: CGSize, textScale: CGFloat
    ) {
        let size = IndexCardStackSize.pick(
            space: space, horizontal: horizontal, vertical: vertical, isAccessibilitySize: isAccessibilitySize)

        #expect(size.card == card)
        #expect(size.textScale == textScale)
    }

    // The edges reach farther below a wider card, so a short window leaves more room under a wide one.
    @Test(arguments: [
        (CGSize(width: 375, height: 500), UserInterfaceSizeClass.compact, UserInterfaceSizeClass.regular,
         CGSize(width: 331, height: 462), CGFloat(1)),
        (CGSize(width: 500, height: 300), .compact, .compact, CGSize(width: 468, height: 260), 1),
        (CGSize(width: 700, height: 600), .regular, .regular, CGSize(width: 668, height: 554), 1.45),
    ])
    func `A window smaller than the card gets a card that fits with its edges, and the same text`(
        space: CGSize, horizontal: UserInterfaceSizeClass, vertical: UserInterfaceSizeClass,
        card: CGSize, textScale: CGFloat
    ) {
        let size = IndexCardStackSize.pick(
            space: space, horizontal: horizontal, vertical: vertical, isAccessibilitySize: false)

        #expect(size.card == card)
        #expect(size.textScale == textScale)
    }

    @Test(arguments: [
        (CGSize(width: -120, height: 0), IndexCardSwipe.next),
        (CGSize(width: 120, height: 20), .previous),
        (CGSize(width: -40, height: 0), nil),
        (CGSize(width: 20, height: 0), nil),
        (CGSize(width: 80, height: 200), nil),
        (CGSize(width: -80, height: -200), nil),
        (CGSize(width: 0, height: -300), nil),
    ])
    func `A drag swipes only when it goes far enough and more across than down`(
        translation: CGSize, swipe: IndexCardSwipe?
    ) {
        #expect(IndexCardSwipe.pick(translation) == swipe)
    }

    @Test func `A name too tall to leave the prayers room scrolls with them`() async throws {
        let long = "New members to feel welcome, and time to get to know each other"
        try await withSession(cards: [[long]]) { session, _, _ in
            try await withSessionScreen(
                session, style: .light, textSize: .accessibilityExtraExtraExtraLarge
            ) { _, scrolls in
                let scroll = try #require(scrolls.first)
                // The scrolling area is the whole card, so the name above the prayer is inside it.
                #expect(scroll.bounds.height > 600)
                #expect(scroll.contentSize.height > scroll.bounds.height)
            }
        }
    }

    private func withSessionScreen(
        _ session: PrayerSession, style: UIUserInterfaceStyle, textSize: UIContentSizeCategory = .large,
        check: (UIWindow, [UIScrollView]) throws -> Void
    ) async throws {
        let window = try showSession(session, textSize: textSize)
        defer { closeSession(window) }
        window.overrideUserInterfaceStyle = style
        try await Task.sleep(for: .milliseconds(900))
        window.layoutIfNeeded()
        try check(window, views(UIScrollView.self, in: window))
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
        _ view: some View, dynamicTypeSize: DynamicTypeSize = .large, contrast: UIAccessibilityContrast? = nil,
        check: (UIWindow, UICollectionView) throws -> Void
    ) async throws {
        let controller = UIHostingController(rootView: view.environment(\.dynamicTypeSize, dynamicTypeSize))
        // The colors the contrast tests read are the light ones.
        if let contrast {
            controller.overrideUserInterfaceStyle = .light
            controller.traitOverrides.accessibilityContrast = contrast
        }
        let window = try hostedWindow(controller)
        defer { window.isHidden = true }

        var found: UICollectionView?
        for _ in 0..<100 where found == nil {
            try await Task.sleep(for: .milliseconds(20))
            found = views(UICollectionView.self, in: window).first
        }
        // The side margins follow the list's width, which arrives after the first layout.
        try await Task.sleep(for: .milliseconds(500))
        window.layoutIfNeeded()
        try check(window, try #require(found))
    }
}
