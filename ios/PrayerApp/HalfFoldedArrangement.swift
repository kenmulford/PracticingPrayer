import SwiftUI

/// Two related views above and below the fold of a half folded Duo held tall, for Cards, Prayers, Tags and Prayer
/// Time. It takes the place of a split view and never sits inside one.
struct HalfFoldedArrangement<Upper: View, Lower: View>: View {
    private let background: Color
    private let upper: Upper
    private let lower: Lower
    // In global coordinates, which both sides can read.
    @State private var foldMiddle: CGFloat?

    init(background: Color = .pageBackground, @ViewBuilder upper: () -> Upper, @ViewBuilder lower: () -> Lower) {
        self.background = background
        self.upper = upper()
        self.lower = lower()
    }

    var body: some View {
        if #available(iOS 27.1, *) {
            ArrangementView {
                upper.modifier(FoldSide(edge: .bottom, foldMiddle: foldMiddle))
            } secondary: {
                lower.modifier(FoldSide(edge: .top, foldMiddle: foldMiddle))
            }
            .arrangementViewStyle(.split.axes(.vertical))
            .background(background, ignoresSafeAreaEdges: .all)
            .onGeometryChange(for: CGFloat?.self) { proxy in
                FoldGeometry(proxy).fold.map { proxy.frame(in: .global).minY + $0.frame.midY }
            } action: { foldMiddle = $0 }
        }
    }
}

/// What one side gives up so that its `edge`, the one facing the fold, is 20 pt from the middle of the fold.
nonisolated enum FoldGap {
    static func inset(side: CGRect, edge: VerticalEdge, foldMiddle: CGFloat?) -> CGFloat {
        guard let foldMiddle else { return 0 }
        return max(0, edge == .bottom ? side.maxY - (foldMiddle - 20) : foldMiddle + 20 - side.minY)
    }
}

private struct FoldSide: ViewModifier {
    let edge: VerticalEdge
    let foldMiddle: CGFloat?
    @State private var frame = CGRect.zero

    // Padding and not a safe area, which a list would scroll its rows into. The frame is read outside the
    // padding, so the inset never changes what it is measured from.
    func body(content: Content) -> some View {
        content
            .padding(
                edge == .bottom ? .bottom : .top,
                FoldGap.inset(side: frame, edge: edge, foldMiddle: foldMiddle)
            )
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { frame = $0 }
    }
}

/// The row at the top of each of a screen's lists. The screen holds it above the choice between its
/// arrangements, because the switch rebuilds every list.
@MainActor
final class ScrollPlaces {
    private var topRows: [String: Int64] = [:]
    private var kept: [String: Int64] = [:]

    /// Call just before the switch, because the lists it tears down go on reporting rows.
    func keep() { kept = topRows }

    /// Nil is a list at its start.
    fileprivate func record(_ row: Int64?, in list: String) { topRows[list] = row }

    fileprivate func take(_ list: String) -> Int64? { kept.removeValue(forKey: list) }
}

@MainActor
private final class ListPlace {
    var list: String?
    var rows: [Int64] = []
    var places: ScrollPlaces?
    /// Where the list's visible part starts, in the scroll view's coordinates.
    var topEdge: CGFloat = 0
    // The rows a rebuilt list shows first must not replace the place it has yet to go back to.
    var isRestored = false

    // Read from each row's frame, because a list takes rows away without reporting them as out of view.
    func moved(_ row: Int64, to frame: CGRect) {
        // A row starts below the edge by its own insets, so 20 pt of them still count as the top, and under
        // 8 pt of a row left in view does not.
        guard isRestored, let list, frame.maxY > topEdge + 8 else { return }
        if row == rows.first {
            places?.record(nil, in: list)
        } else if frame.minY <= topEdge + 20 {
            places?.record(row, in: list)
        }
    }
}

nonisolated extension EnvironmentValues {
    /// Nil leaves every list to the system.
    @Entry var scrollPlaces: ScrollPlaces?
    @Entry fileprivate var listPlace: ListPlace?
}

private struct KeptScroll: ViewModifier {
    let list: String
    let rows: [Int64]
    @Environment(\.scrollPlaces) private var places
    @State private var place = ListPlace()

    // `ScrollPosition` does not move a `List`, so the list goes back by row.
    func body(content: Content) -> some View {
        ScrollViewReader { proxy in
            content
                .environment(\.listPlace, place)
                .onScrollGeometryChange(for: CGFloat.self) { $0.contentInsets.top } action: { place.topEdge = $1 }
                .onChange(of: rows, initial: true) { place.rows = rows }
                .task(id: list) {
                    // The task runs again when a covered list comes back, which has its place already.
                    guard place.list != list else { return }
                    place.list = list
                    place.places = places
                    let row = places?.take(list).flatMap { rows.contains($0) ? $0 : nil }
                    if let row { proxy.scrollTo(row, anchor: .top) }
                    places?.record(row, in: list)
                    place.isRestored = true
                }
        }
    }
}

private struct ScrollRow: ViewModifier {
    let row: Int64
    @Environment(\.listPlace) private var place

    func body(content: Content) -> some View {
        content
            // `IndexCard` rebuilds its rows from subviews, so a row states its own id.
            .id(row)
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .scrollView) } action: { place?.moved(row, to: $0) }
    }
}

extension View {
    /// Goes on a `List` whose rows take `scrollRow(_:)`. `rows` are their ids from the top, and `list` names the
    /// list in the screen's `ScrollPlaces`.
    func keepsScroll(_ list: String, rows: [Int64]) -> some View {
        modifier(KeptScroll(list: list, rows: rows))
    }

    func scrollRow(_ row: Int64) -> some View {
        modifier(ScrollRow(row: row))
    }
}
