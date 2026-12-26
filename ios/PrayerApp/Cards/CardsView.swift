import PrayerKit
import SwiftUI
import TipKit

/// The columns Cards shows on a regular width, from the width of the Cards view and the tab sidebar.
nonisolated struct CardsColumns: Equatable, Sendable {
    var visibility = NavigationSplitViewVisibility.automatic
    // nil leaves a width to the system.
    var collectionsWidth: CGFloat?
    var cardsWidth: CGFloat?

    static func pick(width: CGFloat, isTabSidebarOpen: Bool) -> CardsColumns {
        var columns = CardsColumns()
        // 1372 pt holds both columns beside a 600 pt card with 16 pt on each side. 1032 pt is the portrait width of a
        // 13-inch iPad.
        if width >= 1372 {
            (columns.collectionsWidth, columns.cardsWidth) = (320, 420)
        } else if width >= 1032 {
            (columns.collectionsWidth, columns.cardsWidth) = (300, 370)
        }
        // The tab sidebar is a column of its own, and Cards shows three at most.
        columns.visibility = isTabSidebarOpen ? .doubleColumn : width >= 1032 ? .all : .automatic
        return columns
    }
}

struct CardsView: View {
    @Binding var path: [CardsRoute]
    @Environment(AppServices.self) private var services
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.tabBarPlacement) private var tabBarPlacement

    private var isSessionUnlocked: Bool { services.confidential.isUnlocked }
    private let tip = CollectionsTip()

    @State private var searchText = ""
    @State private var selection: CardsRoute?
    @State private var collectionSelection: Int64?
    @State private var listRevision = 0
    @State private var rootSections = CollectionRootSections()
    // The rows of the last list with no search or filter, because a narrowed list can leave out a row that is
    // still there.
    @State private var collectionRows: [CardSection] = []
    @State private var hasNoCards = false
    // Set when the app fills an empty selection, which must not close what the person is reading.
    @State private var keepsOpenPages = false
    @State private var compactColumn = NavigationSplitViewColumn.sidebar
    @State private var columnVisibility = NavigationSplitViewVisibility.automatic
    @State private var columnRequest: Task<Void, Never>?
    @State private var width: CGFloat = 0
    @State private var isAddingCard = false
    @State private var load: Result<CardList, any Error>?
    @State private var tags: [PrayerTagRecord] = []
    @State private var selectedTagIds: Set<Int64> = []
    @State private var seededFilter = false
    // Hidden until the stored preference is read, so a dismissed tip never flashes.
    @State private var bannerDismissed = true
    @State private var collectionPrayScope: PrayerTimeScope?
    @State private var collectionEditor: CollectionEditorTarget?
    @State private var collectionToDelete: CardBoxRecord?
    @State private var prayableCollectionIds: Set<Int64> = []

    private struct CollectionEditorTarget: Identifiable {
        let record: CardBoxRecord?
        var id: Int64 { record?.id ?? 0 }
    }

    private var isSearching: Bool {
        !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private var isNarrowed: Bool { isSearching || !selectedTagIds.isEmpty }

    private var isTabSidebarOpen: Bool { tabBarPlacement == .sidebar }

    private var columns: CardsColumns { .pick(width: width, isTabSidebarOpen: isTabSidebarOpen) }

    private var removedToggle: ToolbarDefaultItemKind? { isTabSidebarOpen ? .sidebarToggle : nil }

    var body: some View {
        NavigationSplitView(columnVisibility: $columnVisibility, preferredCompactColumn: $compactColumn) {
            sidebar
                .pageColor()
                .navigationTitle(Text(AppTab.cards.title))
                .navigationBarTitleDisplayMode(.large)
                .searchable(text: $searchText, placement: .navigationBarDrawer(displayMode: .always), prompt: Text("Search Cards"))
                .pageSubtitle(filterSubtitle)
                .toolbar {
                    CardsToolbar(
                        tags: tags,
                        selectedTagIds: $selectedTagIds,
                        addCard: addCard,
                        addCollection: addCollection,
                        isUnlocked: isSessionUnlocked,
                        toggleConfidential: services.confidential.toggle
                    )
                }
                .sheet(isPresented: $isAddingCard, onDismiss: reload) {
                    CardEditorView(
                        card: nil, database: services.database, preferences: services.preferences,
                        isSessionUnlocked: isSessionUnlocked
                    ) { _ in }
                }
                .prayerTimeStart($collectionPrayScope)
                .toolbar(removing: removedToggle)
                // The automatic dimension is the system's own width. A conditional modifier would rebuild the
                // column when the width crosses 1032 pt and lose its scroll position and unsaved text.
                .navigationSplitViewColumnWidth(
                    ideal: columns.collectionsWidth ?? UISplitViewController.automaticDimension)
        } content: {
            contentColumn
                .pageColor()
                .toolbar(removing: removedToggle)
                .navigationSplitViewColumnWidth(ideal: columns.cardsWidth ?? UISplitViewController.automaticDimension)
        } detail: {
            NavigationStack(path: $path) {
                detailRoot
                    .navigationDestination(for: CardsRoute.self) { route in
                        destination(route)
                    }
            }
        }
        .navigationSplitViewStyle(.balanced)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        // Set only on these changes, so a column the person hides stays hidden.
        .onChange(of: width) { showColumns() }
        .onChange(of: isTabSidebarOpen, initial: true) { showColumns() }
        .onChange(of: horizontalSizeClass) { selectCollection(shownBefore: collectionRows) }
        .detailEditorSheets()
        // On the split view and not in a column, so folding a Duo keeps the typed name.
        .sheet(item: $collectionEditor, onDismiss: reloadAfterCollectionChange) { target in
            CollectionEditorView(database: services.database, collection: target.record, onFinish: {})
        }
        .collectionDeleteFlow(target: $collectionToDelete, onDeleted: reloadAfterCollectionChange)
        .onAppear {
            bannerDismissed = services.preferences.collectionsBannerDismissed
            reloadTags()
        }
        .task(id: CardListFilter(searchText: searchText, tagIds: selectedTagIds)) { reload() }
        .task { await watchTip() }
        .onChange(of: selection) {
            path = []
            if selection != nil { compactColumn = .detail }
        }
        .onChange(of: collectionSelection) {
            if !keepsOpenPages {
                selection = nil
                path = []
            }
            keepsOpenPages = false
        }
        .onChange(of: isSessionUnlocked) {
            reload()
            reloadTags()
        }
    }

    // With no column beside the detail, as after a narrow window, the split view writes .doubleColumn back over the
    // first .all, so the value is asked for once more.
    private func showColumns() {
        let visibility = columns.visibility
        columnVisibility = visibility
        columnRequest?.cancel()
        columnRequest = Task {
            guard (try? await Task.sleep(for: .milliseconds(200))) != nil else { return }
            columnVisibility = visibility
        }
    }

    @ViewBuilder
    private var sidebar: some View {
        Group {
            switch load {
            case .none:
                Color.clear
            case .failure:
                ContentUnavailableView {
                    Label("Can't Load Prayer Cards", systemImage: "exclamationmark.triangle")
                } actions: {
                    Button("Try Again") { reload() }
                        .buttonStyle(.borderedProminent)
                        .prominentLabel()
                }
            case .success(let list) where list.totalMatchCount == 0:
                if isSearching {
                    PageSearchEmptyState(text: searchText)
                } else if !selectedTagIds.isEmpty {
                    ContentUnavailableView {
                        Label("No Matching Cards", systemImage: "line.3.horizontal.decrease.circle")
                    } description: {
                        Text("No cards have a prayer with the selected tags.")
                            .foregroundStyle(.secondaryText)
                    } actions: {
                        PageActionButton(title: "Clear Filter") { selectedTagIds = [] }
                    }
                } else {
                    VStack {
                        addCardTipView.padding(.horizontal)
                        ContentUnavailableView {
                            Label("No Prayer Cards", systemImage: "rectangle.stack")
                        } actions: {
                            PageActionButton(title: "Add Card", action: addCard)
                        }
                    }
                }
            case .success(let list):
                cardList(list)
            }
        }
        .accessibilityIdentifier("Shell_Root_cards")
    }

    @ViewBuilder
    private func cardList(_ list: CardList) -> some View {
        if isNarrowed {
            browsingList(list)
        } else {
            collectionsList()
        }
    }

    private func addCard() {
        isAddingCard = true
        services.onboarding.advance(from: .addCard)
    }

    private func addCollection() {
        collectionEditor = CollectionEditorTarget(record: nil)
    }

    @ViewBuilder
    private var addCardTipView: some View {
        if let tip = services.onboarding.tips.currentTip as? AddCardTip {
            TipView(tip, arrowEdge: .top)
        }
    }

    private var listTips: some View {
        Group {
            addCardTipView.selectionDisabled()
            if !bannerDismissed {
                TipView(tip).selectionDisabled()
            }
        }
    }

    private func collectionsList() -> some View {
        List(selection: $collectionSelection) {
            listTips
            Section {
                ForEach(rootSections.user, id: \.boxId) { section in
                    collectionLink(section).modifier(
                        CollectionRowMenu(
                            box: section.box, canPray: prayableCollectionIds.contains(section.boxId),
                            pray: { collectionPrayScope = .collection($0.id) },
                            edit: { collectionEditor = CollectionEditorTarget(record: $0) },
                            delete: { collectionToDelete = $0 }))
                }
            }
            Section {
                ForEach(rootSections.system, id: \.boxId) { collectionLink($0) }
            }
        }
        .listStyle(.insetGrouped)
    }

    @ViewBuilder
    private func collectionLink(_ section: CardSection) -> some View {
        if CollectionProtection.rootState(of: section.box, isSessionUnlocked: isSessionUnlocked) == .locked {
            Button {
                Task { await openProtectedCollection(section) }
            } label: {
                LockedCollectionRow(section: section)
            }
            .buttonStyle(.plain)
            .selectionDisabled()
        } else {
            NavigationLink(value: section.boxId) {
                CollectionRow(section: section)
            }
            .tag(section.boxId)
        }
    }

    @ViewBuilder
    private var contentColumn: some View {
        if let id = collectionSelection {
            CollectionCardsView(
                boxId: id, selection: $selection, revision: listRevision, onChange: reload,
                onEdit: { collectionEditor = CollectionEditorTarget(record: $0) },
                onDelete: { collectionToDelete = $0 })
        } else {
            ContentUnavailableView("Select a Collection", systemImage: "folder")
        }
    }

    private func browsingList(_ list: CardList) -> some View {
        CardRowActionsHost(onChange: reload, onRemoved: deselect) { perform in
            List(selection: $selection) {
                listTips
                ForEach(list.sections.filter { !$0.cards.isEmpty }, id: \.boxId) { section in
                    Section(isExpanded: .constant(true)) {
                        ForEach(section.cards, id: \.card.id) { item in
                            if item.isMasked {
                                Button {
                                    Task { await openProtected(item) }
                                } label: {
                                    CardRow(item: item)
                                }
                                .buttonStyle(.plain)
                                .selectionDisabled()
                            } else {
                                NavigationLink(value: CardsRoute.card(id: item.card.id)) {
                                    CardRow(item: item, isHidden: isHidden(item, in: section))
                                }
                                .modifier(
                                    CardRowActions(
                                        item: item, archivedFolderId: Int64(services.preferences.archivedFolderId)
                                    ) { perform($0, item) })
                            }
                        }
                    } header: {
                        Text("\(sectionName(section)) · \(section.cards.count)")
                            .foregroundStyle(.secondaryText)
                            .accessibilityAddTraits(.isHeader)
                    }
                }
            }
            .listStyle(.sidebar)
        }
    }

    private func isHidden(_ item: CardListItem, in section: CardSection) -> Bool {
        ProtectionPolicy.effectiveMode(of: item.card, box: section.box) == .hidden
    }

    private func openProtected(_ item: CardListItem) async {
        if await services.confidential.authenticate(reason: "Open protected card") {
            selection = .card(id: item.card.id)
        }
    }

    private func openProtectedCollection(_ section: CardSection) async {
        if await services.confidential.authenticate(reason: "Open protected collection") {
            collectionSelection = section.boxId
            compactColumn = .content
        }
    }

    private var filterSubtitle: String {
        let names = TagFilterMenu.selectedNames(selectedTagIds, in: tags).joined(separator: ", ")
        return names.isEmpty ? "" : String(localized: "Filtered by \(names)")
    }

    private func sectionName(_ section: CardSection) -> String {
        section.box?.name ?? String(localized: "Loose Cards")
    }

    @ViewBuilder
    private var detailRoot: some View {
        if let selection {
            destination(selection)
        } else {
            ContentUnavailableView("Select a Prayer Card", systemImage: "rectangle.stack")
                .pageColor()
        }
    }

    @ViewBuilder
    private func destination(_ route: CardsRoute) -> some View {
        switch route {
        case .card(let id):
            CardDetailView(
                cardId: id, prayerRoute: CardsRoute.prayer(id:), revision: listRevision, onChange: reload,
                onClose: closeDetail)
        case .prayer(let id):
            PrayerDetailView(
                prayerId: id, cardRoute: CardsRoute.card(id:), openTag: { path.append(.tagPrayers(id: $0)) },
                onChange: reload, onClose: closeDetail)
        case .tagPrayers(let id):
            TagPrayersView(
                tagId: id, path: $path, tagRoute: CardsRoute.tagPrayers(id:), prayerRoute: CardsRoute.prayer(id:),
                onChange: {
                    reloadTags()
                    reload()
                })
        }
    }

    private func closeDetail() {
        if path.isEmpty { selection = nil } else { path.removeLast() }
        reload()
    }

    // A removed or archived card must not stay open in the detail pane.
    private func deselect(_ cardId: Int64) {
        guard selection == .card(id: cardId) else { return }
        selection = nil
        path = []
    }

    // A delete can take the open card with it, and a pushed prayer page with that card.
    private func reloadAfterCollectionChange() {
        reload()
        if Self.showsDeletedCard(selection, database: services.database) {
            selection = nil
            path = []
        }
    }

    static func showsDeletedCard(_ selection: CardsRoute?, database: PrayerDatabase) -> Bool {
        guard case .card(let id) = selection,
            case .success(.none) = Result(catching: { try database.effectiveProtectionMode(ofCard: id) })
        else { return false }
        return true
    }

    private func reload() {
        load = Result {
            try services.database.cardList(
                filter: CardListFilter(searchText: searchText, tagIds: selectedTagIds), isSessionUnlocked: isSessionUnlocked)
        }
        if case .success(let list) = load {
            rootSections = CollectionProtection.rootSections(list.sections, isSessionUnlocked: isSessionUnlocked)
        } else {
            rootSections = CollectionRootSections()
        }
        let everything = isNarrowed
            ? try? services.database.cardList(isSessionUnlocked: isSessionUnlocked) : try? load?.get()
        if let everything { updateCollectionRows(everything) }
        prayableCollectionIds = Set(
            ((try? PrayerTimeLauncher(database: services.database).collectionOptions(isSessionUnlocked: isSessionUnlocked)) ?? [])
                .map(\.id))
        listRevision &+= 1
    }

    private func updateCollectionRows(_ list: CardList) {
        let sections = CollectionProtection.rootSections(list.sections, isSessionUnlocked: isSessionUnlocked)
        let shownBefore = collectionRows
        collectionRows = sections.user + sections.system
        hasNoCards = list.totalMatchCount == 0
        selectCollection(shownBefore: shownBefore)
    }

    // More than one column fills the second column without a tap. One column only drops a selection that is gone.
    private func selectCollection(shownBefore: [CardSection]) {
        let wasSelected = collectionSelection != nil
        if horizontalSizeClass == .regular {
            let chosen = CollectionProtection.selection(
                among: hasNoCards ? [] : collectionRows, shownBefore: shownBefore, current: collectionSelection,
                isSessionUnlocked: isSessionUnlocked)
            if collectionSelection == nil, chosen != nil { keepsOpenPages = true }
            collectionSelection = chosen
        } else if let id = collectionSelection,
            CollectionProtection.selection(
                among: collectionRows, shownBefore: [], current: id, isSessionUnlocked: isSessionUnlocked) != id
        {
            collectionSelection = nil
        }
        // Compact width would otherwise stay on the empty cards column.
        if wasSelected, collectionSelection == nil { compactColumn = .sidebar }
    }

    private func reloadTags() {
        tags = (try? TagStore(database: services.database).tags(isSessionUnlocked: isSessionUnlocked).map(\.tag)) ?? []
        #if DEBUG
        // UI tests cannot read menu row labels, so `-CardsFilterTagIds 7,8` seeds the selection once.
        if !seededFilter, let ids = UserDefaults.standard.string(forKey: "CardsFilterTagIds") {
            selectedTagIds = Set(ids.split(separator: ",").compactMap { Int64($0) })
        }
        seededFilter = true
        #endif
        selectedTagIds = TagFilterMenu.pruned(selectedTagIds, to: tags)
    }

    private func dismissBanner() {
        services.preferences.collectionsBannerDismissed = true
        bannerDismissed = true
    }

    private func watchTip() async {
        for await _ in tip.shouldDisplayUpdates {
            if case .invalidated = tip.status {
                dismissBanner()
                return
            }
        }
    }
}

struct CollectionRowMenu: ViewModifier {
    enum Item: Hashable { case pray, edit, delete }

    let box: CardBoxRecord?
    let canPray: Bool
    let pray: (CardBoxRecord) -> Void
    let edit: (CardBoxRecord) -> Void
    let delete: (CardBoxRecord) -> Void

    /// Loose Cards and system collections get none. An unavailable item is left out, not disabled.
    static func actions(for box: CardBoxRecord?, canPray: Bool) -> [Item] {
        guard let box, !box.isSystem else { return [] }
        return canPray ? [.pray, .edit, .delete] : [.edit, .delete]
    }

    func body(content: Content) -> some View {
        let actions = Self.actions(for: box, canPray: canPray)
        if let box, !actions.isEmpty {
            content.contextMenu {
                ForEach(actions, id: \.self) { action in
                    switch action {
                    case .pray:
                        Button("Prayer Time", image: .prayingHands) { pray(box) }
                    case .edit:
                        Button("Edit Collection", systemImage: "pencil") { edit(box) }
                    case .delete:
                        Button("Delete Collection…", systemImage: "trash", role: .destructive) { delete(box) }
                    }
                }
            }
        } else {
            content
        }
    }
}

private struct CollectionRow: View {
    let section: CardSection

    var body: some View {
        HStack {
            Label(
                section.box?.name ?? String(localized: "Loose Cards"),
                systemImage: section.boxId == 0 ? "tray" : "folder")
            Spacer()
            Text(section.cards.count, format: .number)
                .monospacedDigit()
                .secondaryRowStyle()
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("Collections_Row_\(section.boxId)")
    }
}

private struct LockedCollectionRow: View {
    let section: CardSection

    var body: some View {
        HStack {
            CollectionNameLabel(name: section.box?.name ?? "", isLocked: true)
            Spacer()
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("Collections_Row_\(section.boxId)")
    }
}
