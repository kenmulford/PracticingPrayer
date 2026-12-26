import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

@MainActor
struct CardsHalfFoldedPanesTests {
    @Test(arguments: [nil, Int64(3)])
    func `With no card open the collections list is below, with no Back`(collection: Int64?) {
        let panes = CardsHalfFoldedPanes.pick(selection: nil, collection: collection)

        #expect(panes.card == nil)
        #expect(!panes.showsBack)
        #expect(panes.collection == collection)
    }

    @Test func `An open card is below, with Back above`() {
        let panes = CardsHalfFoldedPanes.pick(selection: .card(id: 7), collection: 3)

        #expect(panes == CardsHalfFoldedPanes(collection: 3, card: .card(id: 7)))
        #expect(panes.showsBack)
    }

    // A search result opened on a closed Duo has no collection behind it.
    @Test func `A card open with no collection chosen is below, with Back above`() {
        let panes = CardsHalfFoldedPanes.pick(selection: .card(id: 7), collection: nil)

        #expect(panes.collection == nil)
        #expect(panes.card == .card(id: 7))
        #expect(panes.showsBack)
    }
}

struct FoldGapTests {
    // An open Duo held tall, its fold across y 475.
    @Test(arguments: [
        (VerticalEdge.bottom, CGRect(x: 0, y: 0, width: 669, height: 475), CGFloat(20)),
        (.bottom, CGRect(x: 0, y: 0, width: 669, height: 455), 0),
        (.bottom, CGRect(x: 0, y: 0, width: 669, height: 300), 0),
        (.top, CGRect(x: 0, y: 475, width: 669, height: 476), 20),
        (.top, CGRect(x: 0, y: 495, width: 669, height: 456), 0),
        (.top, CGRect(x: 0, y: 600, width: 669, height: 351), 0),
    ])
    func `Each side keeps 20 pt from the middle of the fold`(edge: VerticalEdge, side: CGRect, inset: CGFloat) {
        #expect(FoldGap.inset(side: side, edge: edge, foldMiddle: 475) == inset)
    }

    @Test func `A side is left alone before the fold is read`() {
        let side = CGRect(x: 0, y: 0, width: 669, height: 475)

        #expect(FoldGap.inset(side: side, edge: .bottom, foldMiddle: nil) == 0)
    }
}

/// Which of two trees holds the list, as flat and half folded do.
@MainActor @Observable
private final class Arrangements {
    var isSwitched = false
}

private enum ListKind: CaseIterable {
    case rows, indexCard
}

private struct SwitchingList: View {
    let arrangements: Arrangements
    let places: ScrollPlaces
    let kind: ListKind
    private let ids = (1...80).map(Int64.init)

    var body: some View {
        Group {
            if arrangements.isSwitched {
                HStack { list }
            } else {
                VStack { list }
            }
        }
        .environment(\.scrollPlaces, places)
    }

    @ViewBuilder
    private var list: some View {
        switch kind {
        case .rows:
            List {
                ForEach(ids, id: \.self) { id in
                    Section {
                        Text(verbatim: "Row \(id)").scrollRow(id)
                    }
                }
            }
            .listStyle(.plain)
            .keepsScroll("list", rows: ids)
        case .indexCard:
            List {
                IndexCard {
                    Text(verbatim: "Header").scrollRow(0)
                } lines: {
                    ForEach(ids, id: \.self) { id in
                        Text(verbatim: "Line \(id)").scrollRow(id)
                    }
                }
            }
            .indexCardList()
            .keepsScroll("list", rows: [0] + ids)
        }
    }
}

@MainActor
private func collectionView(in view: UIView) -> UICollectionView? {
    if let found = view as? UICollectionView { return found }
    return view.subviews.lazy.compactMap { collectionView(in: $0) }.first
}

/// The first item with any of itself below the list's top edge. An offset would not do, because a rebuilt list
/// only estimates the height of the rows it has not shown.
@MainActor
private func topItem(of list: UICollectionView) -> IndexPath? {
    let edge = list.contentOffset.y + list.adjustedContentInset.top + 1
    return list.indexPathsForVisibleItems
        .filter { (list.layoutAttributesForItem(at: $0)?.frame.maxY ?? 0) > edge }
        .min()
}

@MainActor
struct ScrollPlacesTests {
    private struct Hosted {
        let window: UIWindow
        let arrangements = Arrangements()
        let places = ScrollPlaces()

        init(_ kind: ListKind) throws {
            let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
            window = UIWindow(windowScene: scene)
            window.rootViewController = UIHostingController(
                rootView: SwitchingList(arrangements: arrangements, places: places, kind: kind))
            window.makeKeyAndVisible()
        }

        func list() async throws -> UICollectionView {
            try await Task.sleep(for: .milliseconds(600))
            return try #require(collectionView(in: window))
        }

        func scroll(to kind: ListKind) async throws -> IndexPath? {
            let list = try await list()
            // Past the row and back, so rows that left and returned are counted too.
            for row in [70, 10, 60, 40] {
                let path = kind == .rows ? IndexPath(item: 0, section: row) : IndexPath(item: row, section: 0)
                list.scrollToItem(at: path, at: .top, animated: false)
                _ = try await self.list()
            }
            return topItem(of: list)
        }
    }

    @Test(arguments: ListKind.allCases)
    private func `A list rebuilt by the switch keeps the row at its top`(kind: ListKind) async throws {
        let hosted = try Hosted(kind)
        defer { hosted.window.isHidden = true }
        let scrolled = try #require(try await hosted.scroll(to: kind))
        try #require(scrolled > IndexPath(item: 0, section: 0))

        // Twice, because a row counted above the top one would creep up on every switch.
        for _ in 0..<2 {
            hosted.places.keep()
            hosted.arrangements.isSwitched.toggle()
            #expect(topItem(of: try await hosted.list()) == scrolled)
        }
    }

    @Test func `A list rebuilt for any other reason starts at its top`() async throws {
        let hosted = try Hosted(.rows)
        defer { hosted.window.isHidden = true }
        _ = try await hosted.scroll(to: .rows)

        hosted.arrangements.isSwitched.toggle()

        #expect(topItem(of: try await hosted.list()) == IndexPath(item: 0, section: 0))
    }
}
