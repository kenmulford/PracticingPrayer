import PrayerKit
import SwiftUI

/// The layout Prayers builds, from the view's size, the width class and a Duo's fold.
nonisolated struct PrayersSplit: Equatable, Sendable {
    enum Arrangement: Equatable, Sendable { case columns, stack, aboveAndBelow }

    /// Compact width, iPad and a Duo held wide share the split view, so a fold between them never swaps it.
    var arrangement = Arrangement.columns
    /// Nil leaves the width to the system.
    var leadingWidth: CGFloat?
    /// What each column adds to the system's 16 pt margin beside the fold.
    var foldMargin: CGFloat = 0
    /// The system's style can lay the list over the open prayer, across a Duo's fold or on an iPad held tall.
    /// A wide iPad keeps that style.
    var isBalanced = false

    static func pick(
        size: CGSize, horizontalSizeClass: UserInterfaceSizeClass?, fold: FoldLayout.Fold?, idiom: UIUserInterfaceIdiom
    ) -> PrayersSplit {
        // A phone before its fold is read too: unfolding widens the window first, and a system-style split view
        // shown then stays over the prayer after the style changes.
        var split = PrayersSplit(isBalanced: idiom == .phone)
        guard let fold else {
            // The system hides the list of a window that is taller than wide, however wide it is.
            if size.height > size.width,
                FoldLayout.pick(size: size, horizontalSizeClass: horizontalSizeClass, fold: nil).arrangement
                    == .twoColumns
            {
                (split.leadingWidth, split.isBalanced) = (TagsColumns().leadingWidth, true)
            }
            return split
        }
        switch FoldLayout.pick(size: size, horizontalSizeClass: horizontalSizeClass, fold: fold).arrangement {
        case .splitAboveAndBelow:
            split.arrangement = .aboveAndBelow
        case .oneColumn:
            // A split view shows two columns on any regular width, and collapses itself on a compact one.
            if horizontalSizeClass == .regular { split.arrangement = .stack }
        case .twoColumns:
            if fold.runsTopToBottom, horizontalSizeClass == .regular {
                (split.leadingWidth, split.foldMargin) = (fold.leadingColumnWidth, FoldLayout.Fold.columnMargin)
            }
        }
        return split
    }

    func rebuilds(_ shown: PrayersSplit?) -> Bool {
        guard let shown else { return false }
        // The style is chosen with an `if`, so a change of it rebuilds the split view too.
        return arrangement != shown.arrangement || isBalanced != shown.isBalanced
    }
}

/// One page of the Prayers path, which can hold the same card's or tag's page twice.
private struct PathPage: Hashable {
    let route: PrayersRoute
    let occurrence: Int
}

private struct PageFilters {
    var card = CardDetailFilter()
    var tag = TagPrayersFilter()
}

/// Keeps the occurrence a page had when it was pushed, so a second page of its route starts with its own filter.
private struct NumberedPage<Content: View>: View {
    @State private var occurrence: Int
    private let content: (Int) -> Content

    init(_ occurrence: Int, @ViewBuilder content: @escaping (Int) -> Content) {
        self.content = content
        self.occurrence = occurrence
    }

    var body: some View { content(occurrence) }
}

struct PrayersView: View {
    @Binding var path: [PrayersRoute]
    @Environment(AppServices.self) private var services
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass

    private var isSessionUnlocked: Bool { services.confidential.isUnlocked }

    @State private var selection: PrayersRoute?
    @State private var compactColumn = NavigationSplitViewColumn.sidebar
    @State private var columnVisibility = NavigationSplitViewVisibility.automatic
    @State private var geometry: FoldGeometry?
    // Nil until the first geometry, so no layout is built to be swapped at once.
    @State private var split: PrayersSplit?
    // The split view's identity, so a new value builds it again.
    @State private var unfolds = 0
    // Above the choice of layouts, so each side comes back where it was.
    @State private var scrollPlaces = ScrollPlaces()
    // Above the choice of layouts too, so a rebuilt card or tag page is narrowed as it was.
    @State private var pageFilters: [PathPage: PageFilters] = [:]
    @State private var segment: PrayerSegment = .active
    @State private var searchText = ""
    @State private var selectedTagIds: Set<Int64> = []
    @State private var tags: [PrayerTagRecord] = []
    @State private var seededFilter = false
    @State private var load: Result<[PrayerListItem], any Error>?
    @State private var pendingDelete: PrayerListItem?
    @State private var errorMessage: String?
    @State private var editingPrayer: PrayerEditorTarget?
    @State private var prayScope: PrayerTimeScope?

    private struct Query: Hashable {
        var segment: PrayerSegment
        var searchText: String
        var tagIds: Set<Int64>
    }

    private var isNarrowed: Bool {
        !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !selectedTagIds.isEmpty
    }

    private var picked: PrayersSplit? {
        geometry.map {
            .pick(
                size: $0.size, horizontalSizeClass: horizontalSizeClass, fold: $0.fold,
                idiom: UIDevice.current.userInterfaceIdiom)
        }
    }

    var body: some View {
        // A container of its own, so the sheets and tasks stay while the layout is swapped.
        ZStack {
            if let split {
                switch split.arrangement {
                case .columns: columns(split).id(unfolds)
                case .stack: oneColumn
                case .aboveAndBelow: halfFolded
                }
            }
        }
        .environment(\.scrollPlaces, scrollPlaces)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background {
            // The whole window, because the split view measures its columns from the window's edges.
            Color.clear
                .onGeometryChange(for: FoldGeometry.self) { FoldGeometry($0) } action: { geometry = $0 }
                .onUnfold {
                    scrollPlaces.keep()
                    unfolds += 1
                }
                .ignoresSafeArea()
        }
        // Behind the split view, which leaves the area of a top tab bar and of the tab sidebar undrawn.
        .background(.pageBackground, ignoresSafeAreaEdges: .all)
        .onChange(of: picked) { _, picked in
            if let picked { arrange(picked) }
        }
        .onChange(of: horizontalSizeClass) { showPlace() }
        .detailEditorSheets()
        // Above the choice of layouts, so folding a Duo keeps the typed text.
        .foldSheet(item: $editingPrayer, onDismiss: reload) { target in
            PrayerEditorView(
                prayerId: target.prayerId, database: services.database, reminders: services.reminders,
                isSessionUnlocked: isSessionUnlocked
            ) { outcome in
                if outcome == .deleted, let id = target.prayerId { deselect(id) }
            }
        }
        .onAppear { reloadTags() }
        .onChange(of: isSessionUnlocked) {
            reload()
            reloadTags()
        }
        .task(id: Query(segment: segment, searchText: searchText, tagIds: selectedTagIds)) { reload() }
        .onChange(of: selection) {
            path = []
            showPlace()
        }
        .onChange(of: path) {
            pageFilters = pageFilters.filter { page, _ in occurrences(of: page.route) > page.occurrence }
        }
    }

    private func occurrences(of route: PrayersRoute) -> Int {
        path.count { $0 == route }
    }

    private func filters(of route: PrayersRoute, _ occurrence: Int) -> Binding<PageFilters> {
        let page = PathPage(route: route, occurrence: occurrence)
        return Binding(get: { pageFilters[page] ?? PageFilters() }, set: { pageFilters[page] = $0 })
    }

    private func arrange(_ picked: PrayersSplit) {
        if picked.rebuilds(split) { scrollPlaces.keep() }
        showPlace()
        split = picked
    }

    // A collapsed split view shows the open prayer, or the card or tag page opened from it, and else the list.
    private func showPlace() {
        compactColumn = selection == nil ? .sidebar : .detail
    }

    @ViewBuilder
    private func columns(_ split: PrayersSplit) -> some View {
        if split.isBalanced {
            splitView(split).navigationSplitViewStyle(.balanced)
        } else {
            splitView(split)
        }
    }

    private func splitView(_ split: PrayersSplit) -> some View {
        NavigationSplitView(
            columnVisibility: split.leadingWidth == nil ? $columnVisibility : .constant(.doubleColumn),
            preferredCompactColumn: $compactColumn
        ) {
            listColumn
                .safeAreaPadding(.trailing, split.foldMargin)
                .toolbar(removing: split.leadingWidth == nil ? nil : .sidebarToggle)
                .navigationSplitViewColumnWidth(
                    min: split.leadingWidth, ideal: split.leadingWidth ?? UISplitViewController.automaticDimension,
                    max: split.leadingWidth)
        } detail: {
            detailStack
                .safeAreaPadding(.leading, split.foldMargin)
        }
    }

    // A tap on a row in a stack sets the selection and pushes nothing, so the selection is the first page.
    private var oneColumn: some View {
        NavigationStack(path: stackPath) {
            listColumn
                .navigationDestination(for: PrayersRoute.self) { destination($0) }
        }
    }

    private var halfFolded: some View {
        HalfFoldedArrangement {
            NavigationStack { listColumn }
        } lower: {
            detailStack
        }
    }

    private var detailStack: some View {
        NavigationStack(path: $path) {
            detailRoot
                .navigationDestination(for: PrayersRoute.self) { destination($0) }
        }
    }

    private var stackPath: Binding<[PrayersRoute]> {
        Binding(
            get: { (selection.map { [$0] } ?? []) + path },
            set: { pages in
                selection = pages.first
                path = Array(pages.dropFirst())
            })
    }

    // The list sets the selection again on a tap on the selected row, which must show it again.
    private var listedSelection: Binding<PrayersRoute?> {
        Binding(
            get: { selection },
            set: {
                selection = $0
                showPlace()
            })
    }

    private var listColumn: some View {
        content
            .accessibilityIdentifier("Shell_Root_prayers")
            .pageColor()
            .navigationTitle(Text(AppTab.prayers.title))
            .navigationBarTitleDisplayMode(.large)
            // Left to the system, the field is missing from the screen on some openings of the tab.
            .searchable(
                text: $searchText, placement: .navigationBarDrawer(displayMode: .always),
                prompt: Text("Search Prayers"))
            .safeAreaBar(edge: .top) {
                Picker("Prayers", selection: $segment) {
                    Text("Active").tag(PrayerSegment.active)
                    Text("Answered").tag(PrayerSegment.answered)
                    Text("All").tag(PrayerSegment.all)
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .padding(.horizontal)
                .padding(.bottom, 8)
            }
            .toolbar {
                PrayersToolbar(
                    tags: tags, selectedTagIds: $selectedTagIds, prayerTime: toolbarScope,
                    startPrayerTime: { prayScope = $0 }, newPrayer: { editingPrayer = .new },
                    isUnlocked: isSessionUnlocked, toggleConfidential: services.confidential.toggle)
            }
            .prayerTimeStart($prayScope)
            .deletePrayerDialog(isPresented: deleteBinding, title: pendingDelete?.record.title ?? "") {
                if let item = pendingDelete {
                    perform {
                        try store.delete(id: item.record.id)
                        services.reconcileReminders()
                        deselect(item.record.id)
                    }
                }
            }
            .alert("Couldn't Update Prayer", isPresented: errorBinding) {
                Button("OK") {}
            } message: {
                Text(errorMessage ?? "")
            }
    }

    @ViewBuilder
    private var detailRoot: some View {
        if let selection {
            destination(selection)
        } else {
            ContentUnavailableView("Select a Prayer", systemImage: "list.bullet")
                .pageColor()
        }
    }

    @ViewBuilder
    private func destination(_ route: PrayersRoute) -> some View {
        switch route {
        case .prayer(let id):
            PrayerDetailView(
                prayerId: id, cardRoute: PrayersRoute.card(id:), openTag: { path.append(.tagPrayers(id: $0)) },
                onChange: reload, onClose: { closeDetail(route) })
        case .card(let id):
            NumberedPage(occurrences(of: route) - 1) { occurrence in
                CardDetailView(
                    cardId: id, prayerRoute: PrayersRoute.prayer(id:), onChange: reload,
                    onClose: { closeDetail(route) }, keptFilter: filters(of: route, occurrence).card)
            }
        case .tagPrayers(let id):
            NumberedPage(occurrences(of: route) - 1) { occurrence in
                TagPrayersView(
                    tagId: id, path: $path, tagRoute: PrayersRoute.tagPrayers(id:),
                    prayerRoute: PrayersRoute.prayer(id:),
                    onChange: {
                        reloadTags()
                        reload()
                    }, keptFilter: filters(of: route, occurrence).tag,
                    hasLargeTitle: showsLargeTagTitles(
                        horizontalSizeClass: horizontalSizeClass, fold: geometry?.fold))
            }
        }
    }

    private func closeDetail(_ route: PrayersRoute) {
        path.close(route, under: &selection)
        reload()
    }

    // A deleted prayer must not stay open in the detail pane.
    private func deselect(_ prayerId: Int64) {
        guard selection == .prayer(id: prayerId) else { return }
        selection = nil
        path = []
    }

    private var toolbarScope: PrayerTimeScope? {
        guard case .success(let items)? = load else { return nil }
        return PrayerTimeScope.activePrayers(in: items)
    }

    private var store: PrayerStore { PrayerStore(database: services.database) }

    @ViewBuilder
    private var content: some View {
        switch load {
        case .none:
            ProgressView()
        case .failure:
            ContentUnavailableView {
                Label("Can't Load Prayers", systemImage: "exclamationmark.triangle")
            } actions: {
                Button("Try Again") { reload() }
                    .buttonStyle(.borderedProminent)
                    .prominentLabel()
            }
        case .success(let items) where items.isEmpty:
            if isNarrowed {
                PageSearchEmptyState(text: searchText)
            } else {
                switch segment {
                case .active: ContentUnavailableView("No Active Prayers", systemImage: "list.bullet")
                case .answered: ContentUnavailableView("No Answered Prayers", systemImage: "list.bullet")
                case .all: ContentUnavailableView("No Prayers", systemImage: "list.bullet")
                }
            }
        case .success(let items):
            let isBesideFold = (split?.foldMargin ?? 0) > 0
            List(selection: listedSelection) {
                ForEach(items, id: \.record.id) { item in
                    NavigationLink(value: PrayersRoute.prayer(id: item.record.id)) {
                        PrayerListRow(
                            prayer: item.record, cardTitle: item.cardTitle, isImported: item.record.isImported ?? false)
                    }
                    .prayerRowActions(
                        item,
                        setAnswered: { answered in
                            perform {
                                if answered {
                                    try store.markAnswered(id: item.record.id, now: .now)
                                } else {
                                    try store.markActive(id: item.record.id, now: .now)
                                }
                                services.reconcileReminders()
                            }
                        },
                        pray: { prayScope = .prayers([item.record.id]) },
                        edit: { editingPrayer = .edit(item.record.id) },
                        requestDelete: { pendingDelete = item })
                    .scrollRow(item.record.id)
                    // One compact column shows no chosen row.
                    .paperRow(
                        isSelected: horizontalSizeClass == .regular && selection == .prayer(id: item.record.id))
                    // A leading column would leave the arrow out.
                    .navigationLinkIndicatorVisibility(.visible)
                }
            }
            .listStyle(.insetGrouped)
            // Left to the system, the rows reach 16 pt past the search field and segments toward a Duo's fold.
            .sideMargins { _ in
                isBesideFold ? EdgeInsets(top: 0, leading: 20, bottom: 0, trailing: 16) : nil
            }
            .keepsScroll("prayers", rows: items.map(\.record.id))
        }
    }

    private var deleteBinding: Binding<Bool> {
        Binding(get: { pendingDelete != nil }, set: { if !$0 { pendingDelete = nil } })
    }

    private var errorBinding: Binding<Bool> {
        Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })
    }

    private func perform(_ change: () throws -> Void) {
        do {
            try change()
        } catch {
            errorMessage = error.localizedDescription
        }
        reload()
    }

    private func reload() {
        load = Result {
            try store.prayers(
                segment: segment, search: searchText, tagIds: selectedTagIds, isSessionUnlocked: isSessionUnlocked)
        }
    }

    private func reloadTags() {
        tags = (try? TagStore(database: services.database).tags(isSessionUnlocked: isSessionUnlocked).map(\.tag)) ?? []
        #if DEBUG
        // UI tests cannot read menu row labels, so `-PrayersFilterTagIds 7,8` seeds the selection once.
        if !seededFilter, let ids = UserDefaults.standard.string(forKey: "PrayersFilterTagIds") {
            selectedTagIds = Set(ids.split(separator: ",").compactMap { Int64($0) })
        }
        seededFilter = true
        #endif
        selectedTagIds = TagFilterMenu.pruned(selectedTagIds, to: tags)
    }
}
