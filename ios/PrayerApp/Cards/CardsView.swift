import PrayerKit
import SwiftUI
import TipKit

/// The columns Cards shows on a regular width, from the width of the Cards view and the tab sidebar.
nonisolated struct CardsColumns: Equatable, Sendable {
    var visibility = NavigationSplitViewVisibility.automatic
    // nil leaves a width to the system.
    var collectionsWidth: CGFloat?
    var cardsWidth: CGFloat?
    /// The system tiles three columns at 1032 pt only when the card column states a minimum this narrow.
    var detailMinimumWidth: CGFloat?

    static func pick(
        width: CGFloat, isTabSidebarOpen: Bool, textSize: DynamicTypeSize, hasNoCards: Bool = false
    ) -> CardsColumns {
        var columns = CardsColumns()
        // 1372 pt holds both columns beside a 600 pt card with 16 pt on each side. 1032 pt is the portrait width of a
        // 13-inch iPad.
        if width >= 1372 {
            (columns.collectionsWidth, columns.cardsWidth) = (320, 420)
        } else if width >= 1032 {
            (columns.collectionsWidth, columns.cardsWidth) = (300, 370)
        }
        if width >= 1032 { columns.detailMinimumWidth = 320 }
        // At these sizes the large title "Collections" is up to 311 pt wide, and is cut off in the narrower column.
        if textSize.isAccessibilitySize { columns.collectionsWidth = 360 }
        // The system's own card column cuts off the large title "Loose Cards" at the two largest sizes. From 1032 pt
        // three columns are on screen, which leaves this one no room to grow.
        if width < 1032, textSize >= .accessibility4 { columns.cardsWidth = 400 }
        // The tab sidebar is a column of its own, and Cards shows three at most.
        // Below 1032 pt the system's own choice hides the cards column too. With no cards, the collections column
        // holds Add Card.
        columns.visibility = !isTabSidebarOpen && (width >= 1032 || hasNoCards) ? .all : .doubleColumn
        return columns
    }
}

/// Which columns Cards builds, from the width class and a Duo's fold.
nonisolated struct CardsSplit: Equatable, Sendable {
    /// Compact width and an open Duo share one view, so folding never swaps it.
    var hasTwoColumns = true
    /// Nil leaves the width to the system.
    var leadingWidth: CGFloat?
    /// What each column adds to the system's 16 pt margin beside the fold.
    var foldMargin: CGFloat = 0
    /// What the leading column takes back from its navigation controller.
    var barRoom: CGFloat = 0
    /// A half folded Duo held tall shows its two sides in place of a split view.
    var isAboveAndBelow = false

    /// Only compact width leaves the two columns' widths to the system.
    var isCompact: Bool { hasTwoColumns && !isAboveAndBelow && leadingWidth == nil }

    static func pick(horizontalSizeClass: UserInterfaceSizeClass?, fold: FoldLayout.Fold?) -> CardsSplit {
        let arrangement = FoldLayout.pick(size: .zero, horizontalSizeClass: horizontalSizeClass, fold: fold).arrangement
        if arrangement == .splitAboveAndBelow { return CardsSplit(isAboveAndBelow: true) }
        guard horizontalSizeClass == .regular else { return CardsSplit() }
        guard let fold else { return CardsSplit(hasTwoColumns: false) }
        guard fold.runsTopToBottom else { return CardsSplit(leadingWidth: 280) }
        return CardsSplit(
            leadingWidth: fold.leadingColumnWidth, foldMargin: fold.splitColumnMargin,
            barRoom: FoldLayout.barRoom(horizontalSizeClass: horizontalSizeClass, fold: fold))
    }
}

/// What a half folded Duo held tall shows on each side of the fold.
struct CardsHalfFoldedPanes: Equatable {
    /// Its cards are above the fold; nil shows "Select a Collection" there.
    let collection: Int64?
    /// The card below the fold; nil shows the collections list there.
    let card: CardsRoute?

    /// With no card open the collections list is already below, so there is nothing to go back to.
    var showsBack: Bool { card != nil }

    static func pick(selection: CardsRoute?, collection: Int64?) -> CardsHalfFoldedPanes {
        CardsHalfFoldedPanes(collection: collection, card: selection)
    }
}

struct CardsView: View {
    @Binding var path: [CardsRoute]
    @Environment(AppServices.self) private var services
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.tabBarPlacement) private var tabBarPlacement
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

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
    // Nil until the first geometry, so no columns are built to be swapped at once.
    @State private var split: CardsSplit?
    // The two column split view's identity, so a new value builds it again.
    @State private var unfolds = 0
    @State private var place = CardsPlace()
    // Above the choice of arrangements, so both sides come back where they were.
    @State private var scrollPlaces = ScrollPlaces()
    // There too, so a rebuilt card or tag page is narrowed as it was.
    @State private var pageFilters: [PathPage<CardsRoute>: PageFilters] = [:]
    @State private var isOpenedFromResults = false
    @State private var isSelecting = false
    @State private var selectedIds: Set<Int64> = []
    @State private var selectionOrder: [Int64] = []
    @State private var newCard: NewCard?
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

    private struct NewCard: Identifiable {
        /// 0 is Loose Cards.
        let boxId: Int64
        var id: Int64 { boxId }
    }

    private struct CollectionEditorTarget: Identifiable {
        let record: CardBoxRecord?
        var id: Int64 { record?.id ?? 0 }
    }

    private var isSearching: Bool {
        !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private var isNarrowed: Bool { isSearching || !selectedTagIds.isEmpty }

    private var listFilter: CardListFilter { CardListFilter(searchText: searchText, tagIds: selectedTagIds) }

    /// The title of the empty message of a narrowed list.
    private var emptyTitle: String {
        isSearching ? PageSearchEmptyState.title(for: searchText) : String(localized: "No Matching Cards")
    }

    private var resultText: String? {
        guard case .success(let list)? = load else { return nil }
        return ResultAnnouncement.text(
            isNarrowed: isNarrowed, count: list.totalMatchCount, unit: .cards, emptyTitle: emptyTitle,
            tagNames: TagFilterMenu.selectedNames(selectedTagIds, in: tags))
    }

    private var isTabSidebarOpen: Bool { tabBarPlacement == .sidebar }

    private var columns: CardsColumns {
        .pick(width: width, isTabSidebarOpen: isTabSidebarOpen, textSize: dynamicTypeSize, hasNoCards: hasNoCards)
    }

    private var removedToggle: ToolbarDefaultItemKind? { isTabSidebarOpen ? .sidebarToggle : nil }

    // For three columns. The system writes .all here when the person brings the column up, and the column's own
    // onAppear runs while it is closed too.
    private var isCollectionsColumnShown: Bool { columnVisibility == .all }

    private var isEmptiedByTagFilter: Bool {
        guard case .success(let list)? = load else { return false }
        return list.totalMatchCount == 0 && !isSearching && !selectedTagIds.isEmpty
    }

    var body: some View {
        // A container of its own, so the sheets and tasks stay while the columns are swapped.
        ZStack {
            if let split {
                if split.isAboveAndBelow {
                    halfFolded
                } else if split.hasTwoColumns {
                    twoColumns(split).id(unfolds)
                } else {
                    threeColumns
                }
            }
        }
        .environment(\.scrollPlaces, scrollPlaces)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background {
            // The whole window, because the split view measures its columns from the window's edges.
            Color.clear
                .onGeometryChange(for: FoldGeometry.self) { FoldGeometry($0) } action: {
                    arrange(.pick(horizontalSizeClass: horizontalSizeClass, fold: $0.fold))
                }
                .onUnfold(keeping: scrollPlaces, rebuilding: $unfolds)
                .ignoresSafeArea()
        }
        // Behind the split view, which leaves the area of a top tab bar and of the tab sidebar undrawn.
        .pageBackdrop()
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        // Set only on these changes, so a column the person hides stays hidden.
        .onChange(of: width) { showColumns() }
        .onChange(of: isTabSidebarOpen, initial: true) { showColumns() }
        // The first card, or the last one going, changes a narrow view's columns.
        .onChange(of: hasNoCards) { if width < 1032 { showColumns() } }
        .onChange(of: horizontalSizeClass) {
            // Three columns wait for the geometry, which on unfolding knows of the fold.
            if horizontalSizeClass == .compact {
                arrange(.pick(horizontalSizeClass: .compact, fold: nil))
                showPlaceOnFold()
            }
            selectCollection(shownBefore: collectionRows)
        }
        .detailEditorSheets()
        // On the split view and not in a column, so folding a Duo keeps the typed text.
        .foldSheet(item: $collectionEditor, onDismiss: reloadAfterCollectionChange) { target in
            CollectionEditorView(database: services.database, collection: target.record, onFinish: {})
        }
        .foldSheet(item: $newCard, onDismiss: reload) { target in
            CardEditorView(
                card: nil, initialBoxId: target.boxId, database: services.database,
                preferences: services.preferences, isSessionUnlocked: isSessionUnlocked
            ) { _ in }
        }
        .collectionDeleteFlow(target: $collectionToDelete, onDeleted: reloadAfterCollectionChange)
        .onAppear {
            bannerDismissed = services.preferences.collectionsBannerDismissed
            reloadTags()
        }
        .task(id: listFilter) { reload() }
        .announcesResult(resultText, for: listFilter)
        .task { await watchTip() }
        .onChange(of: selection) {
            path = []
            if selection != nil {
                compactColumn = .detail
            } else if horizontalSizeClass == .compact, isOpenedFromResults {
                // Back from a result shows the results, with no collection selected behind them.
                collectionSelection = nil
                compactColumn = .sidebar
            }
        }
        .onChange(of: collectionSelection) {
            if !keepsOpenPages {
                selection = nil
                path = []
            }
            keepsOpenPages = false
            if collectionSelection == nil {
                isSelecting = false
                selectedIds = []
                selectionOrder = []
            }
        }
        .onChange(of: isSessionUnlocked) {
            reload()
            reloadTags()
        }
        .onChange(of: services.confidential.relockCount) {
            if let selection, ProtectedContent(services).hides(selection) { self.selection = nil }
        }
        .onChange(of: pages) { pageFilters = pageFilters.pruned(to: pages) }
    }

    private func arrange(_ next: CardsSplit) {
        if let split {
            // An open result moves between the stack's root and a pushed page, which rebuilds its page.
            let movesResult = isOpenedFromResults && selection != nil && split.isCompact != next.isCompact
            if split.isAboveAndBelow != next.isAboveAndBelow || movesResult { scrollPlaces.keep() }
        }
        split = next
    }

    // Both lists keep their selection bindings, so a tap on a row selects it and pushes nothing.
    private var halfFolded: some View {
        let panes = CardsHalfFoldedPanes.pick(selection: selection, collection: collectionSelection)
        return HalfFoldedArrangement {
            NavigationStack {
                contentColumn
                    .toolbar {
                        if panes.showsBack {
                            ToolbarItem(placement: .topBarLeading) {
                                Button("Back", systemImage: "chevron.backward", action: closeCard)
                            }
                        }
                    }
            }
        } lower: {
            NavigationStack(path: $path) {
                Group {
                    if let card = panes.card {
                        destination(card)
                    } else {
                        sidebarColumn
                    }
                }
                .navigationDestination(for: CardsRoute.self) { route in
                    destination(route)
                }
            }
        }
    }

    private func closeCard() {
        place.personTapped()
        selection = nil
        path = []
    }

    // Compact width and an open Duo.
    private func twoColumns(_ split: CardsSplit) -> some View {
        NavigationSplitView(columnVisibility: .constant(.doubleColumn), preferredCompactColumn: $compactColumn) {
            sidebarColumn
                .leadingFoldColumn(margin: split.foldMargin, barRoom: split.barRoom)
                .toolbar(removing: .sidebarToggle)
                .navigationSplitViewColumnWidth(
                    min: split.leadingWidth, ideal: split.leadingWidth ?? UISplitViewController.automaticDimension,
                    max: split.leadingWidth)
        } detail: {
            NavigationStack(path: stackPath) {
                stackRoot
                    .navigationDestination(for: CardsRoute.self) { route in
                        destination(route)
                    }
            }
            .foldMargin(.leading, split.foldMargin)
        }
        .navigationSplitViewStyle(.balanced)
    }

    private var threeColumns: some View {
        NavigationSplitView(columnVisibility: $columnVisibility, preferredCompactColumn: $compactColumn) {
            sidebarColumn
                .toolbar(removing: removedToggle)
                // The automatic dimension is the system's own width. A conditional modifier would rebuild the
                // column when the width crosses 1032 pt and lose its scroll position and unsaved text.
                .navigationSplitViewColumnWidth(
                    ideal: columns.collectionsWidth ?? UISplitViewController.automaticDimension)
        } content: {
            contentColumn
                // The Add Card tip lives in the Collections column, so this one shows it while that one is hidden.
                .safeAreaBar(edge: .top) {
                    if !isCollectionsColumnShown {
                        addCardTipView
                            .padding(.horizontal)
                            .padding(.bottom, 8)
                    }
                }
                .toolbar(removing: removedToggle)
                .navigationSplitViewColumnWidth(ideal: columns.cardsWidth ?? UISplitViewController.automaticDimension)
        } detail: {
            NavigationStack(path: $path) {
                detailRoot
                    .navigationDestination(for: CardsRoute.self) { route in
                        destination(route)
                    }
            }
            .navigationSplitViewColumnWidth(
                min: columns.detailMinimumWidth,
                ideal: columns.detailMinimumWidth ?? UISplitViewController.automaticDimension)
        }
        .navigationSplitViewStyle(.balanced)
    }

    private var sidebarColumn: some View {
        sidebar
            .pageColor()
            .navigationTitle(Text(AppTab.cards.title))
            .navigationBarTitleDisplayMode(.large)
            .background(LargeTitleRoom(isLarge: split?.hasTwoColumns == false).ignoresSafeArea())
            .searchable(text: $searchText, placement: .navigationBarDrawer(displayMode: .always), prompt: Text("Search Cards"))
            .pageSubtitle(filterSubtitle)
            .toolbar {
                CardsToolbar(
                    tags: tags,
                    selectedTagIds: $selectedTagIds,
                    addCard: { addCard(toBox: 0) },
                    addCollection: addCollection,
                    isUnlocked: isSessionUnlocked,
                    toggleConfidential: services.confidential.toggle
                )
            }
            .prayerTimeStart($collectionPrayScope)
    }

    // A result opened in compact width is the stack's root, so Back returns to the results with no
    // collection's cards between. It goes by the columns and not the width class, which changes before the
    // scroll places are kept.
    private var isResultAtRoot: Bool {
        split?.isCompact == true && isOpenedFromResults && selection != nil
    }

    /// The open card and the pages pushed from it.
    private var pages: [CardsRoute] { (selection.map { [$0] } ?? []) + path }

    private var stackPath: Binding<[CardsRoute]> {
        Binding(
            get: { isResultAtRoot ? path : pages },
            set: { changed in
                guard changed != (isResultAtRoot ? path : pages) else { return }
                place.personTapped()
                if isResultAtRoot {
                    path = changed
                    return
                }
                if changed.first != selection { isOpenedFromResults = false }
                selection = changed.first
                path = Array(changed.dropFirst())
            })
    }

    @ViewBuilder
    private var stackRoot: some View {
        if isResultAtRoot, let selection {
            destination(selection)
        } else {
            contentColumn
        }
    }

    private var cardSelection: Binding<CardsRoute?> {
        Binding(get: { selection }, set: { open($0, fromResults: false) })
    }

    // The split view empties the trailing stack when the leading list's selection changes, so only three columns,
    // whose open card is that stack's root, mark the open result.
    private var resultSelection: Binding<CardsRoute?> {
        Binding(
            get: { split?.hasTwoColumns == false ? selection : nil },
            set: { open($0, fromResults: true) })
    }

    // The list sets the selection again on a tap on the selected row, which makes it the person's place.
    private var listedCollectionSelection: Binding<Int64?> {
        Binding(
            get: { collectionSelection },
            set: {
                place.personTapped()
                collectionSelection = $0
                compactColumn = $0 == nil ? .sidebar : .detail
            })
    }

    private func open(_ route: CardsRoute?, fromResults: Bool) {
        place.personTapped()
        isOpenedFromResults = fromResults
        selection = route
    }

    private func showPlaceOnFold() {
        switch place.shownOnFolding(
            pages: pages, collection: collectionSelection, rows: collectionRows, database: services.database,
            isSessionUnlocked: isSessionUnlocked)
        {
        case .page:
            compactColumn = .detail
        case .collection:
            selection = nil
            path = []
            compactColumn = .detail
        case .list:
            selection = nil
            path = []
            collectionSelection = nil
            compactColumn = .sidebar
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
                        .stateButtonStyle()
                        .prominentLabel()
                }
            case .success(let list) where list.totalMatchCount == 0:
                if isSearching {
                    PageSearchEmptyState(text: searchText)
                } else if !selectedTagIds.isEmpty {
                    TagFilterEmptyState(title: emptyTitle) { selectedTagIds = [] }
                } else {
                    VStack {
                        addCardTipView.padding(.horizontal)
                        ContentUnavailableView {
                            Label("No Prayer Cards", systemImage: "rectangle.stack")
                        } actions: {
                            PageActionButton(title: "Add Card") { addCard(toBox: 0) }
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

    private func addCard(toBox boxId: Int64) {
        place.personTapped()
        newCard = NewCard(boxId: boxId)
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

    /// A collections column is 300 pt wide at its narrowest, where the largest text needs the row's full width.
    private var collectionInsets: EdgeInsets? {
        dynamicTypeSize.isAccessibilitySize ? EdgeInsets(top: 10, leading: 10, bottom: 10, trailing: 10) : nil
    }

    private func collectionsList() -> some View {
        List(selection: listedCollectionSelection) {
            listTips
            Section {
                ForEach(rootSections.user, id: \.boxId) { section in
                    collectionLink(section).scrollRow(section.boxId).listRowInsets(collectionInsets)
                        .paperRow(isSelected: isChosen(section))
                        .modifier(
                            CollectionRowMenu(
                                box: section.box, canPray: prayableCollectionIds.contains(section.boxId),
                                pray: { collectionPrayScope = .collection($0.id) },
                                edit: editCollection, delete: deleteCollection))
                }
            }
            Section {
                ForEach(rootSections.system, id: \.boxId) { section in
                    collectionLink(section).scrollRow(section.boxId).listRowInsets(collectionInsets)
                        .paperRow(isSelected: isChosen(section))
                }
            }
        }
        .listStyle(.insetGrouped)
        .keepsScroll("collections", rows: (rootSections.user + rootSections.system).map(\.boxId))
    }

    // One compact column shows no chosen row.
    private func isChosen(_ section: CardSection) -> Bool {
        horizontalSizeClass == .regular && section.boxId == collectionSelection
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
            // A leading column would leave the arrow out, and at the largest sizes the row draws its own.
            .navigationLinkIndicatorVisibility(dynamicTypeSize.isAccessibilitySize ? .hidden : .visible)
            .tag(section.boxId)
        }
    }

    private var contentColumn: some View {
        Group {
            if let id = collectionSelection {
                CollectionCardsView(
                    boxId: id, selection: cardSelection, isSelecting: $isSelecting,
                    selectedIds: $selectedIds, selectionOrder: $selectionOrder, revision: listRevision,
                    onTap: { place.personTapped() }, addCard: { addCard(toBox: id) }, onChange: reload,
                    onRemoved: deselect, onMerged: showMerged, onEdit: editCollection, onDelete: deleteCollection,
                    // Three columns are built only for a regular width with no fold.
                    hasLargeTitle: split?.hasTwoColumns == false)
            } else {
                ContentUnavailableView("Select a Collection", systemImage: "folder")
            }
        }
        .pageColor()
    }

    private func editCollection(_ box: CardBoxRecord) {
        place.personTapped()
        collectionEditor = CollectionEditorTarget(record: box)
    }

    private func deleteCollection(_ box: CardBoxRecord) {
        place.personTapped()
        collectionToDelete = box
    }

    private func browsingList(_ list: CardList) -> some View {
        CardRowActionsHost(onChange: reload, onRemoved: deselect) { perform in
            List(selection: resultSelection) {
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
                                .scrollRow(item.card.id)
                                .paperRow()
                            } else {
                                NavigationLink(value: CardsRoute.card(id: item.card.id)) {
                                    CardRow(item: item, isHidden: isHidden(item, in: section))
                                }
                                .navigationLinkIndicatorVisibility(.visible)
                                .modifier(
                                    CardRowActions(
                                        item: item, archivedFolderId: Int64(services.preferences.archivedFolderId)
                                    ) { perform($0, item) })
                                .scrollRow(item.card.id)
                                .paperRow(isSelected: resultSelection.wrappedValue == .card(id: item.card.id))
                            }
                        }
                    } header: {
                        Text("\(sectionName(section)) · \(section.cards.count)")
                            .foregroundStyle(.secondaryText)
                            .accessibilityAddTraits(.isHeader)
                    }
                }
            }
            .listStyle(.insetGrouped)
            .keepsScroll("results", rows: list.sections.flatMap { $0.cards.map(\.card.id) })
        }
    }

    private func isHidden(_ item: CardListItem, in section: CardSection) -> Bool {
        ProtectionPolicy.effectiveMode(of: item.card, box: section.box) == .hidden
    }

    private func openProtected(_ item: CardListItem) async {
        if await services.confidential.authenticate(reason: "Open protected card") {
            open(.card(id: item.card.id), fromResults: true)
        }
    }

    private func openProtectedCollection(_ section: CardSection) async {
        if await services.confidential.authenticate(reason: "Open protected collection") {
            listedCollectionSelection.wrappedValue = section.boxId
        }
    }

    private var filterSubtitle: String {
        ResultAnnouncement.filteredBy(TagFilterMenu.selectedNames(selectedTagIds, in: tags))
    }

    private func sectionName(_ section: CardSection) -> String {
        section.box?.name ?? String(localized: "Loose Cards")
    }

    @ViewBuilder
    private var detailRoot: some View {
        if let selection {
            destination(selection)
        } else {
            Group {
                if isEmptiedByTagFilter, !isCollectionsColumnShown {
                    TagFilterEmptyState(title: emptyTitle) { selectedTagIds = [] }
                } else {
                    ContentUnavailableView("Select a Prayer Card", systemImage: "rectangle.stack")
                }
            }
            .pageColor()
        }
    }

    @ViewBuilder
    private func destination(_ route: CardsRoute) -> some View {
        switch route {
        case .card(let id):
            FilteredPage(route, in: pages, filters: $pageFilters) { filters in
                CardDetailView(
                    cardId: id, prayerRoute: CardsRoute.prayer(id:), revision: listRevision, onChange: reload,
                    onClose: { closeDetail(route) }, keptFilter: filters.card)
            }
        case .prayer(let id):
            PrayerDetailView(
                prayerId: id, cardRoute: CardsRoute.card(id:), openTag: { path.append(.tagPrayers(id: $0)) },
                onChange: reload, onClose: { closeDetail(route) })
        case .tagPrayers(let id):
            FilteredPage(route, in: pages, filters: $pageFilters) { filters in
                TagPrayersView(
                    tagId: id, path: $path, tagRoute: CardsRoute.tagPrayers(id:), prayerRoute: CardsRoute.prayer(id:),
                    onChange: {
                        reloadTags()
                        reload()
                    }, keptFilter: filters.tag,
                    // Three columns are built only for a regular width with no fold.
                    hasLargeTitle: split?.hasTwoColumns == false)
            }
        }
    }

    private func closeDetail(_ route: CardsRoute) {
        // A page already gone can still ask, and that is no tap of the person's.
        guard pages.contains(route) else { return }
        place.personTapped()
        path.close(route, under: &selection)
        reload()
    }

    // A removed or archived card must not stay open in the detail pane.
    private func deselect(_ cardId: Int64) {
        guard selection == .card(id: cardId) else { return }
        place.personTapped()
        selection = nil
        path = []
    }

    // An original left open beside the list or below the fold gives its place to the card it went into.
    private func showMerged(_ originals: Set<Int64>, into cardId: Int64) {
        guard
            let next = Self.selectionAfterMerge(
                selection, originals: originals, into: cardId, isSessionUnlocked: isSessionUnlocked,
                content: ProtectedContent(services))
        else { return }
        place.personTapped()
        path = []
        selection = next
    }

    /// The outer nil leaves the open page alone, and an inner nil closes it and opens nothing.
    static func selectionAfterMerge(
        _ selection: CardsRoute?, originals: Set<Int64>, into cardId: Int64, isSessionUnlocked: Bool,
        content: ProtectedContent
    ) -> CardsRoute?? {
        guard case .card(let open) = selection, originals.contains(open) else { return nil }
        // While cards are locked a protected card stays shut until the person asks for it and passes the owner check.
        let staysShut = !isSessionUnlocked && content.hidesCard(cardId)
        return .some(staysShut ? nil : .card(id: cardId))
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
            try services.database.cardList(filter: listFilter, isSessionUnlocked: isSessionUnlocked)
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
        // A result can be in another collection than the chosen one, so a lock that moves the choice leaves it
        // open. A protected result is closed for its own sake.
        let keepsResult = isOpenedFromResults && selection != nil && !isSessionUnlocked
        if horizontalSizeClass == .regular {
            let chosen = CollectionProtection.selection(
                among: hasNoCards ? [] : collectionRows, shownBefore: shownBefore, current: collectionSelection,
                isSessionUnlocked: isSessionUnlocked)
            if chosen != collectionSelection { place.appSelectedCollection() }
            if chosen != collectionSelection, collectionSelection == nil || keepsResult { keepsOpenPages = true }
            collectionSelection = chosen
        } else if let id = collectionSelection,
            CollectionProtection.selection(
                among: collectionRows, shownBefore: [], current: id, isSessionUnlocked: isSessionUnlocked) != id
        {
            if keepsResult { keepsOpenPages = true }
            collectionSelection = nil
        }
        // Compact width would otherwise stay on the empty cards column.
        if wasSelected, collectionSelection == nil, !keepsResult { compactColumn = .sidebar }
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

private struct TagFilterEmptyState: View {
    let title: String
    let clearFilter: () -> Void

    var body: some View {
        ContentUnavailableView {
            Label(title, systemImage: "line.3.horizontal.decrease.circle")
        } description: {
            Text("No cards have a prayer with the selected tags.")
                .foregroundStyle(.secondaryText)
        } actions: {
            PageActionButton(title: "Clear Filter", action: clearFilter)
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
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var name: String { section.box?.name ?? String(localized: "Loose Cards") }

    var body: some View {
        HStack {
            // At the largest sizes anything beside the name breaks it inside a word, so the arrow sits by the count.
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading) {
                    Text(verbatim: name)
                        .foregroundStyle(Color.primary)
                    HStack {
                        Text(HomeModel.countText(section.cards.count, of: .cards))
                            .font(.subheadline)
                            .secondaryRowStyle()
                        Spacer(minLength: 0)
                        CardSymbol(systemName: "chevron.forward", color: .secondaryText)
                            .accessibilityHidden(true)
                    }
                }
            } else {
                Label {
                    Text(verbatim: name)
                        .foregroundStyle(Color.primary)
                } icon: {
                    Image(systemName: section.boxId == 0 ? "tray" : "folder")
                        .foregroundStyle(Color.accentColor)
                }
                Spacer()
                Text(section.cards.count, format: .number)
                    .monospacedDigit()
                    .secondaryRowStyle()
                    .accessibilityLabel(HomeModel.countText(section.cards.count, of: .cards))
            }
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("Collections_Row_\(section.boxId)")
    }
}

private struct LockedCollectionRow: View {
    let section: CardSection
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        HStack {
            if dynamicTypeSize.isAccessibilitySize {
                // The lock sits above, so the name has the row's whole width.
                VStack(alignment: .leading) {
                    Image(systemName: "lock.fill")
                    Text(verbatim: section.box?.name ?? "")
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(String(localized: "\(section.box?.name ?? ""), locked"))
            } else {
                CollectionNameLabel(name: section.box?.name ?? "", isLocked: true)
            }
            Spacer()
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("Collections_Row_\(section.boxId)")
    }
}
