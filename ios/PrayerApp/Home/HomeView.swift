import Observation
import PrayerKit
import SwiftUI
import TipKit

enum HomeCountUnit { case prayers, cards }

@Observable
final class HomeModel {
    private(set) var metrics = HomeMetrics(
        overdue: [], activeCards: 0, unanswered: 0, lastPrayed: nil, answeredOnThisDay: [])
    private(set) var active: [PrayerListItem] = []
    /// The day Home shows. It moves only with a read, so the date and the counts agree.
    private(set) var readAt = Date.now
    private(set) var loadFailed = false
    private(set) var hasLoaded = false
    /// Whether the values held were read with protected prayers showing.
    private var holdsUnlocked = false
    private var latestLoad = 0

    func load(isSessionUnlocked: Bool = false, _ read: @escaping @Sendable () throws -> HomeRead) async {
        latestLoad += 1
        let thisLoad = latestLoad
        // Before the read, so a slow or failed one never leaves a protected prayer behind a relock.
        if holdsUnlocked, !isSessionUnlocked { dropValues() }
        let result = await Task.detached { Result { try read() } }.value
        // An overtaken read may come from a session that has since locked.
        guard thisLoad == latestLoad else { return }
        switch result {
        case .success(let result):
            metrics = result.metrics
            active = result.active
            readAt = .now
            hasLoaded = true
            holdsUnlocked = isSessionUnlocked
            loadFailed = false
        case .failure:
            loadFailed = true
        }
    }

    /// The last prayed day stays, because it is the same in a locked session.
    private func dropValues() {
        metrics = HomeMetrics(
            overdue: [], activeCards: 0, unanswered: 0, lastPrayed: metrics.lastPrayed, answeredOnThisDay: [])
        active = []
        hasLoaded = false
        holdsUnlocked = false
    }

    /// Empty until a load finishes, so no card says there is nothing before anything was read.
    func trailingCards(limit: Int) -> [HomeTrailingCard] {
        guard hasLoaded, !loadFailed else { return [] }
        return HomeTrailingCard.pick(metrics: metrics, active: active, limit: limit)
    }

    static func lastPrayedText(
        _ date: Date?, now: Date, calendar: Calendar = .current, locale: Locale = .current
    ) -> String {
        if let date {
            if calendar.isDate(date, inSameDayAs: now) { return String(localized: "Last prayed today") }
            if let yesterday = calendar.date(byAdding: .day, value: -1, to: now),
                calendar.isDate(date, inSameDayAs: yesterday)
            {
                return String(localized: "Last prayed yesterday")
            }
        }
        return CardDetailHeader.lastPrayedText(
            date, now: now, isAccessibilitySize: false, calendar: calendar, locale: locale)
    }

    static func countText(_ count: Int, of unit: HomeCountUnit) -> String {
        switch unit {
        case .prayers: TagRow.countText(count)
        case .cards: String(localized: "\(count) cards")
        }
    }
}

struct HomeView: View {
    @Binding var path: [HomeRoute]
    @Environment(AppServices.self) private var services
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @State private var model = HomeModel()
    @State private var showingQuickAdd = false
    @State private var showingPrayerTime = false
    @State private var prayerTimeSheet: PrayerTimeSheet?
    @State private var layout = FoldLayout()
    @State private var frame = CGRect.zero
    /// Keeps the second list's place while one list is on screen. A hidden list would stay in the accessibility
    /// tree, and the navigation bar can follow it in place of the first one and lose the large title.
    @State private var scrollPlaces = ScrollPlaces()
    @State private var isAtTop = true
    /// Where the second group of one scroll would start with no room added, as last measured and at rest.
    @State private var secondGroupTop: CGFloat?
    @State private var restingSecondGroupTop: CGFloat?

    private var placement: HomePlacement { .pick(layout, width: frame.width) }

    var body: some View {
        columns
            .onFoldLayoutChange(openTallRule: .splitAboveAndBelow) { next in
                // The width moves margins only, so the layout alone says whether the second list goes.
                if placement.hasTwoLists, !HomePlacement.pick(next, width: frame.width).hasTwoLists {
                    scrollPlaces.keep()
                }
                layout = next
            }
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { frame = $0 }
            .pageColor()
            .background(LargeTitleInset(leading: placement.cardLeading(width: frame.width)))
            .onChange(of: isAtTop ? secondGroupTop : nil) { _, top in
                if let top { restingSecondGroupTop = top }
            }
            .navigationTitle("Home")
            .navigationBarTitleDisplayMode(.large)
            .navigationDestination(for: HomeRoute.self) { route in
                switch route {
                case .overdue: HomeListView(scope: .overdue)
                case .unanswered: HomeListView(scope: .unanswered)
                case .activeCards: HomeListView(scope: .activeCards)
                case .answeredOnThisDay: HomeListView(scope: .answeredOnThisDay)
                case .prayer(let id):
                    PrayerDetailView(
                        prayerId: id, cardRoute: HomeRoute.card(id:), openTag: { path.append(.tagPrayers(id: $0)) },
                        onChange: {}, onClose: { path.close(route) })
                case .card(let id):
                    CardDetailView(
                        cardId: id, prayerRoute: HomeRoute.prayer(id:), onChange: {}, onClose: { path.close(route) })
                case .tagPrayers(let id):
                    TagPrayersView(
                        tagId: id, path: $path, tagRoute: HomeRoute.tagPrayers(id:),
                        prayerRoute: HomeRoute.prayer(id:), onChange: {},
                        hasLargeTitle: showsLargeTagTitles(
                            horizontalSizeClass: horizontalSizeClass, fold: layout.fold))
                }
            }
            .toolbar {
                if #available(iOS 27, *) {
                    ToolbarItem(placement: .topBarTrailing) { quickAddButton }
                        .visibilityPriority(.high)
                } else {
                    ToolbarItem(placement: .topBarTrailing) { quickAddButton }
                }
            }
            .foldSheet(isPresented: $showingQuickAdd, onDismiss: reload) {
                QuickAddView(database: services.database)
            }
            .prayerTimeSheets($prayerTimeSheet)
            .onAppear(perform: reload)
            // Prayer Time is a cover on `AppShell`, so closing it may not call `onAppear` here.
            .onChange(of: services.prayerSession == nil) { _, isOver in
                if isOver { reload() }
            }
            .onChange(of: scenePhase) { _, phase in
                if phase == .active { reload() }
            }
            .onChange(of: services.confidential.isUnlocked) { reload() }
    }

    private var quickAddButton: some View {
        Button("Quick Add", systemImage: "plus") { showingQuickAdd = true }
    }

    // AnyLayout and a frame that changes in place keep each list, so folding never rebuilds one and loses its scroll.
    private var columns: some View {
        let placement = placement
        let stack: AnyLayout
        var firstWidth: CGFloat?
        var firstHeight: CGFloat?
        switch placement {
        case .sideBySide(let width, _, _):
            stack = AnyLayout(HStackLayout(spacing: 0))
            firstWidth = width
        case .stacked(let above, let gap):
            stack = AnyLayout(VStackLayout(spacing: gap))
            firstHeight = above
        case .oneColumn, .oneScroll:
            stack = AnyLayout(ZStackLayout())
        }
        return stack {
            firstList(placement)
                .frame(width: firstWidth, height: firstHeight)
            if placement.hasTwoLists {
                secondList(placement)
                    .environment(\.scrollPlaces, scrollPlaces)
            }
        }
    }

    private func firstList(_ placement: HomePlacement) -> some View {
        var margins: EdgeInsets?
        if case .sideBySide(_, let leading, _) = placement { margins = leading }
        return List {
            if model.loadFailed {
                ContentUnavailableView {
                    Label("Unable to Load Home", systemImage: "exclamationmark.triangle")
                } actions: {
                    PageActionButton(title: "Retry", action: reload)
                }
                // A row's default button style makes the whole row the button.
                .buttonStyle(.borderless)
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
                .listSectionSeparator(.hidden)
            } else {
                Section {
                    prayerTimeRow
                }
                .listSectionSeparator(.hidden)
                todayCard
                if case .oneScroll(let foldMidY) = placement {
                    let space = restingSecondGroupTop.map {
                        HomePlacement.spaceAboveSecondGroup(cardTop: $0, foldMidY: frame.minY + foldMidY)
                    }
                    secondGroup(spaceAbove: space ?? 0) { top in
                        secondGroupTop = top
                        // Scrolling away also removes the card, and the room must not change then.
                        if top == nil, isAtTop { restingSecondGroupTop = nil }
                    }
                }
            }
        }
        .indexCardList(margins: margins)
        .onScrollGeometryChange(for: Bool.self) {
            abs($0.contentOffset.y + $0.contentInsets.top) < 1
        } action: { _, atTop in
            isAtTop = atTop
        }
        .bottomFade()
        .accessibilityIdentifier("Shell_Root_home")
    }

    private func secondList(_ placement: HomePlacement) -> some View {
        var margins: EdgeInsets?
        if case .sideBySide(_, _, let trailing) = placement { margins = trailing }
        let rows = model.trailingCards(limit: HomePlacement.prayerLimit(layout))
            .flatMap { [$0.headerRow] + $0.rows.map(\.id) }
        return List {
            secondGroup()
        }
        .indexCardList(margins: margins)
        .bottomFade()
        .keepsScroll("home", rows: rows)
        .accessibilityIdentifier("Home_SecondGroup")
    }

    private func secondGroup(spaceAbove: CGFloat = 0, onTop: ((CGFloat?) -> Void)? = nil) -> some View {
        ForEach(model.trailingCards(limit: HomePlacement.prayerLimit(layout))) { card in
            let isFirst = card.kind != .answeredOnThisDay
            HomeTrailingCardView(
                card: card, spaceAbove: isFirst ? spaceAbove : 0, onTop: isFirst ? onTop : nil)
        }
    }

    private var prayerTimeRow: some View {
        VStack(spacing: 8) {
            prayerTimeButton
            Text(verbatim: HomeModel.lastPrayedText(model.metrics.lastPrayed, now: model.readAt))
                .font(.subheadline)
                .foregroundStyle(.secondaryText)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .listRowInsets(EdgeInsets())
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }

    private var prayerTimeButton: some View {
        Button {
            showingPrayerTime = true
            services.onboarding.advance(from: .prayerTime)
        } label: {
            prayerTimeLabel
                .bold()
                .frame(maxWidth: .infinity)
                .prominentLabel()
        }
        .buttonStyle(.glassProminent)
        .controlSize(.large)
        .disabled(model.metrics.unanswered == 0)
        .accessibilityIdentifier("Home_PrayerTimeButton")
        .popoverTip(services.onboarding.tips.currentTip as? PrayerTimeTip)
        .prayerTimeLauncher(isPresented: $showingPrayerTime, sheet: $prayerTimeSheet)
    }

    @ViewBuilder
    private var prayerTimeLabel: some View {
        if dynamicTypeSize >= .accessibility3 {
            Text("Prayer Time")
        } else {
            Label("Prayer Time", image: .prayingHands)
                .labelStyle(.titleAndIcon)
                // The custom symbol vanishes from a button at accessibility sizes without this.
                .imageScale(.medium)
        }
    }

    private var todayCard: some View {
        let metrics = model.metrics
        return IndexCard(isStacked: true) {
            TodayHeader(date: model.readAt)
        } lines: {
            line(.overdue, "It’s Been a While", systemImage: "clock", count: metrics.overdue.count)
            line(.unanswered, "Unanswered", systemImage: "circle", count: metrics.unanswered)
            line(
                .activeCards, "Active Cards", systemImage: "rectangle.stack", count: metrics.activeCards,
                unit: .cards)
            if !metrics.answeredOnThisDay.isEmpty {
                line(
                    .answeredOnThisDay, "Answered on This Day", systemImage: "checkmark.circle",
                    count: metrics.answeredOnThisDay.count)
            }
        }
    }

    private func line(
        _ route: HomeRoute, _ title: LocalizedStringResource, systemImage: String, count: Int,
        unit: HomeCountUnit = .prayers
    ) -> some View {
        // No number until a read lands, because a zero says there is nothing.
        let shownCount = model.hasLoaded ? count : nil
        let countText = shownCount.map { HomeModel.countText($0, of: unit) }
        return NavigationLink(value: route) {
            HomeLineLabel(title: title, systemImage: systemImage, count: shownCount, countText: countText)
        }
        // The system's arrow keeps growing with the text size, so the line draws its own.
        .navigationLinkIndicatorVisibility(.hidden)
        .indexCardControl()
        .accessibilityLabel(Text(title))
        .accessibilityValue(Text(verbatim: countText ?? ""))
    }

    private func reload() {
        let database = services.database
        let threshold = services.preferences.overdueDayThreshold
        let isUnlocked = services.confidential.isUnlocked
        Task {
            await model.load(isSessionUnlocked: isUnlocked) {
                try HomeRead(
                    database: database, now: .now, overdueDayThreshold: threshold, isSessionUnlocked: isUnlocked)
            }
        }
    }
}

private extension HomeTrailingCard {
    /// Negative, so a title's row never shares an id with a prayer's.
    var headerRow: Int64 { kind == .answeredOnThisDay ? -2 : -1 }
}

private struct HomeTrailingCardView: View {
    let card: HomeTrailingCard
    let spaceAbove: CGFloat
    /// Reports where the card would start with no room added, and nil when it leaves the screen.
    let onTop: ((CGFloat?) -> Void)?

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let inset = IndexCardRow.pick(isHeader: true, isFirst: true, isLast: false)
            .contentInsets(isAccessibilitySize: dynamicTypeSize.isAccessibilitySize, isInCollection: false).top
        IndexCard(spaceAbove: spaceAbove) {
            Text(card.title)
                .font(.title2.bold())
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityAddTraits(.isHeader)
                .onGeometryChange(for: CGFloat.self) {
                    $0.frame(in: .global).minY
                } action: {
                    onTop?($0 - inset - spaceAbove)
                }
                .onDisappear { onTop?(nil) }
                .scrollRow(card.headerRow)
        } lines: {
            if card.rows.isEmpty {
                Text("No Unanswered Prayers")
                    .foregroundStyle(.secondaryText)
            }
            ForEach(card.rows) { row in
                link(.prayer(id: row.id)) {
                    VStack(alignment: .leading) {
                        Text(verbatim: row.title)
                        Text(verbatim: row.detail)
                            .font(.subheadline)
                            .foregroundStyle(.secondaryText)
                    }
                }
                .scrollRow(row.id)
            }
            if card.moreCount > 0 {
                link(card.route) {
                    Text("… and \(card.moreCount) more prayers")
                        .foregroundStyle(.secondaryText)
                }
            }
        }
    }

    private func link(_ route: HomeRoute, @ViewBuilder label: () -> some View) -> some View {
        NavigationLink(value: route) {
            HStack(spacing: 10) {
                label()
                    .frame(maxWidth: .infinity, alignment: .leading)
                CardSymbol(systemName: "chevron.forward", color: .secondaryText)
                    .accessibilityHidden(true)
            }
        }
        // The system's arrow keeps growing with the text size, so the line draws its own.
        .navigationLinkIndicatorVisibility(.hidden)
        .indexCardControl()
    }
}

private struct TodayHeader: View {
    let date: Date

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if dynamicTypeSize.isAccessibilitySize {
            stacked
        } else {
            ViewThatFits(in: .horizontal) {
                HStack(alignment: .firstTextBaseline) {
                    title
                    Spacer(minLength: 8)
                    dateText
                }
                stacked
            }
        }
    }

    private var stacked: some View {
        VStack(alignment: .leading, spacing: 0) {
            title
            dateText
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var title: some View {
        Text("Today")
            .font(.title2.bold())
            .accessibilityAddTraits(.isHeader)
    }

    private var dateText: some View {
        Text(date, format: .dateTime.weekday(.wide).month(.wide).day())
            .font(.subheadline)
            .foregroundStyle(.secondaryText)
    }
}

private struct HomeLineLabel: View {
    let title: LocalizedStringResource
    let systemImage: String
    let count: Int?
    let countText: String?

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let isLargeText = dynamicTypeSize.isAccessibilitySize
        HStack(spacing: 10) {
            // The symbol sits beside the title, not centered on a title with its count under it.
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                CardSymbol(systemName: systemImage, color: .accentColor)
                    .frame(minWidth: 28)
                    .accessibilityHidden(true)
                VStack(alignment: .leading) {
                    Text(title)
                    if isLargeText, let countText {
                        Text(verbatim: countText)
                            .foregroundStyle(.secondaryText)
                    }
                }
            }
            Spacer(minLength: 0)
            if !isLargeText, let count {
                Text(count, format: .number)
                    .foregroundStyle(.secondaryText)
                    .monospacedDigit()
            }
            CardSymbol(systemName: "chevron.forward", color: .secondaryText)
                .accessibilityHidden(true)
        }
    }
}
