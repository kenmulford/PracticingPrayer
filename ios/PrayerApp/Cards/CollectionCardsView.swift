import PrayerKit
import SwiftUI

struct CollectionCardsView: View {
    let boxId: Int64
    @Binding var selection: CardsRoute?
    @Binding var isSelecting: Bool
    @Binding var selectedIds: Set<Int64>
    /// The same ids in the order they were selected. Held above, because folding a Duo rebuilds this view.
    @Binding var selectionOrder: [Int64]
    let revision: Int
    /// A tap that acts here and leaves the selection as it is.
    let onTap: () -> Void
    let addCard: () -> Void
    let onChange: () -> Void
    let onRemoved: (Int64) -> Void
    /// The cards that were merged and the card they went into, told before anything reloads.
    let onMerged: (Set<Int64>, Int64) -> Void
    let onEdit: (CardBoxRecord) -> Void
    let onDelete: (CardBoxRecord) -> Void
    /// Read by the screen above the split view column, because a column's own width class is compact.
    let hasLargeTitle: Bool

    @Environment(AppServices.self) private var services
    @Environment(DetailEditorPresenter.self) private var editors
    @State private var load: Result<CardList, any Error>?
    @State private var selectedItems: [CardListItem] = []
    @State private var isWorking = false
    @State private var bulkError: String?
    @State private var confirmDelete = false
    @State private var prayScope: PrayerTimeScope?
    @State private var canPrayCollection = false
    @State private var seededSelectMode = false

    init(
        boxId: Int64, selection: Binding<CardsRoute?>, isSelecting: Binding<Bool>,
        selectedIds: Binding<Set<Int64>>, selectionOrder: Binding<[Int64]>, revision: Int,
        onTap: @escaping () -> Void, addCard: @escaping () -> Void, onChange: @escaping () -> Void,
        onRemoved: @escaping (Int64) -> Void, onMerged: @escaping (Set<Int64>, Int64) -> Void,
        onEdit: @escaping (CardBoxRecord) -> Void, onDelete: @escaping (CardBoxRecord) -> Void,
        hasLargeTitle: Bool = false
    ) {
        self.boxId = boxId
        _selection = selection
        _isSelecting = isSelecting
        _selectedIds = selectedIds
        _selectionOrder = selectionOrder
        self.revision = revision
        self.onTap = onTap
        self.addCard = addCard
        self.onChange = onChange
        self.onRemoved = onRemoved
        self.onMerged = onMerged
        self.onEdit = onEdit
        self.onDelete = onDelete
        self.hasLargeTitle = hasLargeTitle
    }

    private var isSessionUnlocked: Bool { services.confidential.isUnlocked }

    private var section: CardSection? {
        guard case .success(let list) = load else { return nil }
        return list.sections.first { $0.boxId == boxId }
    }

    private var name: String { section?.box?.name ?? String(localized: "Loose Cards") }

    private var isUserCollection: Bool {
        boxId != 0 && section?.box?.isSystem != true && section?.box?.systemKey != "archived"
    }

    // A masked card's prayers decide nothing here, so they never enable Pray (#449).
    private var canPray: Bool {
        guard let section else { return false }
        if isUserCollection { return canPrayCollection }
        return section.cards.contains { !$0.isMasked && ($0.activePrayerCount ?? 0) > 0 }
    }

    private var canSelect: Bool { section?.cards.contains { !$0.isMasked } ?? false }

    private var mutableItems: [CardListItem] { selectedItems.filter { $0.card.isSystem != true } }

    private var selectState: CardsSelectState {
        CardsSelectState(
            isSelecting: isSelecting, canSelect: canSelect, hasSelection: !selectedIds.isEmpty,
            hasMutable: !mutableItems.isEmpty, canMerge: mutableItems.count > 1, isWorking: isWorking,
            start: startSelecting, done: endSelecting,
            moveTo: chooseCollection, merge: chooseMerge, archive: archiveSelected, delete: { confirmDelete = true })
    }

    private var collectionMenu: CollectionMenuState? {
        isUserCollection ? CollectionMenuState(box: section?.box, edit: onEdit, delete: onDelete) : nil
    }

    private var selectionTitle: Text {
        selectedIds.isEmpty ? Text("None Selected") : Text("\(selectedIds.count) Selected")
    }

    var body: some View {
        content
            .navigationTitle(isSelecting ? selectionTitle : Text(verbatim: name))
            .pageSubtitle(isSelecting ? name : "")
            .toolbarVisibility(isSelecting ? .hidden : .automatic, for: .tabBar)
            .navigationBarTitleDisplayMode(.large)
            .background(LargeTitleRoom(isLarge: hasLargeTitle).ignoresSafeArea())
            .toolbar {
                CollectionCardsToolbar(
                    canPray: canPray, pray: pray, addCard: addCard, menu: collectionMenu, select: selectState)
            }
            .prayerTimeStart($prayScope)
            .confirmationDialog(
                Text("Delete \(mutableItems.count) Cards?"), isPresented: $confirmDelete, titleVisibility: .visible
            ) {
                Button("Delete Cards", role: .destructive) { deleteSelected() }
                Button("Cancel", role: .cancel) {}
            } message: {
                let prayers = mutableItems.reduce(0) { $0 + ($1.activePrayerCount ?? 0) }
                if prayers > 0 {
                    Text("This also deletes their \(prayers) active prayers.")
                }
            }
            .alert("Couldn't Update Cards", isPresented: errorBinding) {
                Button("OK") {}
            } message: {
                Text(bulkError ?? "")
            }
            .onChange(of: selectedIds) { refreshSelection() }
            .task(id: boxId) { reload() }
            .onChange(of: isSessionUnlocked) { reload() }
            .onChange(of: selection) { reload() }
            .onChange(of: revision) { reload() }
    }

    @ViewBuilder
    private var content: some View {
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
        case .success:
            if let section, !section.cards.isEmpty {
                if isSelecting {
                    selectingList(section)
                } else {
                    CardRowActionsHost(onChange: onChange, onRemoved: onRemoved) { perform in
                        cardList(section) {
                            onTap()
                            perform($0, $1)
                        }
                    }
                }
            } else {
                ContentUnavailableView("No Cards", systemImage: "rectangle.stack")
            }
        }
    }

    private func cardList(
        _ section: CardSection, perform: @escaping (CardRowAction, CardListItem) -> Void
    ) -> some View {
        List(selection: $selection) {
            ForEach(section.cards, id: \.card.id) { item in
                // `scrollRow` goes inside the card's style, because its `id` drops the row traits set below it.
                Section {
                    if item.isMasked {
                        Button {
                            Task { await openProtected(item) }
                        } label: {
                            CollectionCard(content: CollectionCardContent(item: item, isHidden: false), showsArrow: true)
                        }
                        .buttonStyle(.plain)
                        .selectionDisabled()
                        .scrollRow(item.card.id)
                        .indexCardSingleRow()
                    } else {
                        let isOpen = selection == .card(id: item.card.id)
                        NavigationLink(value: CardsRoute.card(id: item.card.id)) {
                            CollectionCard(
                                content: CollectionCardContent(item: item, isHidden: isHidden(item, in: section)),
                                showsArrow: true)
                        }
                        // The system's arrow centers on the whole card, and the card draws its own on the header line.
                        .navigationLinkIndicatorVisibility(.hidden)
                        .modifier(
                            CardRowActions(item: item, archivedFolderId: Int64(services.preferences.archivedFolderId)) {
                                perform($0, item)
                            }
                        )
                        .scrollRow(item.card.id)
                        .indexCardSingleRow(isSelected: isOpen)
                    }
                }
                .listSectionSeparator(.hidden)
            }
        }
        .indexCardList()
        .keepsScroll("cards-\(boxId)", rows: section.cards.map(\.card.id))
        .bottomFade()
    }

    private func selectingList(_ section: CardSection) -> some View {
        List(selection: $selectedIds) {
            ForEach(section.cards, id: \.card.id) { item in
                Section {
                    if item.isMasked {
                        CollectionCard(content: CollectionCardContent(item: item, isHidden: false))
                            .selectionDisabled()
                            .scrollRow(item.card.id)
                            .indexCardSingleRow()
                    } else {
                        let isSelected = selectedIds.contains(item.card.id)
                        CollectionCard(
                            content: CollectionCardContent(item: item, isHidden: isHidden(item, in: section)),
                            isSelected: isSelected
                        )
                        .tag(item.card.id)
                        .scrollRow(item.card.id)
                        .indexCardSingleRow(isSelected: isSelected, isBesideSelectionCircle: true)
                    }
                }
                .listSectionSeparator(.hidden)
            }
        }
        .indexCardList()
        .environment(\.editMode, .constant(.active))
        .keepsScroll("cards-\(boxId)", rows: section.cards.map(\.card.id))
        .bottomFade()
    }

    private func isHidden(_ item: CardListItem, in section: CardSection) -> Bool {
        ProtectionPolicy.effectiveMode(of: item.card, box: section.box) == .hidden
    }

    private func openProtected(_ item: CardListItem) async {
        if await services.confidential.authenticate(reason: "Open protected card") {
            selection = .card(id: item.card.id)
        }
    }

    private func reload() {
        load = Result { try services.database.cardList(isSessionUnlocked: isSessionUnlocked) }
        canPrayCollection = ((try? PrayerTimeLauncher(database: services.database)
            .collectionOptions(isSessionUnlocked: isSessionUnlocked)) ?? []).contains { $0.id == boxId }
        #if DEBUG
        if !seededSelectMode, UserDefaults.standard.bool(forKey: "CardsSelectMode") { isSelecting = true }
        seededSelectMode = true
        #endif
        refreshSelection()
    }

    // Masked cards join the session after Face ID, so every listed id is passed.
    private func pray() {
        guard let section else { return }
        onTap()
        prayScope = isUserCollection ? .collection(boxId) : .cards(Set(section.cards.map(\.card.id)))
    }

    // MARK: - Select mode

    private var bulk: CardBulkActions {
        CardBulkActions(database: services.database, preferences: services.preferences)
    }

    private var errorBinding: Binding<Bool> {
        Binding(get: { bulkError != nil }, set: { if !$0 { bulkError = nil } })
    }

    private func refreshSelection() {
        guard !selectedIds.isEmpty || !selectedItems.isEmpty || !selectionOrder.isEmpty else { return }
        let all = section?.cards.filter { !$0.isMasked && selectedIds.contains($0.card.id) } ?? []
        selectedItems = all
        let kept = Set(all.map(\.card.id))
        if kept != selectedIds { selectedIds = kept }
        let order = MergeCardsModel.selectionOrder(selectionOrder, selected: all.map(\.card.id))
        if order != selectionOrder { selectionOrder = order }
    }

    private func clearSelection() {
        selectedIds = []
        selectedItems = []
        selectionOrder = []
    }

    private func startSelecting() {
        onTap()
        isSelecting = true
    }

    private func chooseCollection() {
        let move = CardMove(currentBoxId: nil, select: moveSelected)
        editors.open(.moveCards(move), actions: DetailPageActions(reload: onChange, close: {}))
    }

    private func chooseMerge() {
        let cards = MergeCardsModel.cards(selectedItems, selectionOrder: selectionOrder)
        let originals = Set(cards.map(\.id))
        let merge = CardMerge(cards: cards) { merged in
            isSelecting = false
            clearSelection()
            // Before the reload, so no page is left open on a card that is gone.
            onMerged(originals, merged)
            onChange()
        }
        editors.open(.mergeCards(merge), actions: DetailPageActions(reload: onChange, close: {}))
    }

    private func endSelecting() {
        isSelecting = false
        clearSelection()
        AccessibilityNotification.Announcement(String(localized: "Selection cancelled")).post()
    }

    private func moveSelected(toBox boxId: Int64) {
        let name = CollectionProtection.moveTargetName(
            services.database, toBox: boxId, isSessionUnlocked: isSessionUnlocked)
        // Read before the check, so a passed one changes the cards that were selected when it was asked.
        let ids = selectedIds
        services.confidential.changeCard(lowering: bulk.moveRequiresOwnerVerification(ids, toBox: boxId)) { verified in
            let result = bulk.move(
                ids, toBox: boxId, ownerVerified: verified, reconcile: { services.reconcileReminders() })
            finish(result) { String(localized: "Moved \($0) cards to \(name)") }
        }
    }

    private func archiveSelected() {
        let ids = Set(mutableItems.map(\.card.id))
        services.confidential.changeCard(lowering: bulk.archiveRequiresOwnerVerification(ids)) { verified in
            let result = bulk.archive(
                ids, ownerVerified: verified, reconcile: { services.reconcileReminders() })
            finish(result) { String(localized: "Archived \($0) cards") }
        }
    }

    private func deleteSelected() {
        finish(bulk.delete(Set(mutableItems.map(\.card.id)))) { String(localized: "Deleted \($0) cards") }
        services.reconcileReminders()
    }

    private func finish(_ result: CardBulkResult, announcement: (Int) -> String) {
        selectedIds.subtract(result.succeeded)
        if let message = result.errorMessage {
            bulkError = message
        } else {
            isSelecting = false
            clearSelection()
            AccessibilityNotification.Announcement(announcement(result.succeeded.count)).post()
        }
        onChange()
    }
}
