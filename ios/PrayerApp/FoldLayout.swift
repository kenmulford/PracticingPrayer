import SwiftUI

/// The layout a screen takes from its view's size and the Duo's fold.
nonisolated struct FoldLayout: Equatable, Sendable {
    enum Arrangement: Equatable, Sendable { case oneColumn, twoColumns, splitAboveAndBelow }

    struct Fold: Equatable, Sendable {
        let frame: CGRect
        let isHalfFolded: Bool

        var runsTopToBottom: Bool { frame.height > frame.width }

        /// The leading column's width in a split at a top to bottom fold.
        var leadingColumnWidth: CGFloat { frame.midX }
        /// What each column of that split adds to the system's 16 pt margin. Content stays 20 pt from the middle of
        /// the fold, which keeps both columns off a 40 pt one.
        static let columnMargin: CGFloat = 20 - 16
        /// `columnMargin` for a split view's column. Half folded, the system already holds each column half the fold
        /// off its middle, so the column takes that back and nothing moves on folding.
        var splitColumnMargin: CGFloat { Self.columnMargin - (isHalfFolded ? frame.width / 2 : 0) }
    }

    var arrangement = Arrangement.oneColumn
    var fold: Fold?

    /// `openTallRule` is what the screen wants on an open Duo held tall; nil leaves it to the size.
    static func pick(
        size: CGSize, horizontalSizeClass: UserInterfaceSizeClass?, fold: Fold?, openTallRule: Arrangement? = nil
    ) -> FoldLayout {
        // 800 pt is room for two 400 pt columns.
        let bySize: Arrangement = horizontalSizeClass == .regular && size.width >= 800 ? .twoColumns : .oneColumn
        guard let fold else { return FoldLayout(arrangement: bySize) }
        let arrangement: Arrangement =
            if fold.runsTopToBottom { .twoColumns }
            else if fold.isHalfFolded { .splitAboveAndBelow }
            else { openTallRule ?? bySize }
        return FoldLayout(arrangement: arrangement, fold: fold)
    }

    static func isBesideFold(horizontalSizeClass: UserInterfaceSizeClass?, fold: Fold?) -> Bool {
        horizontalSizeClass == .regular && fold?.runsTopToBottom == true
    }

    /// What a split's leading column takes back from its navigation controller through `FoldBarRoom`.
    static func barRoom(horizontalSizeClass: UserInterfaceSizeClass?, fold: Fold?) -> CGFloat {
        guard isBesideFold(horizontalSizeClass: horizontalSizeClass, fold: fold), let fold, fold.isHalfFolded
        else { return 0 }
        return fold.frame.width / 2
    }

    /// `wasBesideFold` is nil on the first reading of the window, which is a launch and not an unfold. A half folded
    /// unfold shows its columns right as they are, and a rebuild there has left the page's search, which the system
    /// moves beside the tabs, stuck open over the page with the tab bar collapsed.
    static func rebuildsColumns(wasBesideFold: Bool?, isBesideFold: Bool, isHalfFolded: Bool) -> Bool {
        wasBesideFold == false && isBesideFold && !isHalfFolded
    }
}

nonisolated struct FoldGeometry: Equatable {
    let size: CGSize
    var fold: FoldLayout.Fold?

    init(_ proxy: GeometryProxy) {
        size = proxy.size
        guard #available(iOS 27.1, *) else { return }
        // A flat Duo's division is inactive, and is left out unless it is asked for.
        fold = proxy.reservedRegions(kind: .division, options: .includeInactive).first.map {
            FoldLayout.Fold(frame: $0.frame, isHalfFolded: $0.isActive)
        }
    }
}

private struct FoldLayoutReader: ViewModifier {
    let openTallRule: FoldLayout.Arrangement?
    let action: (FoldLayout) -> Void
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @State private var geometry: FoldGeometry?

    private var layout: FoldLayout {
        guard let geometry else { return FoldLayout() }
        return .pick(
            size: geometry.size, horizontalSizeClass: horizontalSizeClass, fold: geometry.fold,
            openTallRule: openTallRule)
    }

    func body(content: Content) -> some View {
        content
            .onGeometryChange(for: FoldGeometry.self) { FoldGeometry($0) } action: { geometry = $0 }
            .onChange(of: layout, initial: true) { action($1) }
    }
}

private struct UnfoldReader: ViewModifier {
    let places: ScrollPlaces
    @Binding var unfolds: Int
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @State private var geometry: FoldGeometry?
    @State private var wasBesideFold: Bool?

    private struct Reading: Equatable {
        let geometry: FoldGeometry?
        let isBesideFold: Bool
    }

    private var reading: Reading {
        Reading(
            geometry: geometry,
            isBesideFold: FoldLayout.isBesideFold(horizontalSizeClass: horizontalSizeClass, fold: geometry?.fold))
    }

    func body(content: Content) -> some View {
        let reading = reading
        return content
            .onGeometryChange(for: FoldGeometry.self) { FoldGeometry($0) } action: { geometry = $0 }
            .task(id: reading) {
                guard reading.geometry != nil else { return }
                // An unfolding window goes on changing, and a newer reading cancels this wait.
                if wasBesideFold != nil {
                    guard (try? await Task.sleep(for: .milliseconds(500))) != nil else { return }
                }
                if FoldLayout.rebuildsColumns(
                    wasBesideFold: wasBesideFold, isBesideFold: reading.isBesideFold,
                    isHalfFolded: reading.geometry?.fold?.isHalfFolded == true)
                {
                    places.keep()
                    unfolds += 1
                }
                wasBesideFold = reading.isBesideFold
            }
    }
}

/// One page of a screen's path, which can hold the same card's or tag's page twice.
struct PathPage<Route: Hashable>: Hashable {
    let route: Route
    let occurrence: Int
}

struct PageFilters {
    var card = CardDetailFilter()
    var tag = TagPrayersFilter()
}

/// A card or tag page of a path, narrowed by what `filters` holds for it. The screen holds `filters` above its
/// choice of layouts, so a rebuilt page is narrowed as it was.
struct FilteredPage<Route: Hashable, Content: View>: View {
    @Binding private var filters: [PathPage<Route>: PageFilters]
    // Kept from the push, so a second page of its route starts with its own filter.
    @State private var occurrence: Int
    private let route: Route
    private let content: (Binding<PageFilters>) -> Content

    init(
        _ route: Route, in path: [Route], filters: Binding<[PathPage<Route>: PageFilters]>,
        @ViewBuilder content: @escaping (Binding<PageFilters>) -> Content
    ) {
        _filters = filters
        self.route = route
        self.content = content
        occurrence = path.count { $0 == route } - 1
    }

    var body: some View {
        let page = PathPage(route: route, occurrence: occurrence)
        content(Binding(get: { filters[page] ?? PageFilters() }, set: { filters[page] = $0 }))
    }
}

extension Dictionary {
    /// Without the filters of the pages that `path` no longer holds.
    func pruned<Route>(to path: [Route]) -> Self where Key == PathPage<Route>, Value == PageFilters {
        filter { page, _ in path.count { $0 == page.route } > page.occurrence }
    }
}

private struct FoldSheetPresentation<Sheet: View>: ViewModifier {
    @Binding var isPresented: Bool
    let onDismiss: (() -> Void)?
    let sheet: () -> Sheet
    @State private var layout = FoldLayout()

    func body(content: Content) -> some View {
        // Read here as in `FoldItemSheetPresentation`, or the sheet can open with a fold read too early.
        let layout = layout
        content
            .onFoldLayoutChange { self.layout = $0 }
            .sheet(isPresented: $isPresented, onDismiss: onDismiss) {
                sheet().modifier(FoldSheetPlacement(layout: layout))
            }
    }
}

private struct FoldItemSheetPresentation<Item: Identifiable, Sheet: View>: ViewModifier {
    @Binding var item: Item?
    let onDismiss: (() -> Void)?
    let sheet: (Item) -> Sheet
    @State private var layout = FoldLayout()

    func body(content: Content) -> some View {
        // A value read only inside the sheet's closure does not run this body again, so the closure keeps the one
        // it was built with and the sheet misses the fold.
        let layout = layout
        content
            .onFoldLayoutChange { self.layout = $0 }
            .sheet(item: $item, onDismiss: onDismiss) {
                sheet($0).modifier(FoldSheetPlacement(layout: layout))
            }
    }
}

private struct FoldSheetPlacement: ViewModifier {
    let layout: FoldLayout

    // A branch on the fold itself would give the sheet a new identity and lose the typed text.
    func body(content: Content) -> some View {
        if #available(iOS 27.1, *) {
            // .large is already the default. Stating it makes a trailing sheet lay out its toolbar again
            // once it is in place; without it Close often stays under the status bar of an open Duo.
            let isTrailing = layout.fold?.runsTopToBottom == true
            content
                .environment(\.isTrailingFoldSheet, isTrailing)
                .presentationPlacement(isTrailing ? .trailing : .automatic)
                .presentationDetents([.large])
        } else {
            content
        }
    }
}

nonisolated extension EnvironmentValues {
    /// True inside a `foldSheet` that sits on the trailing side of a fold.
    @Entry var isTrailingFoldSheet = false
}

extension View {
    /// A split column's margin at the fold, on the column's `edge` that faces it. SwiftUI ignores a negative safe area
    /// padding, so a margin that takes space back is layout padding. Both are always there, so a change of the margin
    /// rebuilds nothing.
    func foldMargin(_ edge: Edge.Set, _ margin: CGFloat) -> some View {
        safeAreaPadding(edge, max(margin, 0))
            .padding(edge, min(margin, 0))
    }

    /// Attach to the view that positions the content, because the fold's frame is in that view's coordinates.
    func onFoldLayoutChange(
        openTallRule: FoldLayout.Arrangement? = nil, action: @escaping (FoldLayout) -> Void
    ) -> some View {
        modifier(FoldLayoutReader(openTallRule: openTallRule, action: action))
    }

    /// Builds a split view again once the window has settled after opening flat into two columns at a top to bottom
    /// fold, by counting up `unfolds`, the split view's identity. One shown while the window is still changing can
    /// leave its list over the open page, whatever its style and column visibility. Its lists keep their place in
    /// `places`. Attach to the view that positions the content.
    func onUnfold(keeping places: ScrollPlaces, rebuilding unfolds: Binding<Int>) -> some View {
        modifier(UnfoldReader(places: places, unfolds: unfolds))
    }

    /// A sheet that sits on the trailing side of a top to bottom fold, and elsewhere where the system puts it.
    func foldSheet<Sheet: View>(
        isPresented: Binding<Bool>, onDismiss: (() -> Void)? = nil, @ViewBuilder content: @escaping () -> Sheet
    ) -> some View {
        modifier(FoldSheetPresentation(isPresented: isPresented, onDismiss: onDismiss, sheet: content))
    }

    func foldSheet<Item: Identifiable, Sheet: View>(
        item: Binding<Item?>, onDismiss: (() -> Void)? = nil, @ViewBuilder content: @escaping (Item) -> Sheet
    ) -> some View {
        modifier(FoldItemSheetPresentation(item: item, onDismiss: onDismiss, sheet: content))
    }
}
