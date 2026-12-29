import PrayerKit
import SwiftUI

/// What one read gives Home, so one failure state and one Retry cover both groups of cards.
nonisolated struct HomeRead: Sendable {
    let metrics: HomeMetrics
    let active: [PrayerListItem]

    init(database: PrayerDatabase, now: Date, overdueDayThreshold: Int, isSessionUnlocked: Bool) throws {
        metrics = try database.homeMetrics(
            now: now, overdueDayThreshold: overdueDayThreshold, isSessionUnlocked: isSessionUnlocked)
        active = try PrayerStore(database: database)
            .prayers(segment: .active, isSessionUnlocked: isSessionUnlocked, includingArchivedCards: false)
    }
}

/// One card of Home's second group: its first prayers and how many it leaves out.
nonisolated struct HomeTrailingCard: Identifiable, Equatable, Sendable {
    enum Kind: Equatable, Sendable { case overdue, unanswered, answeredOnThisDay }

    struct Row: Identifiable, Equatable, Sendable {
        let id: Int64
        let title: String
        /// The card name, or the year the prayer was answered.
        let detail: String
    }

    let kind: Kind
    let rows: [Row]
    let moreCount: Int

    var id: Kind { kind }

    var title: LocalizedStringResource {
        switch kind {
        case .overdue: "It’s Been a While"
        case .unanswered: "Unanswered"
        case .answeredOnThisDay: "Answered on This Day"
        }
    }

    /// The card's full list.
    @MainActor var route: HomeRoute {
        switch kind {
        case .overdue: .overdue
        case .unanswered: .unanswered
        case .answeredOnThisDay: .answeredOnThisDay
        }
    }

    /// The rows keep the order of each card's full list, except It's Been a While, whose rows run longest wait
    /// first while its list is grouped by collection and card.
    static func pick(metrics: HomeMetrics, active: [PrayerListItem], limit: Int) -> [HomeTrailingCard] {
        let overdue = active.items(withIds: metrics.overdue.map(\.id))
        let first = (overdue.isEmpty ? active : overdue).map {
            Row(id: $0.record.id, title: $0.record.title, detail: $0.cardTitle)
        }
        var cards = [HomeTrailingCard(overdue.isEmpty ? .unanswered : .overdue, listing: first, limit: limit)]
        let answered = metrics.answeredOnThisDay.map { record in
            let date = record.answeredAtTicks.flatMap { try? Date(ticks: $0) }
            return Row(id: record.id, title: record.title, detail: date?.formatted(.dateTime.year()) ?? "")
        }
        if !answered.isEmpty {
            cards.append(HomeTrailingCard(.answeredOnThisDay, listing: answered, limit: limit))
        }
        return cards
    }
}

nonisolated extension HomeTrailingCard {
    private init(_ kind: Kind, listing all: [Row], limit: Int) {
        self.init(kind: kind, rows: Array(all.prefix(limit)), moreCount: max(0, all.count - limit))
    }
}

/// Where Home's two groups of cards go.
nonisolated enum HomePlacement: Equatable, Sendable {
    /// The first group only.
    case oneColumn
    /// Both groups in one scroll, the second starting below the fold.
    case oneScroll(foldMidY: CGFloat)
    /// A list each side by side. The margins hold each column at its width inside its list.
    case sideBySide(leadingWidth: CGFloat, leading: EdgeInsets, trailing: EdgeInsets)
    /// A list each, above and below the fold.
    case stacked(above: CGFloat, gap: CGFloat)

    private static let widestColumn: CGFloat = 600

    var hasTwoLists: Bool {
        switch self {
        case .sideBySide, .stacked: true
        case .oneColumn, .oneScroll: false
        }
    }

    /// Where the first column's cards start, which the title lines up with.
    func cardLeading(width: CGFloat) -> CGFloat {
        if case .sideBySide(_, let leading, _) = self { return leading.leading }
        return indexCardMargin(listWidth: width)
    }

    static func pick(_ layout: FoldLayout, width: CGFloat) -> HomePlacement {
        switch (layout.arrangement, layout.fold) {
        case (.oneColumn, _), (.splitAboveAndBelow, nil):
            return .oneColumn
        case (.splitAboveAndBelow, let fold?):
            return fold.isHalfFolded
                ? .stacked(above: fold.frame.minY, gap: fold.frame.height)
                : .oneScroll(foldMidY: fold.frame.midY)
        case (.twoColumns, nil):
            // 32 pt at the sides and 24 pt between, until the columns reach their widest and stand 32 pt apart.
            let column = min(widestColumn, (width - 88) / 2)
            let gap: CGFloat = column < widestColumn ? 24 : 32
            let side = (width - 2 * column - gap) / 2
            return .sideBySide(
                leadingWidth: width / 2, leading: margins(side, gap / 2), trailing: margins(gap / 2, side))
        case (.twoColumns, let fold?):
            // Each column stays 20 pt from the middle of the fold, so a wide side leaves its room outside.
            let middle = fold.frame.midX
            return .sideBySide(
                leadingWidth: middle,
                leading: margins(max(16, middle - 20 - widestColumn), 20),
                trailing: margins(20, max(16, width - middle - 20 - widestColumn)))
        }
    }

    static func prayerLimit(_ layout: FoldLayout) -> Int {
        layout.fold == nil ? 5 : 3
    }

    /// The room to add above the second group of one scroll, so it starts 20 pt below the middle of the fold.
    static func spaceAboveSecondGroup(cardTop: CGFloat, foldMidY: CGFloat) -> CGFloat {
        max(0, foldMidY + 20 - cardTop)
    }

    private static func margins(_ leading: CGFloat, _ trailing: CGFloat) -> EdgeInsets {
        EdgeInsets(top: 0, leading: leading, bottom: 0, trailing: trailing)
    }
}
