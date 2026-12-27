import SwiftUI

/// The corners, rule and text spacing of one row of an index card.
nonisolated struct IndexCardRow: Equatable, Sendable {
    enum Rule: Equatable, Sendable {
        case red, blue

        var thickness: CGFloat { self == .red ? 2 : 1 }
    }

    let roundsTop: Bool
    let roundsBottom: Bool
    let rule: Rule?

    static func pick(isHeader: Bool, isFirst: Bool, isLast: Bool) -> IndexCardRow {
        IndexCardRow(roundsTop: isFirst, roundsBottom: isLast, rule: isHeader ? .red : isLast ? nil : .blue)
    }

    func contentInsets(isAccessibilitySize: Bool, isInCollection: Bool) -> EdgeInsets {
        let side: CGFloat = isAccessibilitySize ? 10 : 18
        if rule == .red {
            // The rule is drawn inside the row, so its thickness is added to the 8 pt under the header.
            return EdgeInsets(
                top: isAccessibilitySize ? 14 : 13, leading: side, bottom: 8 + Rule.red.thickness, trailing: side)
        }
        let vertical: CGFloat = isInCollection ? 8 : 11
        return EdgeInsets(top: vertical, leading: side, bottom: vertical, trailing: side)
    }
}

/// The side margin of a list's cards: 16 pt, or what centers them at 600 pt wide.
nonisolated func indexCardMargin(listWidth: CGFloat) -> CGFloat {
    max(16, (listWidth - 600) / 2)
}

/// An index card behind one section of a plain `List` that takes `indexCardList()`. The header is one row and
/// each line is a standard row, so swipe actions, selection and VoiceOver stay the system's.
struct IndexCard<Header: View, Lines: View>: View {
    private let isSelected: Bool
    private let isStacked: Bool
    private let isInCollection: Bool
    private let spaceAbove: CGFloat
    private let header: Header
    private let lines: Lines

    init(
        isSelected: Bool = false, isStacked: Bool = false, isInCollection: Bool = false, spaceAbove: CGFloat = 0,
        @ViewBuilder header: () -> Header = { EmptyView() },
        @ViewBuilder lines: () -> Lines = { EmptyView() }
    ) {
        self.isSelected = isSelected
        self.isStacked = isStacked
        self.isInCollection = isInCollection
        self.spaceAbove = spaceAbove
        self.header = header()
        self.lines = lines()
    }

    var body: some View {
        Section {
            Group(subviews: header) { headers in
                Group(subviews: lines) { lineRows in
                    ForEach(headers) { row in
                        cardRow(row, .pick(isHeader: true, isFirst: true, isLast: lineRows.isEmpty))
                    }
                    ForEach(lineRows) { row in
                        cardRow(
                            row,
                            .pick(
                                isHeader: false, isFirst: headers.isEmpty && row.id == lineRows.first?.id,
                                isLast: row.id == lineRows.last?.id))
                    }
                }
            }
        }
        .listSectionSeparator(.hidden)
    }

    private func cardRow(_ subview: Subview, _ row: IndexCardRow) -> some View {
        subview.modifier(
            IndexCardRowStyle(
                row: row, isControl: subview.containerValues.isIndexCardControl, isSelected: isSelected,
                isStacked: isStacked && row.roundsBottom, isInCollection: isInCollection,
                spaceAbove: row.roundsTop ? spaceAbove : 0))
    }
}

/// A rule inside a card that is one row. It stops at the card's border.
struct IndexCardRule: View {
    let rule: IndexCardRow.Rule
    @Environment(\.indexCardBorderWidth) private var borderWidth

    var body: some View {
        Rectangle()
            .fill(rule == .red ? .cardRedRule : .cardBlueRule)
            .frame(height: rule.thickness)
            .padding(.horizontal, borderWidth)
            .accessibilityHidden(true)
    }
}

private struct IndexCardRowStyle: ViewModifier {
    let row: IndexCardRow
    let isControl: Bool
    let isSelected: Bool
    let isStacked: Bool
    let isInCollection: Bool
    let spaceAbove: CGFloat
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    func body(content: Content) -> some View {
        var insets = row.contentInsets(
            isAccessibilitySize: dynamicTypeSize.isAccessibilitySize, isInCollection: isInCollection)
        let controlHeight = isControl ? 44 - insets.top - insets.bottom : nil
        if isStacked { insets.bottom += IndexCardBackground.stackDepth }
        insets.top += spaceAbove

        return content
            .frame(minHeight: controlHeight)
            .listRowInsets(insets)
            .listRowBackground(
                IndexCardBackground(row: row, isSelected: isSelected, isStacked: isStacked)
                    .padding(.top, spaceAbove)
            )
            .listRowSeparator(.hidden)
    }
}

private struct IndexCardSingleRowStyle: ViewModifier {
    let isSelected: Bool
    let isBesideSelectionCircle: Bool
    @Environment(\.accessibilityDifferentiateWithoutColor) private var differentiateWithoutColor
    @Environment(\.colorSchemeContrast) private var contrast

    func body(content: Content) -> some View {
        // The selection circle grows with the text size and indents only the row's content, not its background,
        // so beside a circle the card is drawn behind the content.
        content
            .environment(
                \.indexCardBorderWidth,
                indexCardBorderWidth(
                    isOutlined: showsChosenBorder(
                        isSelected: isSelected, differentiateWithoutColor: differentiateWithoutColor,
                        contrast: contrast)))
            .background { if isBesideSelectionCircle { card } }
            .padding(.leading, isBesideSelectionCircle ? 12 : 0)
            .listRowInsets(EdgeInsets())
            .listRowBackground(
                ZStack {
                    if isBesideSelectionCircle { Color.clear } else { card }
                }
            )
            .listRowSeparator(.hidden)
    }

    private var card: some View {
        IndexCardBackground(
            row: .pick(isHeader: false, isFirst: true, isLast: true), isSelected: isSelected, isStacked: false)
    }
}

/// A sheet of the cards underneath, which shows past the card on top.
struct IndexCardSheet: View {
    var body: some View {
        RoundedRectangle(cornerRadius: 8)
            .fill(.cardStackPaper)
            .strokeBorder(.cardBorder, lineWidth: 1)
    }
}

struct IndexCardBackground: View {
    static let stackDepth: CGFloat = 12

    let row: IndexCardRow
    let isSelected: Bool
    let isStacked: Bool
    @Environment(\.accessibilityDifferentiateWithoutColor) private var differentiateWithoutColor
    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View {
        ZStack(alignment: .bottom) {
            if isStacked {
                sheet.padding(.horizontal, 12)
                sheet.padding(.horizontal, 6).padding(.bottom, 6)
            }
            card.padding(.bottom, isStacked ? Self.stackDepth : 0)
        }
        .accessibilityHidden(true)
    }

    // The border is the card's shape showing around the paper, so no edge is stroked between two rows.
    private var card: some View {
        let isOutlined = showsChosenBorder(
            isSelected: isSelected, differentiateWithoutColor: differentiateWithoutColor, contrast: contrast)
        let border = indexCardBorderWidth(isOutlined: isOutlined)
        return shape(radius: 8)
            .fill(isOutlined ? Color.accentColor : Color.cardBorder)
            .overlay {
                Rectangle()
                    .fill(isSelected ? .selectedPaper : .cardPaper)
                    .overlay(alignment: .bottom) {
                        if let rule = row.rule {
                            Rectangle()
                                .fill(rule == .red ? .cardRedRule : .cardBlueRule)
                                .frame(height: rule.thickness)
                        }
                    }
                    .clipShape(shape(radius: 8 - border))
                    .padding(
                        EdgeInsets(
                            top: row.roundsTop ? border : 0, leading: border,
                            bottom: row.roundsBottom ? border : 0, trailing: border))
            }
    }

    private var sheet: some View {
        IndexCardSheet()
            .frame(height: 32)
    }

    private func shape(radius: CGFloat) -> UnevenRoundedRectangle {
        UnevenRoundedRectangle(
            topLeadingRadius: row.roundsTop ? radius : 0, bottomLeadingRadius: row.roundsBottom ? radius : 0,
            bottomTrailingRadius: row.roundsBottom ? radius : 0, topTrailingRadius: row.roundsTop ? radius : 0)
    }
}

private nonisolated func indexCardBorderWidth(isOutlined: Bool) -> CGFloat {
    isOutlined ? 2 : 1
}

private nonisolated extension ContainerValues {
    @Entry var isIndexCardControl = false
}

private nonisolated extension EnvironmentValues {
    /// The border a one-row card's own rules stop at.
    @Entry var indexCardBorderWidth: CGFloat = 1
}

private struct IndexCardListStyle: ViewModifier {
    let margins: EdgeInsets?

    func body(content: Content) -> some View {
        content
            .listStyle(.plain)
            .pageColor()
            .listSectionSpacing(14)
            // `listSectionMargins` works only on a section, and the screen's other rows take the same width.
            .sideMargins { width in
                let centered = indexCardMargin(listWidth: width)
                return margins ?? EdgeInsets(top: 0, leading: centered, bottom: 0, trailing: centered)
            }
            // A text row takes only the card's spacing, and a control row sets its own 44 pt.
            .environment(\.defaultMinListRowHeight, 1)
    }
}

private struct SideMargins: ViewModifier {
    let margins: (CGFloat) -> EdgeInsets?
    @State private var width: CGFloat = 0
    @State private var safeArea = EdgeInsets()

    func body(content: Content) -> some View {
        let insets = margins(width)
        content
            // `contentMargins` is measured from the list's own edges, which reach under a sidebar or a Duo's
            // side rail, so the safe area is added back.
            .contentMargins(.leading, insets.map { $0.leading + safeArea.leading }, for: .scrollContent)
            .contentMargins(.trailing, insets.map { $0.trailing + safeArea.trailing }, for: .scrollContent)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .onGeometryChange(for: EdgeInsets.self) { $0.safeAreaInsets } action: { safeArea = $0 }
    }
}

private struct BottomFade<Pinned: View>: ViewModifier {
    let pinned: Pinned

    func body(content: Content) -> some View {
        content
            .scrollEdgeEffectHidden(true, for: .bottom)
            .safeAreaBar(edge: .bottom, spacing: 0) {
                VStack(spacing: 0) {
                    Color.clear
                        .frame(height: 28)
                        .allowsHitTesting(false)
                    pinned
                        .frame(maxWidth: 600)
                        .padding(.horizontal, 16)
                        .padding(.bottom, 8)
                }
                .frame(maxWidth: .infinity)
                .background { fade }
            }
    }

    private var fade: some View {
        VStack(spacing: 0) {
            LinearGradient(
                colors: [.pageBackground.opacity(0), .pageBackground], startPoint: .top, endPoint: .bottom
            )
            .frame(height: 28)
            Color.pageBackground
        }
        .ignoresSafeArea(edges: .bottom)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

extension View {
    /// Marks an `IndexCard` row that is a control, so it keeps a 44 pt touch height.
    func indexCardControl() -> some View {
        containerValue(\.isIndexCardControl, true)
    }

    /// Goes on a row that is a whole card. The row pads its own text and draws its `IndexCardRule`s, because a row
    /// background can't know where the lines inside the row end.
    func indexCardSingleRow(isSelected: Bool = false, isBesideSelectionCircle: Bool = false) -> some View {
        modifier(IndexCardSingleRowStyle(isSelected: isSelected, isBesideSelectionCircle: isBesideSelectionCircle))
    }

    /// Goes on the plain `List` that holds index cards. Without margins the cards are 16 pt from the edges, or
    /// 600 pt wide and centered.
    func indexCardList(margins: EdgeInsets? = nil) -> some View {
        modifier(IndexCardListStyle(margins: margins))
    }

    /// A list's side margins inside the safe area, from its width. Nil leaves them to the system.
    func sideMargins(_ margins: @escaping (_ listWidth: CGFloat) -> EdgeInsets?) -> some View {
        modifier(SideMargins(margins: margins))
    }

    /// Goes on a scrolling view, whose content then fades into the page color above the pinned button and the
    /// tab bar.
    func bottomFade(@ViewBuilder pinned: () -> some View) -> some View {
        modifier(BottomFade(pinned: pinned()))
    }

    func bottomFade() -> some View {
        bottomFade { EmptyView() }
    }
}

#Preview {
    NavigationStack {
        List {
            IndexCard(isStacked: true) {
                Text(verbatim: "Today").font(.title2.bold())
            } lines: {
                NavigationLink {
                } label: {
                    Text(verbatim: "Unanswered")
                }
                .indexCardControl()
                NavigationLink {
                } label: {
                    Text(verbatim: "Active Cards")
                }
                .indexCardControl()
            }
            IndexCard(isInCollection: true) {
                Text(verbatim: "Sarah Mitchell").font(.title3.bold())
            } lines: {
                Text(verbatim: "Healing after knee surgery")
                Text(verbatim: "New members to feel welcome, and time to get to know each other")
            }
            IndexCard {
                Text(verbatim: "Pastor David").font(.title3.bold())
            }
            IndexCard(isSelected: true) {
                Text(verbatim: "Small Group").font(.title3.bold())
            } lines: {
                Text(verbatim: "Safe travel for the retreat")
                Text(verbatim: "Peace for Eli")
            }
        }
        .indexCardList()
        .bottomFade {
            Button {
            } label: {
                Text(verbatim: "Pray").bold().foregroundStyle(.onAccent).frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .controlSize(.large)
        }
    }
}
