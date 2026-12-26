import PrayerKit
import SwiftUI

struct PrayersView: View {
    @Binding var path: [PrayersRoute]
    @Environment(AppServices.self) private var services

    private var isSessionUnlocked: Bool { services.confidential.isUnlocked }

    @State private var selection: PrayersRoute?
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

    var body: some View {
        NavigationSplitView {
            content
                .accessibilityIdentifier("Shell_Root_prayers")
                .pageColor()
                .navigationTitle(Text(AppTab.prayers.title))
                .navigationBarTitleDisplayMode(.large)
                .searchable(text: $searchText, prompt: Text("Search Prayers"))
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
                .onChange(of: isSessionUnlocked) {
                    reload()
                    reloadTags()
                }
                .sheet(item: $editingPrayer, onDismiss: reload) { target in
                    PrayerEditorView(
                        prayerId: target.prayerId, database: services.database, isSessionUnlocked: isSessionUnlocked)
                }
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
        } detail: {
            NavigationStack(path: $path) {
                detailRoot
                    .navigationDestination(for: PrayersRoute.self) { destination($0) }
            }
        }
        .detailEditorSheets()
        .onAppear { reloadTags() }
        .task(id: Query(segment: segment, searchText: searchText, tagIds: selectedTagIds)) { reload() }
        .onChange(of: selection) { path = [] }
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
                onChange: reload, onClose: closeDetail)
        case .card(let id):
            CardDetailView(cardId: id, prayerRoute: PrayersRoute.prayer(id:), onChange: reload, onClose: closeDetail)
        case .tagPrayers(let id):
            TagPrayersView(
                tagId: id, path: $path, tagRoute: PrayersRoute.tagPrayers(id:), prayerRoute: PrayersRoute.prayer(id:),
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
            List(selection: $selection) {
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
                }
            }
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
